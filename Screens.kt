package com.unwind.launcher

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.roundToInt

// ---------- Home ----------

@Composable
private fun HomeTile(
    app: AppEntry?,
    modifier: Modifier,
    moving: Boolean = false,
    locked: Boolean = false,
    onLaunch: (AppEntry) -> Unit,
    onAdd: () -> Unit,
    onMenu: ((AppEntry, TileAnchor) -> Unit)? = null,
    onFocus: () -> Unit = {},
) {
    val ui = LocalUi.current
    if (app != null) {
        Tile(
            app.label,
            modifier,
            onClick = { onLaunch(app) },
            moving = moving,
            locked = locked,
            onFocus = onFocus,
            onLongPress = if (onMenu == null) null else { anchor -> onMenu(app, anchor) },
        ) { d, focused -> AppGlyph(app, d, focused) }
    } else {
        Tile("Add apps", modifier, onClick = onAdd) { _, _ ->
            Icon(Icons.Rounded.Add, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(34.dp))
        }
    }
}

@Composable
fun HomeContent(
    favApps: List<AppEntry>,
    focusKick: Int,
    resumeTick: Int = 0,
    nav: Nav,
    prayer: PrayerDay?,
    headlines: List<String>,
    dateLine: String = "",
    movingPkg: String? = null,
    focusIndex: Int = 0,
    lockedApps: Set<String> = emptySet(),
    onLaunch: (AppEntry) -> Unit,
    onAdd: () -> Unit,
    onMenu: (AppEntry, Int, TileAnchor) -> Unit = { _, _, _ -> },
    onFocusIndex: (Int) -> Unit = {},
) {
    val ui = LocalUi.current
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val part = dayPartFor(hour)
    val greeting = ui.settings.greetings[part] ?: DEFAULT_GREETINGS.getValue(part)
    // One focus target per favourite, so closing the long-press menu can
    // put focus back on the tile it came from instead of the first tile.
    val tileReqs = remember { HashMap<Int, FocusRequester>() }
    fun reqFor(i: Int): FocusRequester =
        if (i == 0) nav.content else tileReqs.getOrPut(i) { FocusRequester() }
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    val stackedScroll = rememberScrollState()
    // Focus is only requested once favourites exist. Requesting it
    // while loadApps was still running left focus nowhere, or on
    // the Add apps tile, which is the one tile composed before the
    // favourites arrive. The target is the remembered favourite
    // (the first one on power-on, the just-exited app on return),
    // never Add apps while favourites exist, and the request is
    // retried briefly because a tile that has only just composed
    // may not accept focus on the first attempt.
    val favKey = favApps.joinToString(",") { it.pkg }
    LaunchedEffect(favKey, focusKick, resumeTick) {
        if (favApps.isEmpty()) return@LaunchedEffect
        val target = focusIndex.coerceIn(0, favApps.lastIndex)
        if (ui.settings.homeLayout != HomeLayout.Stacked) {
            runCatching { rowState.scrollToItem(target) }
        }
        for (wait in listOf(0L, 120L, 300L, 600L)) {
            if (wait > 0) delay(wait)
            val ok = runCatching { reqFor(target).requestFocus(); true }.getOrDefault(false)
            if (ok) break
        }
    }

    val stacked = ui.settings.homeLayout == HomeLayout.Stacked
    val dock = ui.settings.dock
    val dockShape = RoundedCornerShape(34.dp)
    val dockPad = 18.dp
    // the "Add apps" tile is the last item in the flow
    val items: List<AppEntry?> = favApps + null

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // How many tiles fit across, worked out from the screen so it adapts to any TV
        val tileW = 86.dp
        val gap = 16.dp
        val usable = maxWidth - 163.dp - 48.dp - (if (dock) dockPad * 2 else 0.dp)
        val cols = maxOf(1, ((usable + gap) / (tileW + gap)).toInt())
        val rows = items.chunked(cols)
        val tall = stacked && rows.size > 1
        val topPad by animateDpAsState(if (tall) 104.dp else 140.dp, label = "homeTop")
        // Dock height setting: how far the row sits above the bottom edge
        val lift = 78 - ui.settings.dockPos.bottom
        // The news ticker sits below the app row, so the row is lifted by
        // the ticker height (21 dp) plus its gap (12 dp) when it is shown.
        val tickerPad = if (ui.settings.showTicker) 33.dp else 0.dp
        val bottomPad by animateDpAsState(
            if (tall) maxOf(8, 28 - lift / 2).dp + tickerPad else ui.settings.dockPos.bottom.dp + tickerPad,
            label = "homeBottom",
        )

        Column(Modifier.fillMaxSize().padding(start = 163.dp, top = topPad, bottom = bottomPad)) {
            GreetingText(greeting, dateLine = dateLine)
            if (!stacked) {
                Spacer(Modifier.weight(1f))
                // Endless row. With the dock on, the glass bar stays put and the apps slide across it.
                val movingIndex = favApps.indexOfFirst { it.pkg == movingPkg }
                // Keep the tile being moved on screen as it swaps along the row
                LaunchedEffect(movingIndex) {
                    if (movingIndex >= 0) {
                        runCatching { rowState.animateScrollToItem(movingIndex) }
                    }
                }
                GlassBox(
                    if (dock) Modifier.padding(end = 24.dp).offset(x = -dockPad) else Modifier,
                    shape = dockShape,
                    strict = false,
                    enabled = dock,
                ) {
                    LazyRow(
                        state = rowState,
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        // vertical padding leaves room for the focused tile to swell without being clipped
                        contentPadding = PaddingValues(
                            start = if (dock) dockPad else 0.dp,
                            top = 18.dp,
                            bottom = 18.dp,
                            end = if (dock) dockPad else 48.dp,
                        ),
                    ) {
                        itemsIndexed(items, key = { _, a -> a?.pkg ?: "__add" }) { i, app ->
                            HomeTile(
                                app,
                                Modifier.focusRequester(reqFor(i))
                                    .dpad(left = if (i == 0) nav.rail else null, up = nav.pill),
                                moving = app != null && app.pkg == movingPkg,
                                locked = app != null && app.pkg in lockedApps,
                                onLaunch = onLaunch,
                                onAdd = onAdd,
                                onMenu = { a, anchor -> onMenu(a, i, anchor) },
                                onFocus = { if (app != null) onFocusIndex(i) },
                            )
                        }
                    }
                }
            } else {
                // Stacked rows: the first row fills the width, then apps continue in rows below it.
                // The whole block starts a little to the left so the dock bar and the focus swell have room.
                val side = if (dock) dockPad else 14.dp
                Box(
                    Modifier.weight(1f).fillMaxWidth().offset(x = -side),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    Column(Modifier.verticalScroll(stackedScroll).padding(vertical = 18.dp)) {
                        rows.forEachIndexed { ri, row ->
                            if (ri > 0) Spacer(Modifier.height(14.dp))
                            GlassRow(
                                if (ri == 0 && dock) Modifier else Modifier.padding(start = side),
                                shape = dockShape,
                                strict = false,
                                enabled = ri == 0 && dock,
                                padding = if (ri == 0 && dock) {
                                    PaddingValues(horizontal = dockPad, vertical = 14.dp)
                                } else {
                                    PaddingValues(0.dp)
                                },
                                horizontalArrangement = Arrangement.spacedBy(gap),
                            ) {
                                row.forEachIndexed { ci, app ->
                                    val index = ri * cols + ci
                                    HomeTile(
                                        app,
                                        Modifier.focusRequester(reqFor(index))
                                            .dpad(left = if (ci == 0) nav.rail else null, up = if (ri == 0) nav.pill else null),
                                        moving = app != null && app.pkg == movingPkg,
                                        locked = app != null && app.pkg in lockedApps,
                                        onLaunch = onLaunch,
                                        onAdd = onAdd,
                                        onMenu = { a, anchor -> onMenu(a, index, anchor) },
                                        onFocus = { if (app != null) onFocusIndex(index) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Prayer card and news ticker are part of Home itself, so they only
        // ever appear on this screen. Their glass and colors come from the
        // same wallpaper and glass style as the rest of Home, so changing
        // either one in Preferences recolors them with no extra setting.
        if (ui.settings.showPrayer) {
            PrayerCard(
                prayer,
                Modifier.align(Alignment.TopEnd).padding(top = 97.dp, end = 24.dp),
            )
        }
        if (ui.settings.showTicker) {
            NewsTicker(
                headlines,
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 19.dp, end = 19.dp, bottom = 12.dp)
                    .height(21.dp),
            )
        }
    }
}

// ---------- Prayer card and news ticker ----------

@Composable
fun PrayerCard(prayer: PrayerDay?, modifier: Modifier) {
    val ui = LocalUi.current
    val times = prayer?.display ?: List(5) { "--:--" }
    val next = prayer?.nextIndex ?: -1
    GlassColumn(
        modifier.width(262.dp),
        shape = RoundedCornerShape(20.dp),
        padding = PaddingValues(vertical = 12.dp),
    ) {
        Text(
            "WAKTU SOLAT",
            color = inkFg(Color.White.copy(alpha = ui.nightText)),
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 15.dp),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Place,
                    contentDescription = null,
                    tint = inkMuted(0.8f),
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(prayerZone(ui.settings.prayerZone).town.uppercase(), color = inkMuted(0.8f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Hijri date from JAKIM's own API, same style as the location
            // text (11sp, white 0.8), bold, pushed to the right edge.
            // Hidden when the data is missing, so a bad fetch never shows
            // a wrong date.
            prayer?.hijri?.let { hijri ->
                Text(
                    hijri,
                    color = inkMuted(0.8f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                )
            }
        }
        // Divider under the location row, as in Azuan's reference photo:
        // a thin line inset to the text edges, same 15dp padding.
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 15.dp).height(1.dp)
                .background(inkDivider(0.2f)),
        )
        Spacer(Modifier.height(8.dp))
        PRAYER_NAMES.forEachIndexed { i, name ->
            val isNext = i == next
            Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (isNext) Modifier.background(ui.wp.accent, RoundedCornerShape(10.dp)) else Modifier)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        name,
                        color = if (isNext) ui.wp.dark else inkFg(Color.White.copy(alpha = ui.nightText)),
                        fontSize = 14.sp,
                    )
                    Text(
                        times[i],
                        color = if (isNext) ui.wp.dark else inkFg(Color.White.copy(alpha = ui.nightText)),
                        fontSize = 14.sp,
                    )
                }
            }
        }
    }
}

private class TickerStrip(
    val chunks: List<ImageBitmap>,
    val periodPx: Int,
    val heightPx: Int,
    val chunkPx: Int,
) {
    val bytes: Long get() = chunks.sumOf { it.width.toLong() * it.height.toLong() * 4L }
}

private const val TICKER_CHUNK_PX = 1024
private const val TICKER_PAD_Y_PX = 6

/**
 * Renders one ticker period into bitmap chunks once. Twenty headlines
 * make a period well over ten thousand pixels wide, so a single bitmap
 * (let alone the old doubled Text layer) is wider than this TV's GPU
 * handles comfortably as one texture. Chunks of 1024 px keep every
 * texture small; each frame then draws only the slices inside the bar.
 * The strip is rebuilt only when the headlines or the ink/shadow style
 * change. Night-mode alpha is applied while drawing, so the four-second
 * night fade never re-renders text.
 */
@OptIn(ExperimentalTextApi::class)
private fun renderTickerStrip(
    measurer: TextMeasurer,
    periodText: String,
    style: TextStyle,
    density: Density,
    layoutDirection: LayoutDirection,
): TickerStrip {
    if (periodText.isBlank()) return TickerStrip(emptyList(), 0, 0, TICKER_CHUNK_PX)
    val layout = measurer.measure(periodText, style, softWrap = false, maxLines = 1)
    val periodPx = layout.size.width
    if (periodPx <= 0) return TickerStrip(emptyList(), 0, 0, TICKER_CHUNK_PX)
    val heightPx = layout.size.height + TICKER_PAD_Y_PX * 2
    val chunks = ArrayList<ImageBitmap>((periodPx + TICKER_CHUNK_PX - 1) / TICKER_CHUNK_PX)
    var start = 0
    while (start < periodPx) {
        val width = minOf(TICKER_CHUNK_PX, periodPx - start)
        val bitmap = ImageBitmap(width, heightPx)
        CanvasDrawScope().draw(
            density,
            layoutDirection,
            GraphicsCanvas(bitmap),
            Size(width.toFloat(), heightPx.toFloat()),
        ) {
            drawText(
                layout,
                topLeft = Offset(-start.toFloat(), TICKER_PAD_Y_PX.toFloat()),
            )
        }
        chunks.add(bitmap)
        start += width
    }
    return TickerStrip(chunks, periodPx, heightPx, TICKER_CHUNK_PX)
}

@Composable
fun NewsTicker(headlines: List<String>, modifier: Modifier) {
    val ui = LocalUi.current
    val panelNode = remember { LiquidNode() }
    val liquidChoice = if (ui.settings.glass == GlassStyle.Liquid) {
        panelNode.choice ?: initialLiquidChoice(ui, 0f)
    } else {
        null
    }
    val tickerInk = if (liquidChoice != null) {
        liquidChoice.fg.copy(alpha = maxOf(ui.nightText, 0.88f))
    } else {
        Color.White.copy(alpha = ui.nightText)
    }
    val single = remember(headlines) { headlines.joinToString("  \u2022  ") }
    val periodText = remember(single) { if (single.isBlank()) "" else "$single  \u2022  " }
    val textStyle = TextStyle(fontSize = 11.sp, color = tickerInk)
    // The strip carries opaque ink; the live alpha (night fade) is
    // applied per draw, so fading never rebuilds the bitmaps. The
    // Liquid shadow the old Text inherited from the panel is baked in,
    // quantised so small sampler changes do not re-render the strip.
    val stripStyle = remember(
        tickerInk.red, tickerInk.green, tickerInk.blue,
        liquidChoice?.shadow, liquidChoice?.usesLight,
    ) {
        val shadowAlpha = liquidChoice?.shadow?.let { (it * 25f).roundToInt() / 25f } ?: 0f
        TextStyle(
            fontSize = 11.sp,
            color = tickerInk.copy(alpha = 1f),
            shadow = if (liquidChoice != null && shadowAlpha > 0.01f) {
                Shadow(
                    color = (if (liquidChoice.usesLight) Color.Black else Color.White)
                        .copy(alpha = shadowAlpha),
                    offset = Offset(0f, 1.5f),
                    blurRadius = 6f,
                )
            } else {
                null
            },
        )
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val singleW = remember(single, measurer) {
        if (single.isBlank()) 0f
        else measurer.measure(single, TextStyle(fontSize = 11.sp), softWrap = false, maxLines = 1)
            .size.width.toFloat()
    }
    // Kept while another app is in front, like the favourite icons:
    // a few MB of strip buys an instant, already-smooth ticker on
    // return, and re-rendering twenty headlines on every return is
    // exactly the kind of hitch this fix removes. The large wallpaper
    // and blur copies are still dropped on pause.
    val strip = remember(periodText, stripStyle, measurer, density, layoutDirection) {
        renderTickerStrip(measurer, periodText, stripStyle, density, layoutDirection)
    }
    val period = strip.periodPx.toFloat()
    var holderW by remember { mutableStateOf(0) }
    val fits = singleW <= holderW - with(density) { 16.dp.toPx() }
    val speedPx = with(density) { 35.dp.toPx() }
    // Scroll driven by the display's own frame clock (withFrameNanos),
    // not a 16 ms timer: delay(16) fires off-vsync, so steps landed
    // between frames and the motion stuttered on this TV. Each frame
    // moves by speed * real frame time (dt clamped to 0.1 s), so it
    // stays smooth even if a frame is late. Speed 35 dp/s, down from
    // 60, at Azuan's request: easier to read, and fewer pixels per
    // frame. The offset wraps by exactly one period, so the loop has
    // no gap. The offset is a float state read only inside the Canvas
    // draw below, so writing it every frame invalidates that one
    // layer's drawing and never recomposes Home.
    val scrollX = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(single, period, speedPx, HomeResumed.value) {
        // Frozen while another app is in front; the frame loop would
        // otherwise keep asking for vsync behind the video.
        if (!HomeResumed.value) return@LaunchedEffect
        scrollX.floatValue = 0f
        android.util.Log.d(
            "UnwindNews",
            "ticker singleLen=${single.length} singleW=$singleW period=$period " +
                "chunks=${strip.chunks.size} stripBytes=${strip.bytes} holderW=$holderW",
        )
        if (period <= 0f || speedPx <= 0f) return@LaunchedEffect
        var last = -1L
        while (true) {
            withFrameNanos { now ->
                if (last < 0L) { last = now; return@withFrameNanos }
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                last = now
                var next = scrollX.floatValue - speedPx * dt
                if (next <= -period) next += period
                scrollX.floatValue = next
            }
        }
    }
    // Nothing to show until the first fetch lands. The return sits after
    // every remember call above, so the hook order never changes.
    if (single.isBlank()) return
    // The bar gets its own layer so its glass backdrop is recorded once
    // and composited, not redrawn for every ticker frame; the moving
    // strip lives in a nested layer inside it.
    GlassRow(
        modifier.graphicsLayer { },
        shape = RoundedCornerShape(10.dp),
        node = panelNode,
        padding = PaddingValues(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "BREAKING NEWS  |  ",
            color = tickerInk,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Box(
            Modifier.weight(1f).fillMaxHeight().clipToBounds()
                .onSizeChanged { holderW = it.width },
        ) {
            if (fits) {
                Text(
                    single,
                    style = textStyle,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (strip.chunks.isNotEmpty()) {
                val inkAlpha = tickerInk.alpha
                Canvas(Modifier.fillMaxSize().graphicsLayer { }) {
                    // Only the visible slices are drawn: one segment
                    // from the scroll position to the period end, then
                    // the wrap segment from the start if it shows.
                    // Fractional translation keeps the ~1 px/frame
                    // motion sub-pixel smooth instead of stepping.
                    val startX = -scrollX.floatValue
                    val viewW = size.width
                    val dstY = (size.height - strip.heightPx) / 2f
                    var segmentStart = startX
                    var segmentDst = 0f
                    while (segmentDst < viewW) {
                        val segmentW = minOf(viewW - segmentDst, period - segmentStart)
                        if (segmentW <= 0f) break
                        var logical = segmentStart
                        val segmentEnd = segmentStart + segmentW
                        while (logical < segmentEnd) {
                            val chunkIndex = (logical / strip.chunkPx).toInt()
                                .coerceIn(0, strip.chunks.lastIndex)
                            val chunkStart = chunkIndex * strip.chunkPx
                            val sliceEnd = minOf(
                                segmentEnd,
                                (chunkStart + strip.chunkPx).toFloat(),
                            )
                            val sliceW = sliceEnd - logical
                            if (sliceW <= 0f) break
                            val srcX = (logical - chunkStart).toInt()
                            val drawW = minOf(
                                (sliceW + 1f).toInt(),
                                strip.chunks[chunkIndex].width - srcX,
                            )
                            if (drawW > 0) {
                                withTransform({
                                    translate(
                                        segmentDst + (logical - segmentStart) -
                                            (logical - logical.toInt()),
                                        dstY,
                                    )
                                }) {
                                    drawImage(
                                        image = strip.chunks[chunkIndex],
                                        srcOffset = IntOffset(srcX, 0),
                                        srcSize = IntSize(drawW, strip.heightPx),
                                        dstOffset = IntOffset.Zero,
                                        dstSize = IntSize(drawW, strip.heightPx),
                                        alpha = inkAlpha,
                                        filterQuality = FilterQuality.Low,
                                    )
                                }
                            }
                            logical = sliceEnd
                        }
                        segmentDst += segmentW
                        segmentStart = 0f
                    }
                }
            }
        }
    }
}

// ---------- All apps / pick favorites ----------

@Composable
fun AppGrid(
    apps: List<AppEntry>,
    editing: Boolean,
    favs: Set<String>,
    focusKick: Int,
    nav: Nav,
    lockedApps: Set<String> = emptySet(),
    onMenu: ((AppEntry, TileAnchor) -> Unit)? = null,
    onClick: (AppEntry) -> Unit,
) {
    val columns = 7
    LaunchedEffect(apps.size, focusKick) {
        delay(200)
        if (apps.isNotEmpty()) runCatching { nav.content.requestFocus() }
    }
    Column(Modifier.fillMaxSize().padding(start = 163.dp, top = 84.dp, end = 40.dp)) {
        Text(
            if (editing) "Press OK on an app to add it to Home or remove it." else "Press OK to open an app. Hold OK for options.",
            color = Color.White.copy(alpha = 0.82f),
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp),
        ) {
            itemsIndexed(apps, key = { _, a -> a.pkg }) { i, app ->
                val isFav = editing && app.pkg in favs
                Tile(
                    if (isFav) "\u2713 ${app.label}" else app.label,
                    (if (i == 0) Modifier.focusRequester(nav.content) else Modifier)
                        .dpad(
                            left = if (i % columns == 0) nav.rail else null,
                            up = if (i < columns) nav.pill else null,
                        ),
                    onClick = { onClick(app) },
                    highlight = isFav,
                    locked = app.pkg in lockedApps,
                    forceName = true,
                    // The favorites editor already toggles with OK, so the
                    // long-press menu only lives on the plain All apps grid.
                    onLongPress = if (editing || onMenu == null) null else { anchor -> onMenu(app, anchor) },
                ) { d, focused -> AppGlyph(app, d, focused) }
            }
        }
    }
}

// ---------- In-launcher app search ----------

@Composable
fun KeyCap(label: String, w: Dp, modifier: Modifier, active: Boolean = false, onClick: () -> Unit) {
    val ui = LocalUi.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, animationSpec = LiquidSpring, label = "key")
    GlassBox(
        modifier
            .size(w, 38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        shape = RoundedCornerShape(10.dp),
        focused = focused,
        blur = false,
        strict = false,
        afterGlass = Modifier
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (focused || active) inkAccent(ui.wp.accent) else inkFg(),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
fun SearchScreen(
    apps: List<AppEntry>,
    focusKick: Int,
    nav: Nav,
    lockedApps: Set<String> = emptySet(),
    onMenu: ((AppEntry, TileAnchor) -> Unit)? = null,
    onLaunch: (AppEntry) -> Unit,
) {
    val ui = LocalUi.current
    var query by remember { mutableStateOf("") }
    LaunchedEffect(focusKick) {
        delay(200)
        runCatching { nav.content.requestFocus() }
    }
    val results = remember(query, apps) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps
        else apps.filter { it.label.lowercase().contains(q) }
            .sortedBy { if (it.label.lowercase().startsWith(q)) 0 else 1 }
    }
    Row(Modifier.fillMaxSize().padding(start = 150.dp, top = 84.dp, end = 24.dp, bottom = 24.dp)) {
        Column(Modifier.width(392.dp)) {
            GlassRow(
                Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(22.dp),
                padding = PaddingValues(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (query.isEmpty()) "Search your apps" else query,
                    color = inkFg(Color.White.copy(alpha = if (query.isEmpty()) 0.65f else 1f)),
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(14.dp))
            val rows = listOf("abcdefghi", "jklmnopqr", "stuvwxyz0", "123456789")
            rows.forEachIndexed { ri, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { ci, ch ->
                        var m: Modifier = Modifier
                        if (ri == 0 && ci == 0) m = m.focusRequester(nav.content)
                        m = m.dpad(left = if (ci == 0) nav.rail else null, up = if (ri == 0) nav.pill else null)
                        KeyCap(ch.uppercase(), 38.dp, m) { query += ch }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyCap("Space", 126.dp, Modifier.dpad(left = nav.rail)) { query += " " }
                KeyCap("Delete", 126.dp, Modifier) { query = query.dropLast(1) }
                KeyCap("Clear", 126.dp, Modifier) { query = "" }
            }
        }
        Spacer(Modifier.width(24.dp))
        Box(Modifier.weight(1f).fillMaxSize()) {
            if (results.isEmpty()) {
                Text("No apps match \"${query.trim()}\"", color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                ) {
                    itemsIndexed(results, key = { _, a -> a.pkg }) { _, app ->
                        Tile(
                            app.label,
                            Modifier.dpad(up = nav.pill),
                            onClick = { onLaunch(app) },
                            locked = app.pkg in lockedApps,
                            forceName = true,
                            onLongPress = if (onMenu == null) null else { anchor -> onMenu(app, anchor) },
                        ) { d, focused -> AppGlyph(app, d, focused) }
                    }
                }
            }
        }
    }
}

// ---------- Shared bits for the settings pages ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OptionCard(
    selected: Boolean,
    w: Dp,
    h: Dp,
    modifier: Modifier = Modifier,
    glassBackground: Boolean = true,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val ui = LocalUi.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, animationSpec = LiquidSpring, label = "option")
    val shape = RoundedCornerShape(16.dp)
    val bringIntoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val liquid = ui.settings.glass == GlassStyle.Liquid && glassBackground
    GlassBox(
        modifier
            .bringIntoViewRequester(bringIntoView)
            .size(w, h)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape),
        shape = shape,
        focused = focused && liquid,
        enabled = liquid,
        afterGlass = Modifier
            .border(
                when {
                    focused && !liquid -> 3.dp
                    selected -> 2.dp
                    liquid -> 0.dp
                    else -> 1.dp
                },
                when {
                    focused && !liquid -> Color.White
                    selected -> ui.wp.accent
                    else -> Color.White.copy(alpha = 0.25f)
                },
                shape,
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) {
                    // Preferences is taller than the screen; keep the highlighted card visible.
                    scope.launch { runCatching { bringIntoView.bringIntoView() } }
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        content = content,
    )
}

@Composable
fun SectionTitle(title: String, sub: String) {
    val ui = LocalUi.current
    Text(title, color = ui.wp.accent, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    Text(sub, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
    Spacer(Modifier.height(10.dp))
}

@Composable
fun ActionCard(label: String, modifier: Modifier = Modifier, w: Dp = 240.dp, onClick: () -> Unit) {
    OptionCard(
        selected = false,
        w = w,
        h = 52.dp,
        modifier = modifier,
        glassBackground = false,
        onClick = onClick,
    ) {
        GlassBox(
            Modifier.fillMaxSize(),
            shape = RoundedCornerShape(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = inkFg(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun WallCard(
    label: String,
    thumb: ImageBitmap?,
    placeholder: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    Column {
        OptionCard(selected = selected, w = 150.dp, h = 84.dp, modifier = modifier, glassBackground = false, onClick = onClick) {
            if (thumb != null) {
                Image(thumb, contentDescription = label, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(
                    Modifier.fillMaxSize().background(Brush.linearGradient(listOf(ui.wp.tint, ui.wp.dark))),
                    contentAlignment = Alignment.Center,
                ) { Text(placeholder, color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(ui.wp.accent),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, contentDescription = null, tint = ui.wp.dark, modifier = Modifier.size(15.dp)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
    }
}

@Composable
private fun GuideStep(n: Int, text: String) {
    val ui = LocalUi.current
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(ui.wp.accent),
            contentAlignment = Alignment.Center,
        ) { Text("$n", color = ui.wp.dark, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(12.dp))
        Text(text, color = inkFg(), fontSize = 14.sp, lineHeight = 19.sp)
    }
}

@Composable
private fun ToggleCard(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ui = LocalUi.current
    OptionCard(selected = false, w = 260.dp, h = 56.dp, modifier = modifier, onClick = onClick) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = inkFg(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Box(
                Modifier
                    .size(48.dp, 26.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (on) ui.wp.accent else inkFg().copy(alpha = 0.28f)),
            ) {
                Box(
                    Modifier
                        .align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                        .padding(3.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (on) ui.wp.dark else inkFg()),
                )
            }
        }
    }
}

/** A tiny drawing of the layout: one row fading off to the side, or rows wrapping below. */
@Composable
private fun LayoutGlyph(stacked: Boolean) {
    val ui = LocalUi.current
    val c = inkAccent(ui.wp.accent)
    Canvas(Modifier.size(52.dp, 28.dp)) {
        val r = 5.dp.toPx()
        val g = 4.dp.toPx()
        if (stacked) {
            for (row in 0..1) for (col in 0..3) {
                drawCircle(c.copy(alpha = if (row == 0) 1f else 0.6f), r, Offset(r + col * (2 * r + g), r + row * (2 * r + g)))
            }
        } else {
            for (col in 0..3) {
                drawCircle(c.copy(alpha = if (col == 3) 0.35f else 1f), r, Offset(r + col * (2 * r + g), size.height / 2f))
            }
        }
    }
}

// ---------- Preferences ----------

@Composable
fun SettingsScreen(
    settings: LauncherSettings,
    apps: List<AppEntry>,
    pinSet: Boolean,
    prayer: PrayerDay?,
    nightKey: String,
    focusKick: Int,
    nav: Nav,
    wallVersion: Int,
    wallStatus: String,
    backupStatus: String,
    focusReturn: String?,
    onFocusReturnConsumed: () -> Unit,
    onChange: (LauncherSettings) -> Unit,
    onLockToggle: () -> Unit,
    onPickLockedApps: () -> Unit,
    onParentPin: () -> Unit,
    onLockInterval: (Int) -> Unit,
    onLockQuestionMode: (LockQuestionMode) -> Unit,
    onForgotPin: () -> Unit,
    onLockStats: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onPickCustom: () -> Unit,
    onOpenHomeSettings: () -> Unit,
    onEditGreeting: (DayPart) -> Unit,
    onReplayIntro: () -> Unit,
    onPickPrayerZone: () -> Unit,
) {
    val ui = LocalUi.current
    val ctx = LocalContext.current
    var thumbs by remember { mutableStateOf<List<ImageBitmap?>>(emptyList()) }
    var customThumb by remember { mutableStateOf<ImageBitmap?>(null) }
    var bingThumb by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(Unit) {
        thumbs = withContext(Dispatchers.IO) { WALLPAPERS.map { decodeRes(ctx, it.key, 4)?.asImageBitmap() } }
    }
    LaunchedEffect(wallVersion) {
        val pair = withContext(Dispatchers.IO) {
            Pair(
                decodeFileScaled(customFile(ctx), 320, 180)?.asImageBitmap(),
                decodeFileScaled(bingFile(ctx), 320, 180)?.asImageBitmap(),
            )
        }
        customThumb = pair.first
        bingThumb = pair.second
    }
    val customWallFocus = remember { FocusRequester() }
    val greetingFocus = remember { List(DayPart.values().size) { FocusRequester() } }
    val exportBackupFocus = remember { FocusRequester() }
    val restoreBackupFocus = remember { FocusRequester() }
    val lockToggleFocus = remember { FocusRequester() }
    val lockedAppsFocus = remember { FocusRequester() }
    val parentPinFocus = remember { FocusRequester() }
    val lockIntervalFocus = remember { FocusRequester() }
    val lockQuestionModeFocus = remember { FocusRequester() }
    val lockStatsFocus = remember { FocusRequester() }
    val prayerZoneFocus = remember { FocusRequester() }
    LaunchedEffect(focusKick) {
        delay(200)
        val target = when {
            focusReturn == "customWallpaper" -> customWallFocus
            focusReturn == "backupExport" -> exportBackupFocus
            focusReturn == "backupRestore" -> restoreBackupFocus
            focusReturn == "lockToggle" -> lockToggleFocus
            focusReturn == "lockedApps" -> lockedAppsFocus
            focusReturn == "parentPin" -> parentPinFocus
            focusReturn == "lockInterval" -> lockIntervalFocus
            focusReturn == "lockQuestionMode" -> lockQuestionModeFocus
            focusReturn == "lockStats" -> lockStatsFocus
            focusReturn == "prayerZone" -> prayerZoneFocus
            focusReturn?.startsWith("greeting:") == true -> {
                val part = DayPart.values().firstOrNull { it.name == focusReturn.orEmpty().removePrefix("greeting:") }
                part?.let { greetingFocus[it.ordinal] } ?: nav.content
            }
            else -> nav.content
        }
        runCatching { target.requestFocus() }
        if (focusReturn != null) onFocusReturnConsumed()
    }

    val isBing = settings.wallSource == WallSource.Bing
    val isCustom = settings.wallSource == WallSource.Custom
    val isStock = settings.wallSource == WallSource.Stock
    val toRail = Modifier.dpad(left = nav.rail)

    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 150.dp, top = 84.dp, end = 24.dp)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 60.dp),
    ) {
        // Wallpaper
        SectionTitle("Wallpaper", "Icons and glass pick up its colors, whatever picture you choose")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            WallCard(
                "Daily wallpaper", bingThumb, "Daily", isBing,
                (if (isBing) Modifier.focusRequester(nav.content) else Modifier).dpad(left = nav.rail, up = nav.pill),
            ) { onChange(settings.copy(wallSource = WallSource.Bing)) }
            WallCard(
                "My photo", customThumb, "+ Choose", isCustom,
                Modifier.focusRequester(customWallFocus)
                    .then(if (isCustom) Modifier.focusRequester(nav.content) else Modifier)
                    .dpad(up = nav.pill),
                onPickCustom,
            )
            WALLPAPERS.forEachIndexed { i, w ->
                val sel = isStock && settings.wallpaper == i
                WallCard(
                    w.name, thumbs.getOrNull(i), "", sel,
                    (if (sel) Modifier.focusRequester(nav.content) else Modifier).dpad(up = nav.pill),
                ) { onChange(settings.copy(wallSource = WallSource.Stock, wallpaper = i)) }
            }
        }
        if (isBing && wallStatus.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(wallStatus, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else if (isCustom) {
            Spacer(Modifier.height(8.dp))
            Text("Select \"My photo\" again to pick a different picture.", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
        }
        Spacer(Modifier.height(24.dp))

        // Glass style
        SectionTitle("Glass style", "How panels, the dock and tiles look")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GlassStyle.values().forEachIndexed { gi, g ->
                OptionCard(
                    selected = settings.glass == g,
                    w = 160.dp,
                    h = 72.dp,
                    modifier = if (gi == 0) toRail else Modifier,
                    glassBackground = false,
                    onClick = { onChange(settings.copy(glass = g)) },
                ) {
                    GlassBox(
                        Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(16.dp),
                        style = g,
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(g.label, color = inkFg(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(g.blurb, color = inkMuted(0.8f), fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        // Icon shape
        SectionTitle("Icon shape", "Applies to the home row and all apps")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconShape.values().forEachIndexed { si, s ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    OptionCard(
                        selected = settings.shape == s,
                        w = 84.dp,
                        h = 76.dp,
                        modifier = if (si == 0) toRail else Modifier,
                        onClick = { onChange(settings.copy(shape = s)) },
                    ) {
                        GlassBox(
                            Modifier.align(Alignment.Center).size(46.dp),
                            shape = s.toShape(),
                            strict = false,
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Apps, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(24.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(s.label, color = inkMuted(0.9f), fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        // Icon style
        SectionTitle("Icon style", "Themed icons are recolored to match the wallpaper")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconStyle.values().forEachIndexed { ii, st ->
                OptionCard(
                    selected = settings.iconStyle == st,
                    w = 200.dp,
                    h = 64.dp,
                    modifier = if (ii == 0) toRail else Modifier,
                    onClick = { onChange(settings.copy(iconStyle = st)) },
                ) {
                    Column(Modifier.align(Alignment.CenterStart).padding(start = 16.dp)) {
                        Text(st.label, color = inkFg(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(st.blurb, color = inkMuted(0.75f), fontSize = 11.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        // Home layout
        SectionTitle("Home layout", "How your pinned apps sit on Home")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HomeLayout.values().forEachIndexed { li, l ->
                OptionCard(
                    selected = settings.homeLayout == l,
                    w = 260.dp,
                    h = 72.dp,
                    modifier = if (li == 0) toRail else Modifier,
                    onClick = { onChange(settings.copy(homeLayout = l)) },
                ) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        LayoutGlyph(l == HomeLayout.Stacked)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(l.label, color = inkFg(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(l.blurb, color = inkMuted(0.75f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        // Dock
        SectionTitle("Dock", "Put the first row on a glass bar, in your chosen glass style")
        ToggleCard(if (settings.dock) "Dock on" else "Dock off", settings.dock, toRail) {
            onChange(settings.copy(dock = !settings.dock))
        }
        Spacer(Modifier.height(24.dp))

        // Dock height
        SectionTitle("Dock height", "How close to the bottom of the screen the home row sits")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DockPos.values().forEachIndexed { di, d ->
                OptionCard(
                    selected = settings.dockPos == d,
                    w = 140.dp,
                    h = 56.dp,
                    modifier = if (di == 0) toRail else Modifier,
                    onClick = { onChange(settings.copy(dockPos = d)) },
                ) {
                    Text(
                        d.label,
                        color = inkFg(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        // All apps view
        SectionTitle("All apps page", "List every app, or sort them into folders by type (hold OK on an app to move it)")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AppsView.values().forEachIndexed { ai, v ->
                OptionCard(
                    selected = settings.appsView == v,
                    w = 260.dp,
                    h = 64.dp,
                    modifier = if (ai == 0) toRail else Modifier,
                    onClick = { onChange(settings.copy(appsView = v)) },
                ) {
                    Column(Modifier.align(Alignment.CenterStart).padding(start = 16.dp, end = 10.dp)) {
                        Text(v.label, color = inkFg(), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(v.blurb, color = inkMuted(0.75f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        // App names
        SectionTitle("App names", "Show the name under each icon on Home")
        ToggleCard(if (settings.showNames) "Names on" else "Names off", settings.showNames, toRail) {
            onChange(settings.copy(showNames = !settings.showNames))
        }
        Spacer(Modifier.height(24.dp))

        // Prayer times and news ticker
        SectionTitle(
            "Waktu solat",
            "Prayer card, banner, night mode and screensaver weather follow the zone",
        )
        val zone = prayerZone(settings.prayerZone)
        OptionCard(
            selected = false,
            w = 560.dp,
            h = 64.dp,
            modifier = Modifier.focusRequester(prayerZoneFocus).then(toRail),
            onClick = onPickPrayerZone,
        ) {
            Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp)) {
                Text("Prayer zone", color = inkFg(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    "${zone.town} · ${zone.code} (current)",
                    color = inkMuted(0.75f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "›",
                color = inkMuted(0.75f),
                fontSize = 20.sp,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        ToggleCard(if (settings.showPrayer) "Prayer card on" else "Prayer card off", settings.showPrayer, toRail) {
            onChange(settings.copy(showPrayer = !settings.showPrayer))
        }
        Spacer(Modifier.height(14.dp))
        ToggleCard(if (settings.showTicker) "News ticker on" else "News ticker off", settings.showTicker, toRail) {
            onChange(settings.copy(showTicker = !settings.showTicker))
        }
        if (!Settings.canDrawOverlays(ctx)) {
            Spacer(Modifier.height(14.dp))
            ActionCard("Benarkan banner solat", toRail, 240.dp) {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + ctx.packageName),
                    ),
                )
            }
        }
        Spacer(Modifier.height(24.dp))

        // Night mode
        SectionTitle("Night mode", "Dims Home after Isyak until Subuh (${prayerZone(settings.prayerZone).town} times)")
        ToggleCard(if (settings.nightMode) "Night mode on" else "Night mode off", settings.nightMode, toRail) {
            onChange(settings.copy(nightMode = !settings.nightMode))
        }
        if (settings.nightMode) {
            Spacer(Modifier.height(8.dp))
            val isyak = prayer?.display?.getOrNull(4)
            val subuh = prayer?.display?.getOrNull(0)
            Text(
                if (isyak != null && subuh != null) {
                    "Isyak $isyak \u2192 Subuh $subuh"
                } else {
                    "Waiting for prayer times"
                },
                color = inkMuted(0.8f),
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text("Dim level", color = inkMuted(0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            NightLevel.values().forEachIndexed { ni, level ->
                OptionCard(
                    selected = settings.nightLevel == level,
                    w = 140.dp,
                    h = 56.dp,
                    modifier = if (ni == 0) toRail else Modifier,
                    onClick = { onChange(settings.copy(nightLevel = level)) },
                ) {
                    Text(
                        level.label,
                        color = inkFg(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Tonight only", color = inkMuted(0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        val keepBright = settings.nightBrightKey == nightKey
        ToggleCard("Keep bright tonight", keepBright, toRail) {
            onChange(settings.copy(nightBrightKey = if (keepBright) "" else nightKey))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (keepBright) {
                "Home stays bright tonight. Night mode resumes tomorrow night."
            } else {
                "Keep Home bright for tonight only; night mode resumes tomorrow."
            },
            color = inkMuted(0.8f),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(24.dp))

        // Times-table lock
        SectionTitle(
            "Times-table lock",
            "Questions before locked apps open, and again after the interval",
        )
        ToggleCard(
            if (settings.lockEnabled) "Times-table lock on" else "Times-table lock off",
            settings.lockEnabled,
            Modifier.focusRequester(lockToggleFocus).then(toRail),
        ) { onLockToggle() }
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                !pinSet -> "Set a parent PIN first, then choose which apps are locked."
                settings.lockedApps.isEmpty() -> "No apps are locked yet."
                else -> "Locked apps ask questions first. A small lock marks them on Home."
            },
            color = inkMuted(0.8f),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(14.dp))
        val lockedNames = apps.filter { it.pkg in settings.lockedApps }.map { it.label }
        OptionCard(
            selected = false,
            w = 560.dp,
            h = 64.dp,
            modifier = Modifier.focusRequester(lockedAppsFocus).then(toRail),
            onClick = onPickLockedApps,
        ) {
            Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp)) {
                Text("Locked apps", color = inkFg(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (lockedNames.isEmpty()) "None chosen" else lockedNames.joinToString(" · "),
                    color = inkMuted(0.75f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "›",
                color = inkMuted(0.75f),
                fontSize = 22.sp,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        OptionCard(
            selected = false,
            w = 560.dp,
            h = 64.dp,
            modifier = Modifier.focusRequester(parentPinFocus).then(toRail),
            onClick = onParentPin,
        ) {
            Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp)) {
                Text("Parent PIN", color = inkFg(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (pinSet) "Set · digits stay hidden as you type" else "Not set · digits stay hidden as you type",
                    color = inkMuted(0.75f),
                    fontSize = 12.sp,
                )
            }
            Text(
                "›",
                color = inkMuted(0.75f),
                fontSize = 22.sp,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text("Jenis soalan", color = inkMuted(0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text(
            "10 soalan · lulus 8 betul · parent PIN diperlukan untuk tukar",
            color = inkMuted(0.75f),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LockQuestionMode.values().forEachIndexed { i, mode ->
                OptionCard(
                    selected = settings.lockQuestionMode == mode,
                    w = 273.dp,
                    h = 64.dp,
                    modifier = if (i == 0) {
                        Modifier.focusRequester(lockQuestionModeFocus).then(toRail)
                    } else {
                        Modifier
                    },
                    onClick = { onLockQuestionMode(mode) },
                ) {
                    Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp)) {
                        Text(
                            mode.label,
                            color = inkFg(),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            if (mode == LockQuestionMode.Sifir) {
                                "Sifir 2 hingga 12, random setiap kali"
                            } else {
                                "Sifir + 7 subjek Tahun 3, random"
                            },
                            color = inkMuted(0.75f),
                            fontSize = 12.sp,
                        )
                    }
                    if (settings.lockQuestionMode == mode) {
                        Text(
                            "✓",
                            color = inkAccent(ui.wp.accent),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.CenterEnd)
                                .padding(end = 16.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Lock again after", color = inkMuted(0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text(
            "Per locked app session · 10 new questions to continue",
            color = inkMuted(0.75f),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LOCK_INTERVAL_CHOICES.forEachIndexed { i, minutes ->
                OptionCard(
                    selected = settings.lockIntervalMinutes == minutes,
                    w = 104.dp,
                    h = 52.dp,
                    modifier = if (i == 0) {
                        Modifier.focusRequester(lockIntervalFocus).then(toRail)
                    } else {
                        Modifier
                    },
                    onClick = { onLockInterval(minutes) },
                ) {
                    Text(
                        if (minutes == 0) "Off" else "$minutes min",
                        color = inkFg(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
        if (settings.lockIntervalMinutes > 0 && !Settings.canDrawOverlays(ctx)) {
            Spacer(Modifier.height(14.dp))
            ActionCard("Allow overlay for interval lock", toRail, 320.dp) {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + ctx.packageName),
                    ),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Without overlay permission, questions are asked on the next open instead of over the app.",
                color = inkMuted(0.8f),
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "YouTube Kids is a profile inside the YouTube app. Use YouTube's own parent code to guard profile switching.",
            color = inkMuted(0.8f),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.width(560.dp),
        )
        Spacer(Modifier.height(14.dp))
        OptionCard(
            selected = false,
            w = 560.dp,
            h = 64.dp,
            modifier = Modifier.focusRequester(lockStatsFocus).then(toRail),
            onClick = onLockStats,
        ) {
            Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp)) {
                Text("Statistics", color = inkFg(), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    "Sessions, streak and tables to practise · parent PIN required",
                    color = inkMuted(0.75f),
                    fontSize = 12.sp,
                )
            }
            Text(
                "›",
                color = inkMuted(0.75f),
                fontSize = 22.sp,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp),
            )
        }
        if (pinSet) {
            Spacer(Modifier.height(12.dp))
            ActionCard("Forgot parent PIN?", toRail, 240.dp, onForgotPin)
        }
        Spacer(Modifier.height(24.dp))

        // Backup and restore
        SectionTitle("Backup & restore", "Save or restore favourites and launcher settings as one file")
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            OptionCard(
                selected = false,
                w = 300.dp,
                h = 92.dp,
                modifier = Modifier.focusRequester(exportBackupFocus).dpad(left = nav.rail),
                glassBackground = false,
                onClick = onExportBackup,
            ) {
                GlassRow(
                    Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(16.dp),
                    padding = PaddingValues(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(38.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Export setup", color = inkFg(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Favourites and order, wallpaper, glass, theme, icon style, prayer card, ticker and times-table lock (not the parent PIN)",
                            color = inkMuted(0.78f),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                        )
                    }
                }
            }
            OptionCard(
                selected = false,
                w = 300.dp,
                h = 92.dp,
                modifier = Modifier.focusRequester(restoreBackupFocus),
                glassBackground = false,
                onClick = onRestoreBackup,
            ) {
                GlassRow(
                    Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(16.dp),
                    padding = PaddingValues(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(38.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Restore from file", color = inkFg(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Choose a backup file and review it before anything changes",
                            color = inkMuted(0.78f),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                        )
                    }
                }
            }
        }
        if (backupStatus.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                backupStatus,
                color = inkMuted(0.82f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(24.dp))

        // Greetings
        SectionTitle("Greetings", "Change the words on Home for each part of the day")
        val nowPart = dayPartFor(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DayPart.values().forEachIndexed { gi, dp ->
                val g = settings.greetings[dp] ?: DEFAULT_GREETINGS.getValue(dp)
                OptionCard(
                    selected = dp == nowPart,
                    w = 180.dp,
                    h = 84.dp,
                    modifier = Modifier.focusRequester(greetingFocus[gi])
                        .then(if (gi == 0) toRail else Modifier),
                    onClick = { onEditGreeting(dp) },
                ) {
                    Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 14.dp)) {
                        Text(
                            if (dp == nowPart) "${dp.label} \u00B7 now" else dp.label,
                            color = inkAccent(ui.wp.accent),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            "${g.line1} ${g.line2}".trim().ifEmpty { g.top },
                            color = inkFg(),
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(dp.hours, color = inkMuted(0.7f), fontSize = 10.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))

        // Home screen replacement guide
        SectionTitle("Make Unwind your Home screen", "So the Home button on your remote opens Unwind")
        GlassColumn(
            Modifier.width(560.dp),
            shape = RoundedCornerShape(18.dp),
            padding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        ) {
            GuideStep(1, "Press the Home button on your remote.")
            GuideStep(2, "If the TV asks which Home app to use, pick Unwind, then choose Always.")
            GuideStep(3, "No question? Tap the button below and pick Unwind there.")
            Spacer(Modifier.height(6.dp))
            Text(
                "To switch back: pick your TV's original Home app in the same place, or uninstall Unwind.",
                color = inkMuted(0.72f),
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.height(12.dp))
        ActionCard("Open Home settings", toRail, 240.dp, onOpenHomeSettings)
        Spacer(Modifier.height(24.dp))

        // Welcome screen
        SectionTitle("Welcome screen", "See the intro that shows the first time Unwind opens")
        ActionCard("Replay welcome screen", toRail, 240.dp, onReplayIntro)
    }
}

// ---------- Choosing a picture from the TV ----------

@Composable
private fun GalleryThumb(item: GalleryItem, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val thumb by produceState<ImageBitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) { decodeThumb(ctx, item.uri, 480)?.asImageBitmap() }
    }
    OptionCard(selected = false, w = 160.dp, h = 90.dp, modifier = modifier, glassBackground = false, onClick = onClick) {
        val t = thumb
        if (t != null) {
            Image(t, contentDescription = item.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
fun GalleryScreen(
    items: List<GalleryItem>?,
    hasPerm: Boolean,
    nav: Nav,
    onGrant: () -> Unit,
    onBrowse: () -> Unit,
    onPick: (GalleryItem) -> Unit,
) {
    LaunchedEffect(items?.size, hasPerm) {
        delay(200)
        runCatching { nav.content.requestFocus() }
    }
    val hasGrid = hasPerm && !items.isNullOrEmpty()
    Column(Modifier.fillMaxSize().padding(start = 150.dp, top = 84.dp, end = 24.dp)) {
        Text("Choose a wallpaper", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Text(
            "Pick any picture stored on this TV or on a USB drive.",
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(14.dp))
        when {
            !hasPerm -> {
                Text("Allow Unwind to see the pictures on this TV.", color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                ActionCard("Allow access", Modifier.focusRequester(nav.content).dpad(left = nav.rail), 240.dp, onGrant)
            }
            items == null -> Text("Loading pictures...", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
            items.isEmpty() -> {
                Text(
                    "No pictures found. Copy a JPG or PNG to this TV (or plug in a USB drive), then come back.",
                    color = Color.White,
                    fontSize = 14.sp,
                )
            }
        }
        if (hasPerm && items != null) {
            Spacer(Modifier.height(10.dp))
            ActionCard(
                "Browse files...",
                (if (!hasGrid) Modifier.focusRequester(nav.content) else Modifier).dpad(left = nav.rail),
                200.dp,
                onBrowse,
            )
            Spacer(Modifier.height(10.dp))
        }
        if (hasGrid && items != null) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(170.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp),
            ) {
                itemsIndexed(items, key = { _, g -> g.uri.toString() }) { i, item ->
                    GalleryThumb(
                        item,
                        if (i == 0) Modifier.focusRequester(nav.content) else Modifier,
                    ) { onPick(item) }
                }
            }
        }
    }
}
