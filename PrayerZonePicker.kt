package com.unwind.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Two panes because a single list of 60 zones is a long D-pad scroll:
// states on the left, that state's zones on the right. The current
// zone stays pinned at the top, the focused zone previews its
// Maghrib and weather place, and nothing changes until the
// confirmation, where keeping the current zone is focused first.
@Composable
fun PrayerZonePicker(
    currentCode: String,
    onDismiss: () -> Unit,
    onPick: (PrayerZone) -> Unit,
) {
    val ui = LocalUi.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = prayerZone(currentCode)
    var selectedState by remember { mutableStateOf(current.state) }
    var focusedZone by remember { mutableStateOf(current) }
    var pendingZone by remember { mutableStateOf<PrayerZone?>(null) }
    var preview by remember { mutableStateOf<PrayerDay?>(null) }

    val pinnedFocus = remember { FocusRequester() }
    val keepFocus = remember { FocusRequester() }
    val changeFocus = remember { FocusRequester() }
    val stateReqs = remember { HashMap<String, FocusRequester>() }
    val zoneReqs = remember { HashMap<String, FocusRequester>() }
    fun stateReq(state: String): FocusRequester = stateReqs.getOrPut(state) { FocusRequester() }
    fun zoneReq(code: String): FocusRequester = zoneReqs.getOrPut(code) { FocusRequester() }

    val stateListState = rememberLazyListState(
        initialFirstVisibleItemIndex = PRAYER_STATES.indexOf(current.state).coerceAtLeast(0),
    )
    val zoneListState = rememberLazyListState(
        initialFirstVisibleItemIndex = zonesForState(current.state)
            .indexOfFirst { it.code == current.code }.coerceAtLeast(0),
    )

    fun focusZone(zone: PrayerZone) {
        scope.launch {
            val zones = zonesForState(zone.state)
            val index = zones.indexOfFirst { it.code == zone.code }
            if (index >= 0) runCatching { zoneListState.scrollToItem(index) }
            delay(60)
            runCatching { zoneReq(zone.code).requestFocus() }
        }
    }

    LaunchedEffect(Unit) {
        delay(200)
        runCatching { zoneReq(current.code).requestFocus() }
    }
    // Preview only: loading a focused zone warms its cache, it does
    // not change the setting.
    LaunchedEffect(focusedZone.code) {
        preview = null
        // Debounce: scrolling states changes the focused zone each
        // step, and only the zone the user settles on needs a fetch.
        delay(400)
        preview = withContext(Dispatchers.IO) { loadPrayer(ctx, focusedZone.code) }
    }
    LaunchedEffect(selectedState) {
        val zones = zonesForState(selectedState)
        val index = zones.indexOfFirst { it.code == focusedZone.code }
        if (index >= 0) runCatching { zoneListState.scrollToItem(index) }
    }
    LaunchedEffect(pendingZone?.code) {
        if (pendingZone != null) {
            delay(150)
            runCatching { keepFocus.requestFocus() }
        }
    }
    BackHandler {
        val pending = pendingZone
        if (pending != null) {
            pendingZone = null
            focusZone(pending)
        } else {
            onDismiss()
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        GlassColumn(
            Modifier.width(900.dp).focusGroup(),
            shape = RoundedCornerShape(24.dp),
            dim = 0.55f,
            padding = PaddingValues(horizontal = 28.dp, vertical = 18.dp),
        ) {
            Text("Prayer zone", color = inkFg(), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Choose your JAKIM zone. Prayer, banner, night mode and weather follow it.",
                color = inkMuted(0.85f),
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(14.dp))

            // Current zone pinned, so returning to it is one press.
            OptionCard(
                selected = true,
                w = 844.dp,
                h = 48.dp,
                modifier = Modifier.focusRequester(pinnedFocus)
                    .dpad(down = stateReq(selectedState)),
                glassBackground = false,
                onClick = onDismiss,
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "✓ Current zone   ${current.areas}",
                        color = inkFg(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(current.code, color = inkMuted(0.85f), fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LazyColumn(
                    state = stateListState,
                    modifier = Modifier.width(232.dp).height(258.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(PRAYER_STATES, key = { _, s -> s }) { i, state ->
                        OptionCard(
                            selected = state == selectedState,
                            w = 232.dp,
                            h = 44.dp,
                            modifier = Modifier.focusRequester(stateReq(state))
                                .onFocusChanged {
                                    if (it.isFocused && state != selectedState) {
                                        selectedState = state
                                        val zones = zonesForState(state)
                                        focusedZone = zones.firstOrNull { z -> z.code == current.code }
                                            ?: zones.first()
                                    }
                                }
                                .dpad(
                                    up = if (i > 0) stateReq(PRAYER_STATES[i - 1]) else pinnedFocus,
                                    down = if (i < PRAYER_STATES.lastIndex) {
                                        stateReq(PRAYER_STATES[i + 1])
                                    } else {
                                        null
                                    },
                                )
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) {
                                        focusZone(focusedZone)
                                        true
                                    } else {
                                        false
                                    }
                                },
                            glassBackground = false,
                            onClick = { focusZone(focusedZone) },
                        ) {
                            Text(
                                state,
                                color = inkFg(),
                                fontSize = 15.sp,
                                fontWeight = if (state == selectedState) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.CenterStart)
                                    .padding(horizontal = 16.dp),
                            )
                        }
                    }
                }

                val zones = zonesForState(selectedState)
                LazyColumn(
                    state = zoneListState,
                    modifier = Modifier.width(596.dp).height(258.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(zones, key = { _, z -> z.code }) { i, zone ->
                        OptionCard(
                            selected = zone.code == current.code,
                            w = 596.dp,
                            h = 48.dp,
                            modifier = Modifier.focusRequester(zoneReq(zone.code))
                                .onFocusChanged {
                                    if (it.isFocused) focusedZone = zone
                                }
                                .dpad(
                                    left = stateReq(selectedState),
                                    up = if (i > 0) zoneReq(zones[i - 1].code) else pinnedFocus,
                                    down = if (i < zones.lastIndex) {
                                        zoneReq(zones[i + 1].code)
                                    } else {
                                        null
                                    },
                                ),
                            glassBackground = false,
                            onClick = {
                                if (zone.code == current.code) onDismiss() else pendingZone = zone
                            },
                        ) {
                            Row(
                                Modifier.fillMaxSize().padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    (if (zone.code == current.code) "✓ " else "") + zone.areas,
                                    color = inkFg(),
                                    fontSize = 15.sp,
                                    fontWeight = if (zone.code == focusedZone.code) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(zone.code, color = inkMuted(0.85f), fontSize = 14.sp)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "${focusedZone.town} ${focusedZone.code}  ·  Maghrib today " +
                    "${preview?.display?.getOrNull(3) ?: "--:--"}  ·  " +
                    "Screensaver weather: ${focusedZone.weatherPlace}",
                color = inkAccent(ui.wp.accent),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "◀ ▶ State / Zone  ·  OK Review change  ·  Back Cancel",
                color = inkMuted(0.75f),
                fontSize = 12.sp,
            )
        }

        pendingZone?.let { zone ->
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                    .focusProperties { canFocus = true }
                    .focusGroup(),
                contentAlignment = Alignment.Center,
            ) {
                GlassColumn(
                    Modifier.width(620.dp),
                    shape = RoundedCornerShape(24.dp),
                    dim = 0.55f,
                    padding = PaddingValues(horizontal = 36.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "Change prayer zone?",
                        color = inkFg(),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "${current.areas} ${current.code} (current)",
                        color = inkMuted(0.9f),
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("↓", color = inkAccent(ui.wp.accent), fontSize = 16.sp)
                    Text(
                        "${zone.areas} ${zone.code}",
                        color = inkFg(),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Prayer card, banner, night mode and screensaver weather " +
                            "will follow ${zone.town}. Maghrib today " +
                            "${preview?.display?.getOrNull(3) ?: "--:--"}.",
                        color = inkMuted(0.9f),
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        OptionCard(
                            selected = true,
                            w = 252.dp,
                            h = 56.dp,
                            modifier = Modifier.focusRequester(keepFocus)
                                .dpad(right = changeFocus),
                            glassBackground = false,
                            onClick = {
                                pendingZone = null
                                focusZone(zone)
                            },
                        ) {
                            Box(
                                Modifier.fillMaxSize()
                                    .background(ui.wp.accent, RoundedCornerShape(16.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "Keep ${current.town}",
                                    color = ui.wp.dark,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        OptionCard(
                            selected = false,
                            w = 252.dp,
                            h = 56.dp,
                            modifier = Modifier.focusRequester(changeFocus)
                                .dpad(left = keepFocus),
                            glassBackground = false,
                            onClick = { onPick(zone) },
                        ) {
                            GlassBox(
                                Modifier.fillMaxSize(),
                                shape = RoundedCornerShape(16.dp),
                                dim = 0.55f,
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "Change to ${zone.town}",
                                    color = inkFg(),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
