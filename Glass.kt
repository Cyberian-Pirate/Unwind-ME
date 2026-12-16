package com.unwind.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One springy motion curve used everywhere, so the whole UI moves like one liquid. */
val LiquidSpring = spring<Float>(dampingRatio = 0.68f, stiffness = 280f)

// ---------- Bitmap helpers ----------

fun decodeRes(ctx: Context, name: String, sample: Int): Bitmap? {
    val id = ctx.resources.getIdentifier(name, "drawable", ctx.packageName)
    if (id == 0) return null
    val o = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeResource(ctx.resources, id, o)
}

/** Shrinks a bitmap by halves first, which avoids the jagged/shimmering look of a single big downscale. */
fun scaleDown(src: Bitmap, w: Int, h: Int): Bitmap {
    var cur = src
    while (cur.width / 2 >= w && cur.height / 2 >= h) {
        cur = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
    }
    return if (cur.width == w && cur.height == h) cur else Bitmap.createScaledBitmap(cur, w, h, true)
}

/**
 * What Liquid Glass looks through: one lightly blurred wallpaper copy
 * with the launcher's own scrims already applied, plus a tiny sample
 * map the ink sampler reads. Built once per wallpaper, off the UI
 * thread, from a 480px working copy.
 */
class LiquidBackdrop(
    val bitmap: Bitmap,
    val sampleWidth: Int,
    val sampleHeight: Int,
    val samplePixels: IntArray,
)

/** Pre-blurred copies of the wallpaper, already cropped to the screen's shape so glass lines up with it. */
class Backdrops(val soft: Bitmap, val heavy: Bitmap, val liquid: LiquidBackdrop?)

private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val len = if (horizontal) w else h
    val n = 2 * r + 1
    for (l in 0 until lines) for (i in 0 until len) {
        var sr = 0
        var sg = 0
        var sb = 0
        for (k in -r..r) {
            val j = (i + k).coerceIn(0, len - 1)
            val p = if (horizontal) src[l * w + j] else src[j * w + l]
            sr += (p shr 16) and 255
            sg += (p shr 8) and 255
            sb += p and 255
        }
        val o = (0xFF shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
        if (horizontal) dst[l * w + i] = o else dst[i * w + l] = o
    }
}

private fun cropToAspect(src: Bitmap, aspect: Float): Bitmap {
    val sa = src.width.toFloat() / src.height
    return when {
        abs(sa - aspect) < 0.01f -> src
        sa > aspect -> {
            val nw = (src.height * aspect).roundToInt().coerceIn(1, src.width)
            Bitmap.createBitmap(src, (src.width - nw) / 2, 0, nw, src.height)
        }
        else -> {
            val nh = (src.width / aspect).roundToInt().coerceIn(1, src.height)
            Bitmap.createBitmap(src, 0, (src.height - nh) / 2, src.width, nh)
        }
    }
}

/**
 * Builds the wallpaper copies the glass styles look through. The source
 * is shrunk once to a 480px working copy and every style derives from
 * that, so a 4K Bing picture is never blurred at full size. [scrimA]
 * is the strength of the launcher's two black scrims; the Liquid copy
 * has them baked in so a panel matches the wallpaper around it and the
 * ink sampler judges the real backdrop.
 */
fun makeBackdrops(src: Bitmap, aspect: Float, scrimA: Float = 0.65f): Backdrops {
    val cropped = cropToAspect(src, aspect)
    val workW = 480
    val workH = max(14, (workW / aspect).roundToInt())
    val work = scaleDown(cropped, workW, workH)

    fun blurred(w: Int, r: Int, passes: Int): Bitmap {
        val h = max(14, (w / aspect).roundToInt())
        val small = if (w == workW) work else Bitmap.createScaledBitmap(work, w, h, true)
        val a = IntArray(w * h)
        small.getPixels(a, 0, w, 0, 0, w, h)
        val b = IntArray(w * h)
        repeat(passes) {
            blurPass(a, b, w, h, r, true)
            blurPass(b, a, w, h, r, false)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(a, 0, w, 0, 0, w, h)
        return out
    }

    // Liquid: scrims first, then a light blur. The sample map is a
    // block average of the same pixels, small enough that per-panel
    // ink sampling is a few hundred arithmetic operations.
    val px = IntArray(workW * workH)
    work.getPixels(px, 0, workW, 0, 0, workW, workH)
    for (y in 0 until workH) {
        val fy = (y + 0.5f) / workH
        val vertical = scrimA * 0.9f * ((fy - 0.55f) / 0.45f).coerceIn(0f, 1f)
        for (x in 0 until workW) {
            val fx = (x + 0.5f) / workW
            val horizontal = scrimA * (1f - (fx / 0.62f).coerceIn(0f, 1f))
            val keep = (1f - horizontal) * (1f - vertical)
            val p = px[y * workW + x]
            val r = (((p shr 16) and 255) * keep).roundToInt().coerceIn(0, 255)
            val g = (((p shr 8) and 255) * keep).roundToInt().coerceIn(0, 255)
            val b = ((p and 255) * keep).roundToInt().coerceIn(0, 255)
            px[y * workW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    val scratch = IntArray(workW * workH)
    repeat(2) {
        blurPass(px, scratch, workW, workH, 1, true)
        blurPass(scratch, px, workW, workH, 1, false)
    }
    val liquidBitmap = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888)
    liquidBitmap.setPixels(px, 0, workW, 0, 0, workW, workH)

    val sampleW = 96
    val sampleH = max(8, (sampleW.toFloat() * workH / workW).roundToInt())
    val sample = IntArray(sampleW * sampleH)
    for (y in 0 until sampleH) {
        val y0 = y * workH / sampleH
        val y1 = max(y0 + 1, (y + 1) * workH / sampleH)
        for (x in 0 until sampleW) {
            val x0 = x * workW / sampleW
            val x1 = max(x0 + 1, (x + 1) * workW / sampleW)
            var r = 0L
            var g = 0L
            var b = 0L
            var n = 0
            for (yy in y0 until y1) {
                for (xx in x0 until x1) {
                    val p = px[yy * workW + xx]
                    r += (p shr 16) and 255
                    g += (p shr 8) and 255
                    b += p and 255
                    n++
                }
            }
            sample[y * sampleW + x] = (0xFF shl 24) or
                ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
        }
    }

    return Backdrops(
        soft = blurred(160, 2, 2),
        heavy = blurred(56, 2, 3),
        liquid = LiquidBackdrop(liquidBitmap, sampleW, sampleH, sample),
    )
}

// ---------- Path and brush helpers ----------

internal fun Outline.asPath(): Path {
    val o = this
    return Path().apply {
        when (o) {
            is Outline.Rectangle -> addRect(o.rect)
            is Outline.Rounded -> addRoundRect(o.roundRect)
            is Outline.Generic -> addPath(o.path)
        }
    }
}

internal fun insetPath(shape: Shape, size: Size, inset: Float, dir: LayoutDirection, d: Density): Path {
    val s = Size((size.width - 2f * inset).coerceAtLeast(2f), (size.height - 2f * inset).coerceAtLeast(2f))
    val p = shape.createOutline(s, dir, d).asPath()
    p.translate(Offset(inset, inset))
    return p
}

/**
 * A cached wallpaper shader. [update] re-aims it without allocating:
 * the bitmap is painted aligned to the screen, zoomed by [z] around
 * the element centre. z below 1 pulls in content from outside the
 * element (what glass edges do); z above 1 magnifies it. Each band
 * owns its own cache, because a shared shader mutated between draw
 * calls would end up with one matrix for every band.
 */
internal class BackdropBrushCache(bitmap: Bitmap) {
    private val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val matrix = Matrix()
    val brush: ShaderBrush = ShaderBrush(shader)

    fun update(sx: Float, sy: Float, z: Float, cx: Float, cy: Float, ox: Float, oy: Float) {
        matrix.setScale(z * sx, z * sy)
        matrix.postTranslate((1f - z) * cx - ox, (1f - z) * cy - oy)
        shader.setLocalMatrix(matrix)
    }
}

// ---------- The glass itself ----------

/**
 * Draws a glass surface in one of three styles.
 *
 * Liquid: the clear refractive engine in LiquidGlass.kt, with adaptive
 * ink for whatever sits on the panel (use GlassBox / GlassColumn /
 * GlassRow so content receives that ink).
 *
 * Normal / Frost: the wallpaper blurred behind a tint, unchanged.
 *
 * [idle] = false means: only draw while focused (used for small buttons).
 * [strict] chooses the ink contrast target: text panels strict, icon
 * tiles relaxed. [dim] is any black scrim already drawn behind the
 * panel by a dialog, so the ink sampler judges the real backdrop.
 */
@Composable
fun Modifier.glass(
    shape: Shape,
    focused: Boolean = false,
    style: GlassStyle? = null,
    blur: Boolean = true,
    idle: Boolean = true,
    node: LiquidNode? = null,
    strict: Boolean = true,
    dim: Float = 0f,
): Modifier {
    val ui = LocalUi.current
    val st = style ?: ui.settings.glass
    val liquidNode = node ?: remember { LiquidNode() }
    return if (st == GlassStyle.Liquid) {
        liquidGlass(shape, focused, blur, idle, liquidNode, strict, dim)
    } else {
        classicGlass(shape, focused, st, blur, idle)
    }
}

@Composable
private fun Modifier.classicGlass(
    shape: Shape,
    focused: Boolean,
    st: GlassStyle,
    blur: Boolean,
    idle: Boolean,
): Modifier {
    val ui = LocalUi.current
    val lift = animateFloatAsState(if (focused) 1f else 0f, animationSpec = LiquidSpring, label = "glassLift")
    var pos by remember { mutableStateOf(IntOffset.Zero) }
    val tint = ui.wp.tint
    val screen = ui.size
    val backdrops = ui.backdrops
    val nightStep = (ui.nightGlass * 20f).roundToInt()
    val drawMod = remember(backdrops, tint, screen, st, nightStep, blur, idle, shape) {
        Modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val dir = layoutDirection
            val path = shape.createOutline(size, dir, this).asPath()
            val ring = insetPath(shape, size, 1.25.dp.toPx(), dir, this)
            val hair = Stroke(width = 1.dp.toPx())
            val focusStroke = Stroke(width = 2.5.dp.toPx())
            val bmp = when (st) {
                GlassStyle.Normal -> backdrops?.soft
                GlassStyle.Frost -> backdrops?.heavy
                GlassStyle.Liquid -> null
            }
            val backdropBrush = bmp?.let { BackdropBrushCache(it) }
            val normalTint = Brush.verticalGradient(
                listOf(tint.copy(alpha = 0.34f), tint.copy(alpha = 0.55f)),
                startY = 0f,
                endY = h,
            )
            val normalSheen = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.12f),
                0.4f to Color.Transparent,
                startY = 0f,
                endY = h,
            )
            val normalRim = Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.05f)),
                startY = 0f,
                endY = h,
            )
            val frostSheen = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.16f),
                0.35f to Color.Transparent,
                startY = 0f,
                endY = h,
            )
            val frostRim = Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.50f), Color.White.copy(alpha = 0.15f)),
                startY = 0f,
                endY = h,
            )

            onDrawBehind {
                val p = lift.value.coerceIn(0f, 1.25f)
                if (!idle && p < 0.01f) return@onDrawBehind
                val a = min(1f, p)
                val ox = pos.x.toFloat()
                val oy = pos.y.toFloat()
                if (blur && bmp != null && backdropBrush != null &&
                    screen.width > 0 && screen.height > 0
                ) {
                    backdropBrush.update(
                        screen.width.toFloat() / bmp.width,
                        screen.height.toFloat() / bmp.height,
                        1f,
                        ox + w / 2f,
                        oy + h / 2f,
                        ox,
                        oy,
                    )
                    drawPath(path, backdropBrush.brush)
                }
                when (st) {
                    GlassStyle.Normal -> {
                        drawPath(path, normalTint)
                        if (a > 0.01f) drawPath(path, tint.copy(alpha = 0.21f * a))
                        drawPath(path, normalSheen)
                        drawPath(ring, normalRim, style = hair)
                    }
                    GlassStyle.Frost -> {
                        drawPath(path, Color.White.copy(alpha = 0.22f + 0.12f * a))
                        drawPath(path, tint.copy(alpha = 0.22f))
                        drawPath(path, frostSheen)
                        drawPath(ring, frostRim, style = hair)
                    }
                    GlassStyle.Liquid -> {
                        // Unreachable: Modifier.glass routes Liquid to
                        // the new engine. Kept so the when stays total.
                        drawPath(path, Color.White.copy(alpha = 0.10f + 0.06f * a))
                    }
                }
                // Night mode deepens the glass itself, whichever style is
                // chosen, so cards stay readable over a bright wallpaper.
                // Drawn under the focus ring so focus stays clear.
                val nightGlass = nightStep / 20f
                if (nightGlass > 0.005f) {
                    drawPath(path, Color(0xFF060B18).copy(alpha = nightGlass.coerceIn(0f, 0.85f)))
                }
                if (p > 0.02f) {
                    drawPath(ring, Color.White.copy(alpha = a), style = focusStroke)
                }
            }
        }
    }
    return this
        .onGloballyPositioned {
            val p = it.positionInRoot()
            val next = IntOffset(p.x.roundToInt(), p.y.roundToInt())
            if (pos != next) pos = next
        }
        .then(drawMod)
}

/**
 * A light, see-through focus highlight for small buttons (top bar, dock, list rows):
 * a soft glow, glossy top light and a bright rim that swells in with a spring.
 * On a Liquid panel the glow takes the panel ink, so it stays visible
 * on bright wallpaper instead of washing out white on white.
 */
@Composable
fun Modifier.liquidFocus(shape: Shape, focused: Boolean): Modifier {
    val lift = animateFloatAsState(if (focused) 1f else 0f, animationSpec = LiquidSpring, label = "focusLift")
    val ink = LocalLiquidInk.current?.fg ?: Color.White
    val drawMod = remember(ink, shape) {
        Modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val path = shape.createOutline(size, layoutDirection, this).asPath()
        val ring = insetPath(shape, size, 1.25.dp.toPx(), layoutDirection, this)
        val rimStroke = Stroke(width = 1.5.dp.toPx())
        val focusStroke = Stroke(width = 2.dp.toPx())
        val glow = Brush.radialGradient(
            listOf(ink.copy(alpha = 0.40f), Color.Transparent),
            center = Offset(w * 0.3f, 0f),
            radius = max(w, h) * 0.9f,
        )
        val rim = Brush.linearGradient(
            0f to ink.copy(alpha = 0.95f),
            0.5f to ink.copy(alpha = 0.25f),
            1f to ink.copy(alpha = 0.75f),
            start = Offset.Zero,
            end = Offset(w, h),
        )
        onDrawBehind {
            val p = lift.value.coerceIn(0f, 1.25f)
            if (p < 0.01f) return@onDrawBehind
            val a = min(1f, p)
            drawPath(path, ink.copy(alpha = 0.22f * a))
            drawPath(path, glow, alpha = a)
            drawPath(ring, rim, alpha = a, style = rimStroke)
            drawPath(ring, ink.copy(alpha = a), style = focusStroke)
        }
        }
    }
    return this.then(drawMod)
}
