package com.unwind.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

class AppEntry(
    val pkg: String,
    val label: String,
    val intent: Intent,
    val icon: ImageBitmap,  // full-color icon at 256px, sharp enough for a full-tile draw
    val mask: ImageBitmap?, // white glyph with alpha, cropped tight; null when no clean glyph could be isolated
    val bg: Color,          // the icon's own background color (Transparent if it has none)
    val folder: String = "Other", // automatic folder, from the app's category
    // True when the icon fills its frame edge to edge, so it can be drawn
    // full-bleed across the whole tile. Transparent or edge-hugging logos
    // stay contained instead, so nothing gets clipped by the tile shape.
    val fullBleed: Boolean = false,
)

/** Icons are expensive to analyze, so each one is built once per app launch of the launcher. */
private class Built(val icon: ImageBitmap, val mask: ImageBitmap?, val bg: Color, val fullBleed: Boolean)

private val iconCache = HashMap<String, Built>()

fun loadApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val density = ctx.resources.displayMetrics.density
    // Tiles are 76dp; the glyph box is 58% of that. Aim a little above for crisp scaling.
    // The full-color icon is cached at 256px (see buildIcon), so it stays
    // sharp drawn full-tile and upscaled by the 4K panel.
    val maskPx = (76f * 0.58f * density * 1.12f).roundToInt().coerceIn(64, WORK)
    val out = LinkedHashMap<String, AppEntry>()
    for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
        val query = Intent(Intent.ACTION_MAIN).addCategory(cat)
        for (ri in pm.queryIntentActivities(query, 0)) {
            val pkg = ri.activityInfo.packageName
            if (pkg == ctx.packageName || out.containsKey(pkg)) continue
            val launch = Intent(Intent.ACTION_MAIN)
                .addCategory(cat)
                .setClassName(pkg, ri.activityInfo.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val key = "$pkg/${ri.activityInfo.name}@$maskPx-g3" // g3: frame masks rejected, drop vc146 masks, drop older cached masks
            val built = builtFor(key, { loadBestIcon(ctx, ri) }, maskPx)
            out[pkg] = AppEntry(
                pkg, ri.loadLabel(pm).toString(), launch, built.icon, built.mask, built.bg,
                folderFor(ri.activityInfo.applicationInfo, pkg),
                built.fullBleed,
            )
        }
    }
    return out.values.sortedBy { it.label.lowercase() }
}

/**
 * The largest icon asset the app ships, not just the TV's density bucket.
 * loadIcon() caps out at xhdpi on this TV, which left focused icons soft
 * once the tile swelled and the panel upscaled them. Falls back to the
 * normal icon when the resource can't be read (split APKs, odd themes).
 */
private fun loadBestIcon(ctx: Context, ri: ResolveInfo): Drawable {
    val pm = ctx.packageManager
    val resId = ri.activityInfo.iconResource
    if (resId != 0) {
        try {
            val res = pm.getResourcesForApplication(ri.activityInfo.applicationInfo)
            res.getDrawableForDensity(resId, DisplayMetrics.DENSITY_XXXHIGH, null)?.let { return it }
        } catch (e: Exception) {
            // fall through to the normal icon below
        }
    }
    return ri.loadIcon(pm)
}

// ---------- Automatic folders ----------

/** The folders, in the order they appear. "Other" catches anything that doesn't fit. */
val FOLDER_ORDER = listOf("Video", "Music", "Games", "Social", "News", "Photos", "Productivity", "Other")

private val VIDEO_HINTS = listOf(
    "netflix", "youtube", "hotstar", "amazonvideo", "primevideo", "jio.media", "atve", "plex", "kodi",
    "disney", "hbo", "sonyliv", "zee5", "mxtech", "vlc", "twitch", "tubi", "hulu", "tv.player", "livingroom",
)
private val MUSIC_HINTS = listOf("music", "spotify", "audio", "podcast", "saavn", "gaana", "wynk", "deezer", "tidal", "radio")
private val SOCIAL_HINTS = listOf("facebook", "instagram", "twitter", "whatsapp", "telegram", "snapchat", "reddit")
private val PHOTO_HINTS = listOf("photos", "gallery", "camera")
private val PRODUCTIVITY_HINTS = listOf("docs", "office", "drive", "sheets", "slides", "calendar", "keep", "notes")

/** Uses the category the app declares. Many TV apps declare none, so common ones are matched by name. */
@Suppress("DEPRECATION")
fun folderFor(ai: android.content.pm.ApplicationInfo, pkg: String): String {
    if (Build.VERSION.SDK_INT >= 26) {
        when (ai.category) {
            android.content.pm.ApplicationInfo.CATEGORY_VIDEO -> return "Video"
            android.content.pm.ApplicationInfo.CATEGORY_AUDIO -> return "Music"
            android.content.pm.ApplicationInfo.CATEGORY_GAME -> return "Games"
            android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> return "Social"
            android.content.pm.ApplicationInfo.CATEGORY_NEWS -> return "News"
            android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> return "Photos"
            android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY -> return "Productivity"
            else -> {}
        }
    }
    if ((ai.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0) return "Games"
    val p = pkg.lowercase()
    return when {
        p.contains("game") -> "Games"
        MUSIC_HINTS.any { p.contains(it) } -> "Music"
        VIDEO_HINTS.any { p.contains(it) } -> "Video"
        SOCIAL_HINTS.any { p.contains(it) } -> "Social"
        p.contains("news") -> "News"
        PHOTO_HINTS.any { p.contains(it) } -> "Photos"
        PRODUCTIVITY_HINTS.any { p.contains(it) } -> "Productivity"
        else -> "Other"
    }
}

fun tryStart(ctx: Context, vararg intents: Intent) {
    for (i in intents) {
        try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: Exception) {
            // try the next one
        }
    }
    Toast.makeText(ctx, "Couldn't open that on this TV", Toast.LENGTH_SHORT).show()
}

fun launchApp(ctx: Context, app: AppEntry) {
    try {
        ctx.startActivity(app.intent)
    } catch (e: Exception) {
        Toast.makeText(ctx, "Can't open ${app.label}", Toast.LENGTH_SHORT).show()
    }
}

fun openSystemSettings(ctx: Context) = tryStart(ctx, Intent(Settings.ACTION_SETTINGS))
fun openWifiSettings(ctx: Context) = tryStart(ctx, Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))
fun openHomeSettings(ctx: Context) =
    tryStart(ctx, Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_SETTINGS))

/** Android's own app info page for one package (long-press menu). */
fun openAppInfo(ctx: Context, pkg: String) = tryStart(
    ctx,
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")),
    Intent(Settings.ACTION_SETTINGS),
)

/**
 * Hands off to Android's own uninstall screen, which asks again before
 * anything is removed. The launcher's confirmation dialog is only the
 * first of the two.
 */
fun requestUninstall(ctx: Context, pkg: String) = tryStart(
    ctx,
    Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")),
)

// ---------- Turning an app icon into a tintable glyph ----------

/** Icons are analyzed and cached at this size, then scaled by the GPU to the size they're shown at. */
private const val WORK = 256

private class Glyph(val mask: Bitmap?, val bg: Color)

/**
 * Renders the full-color icon at [WORK]px. Adaptive icons are drawn on a
 * 108dp canvas with a 72dp viewport; scaling by 108/72 crops to the
 * viewport, the same area the system mask shows. Without the crop the
 * logo shrinks into the safe zone and floats in its background square.
 */
private fun renderFull(d: Drawable): Bitmap {
    val bmp = Bitmap.createBitmap(WORK, WORK, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    if (Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
        val s = WORK * 108f / 72f
        val off = (WORK - s) / 2f
        d.setBounds(off.roundToInt(), off.roundToInt(), (off + s).roundToInt(), (off + s).roundToInt())
    } else {
        d.setBounds(0, 0, WORK, WORK)
    }
    d.draw(canvas)
    return bmp
}

/**
 * Can this icon fill the whole tile? Yes when its artwork reaches every
 * edge (a solid background) and the logo itself keeps a margin, so
 * clipping to the tile shape cuts background, not logo. Transparent
 * edges or a logo hugging the frame stay contained instead.
 */
private fun isFullBleed(bmp: Bitmap): Boolean {
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    val ring = max(2, min(w, h) / 32)
    var total = 0
    var clear = 0
    val border = ArrayList<Int>()
    for (y in 0 until h) for (x in 0 until w) {
        if (x < ring || y < ring || x >= w - ring || y >= h - ring) {
            total++
            val p = px[y * w + x]
            if ((p ushr 24) < 40) clear++ else border.add(p)
        }
    }
    // Transparent frame: the logo floats, clipping would cut into it.
    if (border.isEmpty() || clear > total / 4) return false
    // Logo margin against the frame, measured against the border color.
    val n = border.size
    val rs = IntArray(n); val gs = IntArray(n); val bs = IntArray(n)
    for (i in 0 until n) {
        val p = border[i]
        rs[i] = (p shr 16) and 255; gs[i] = (p shr 8) and 255; bs[i] = p and 255
    }
    rs.sort(); gs.sort(); bs.sort()
    val bg = (0xFF shl 24) or (rs[n / 2] shl 16) or (gs[n / 2] shl 8) or bs[n / 2]
    var minX = w; var minY = h; var maxX = -1; var maxY = -1
    for (y in 0 until h) for (x in 0 until w) {
        val p = px[y * w + x]
        if ((p ushr 24) > 40 && dist(p, bg) > 0.18f) {
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
        }
    }
    if (maxX < 0) return true // plain background, nothing to clip
    val margin = min(min(minX, minY), min(w - 1 - maxX, h - 1 - maxY))
    return margin >= w * 0.03f
}

private fun buildIcon(d: Drawable, maskPx: Int): Built {
    val full = renderFull(d)
    var layered: Glyph? = null
    if (Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
        layered = adaptiveGlyph(d)
    }
    var glyph = layered ?: extractGlyph(full, 0)
    if (glyph.mask == null && Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
        adaptiveRelaxedGlyph(d)?.let { glyph = it }
    }
    val mask = glyph.mask?.let { fitDown(it, maskPx).asImageBitmap() }
    return Built(full.asImageBitmap(), mask, glyph.bg, isFullBleed(full))
}

private fun builtFor(key: String, drawable: () -> Drawable, maskPx: Int): Built {
    val cached = iconCache[key]
    if (cached != null) return cached
    val d = drawable()
    val b = try {
        buildIcon(d, maskPx)
    } catch (e: Throwable) {
        val plain = try {
            renderFull(d)
        } catch (e2: Throwable) {
            Bitmap.createBitmap(WORK, WORK, Bitmap.Config.ARGB_8888)
        }
        Built(plain.asImageBitmap(), null, Color.Transparent, false)
    }
    iconCache[key] = b
    return b
}

private fun fitDown(src: Bitmap, target: Int): Bitmap {
    val longest = max(src.width, src.height)
    if (longest <= target) return src
    val s = target.toFloat() / longest
    val tw = max(1, (src.width * s).roundToInt())
    val th = max(1, (src.height * s).roundToInt())
    return scaleDown(src, tw, th)
}

private fun dist(a: Int, b: Int): Float {
    val dr = ((a shr 16) and 255) - ((b shr 16) and 255)
    val dg = ((a shr 8) and 255) - ((b shr 8) and 255)
    val db = (a and 255) - (b and 255)
    return sqrt((dr * dr + dg * dg + db * db).toFloat()) / 441.67f
}

private fun lum(c: Int): Float =
    (0.2126f * ((c shr 16) and 255) + 0.7152f * ((c shr 8) and 255) + 0.0722f * (c and 255)) / 255f

private fun smooth(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private class Stats(
    val minX: Int, val minY: Int, val maxX: Int, val maxY: Int,
    val count: Int, val total: Int,
) {
    val bw: Int get() = maxX - minX + 1
    val bh: Int get() = maxY - minY + 1
    val fill: Float get() = count / (bw * bh).toFloat()       // how solid the shape is inside its box
    val areaFrac: Float get() = (bw * bh) / total.toFloat()   // how much of the icon the shape's box covers
    val coverage: Float get() = count / total.toFloat()
}

private fun inkStats(ink: FloatArray, w: Int, h: Int): Stats? {
    var minX = w
    var minY = h
    var maxX = -1
    var maxY = -1
    var count = 0
    for (y in 0 until h) for (x in 0 until w) {
        if (ink[y * w + x] > 0.35f) {
            count++
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
    }
    return if (count == 0) null else Stats(minX, minY, maxX, maxY, count, w * h)
}

/** A believable logo: not a speck, not the whole icon, not a solid blob. */
private fun isClean(s: Stats, maxFill: Float): Boolean =
    s.coverage in 0.012f..0.55f && s.fill <= maxFill && s.bw >= 6 && s.bh >= 6

/**
 * A solid tile with the logo cut out of it (dark square, light S): ink fills the
 * whole bounding-box perimeter and edge band. That mask is the background, not
 * the logo, so it must not pass as a glyph. Bold letters touch their box edges
 * too but never the full perimeter, and near-solid frame logos (YouTube's
 * rounded rectangle, fill above 0.82) are genuine glyphs and stay.
 */
private fun isFrameMask(ink: FloatArray, w: Int, s: Stats): Boolean {
    if (s.fill !in 0.45f..0.82f) return false
    var perTotal = 0
    var perInk = 0
    for (x in s.minX..s.maxX) {
        perTotal += 2
        if (ink[s.minY * w + x] > 0.35f) perInk++
        if (ink[s.maxY * w + x] > 0.35f) perInk++
    }
    for (y in s.minY..s.maxY) {
        perTotal += 2
        if (ink[y * w + s.minX] > 0.35f) perInk++
        if (ink[y * w + s.maxX] > 0.35f) perInk++
    }
    if (perInk.toFloat() / perTotal < 0.95f) return false
    val band = max(2, min(s.bw, s.bh) * 8 / 100)
    var bandTotal = 0
    var bandInk = 0
    for (y in s.minY..s.maxY) for (x in s.minX..s.maxX) {
        if (x < s.minX + band || x > s.maxX - band || y < s.minY + band || y > s.maxY - band) {
            bandTotal++
            if (ink[y * w + x] > 0.35f) bandInk++
        }
    }
    return bandTotal > 0 && bandInk.toFloat() / bandTotal >= 0.85f
}

private fun buildMask(ink: FloatArray, w: Int, h: Int, s: Stats): Bitmap {
    val pad = max(2, w / 64)
    val x0 = max(0, s.minX - pad)
    val y0 = max(0, s.minY - pad)
    val x1 = min(w - 1, s.maxX + pad)
    val y1 = min(h - 1, s.maxY + pad)
    val bw = x1 - x0 + 1
    val bh = y1 - y0 + 1
    val out = IntArray(bw * bh)
    for (y in 0 until bh) for (x in 0 until bw) {
        val a = (ink[(y + y0) * w + (x + x0)] * 255f).toInt().coerceIn(0, 255)
        out[y * bw + x] = (a shl 24) or 0xFFFFFF
    }
    val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    b.setPixels(out, 0, bw, 0, 0, bw, bh)
    return b
}

/**
 * Modern icons come in layers. The foreground layer is the logo on a transparent canvas, which is
 * exactly the glyph we want (Android 13+ icons can even ship a dedicated single-color layer).
 */
@RequiresApi(26)
private fun adaptiveGlyph(d: AdaptiveIconDrawable): Glyph? {
    val mono: Drawable? = if (Build.VERSION.SDK_INT >= 33) d.monochrome else null
    val layer: Drawable = mono ?: d.foreground ?: return null
    val size = WORK * 3 / 2 // the layer canvas is larger than the visible icon
    val bmp = layer.toBitmap(size, size, Bitmap.Config.ARGB_8888)
    val px = IntArray(size * size)
    bmp.getPixels(px, 0, size, 0, 0, size, size)
    val ink = FloatArray(size * size)
    for (i in ink.indices) ink[i] = (px[i] ushr 24) / 255f
    val s = inkStats(ink, size, size) ?: return null
    // a solid blob means the foreground has its own tile; let the color-based method handle those
    if (!isClean(s, 0.72f) || isFrameMask(ink, size, s)) return null
    return Glyph(buildMask(ink, size, size, s), Color.Transparent)
}


/** Looser bounds for the fallback passes only; the first-choice paths keep their stricter checks. */
private fun isCleanRelaxed(s: Stats): Boolean =
    s.coverage in 0.008f..0.65f && s.fill <= 0.90f && s.bw >= 6 && s.bh >= 6

private fun maskIfRelaxed(ink: FloatArray, w: Int, h: Int): Bitmap? {
    val s = inkStats(ink, w, h) ?: return null
    return if (isCleanRelaxed(s) && !isFrameMask(ink, w, s)) buildMask(ink, w, h, s) else null
}

/**
 * Ink from contrast against the icon's dominant color. Covers a dark logo on a light
 * tile and a light logo inside a dark tile the foreground layer carries itself, both
 * of which the alpha-only and border-color passes can miss.
 */
private fun contrastMask(px: IntArray, w: Int, h: Int): Bitmap? {
    val bins = HashMap<Int, Int>()
    var opaque = 0
    for (p in px) {
        if ((p ushr 24) < 128) continue
        opaque++
        val key = (((p shr 16) and 255) shr 4 shl 8) or (((p shr 8) and 255) shr 4 shl 4) or ((p and 255) shr 4)
        bins[key] = (bins[key] ?: 0) + 1
    }
    if (opaque == 0) return null
    val top = bins.maxByOrNull { it.value } ?: return null
    // No dominant color means a photo or busy gradient; contrast ink would be noise.
    if (top.value < opaque / 4) return null
    val dom = (0xFF shl 24) or (((top.key shr 8) and 15) * 17 shl 16) or
        (((top.key shr 4) and 15) * 17 shl 8) or ((top.key and 15) * 17)
    val ink = FloatArray(w * h)
    for (i in ink.indices) {
        val p = px[i]
        ink[i] = smooth(0.12f, 0.35f, dist(p, dom)) * ((p ushr 24) / 255f)
    }
    // Ink connected to the icon border is background around a tile, not the
    // logo inside it; flood it away so only enclosed shapes remain.
    val seen = BooleanArray(w * h)
    val stack = IntArray(w * h)
    var sp = 0
    fun push(i: Int) {
        if (!seen[i] && ink[i] > 0.35f) { seen[i] = true; stack[sp++] = i }
    }
    for (x in 0 until w) { push(x); push((h - 1) * w + x) }
    for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
    while (sp > 0) {
        val i = stack[--sp]
        ink[i] = 0f
        val x = i % w
        val y = i / w
        if (x > 0) push(i - 1)
        if (x < w - 1) push(i + 1)
        if (y > 0) push(i - w)
        if (y < h - 1) push(i + w)
    }
    val s = inkStats(ink, w, h) ?: return null
    if (isFrameMask(ink, w, s)) {
        // The dominant color was the page around a dark tile, so ink is the
        // tile itself and the glyph is the cut-out complement inside it.
        val inv = FloatArray(w * h)
        for (y in s.minY..s.maxY) for (x in s.minX..s.maxX) {
            val i = y * w + x
            if ((px[i] ushr 24) > 128) inv[i] = 1f - ink[i]
        }
        return maskIfRelaxed(inv, w, h)
    }
    return maskIfRelaxed(ink, w, h)
}

/**
 * A logo cut out of a solid shape: transparent pixels fully enclosed by opaque ones.
 * Exterior transparency is flood-filled from the edges so only real holes remain.
 * The size floor keeps letter counters (the middle of an R) from passing as a logo.
 */
private fun holeMask(px: IntArray, w: Int, h: Int): Bitmap? {
    val solid = BooleanArray(w * h) { (px[it] ushr 24) > 90 }
    val exterior = BooleanArray(w * h)
    val stack = IntArray(w * h)
    var sp = 0
    fun push(i: Int) {
        if (!solid[i] && !exterior[i]) { exterior[i] = true; stack[sp++] = i }
    }
    for (x in 0 until w) { push(x); push((h - 1) * w + x) }
    for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
    while (sp > 0) {
        val i = stack[--sp]
        val x = i % w
        val y = i / w
        if (x > 0) push(i - 1)
        if (x < w - 1) push(i + 1)
        if (y > 0) push(i - w)
        if (y < h - 1) push(i + w)
    }
    val ink = FloatArray(w * h)
    for (i in ink.indices) if (!solid[i] && !exterior[i]) ink[i] = 1f
    val s = inkStats(ink, w, h) ?: return null
    if (s.bw < w / 8 || s.bh < h / 8) return null
    return if (isCleanRelaxed(s)) buildMask(ink, w, h, s) else null
}

/** Alpha shape with looser bounds, for bold letter logos the strict fill cap rejects. */
private fun alphaMaskRelaxed(px: IntArray, w: Int, h: Int): Bitmap? {
    val ink = FloatArray(w * h)
    for (i in ink.indices) ink[i] = (px[i] ushr 24) / 255f
    val s = inkStats(ink, w, h) ?: return null
    val ok = s.coverage in 0.008f..0.70f && s.fill <= 0.88f && s.bw >= 6 && s.bh >= 6 && !isFrameMask(ink, w, s)
    return if (ok) buildMask(ink, w, h, s) else null
}

/** Dark-on-light and light-on-dark ink against the median luminance, lower threshold than the main pass. */
private fun luminanceMask(px: IntArray, w: Int, h: Int): Bitmap? {
    val lums = ArrayList<Float>()
    for (p in px) if ((p ushr 24) > 128) lums.add(lum(p))
    if (lums.isEmpty()) return null
    lums.sort()
    val med = lums[lums.size / 2]
    for (darkLogo in listOf(true, false)) {
        val ink = FloatArray(w * h)
        for (i in ink.indices) {
            val p = px[i]
            val d = if (darkLogo) med - lum(p) else lum(p) - med
            ink[i] = smooth(0.06f, 0.22f, d) * ((p ushr 24) / 255f)
        }
        maskIfRelaxed(ink, w, h)?.let { return it }
    }
    return null
}

/**
 * Last resort for adaptive icons whose foreground is its own tile or a bold solid
 * logo. Runs only after the normal layered and color passes have both failed.
 */
@RequiresApi(26)
private fun adaptiveRelaxedGlyph(d: AdaptiveIconDrawable): Glyph? {
    val mono: Drawable? = if (Build.VERSION.SDK_INT >= 33) d.monochrome else null
    val layer: Drawable = mono ?: d.foreground ?: return null
    val size = WORK * 3 / 2
    val bmp = layer.toBitmap(size, size, Bitmap.Config.ARGB_8888)
    val px = IntArray(size * size)
    bmp.getPixels(px, 0, size, 0, 0, size, size)
    val mask = contrastMask(px, size, size)
        ?: holeMask(px, size, size)
        ?: alphaMaskRelaxed(px, size, size)
        ?: return null
    return Glyph(mask, Color.Transparent)
}

/**
 * Separates the logo from the icon's background by color, for icons that aren't layered.
 * Handles solid tiles, gradients with a light logo, transparent icons, and a logo sitting on a
 * smaller tile inside the icon. Returns mask = null if no clean glyph is found.
 */
private fun extractGlyph(bmp: Bitmap, depth: Int): Glyph {
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    val bpx = max(3, min(w, h) / 40)
    val border = ArrayList<Int>()
    var transparent = 0
    var total = 0
    for (y in 0 until h) for (x in 0 until w) {
        if (x < bpx || y < bpx || x >= w - bpx || y >= h - bpx) {
            total++
            val p = px[y * w + x]
            if ((p ushr 24) < 40) transparent++ else border.add(p)
        }
    }
    val ink = FloatArray(w * h)
    var bgColor = Color.Transparent
    if (transparent > total / 2 || border.isEmpty()) {
        for (i in ink.indices) ink[i] = (px[i] ushr 24) / 255f
    } else {
        val n = border.size
        val rs = IntArray(n)
        val gs = IntArray(n)
        val bs = IntArray(n)
        for (i in 0 until n) {
            val p = border[i]
            rs[i] = (p shr 16) and 255
            gs[i] = (p shr 8) and 255
            bs[i] = p and 255
        }
        rs.sort(); gs.sort(); bs.sort()
        val bg = (0xFF shl 24) or (rs[n / 2] shl 16) or (gs[n / 2] shl 8) or bs[n / 2]
        bgColor = Color(bg)
        var spreadSum = 0f
        for (p in border) spreadSum += dist(p, bg)
        val spread = spreadSum / n
        val lb = lum(bg)
        for (i in ink.indices) {
            val p = px[i]
            val a = (p ushr 24) / 255f
            ink[i] = when {
                a < 0.16f -> 0f
                spread < 0.09f -> smooth(0.10f, 0.28f, dist(p, bg)) * a
                lb < 0.6f -> smooth(0.18f, 0.40f, lum(p) - lb) * a
                else -> smooth(0.18f, 0.40f, lb - lum(p)) * a
            }
        }
    }
    val s = inkStats(ink, w, h)
    if (s != null && isClean(s, 0.93f) && !isFrameMask(ink, w, s)) return Glyph(buildMask(ink, w, h, s), bgColor)

    // The "logo" is a big solid tile covering most of the icon (e.g. a white square with the real
    // logo inside it). Look inside the tile once.
    if (s != null && depth == 0 && s.fill > 0.93f && s.areaFrac in 0.35f..0.99f && s.bw > 24 && s.bh > 24) {
        val inner = Bitmap.createBitmap(bmp, s.minX, s.minY, s.bw, s.bh)
        val g = extractGlyph(inner, depth + 1)
        if (g.mask != null) return Glyph(g.mask, bgColor)
    }

    // Fallback passes for icons the strict checks reject: a smaller solid tile with the
    // logo inside it, a dark logo on light (or the reverse), a cut-out logo, or a bold
    // solid letter. Without these the tile fell back to a dark chip that clashed with
    // the white glyphs around it.
    if (s != null && depth == 0 && s.fill > 0.80f && s.areaFrac in 0.12f..0.99f && s.bw > 24 && s.bh > 24) {
        val inner = Bitmap.createBitmap(bmp, s.minX, s.minY, s.bw, s.bh)
        val g = extractGlyph(inner, depth + 1)
        if (g.mask != null) return Glyph(g.mask, bgColor)
    }
    val relaxed = contrastMask(px, w, h)
        ?: luminanceMask(px, w, h)
        ?: holeMask(px, w, h)
        ?: alphaMaskRelaxed(px, w, h)
    if (relaxed != null) return Glyph(relaxed, bgColor)
    return Glyph(null, bgColor)
}
