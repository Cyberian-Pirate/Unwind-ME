package com.unwind.launcher

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * Liquid Glass, second engine.
 *
 * The first engine drew six nested lens bands and created a new bitmap
 * shader for every band on every draw. This one keeps the same slot in
 * Preferences, but the work is split differently:
 *
 * - one small, lightly blurred wallpaper copy is built once per wallpaper
 *   on a background thread (see makeBackdrops in Glass.kt);
 * - each panel samples a tiny luminance map only after it settles, then
 *   chooses light or dark ink plus the least scrim it needs;
 * - the panel itself is three cached refraction paths, a fine specular
 *   rim and soft depth, all drawn by the GPU with cached shaders.
 *
 * Normal and Frost keep their original renderer. Nothing here needs a
 * per-panel bitmap, so menus and Preferences can appear on the first
 * frame while the ink choice settles a moment later.
 */

class LiquidInk(
    val fg: Color,
    val accent: Color,
    val shadow: Float,
    val strict: Boolean,
)

val LocalLiquidInk = compositionLocalOf<LiquidInk?> { null }

/** Foreground for text and monochrome icons on a glass panel. */
@Composable
fun inkFg(default: Color = Color.White): Color {
    val ink = LocalLiquidInk.current ?: return default
    val floor = if (ink.strict) 0.88f else 0.82f
    return ink.fg.copy(alpha = max(default.alpha, floor))
}

/** Secondary text on a glass panel, kept above the contrast floor. */
@Composable
fun inkMuted(alpha: Float = 0.78f): Color {
    val ink = LocalLiquidInk.current ?: return Color.White.copy(alpha = alpha)
    return ink.fg.copy(alpha = max(alpha, 0.78f))
}

/** Hairlines on a glass panel. */
@Composable
fun inkDivider(alpha: Float = 0.20f): Color {
    val ink = LocalLiquidInk.current ?: return Color.White.copy(alpha = alpha)
    return ink.fg.copy(alpha = max(alpha, 0.28f))
}

/** Accent text/icons on glass: same hue, lightness moved until readable. */
@Composable
fun inkAccent(default: Color): Color {
    val ink = LocalLiquidInk.current ?: return default
    return ink.accent.copy(alpha = max(default.alpha, 0.88f))
}

class LiquidChoice(
    val fg: Color,
    val accent: Color,
    val scrim: Float,
    val scrimDark: Boolean,
    val calm: Float,
    val avgColor: Color,
    val shadow: Float,
    val usesLight: Boolean,
)

class LiquidNode {
    var pos by mutableStateOf(IntOffset.Zero)
    var size by mutableStateOf(IntSize.Zero)
    var choice by mutableStateOf<LiquidChoice?>(null)
}

private val LiquidFgLight = Color(0xFFFFFFFF)
private val LiquidFgDark = Color(0xFF15181C)

internal fun initialLiquidChoice(ui: UiCtx, dim: Float): LiquidChoice {
    val usesLight = dim > 0.35f || ui.night > 0.25f || ui.wp.luma < 0.62f
    return LiquidChoice(
        fg = if (usesLight) LiquidFgLight else LiquidFgDark,
        accent = ui.wp.accent,
        scrim = 0.14f,
        scrimDark = usesLight,
        calm = 0.08f,
        avgColor = ui.wp.tint,
        shadow = 0.12f,
        usesLight = usesLight,
    )
}

// ---------- Backdrop sampling and ink choice ----------

private val LinearTable = FloatArray(256) { i ->
    val c = i / 255f
    if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
}

private fun luminance(argb: Int): Float =
    0.2126f * LinearTable[(argb shr 16) and 255] +
        0.7152f * LinearTable[(argb shr 8) and 255] +
        0.0722f * LinearTable[argb and 255]

private fun contrast(a: Float, b: Float): Float {
    val hi = max(a, b)
    val lo = min(a, b)
    return (hi + 0.05f) / (lo + 0.05f)
}

private fun smooth01(v: Float): Float {
    val t = v.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Luminance after the panel's faint white tint, approximated in gamma space. */
private fun throughGlass(l: Float): Float {
    val gamma = l.coerceIn(0f, 1f).pow(1f / 2.2f)
    return (gamma * 0.94f + 0.06f).pow(2.2f)
}

/** Luminance after a black or white scrim of [alpha], blended in gamma space. */
private fun afterScrim(l: Float, alpha: Float, dark: Boolean): Float {
    val gamma = l.coerceIn(0f, 1f).pow(1f / 2.2f)
    val out = if (dark) gamma * (1f - alpha) else gamma * (1f - alpha) + alpha
    return out.coerceIn(0f, 1f).pow(2.2f)
}

private fun adaptAccent(accent: Color, bgLuminance: Float, target: Float): Color {
    var r = accent.red
    var g = accent.green
    var b = accent.blue
    val towardWhite = contrast(1f, bgLuminance) >= contrast(luminance(LiquidFgDark.toArgb()), bgLuminance)
    repeat(24) {
        val argb = (0xFF shl 24) or
            ((r * 255).roundToInt().coerceIn(0, 255) shl 16) or
            ((g * 255).roundToInt().coerceIn(0, 255) shl 8) or
            (b * 255).roundToInt().coerceIn(0, 255)
        if (contrast(luminance(argb), bgLuminance) >= target) {
            return Color(r, g, b, accent.alpha)
        }
        if (towardWhite) {
            r += (1f - r) * 0.10f
            g += (1f - g) * 0.10f
            b += (1f - b) * 0.10f
        } else {
            r *= 0.90f
            g *= 0.90f
            b *= 0.90f
        }
    }
    return Color(r, g, b, accent.alpha)
}

private fun analyzeLiquid(
    backdrop: LiquidBackdrop,
    screen: IntSize,
    pos: IntOffset,
    size: IntSize,
    growPx: Float,
    dim: Float,
    night: Float,
    strict: Boolean,
    accent: Color,
    previousLight: Boolean?,
): LiquidChoice {
    val mapW = backdrop.sampleWidth
    val mapH = backdrop.sampleHeight
    val kx = mapW.toFloat() / screen.width
    val ky = mapH.toFloat() / screen.height
    val x0 = ((pos.x - growPx) * kx).toInt().coerceIn(0, mapW - 1)
    val y0 = ((pos.y - growPx) * ky).toInt().coerceIn(0, mapH - 1)
    val x1 = ((pos.x + size.width + growPx) * kx).toInt().coerceIn(x0, mapW - 1)
    val y1 = ((pos.y + size.height + growPx) * ky).toInt().coerceIn(y0, mapH - 1)

    // Dialog scrims and night mode darken what is really behind the
    // panel, so they are part of the sample, not an afterthought.
    val keep = (1f - dim.coerceIn(0f, 0.95f)) * (1f - 0.62f * night.coerceIn(0f, 1f))
    val bins = IntArray(32)
    var count = 0
    var sumL = 0f
    var sumR = 0f
    var sumG = 0f
    var sumB = 0f
    for (y in y0..y1) {
        for (x in x0..x1) {
            val px = backdrop.samplePixels[y * mapW + x]
            val r = (((px shr 16) and 255) * keep).roundToInt().coerceIn(0, 255)
            val g = (((px shr 8) and 255) * keep).roundToInt().coerceIn(0, 255)
            val b = ((px and 255) * keep).roundToInt().coerceIn(0, 255)
            val dimmed = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            val l = throughGlass(luminance(dimmed))
            bins[(l * 31f).toInt().coerceIn(0, 31)]++
            count++
            sumL += l
            sumR += r / 255f
            sumG += g / 255f
            sumB += b / 255f
        }
    }
    if (count == 0) {
        return LiquidChoice(LiquidFgLight, accent, 0.14f, true, 0.08f, Color.Gray, 0.12f, true)
    }
    fun percentile(fraction: Float): Float {
        val wanted = max(1, (count * fraction).roundToInt())
        var seen = 0
        for (i in bins.indices) {
            seen += bins[i]
            if (seen >= wanted) return (i + 0.5f) / 32f
        }
        return 1f
    }
    val mean = sumL / count
    val p10 = percentile(0.10f)
    val p90 = percentile(0.90f)
    val spread = p90 - p10
    val avgColor = Color(sumR / count, sumG / count, sumB / count)

    val target = (if (strict) 4.5f else 3.0f) + 0.35f
    val darkLuminance = luminance(LiquidFgDark.toArgb())

    // Judge each ink by its hard end of the region, blended with the
    // mean: white ink struggles on the bright patches, dark ink on the
    // dark ones. Calming pulls both ends toward the mean.
    fun lightBg(calm: Float): Float = max(mean, mean + 0.9f * (p90 - mean) * (1f - calm))
    fun darkBg(calm: Float): Float = min(mean, mean + 0.9f * (p10 - mean) * (1f - calm))
    fun lightContrast(scrim: Float, calm: Float): Float =
        contrast(1f, afterScrim(lightBg(calm), scrim, dark = true))
    fun darkContrast(scrim: Float, calm: Float): Float =
        contrast(darkLuminance, afterScrim(darkBg(calm), scrim, dark = false))

    class Plan(val scrim: Float, val calm: Float, val contrast: Float, val bg: Float, val ok: Boolean) {
        val cost: Float get() = scrim + 0.45f * calm
    }

    fun plan(light: Boolean): Plan {
        var best: Plan? = null
        var calm = 0f
        while (calm <= 0.801f) {
            var scrim = 0f
            while (scrim <= 0.341f) {
                val c = if (light) lightContrast(scrim, calm) else darkContrast(scrim, calm)
                if (c >= target) {
                    val bg = if (light) {
                        afterScrim(lightBg(calm), scrim, dark = true)
                    } else {
                        afterScrim(darkBg(calm), scrim, dark = false)
                    }
                    val candidate = Plan(scrim, calm, c, bg, ok = true)
                    if (best == null || candidate.cost < best.cost - 0.001f) best = candidate
                    break
                }
                scrim += 0.02f
            }
            calm += 0.10f
        }
        return best ?: Plan(
            scrim = 0.34f,
            calm = 0.80f,
            contrast = if (light) lightContrast(0.34f, 0.80f) else darkContrast(0.34f, 0.80f),
            bg = if (light) {
                afterScrim(lightBg(0.80f), 0.34f, dark = true)
            } else {
                afterScrim(darkBg(0.80f), 0.34f, dark = false)
            },
            ok = false,
        )
    }

    val lightPlan = plan(light = true)
    val darkPlan = plan(light = false)
    val lightNow = lightContrast(0f, 0f)
    val darkNow = darkContrast(0f, 0f)
    var usesLight = when (previousLight) {
        true -> darkNow <= lightNow * 1.12f
        false -> lightNow > darkNow * 1.12f
        null -> lightNow >= darkNow
    }
    // If the contrast winner needs heavy help and the other ink needs
    // clearly less, take the cheaper panel.
    val chosen = if (usesLight) lightPlan else darkPlan
    val other = if (usesLight) darkPlan else lightPlan
    if (chosen.cost > 0.12f && other.ok && other.cost < chosen.cost - 0.06f) {
        usesLight = !usesLight
    }
    val pick = if (usesLight) lightPlan else darkPlan
    val busy = spread > 0.16f
    return LiquidChoice(
        fg = if (usesLight) LiquidFgLight else LiquidFgDark,
        accent = adaptAccent(accent, pick.bg, target),
        scrim = pick.scrim,
        scrimDark = usesLight,
        calm = pick.calm,
        avgColor = avgColor,
        shadow = if (busy || pick.contrast < target + 0.7f) 0.22f else 0f,
        usesLight = usesLight,
    )
}

@Composable
internal fun rememberLiquidChoice(
    node: LiquidNode,
    enabled: Boolean,
    strict: Boolean,
    dim: Float,
) {
    val ui = LocalUi.current
    val density = LocalDensity.current
    val backdrop = ui.backdrops?.liquid
    val screen = ui.size
    // Quantised so the four-second night fade re-samples a few times,
    // not on every animation frame.
    val nightStep = (ui.night.coerceIn(0f, 1f) * 4f).roundToInt() / 4f
    val accent = ui.wp.accent
    LaunchedEffect(enabled, backdrop, screen, strict, dim, nightStep, accent, density.density) {
        val data = backdrop
        if (!enabled || data == null || screen.width <= 0 || screen.height <= 0) return@LaunchedEffect
        snapshotFlow { node.pos to node.size }.collectLatest { (pos, size) ->
            if (size.width < 4 || size.height < 4) return@collectLatest
            // While a panel is scrolling, wait for it to settle. The
            // first choice is immediate so popups never wait on ink.
            if (node.choice != null) delay(70)
            node.choice = analyzeLiquid(
                backdrop = data,
                screen = screen,
                pos = pos,
                size = size,
                growPx = 6f * density.density,
                dim = dim,
                night = nightStep,
                strict = strict,
                accent = accent,
                previousLight = node.choice?.usesLight,
            )
        }
    }
}

// ---------- Panel wrappers that hand content its ink ----------

@Composable
private fun ProvideLiquidInk(
    node: LiquidNode,
    style: GlassStyle?,
    strict: Boolean,
    dim: Float,
    content: @Composable () -> Unit,
) {
    val ui = LocalUi.current
    val effective = style ?: ui.settings.glass
    if (effective != GlassStyle.Liquid) {
        content()
        return
    }
    val choice = node.choice ?: initialLiquidChoice(ui, dim)
    val fg by animateColorAsState(
        targetValue = choice.fg,
        animationSpec = tween(if (strict) 180 else 0),
        label = "liquidInk",
    )
    val accent by animateColorAsState(
        targetValue = choice.accent,
        animationSpec = tween(if (strict) 180 else 0),
        label = "liquidAccent",
    )
    val ink = remember(fg, accent, choice.shadow, strict) {
        LiquidInk(fg, accent, choice.shadow, strict)
    }
    val textStyle = if (choice.shadow > 0.01f) {
        val shadowColor = if (choice.usesLight) Color.Black else Color.White
        TextStyle(
            shadow = Shadow(
                color = shadowColor.copy(alpha = choice.shadow),
                offset = Offset(0f, 1.5f),
                blurRadius = 6f,
            ),
        )
    } else {
        TextStyle.Default
    }
    CompositionLocalProvider(LocalLiquidInk provides ink) {
        ProvideTextStyle(textStyle) { content() }
    }
}

@Composable
fun GlassBox(
    modifier: Modifier,
    shape: Shape,
    focused: Boolean = false,
    style: GlassStyle? = null,
    blur: Boolean = true,
    idle: Boolean = true,
    strict: Boolean = true,
    dim: Float = 0f,
    enabled: Boolean = true,
    node: LiquidNode? = null,
    afterGlass: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!enabled) {
        Box(modifier.then(afterGlass), contentAlignment = contentAlignment, content = content)
        return
    }
    val panelNode = node ?: remember { LiquidNode() }
    Box(
        modifier
            .glass(shape, focused, style, blur, idle, panelNode, strict, dim)
            .then(afterGlass)
            .padding(padding),
        contentAlignment = contentAlignment,
    ) {
        ProvideLiquidInk(panelNode, style, strict, dim) { content() }
    }
}

@Composable
fun GlassColumn(
    modifier: Modifier,
    shape: Shape,
    focused: Boolean = false,
    style: GlassStyle? = null,
    blur: Boolean = true,
    idle: Boolean = true,
    strict: Boolean = true,
    dim: Float = 0f,
    enabled: Boolean = true,
    node: LiquidNode? = null,
    afterGlass: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!enabled) {
        Column(
            modifier.then(afterGlass).padding(padding),
            horizontalAlignment = horizontalAlignment,
            verticalArrangement = verticalArrangement,
            content = content,
        )
        return
    }
    val panelNode = node ?: remember { LiquidNode() }
    Column(
        modifier
            .glass(shape, focused, style, blur, idle, panelNode, strict, dim)
            .then(afterGlass)
            .padding(padding),
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = verticalArrangement,
    ) {
        ProvideLiquidInk(panelNode, style, strict, dim) { content() }
    }
}

@Composable
fun GlassRow(
    modifier: Modifier,
    shape: Shape,
    focused: Boolean = false,
    style: GlassStyle? = null,
    blur: Boolean = true,
    idle: Boolean = true,
    strict: Boolean = true,
    dim: Float = 0f,
    enabled: Boolean = true,
    node: LiquidNode? = null,
    afterGlass: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    content: @Composable RowScope.() -> Unit,
) {
    if (!enabled) {
        Row(
            modifier.then(afterGlass).padding(padding),
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = verticalAlignment,
            content = content,
        )
        return
    }
    val panelNode = node ?: remember { LiquidNode() }
    Row(
        modifier
            .glass(shape, focused, style, blur, idle, panelNode, strict, dim)
            .then(afterGlass)
            .padding(padding),
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = verticalAlignment,
    ) {
        ProvideLiquidInk(panelNode, style, strict, dim) { content() }
    }
}

// ---------- Drawing ----------

private val LiquidSaturation: ColorFilter =
    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.18f) })

private fun difference(outer: Path, inner: Path): Path =
    Path().apply { op(outer, inner, PathOperation.Difference) }

@Composable
internal fun Modifier.liquidGlass(
    shape: Shape,
    focused: Boolean,
    blur: Boolean,
    idle: Boolean,
    node: LiquidNode,
    strict: Boolean,
    dim: Float,
): Modifier {
    rememberLiquidChoice(node, enabled = idle || focused, strict = strict, dim = dim)
    val ui = LocalUi.current
    val lift = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = LiquidSpring,
        label = "liquidLift",
    )
    val backdrop = ui.backdrops?.liquid
    val screen = ui.size
    val tint = ui.wp.tint
    val nightStep = (ui.nightGlass * 20f).roundToInt()
    // drawWithCache alone would keep stale captures when the backdrop
    // arrives after first draw; remember rebuilds it on real changes.
    val drawMod = remember(backdrop, screen, tint, nightStep, blur, idle, dim, shape) {
        Modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val dir = layoutDirection
            val path = shape.createOutline(size, dir, this).asPath()
            val shortest = min(w, h)
            var edge = (shortest * 0.09f).coerceIn(4.dp.toPx(), 14.dp.toPx())
            edge = min(edge, max(2f, shortest / 2f - 2f))
            val inset1 = insetPath(shape, size, edge * 0.55f, dir, this)
            val inset2 = insetPath(shape, size, edge, dir, this)
            val outerBand = difference(path, inset1)
            val innerBand = difference(inset1, inset2)
            val ring = insetPath(shape, size, 0.75.dp.toPx(), dir, this)
            val rimStroke = Stroke(width = 1.1.dp.toPx())
            val focusStroke = Stroke(width = 2.5.dp.toPx())
            val shadow1 = 2.dp.toPx()
            val shadow2 = 5.dp.toPx()

            // Three distinct cached shaders: one per refraction band.
            // Their matrices are updated in place, so a draw allocates
            // no shader, matrix or brush objects.
            val outerBrush = backdrop?.bitmap?.let { BackdropBrushCache(it) }
            val innerBrush = backdrop?.bitmap?.let { BackdropBrushCache(it) }
            val centerBrush = backdrop?.bitmap?.let { BackdropBrushCache(it) }
            val sheen = Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.16f),
                0.45f to Color.Transparent,
                startY = 0f,
                endY = h,
            )
            val bottomLight = Brush.verticalGradient(
                0.72f to Color.Transparent,
                1f to Color.White.copy(alpha = 0.12f),
                startY = 0f,
                endY = h,
            )
            val rim = Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.42f),
                0.5f to Color.White.copy(alpha = 0.10f),
                1f to Color.White.copy(alpha = 0.30f),
                start = Offset.Zero,
                end = Offset(w, h),
            )

            onDrawBehind {
                val p = lift.value.coerceIn(0f, 1.25f)
                if (!idle && p < 0.01f) return@onDrawBehind
                val a = min(1f, p)
                val choice = node.choice ?: initialLiquidChoice(ui, dim)

                // Soft depth below the glass, drawn first so the panel
                // itself stays clean. No bright outline anywhere.
                translate(0f, shadow2) {
                    drawPath(path, Color.Black.copy(alpha = 0.055f + 0.025f * a))
                }
                translate(0f, shadow1) {
                    drawPath(path, Color.Black.copy(alpha = 0.09f + 0.03f * a))
                }

                val ox = node.pos.x.toFloat()
                val oy = node.pos.y.toFloat()
                val cx = ox + w / 2f
                val cy = oy + h / 2f
                if (blur && backdrop != null && screen.width > 0 && screen.height > 0 &&
                    outerBrush != null && innerBrush != null && centerBrush != null
                ) {
                    val sx = screen.width.toFloat() / backdrop.bitmap.width
                    val sy = screen.height.toFloat() / backdrop.bitmap.height
                    // Refraction: the rim pulls wallpaper in from outside
                    // the shape, the centre settles to a slight swell.
                    // Focus deepens both a touch, like a gel drop.
                    outerBrush.update(sx, sy, 0.930f - 0.025f * p, cx, cy, ox, oy)
                    innerBrush.update(sx, sy, 0.968f - 0.012f * p, cx, cy, ox, oy)
                    centerBrush.update(sx, sy, 1.018f + 0.018f * p, cx, cy, ox, oy)
                    drawPath(outerBand, outerBrush.brush, colorFilter = LiquidSaturation)
                    drawPath(innerBand, innerBrush.brush, colorFilter = LiquidSaturation)
                    drawPath(inset2, centerBrush.brush, colorFilter = LiquidSaturation)
                } else {
                    // Before the wallpaper copy is ready, over another
                    // app, or for small keys: clear material without a
                    // backdrop image, still with edge light and depth.
                    drawPath(path, Color.White.copy(alpha = 0.10f + 0.04f * a))
                    drawPath(outerBand, Color.White.copy(alpha = 0.08f))
                    drawPath(innerBand, Color.White.copy(alpha = 0.05f))
                }

                // Legibility layers chosen by the sampler: calm a busy
                // backdrop toward its average, then the least scrim
                // that keeps the chosen ink readable.
                if (choice.calm > 0.02f) {
                    drawPath(path, choice.avgColor.copy(alpha = choice.calm * 0.55f))
                }
                if (choice.scrim > 0.005f) {
                    val scrimColor = if (choice.scrimDark) Color.Black else Color.White
                    drawPath(path, scrimColor.copy(alpha = choice.scrim))
                }
                drawPath(path, tint.copy(alpha = 0.045f))
                drawPath(path, Color.White.copy(alpha = 0.055f + 0.025f * a))
                drawPath(path, sheen, alpha = 0.55f + 0.45f * a)
                drawPath(path, bottomLight, alpha = 0.50f + 0.50f * a)

                // Night mode deepens Liquid the same way it deepens the
                // other styles, under the rim and focus ring.
                val nightGlass = nightStep / 20f
                if (nightGlass > 0.005f) {
                    drawPath(path, Color(0xFF060B18).copy(alpha = nightGlass.coerceIn(0f, 0.85f)))
                }

                // Fine specular rim, brighter as focus swells in.
                drawPath(ring, rim, alpha = 0.62f + 0.38f * a, style = rimStroke)
                if (p > 0.02f) {
                    drawPath(ring, choice.fg.copy(alpha = a), style = focusStroke)
                }
            }
        }
    }
    return this
        .onGloballyPositioned {
            val p = it.positionInRoot()
            val nextPos = IntOffset(p.x.roundToInt(), p.y.roundToInt())
            // Only write on change, so a settled panel costs nothing.
            if (node.pos != nextPos) node.pos = nextPos
            if (node.size != it.size) node.size = it.size
        }
        .then(drawMod)
}
