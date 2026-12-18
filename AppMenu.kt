package com.unwind.launcher

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Soft red for destructive actions: clearly danger, never shouting.
private val DangerRed = Color(0xFFFF8F7D)
private val DangerDark = Color(0xFF33120C)
private val WarnAmber = Color(0xFFF2C14E)
private val WarnYellow = Color(0xFFFFD27A)

class MenuItem(
    val icon: ImageVector,
    val label: String,
    val danger: Boolean = false,
    val action: () -> Unit,
)

/**
 * The long-press menu, anchored to the tile it came from: a frosted glass
 * panel with the app's icon and name up top, then the actions. The first
 * item is always the safe one and takes focus, so a held OK followed by
 * another OK can never reach Uninstall by accident.
 */
@Composable
fun AppMenuDialog(
    app: AppEntry,
    anchor: TileAnchor,
    items: List<MenuItem>,
    onDismiss: () -> Unit,
) {
    val ui = LocalUi.current
    val density = LocalDensity.current
    val reqs = remember(app.pkg, items.size) { List(items.size) { FocusRequester() } }
    LaunchedEffect(app.pkg) {
        delay(120)
        runCatching { reqs.firstOrNull()?.requestFocus() }
    }
    val panelW = 300.dp
    // Header, dividers and one 48dp row per item, plus padding.
    val panelH = 28.dp + 30.dp + 23.dp + (48.dp * items.size) + (4.dp * (items.size - 1).coerceAtLeast(0))
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        val centerX = with(density) { anchor.centerX.toDp() }
        val tileTop = with(density) { anchor.top.toDp() }
        val tileBottom = with(density) { anchor.bottom.toDp() }
        val x = (centerX - panelW / 2).coerceIn(16.dp, maxWidth - panelW - 16.dp)
        // Above the tile when there is room, below it otherwise.
        val above = tileTop - panelH - 16.dp
        val y = if (above >= 16.dp) above
        else (tileBottom + 34.dp).coerceAtMost(maxHeight - panelH - 16.dp)
        val shape = RoundedCornerShape(26.dp)
        GlassColumn(
            Modifier
                .offset(x = x, y = y)
                .width(panelW),
            shape = shape,
            dim = 0.45f,
            afterGlass = Modifier
                .then(
                    if (ui.settings.glass == GlassStyle.Liquid) {
                        Modifier
                    } else {
                        Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), shape)
                    },
                )
                .pointerInput(app.pkg) { detectTapGestures { } },
            padding = androidx.compose.foundation.layout.PaddingValues(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))
                        .then(
                            if (!app.fullBleed && app.bg.alpha > 0f) {
                                Modifier.background(app.bg)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        app.icon,
                        contentDescription = null,
                        modifier = if (app.fullBleed) Modifier.fillMaxSize() else Modifier.size(24.dp),
                        contentScale = if (app.fullBleed) ContentScale.Crop else ContentScale.Fit,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    app.label,
                    color = inkFg(),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
            MenuDivider()
            Spacer(Modifier.height(10.dp))
            items.forEachIndexed { i, item ->
                if (item.danger && i > 0) {
                    Spacer(Modifier.height(6.dp))
                    MenuDivider()
                    Spacer(Modifier.height(6.dp))
                } else if (i > 0) {
                    Spacer(Modifier.height(4.dp))
                }
                MenuRow(
                    item = item,
                    modifier = Modifier
                        .focusRequester(reqs[i])
                        .dpad(
                            left = reqs[i],
                            right = reqs[i],
                            up = if (i > 0) reqs[i - 1] else reqs[i],
                            down = if (i < items.lastIndex) reqs[i + 1] else reqs[i],
                        ),
                )
            }
        }
    }
}

@Composable
private fun MenuDivider() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(1.dp)
            .background(inkDivider(0.14f)),
    )
}

@Composable
private fun MenuRow(item: MenuItem, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    var focused by remember { mutableStateOf(false) }
    val pill = RoundedCornerShape(24.dp)
    val fg = when {
        focused && item.danger -> DangerDark
        focused -> ui.wp.dark
        item.danger -> DangerRed
        else -> inkFg()
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .then(
                if (focused) {
                    Modifier.background(if (item.danger) DangerRed else ui.wp.accent, pill)
                } else {
                    Modifier
                },
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = item.action,
            )
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(item.icon, contentDescription = null, tint = fg, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            item.label,
            color = fg,
            fontSize = 16.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Second layer before Android's own uninstall screen. Focus starts on
 * Cancel, and the wording says plainly that nothing has happened yet.
 */
@Composable
fun UninstallDialog(app: AppEntry, onCancel: () -> Unit, onUninstall: () -> Unit) {
    val ui = LocalUi.current
    val cancelFocus = remember { FocusRequester() }
    val uninstallFocus = remember { FocusRequester() }
    LaunchedEffect(app.pkg) {
        delay(150)
        runCatching { cancelFocus.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        GlassColumn(
            Modifier.width(560.dp),
            shape = RoundedCornerShape(24.dp),
            dim = 0.55f,
            padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 36.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = WarnAmber,
                modifier = Modifier.size(46.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Uninstall ${app.label}?",
                color = inkFg(),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "This removes the app from the TV, together with its data and sign-in.",
                color = inkMuted(0.9f),
                fontSize = 14.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Nothing happens until you choose Uninstall.",
                color = WarnYellow,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                OptionCard(
                    selected = true,
                    w = 220.dp,
                    h = 56.dp,
                    modifier = Modifier.focusRequester(cancelFocus).dpad(right = uninstallFocus),
                    glassBackground = false,
                    onClick = onCancel,
                ) {
                    Box(
                        Modifier.fillMaxSize().background(ui.wp.accent, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Cancel",
                            color = ui.wp.dark,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                OptionCard(
                    selected = false,
                    w = 220.dp,
                    h = 56.dp,
                    modifier = Modifier.focusRequester(uninstallFocus).dpad(left = cancelFocus),
                    glassBackground = false,
                    onClick = onUninstall,
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .border(1.dp, DangerRed.copy(alpha = 0.8f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Uninstall",
                            color = DangerRed,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Confirmation before a favourite leaves Home, so one stray OK on the
 * long-press menu cannot remove a tile. Focus starts on Cancel, matching
 * the uninstall dialog; the app itself stays installed either way.
 */
@Composable
fun RemoveFromHomeDialog(app: AppEntry, onCancel: () -> Unit, onRemove: () -> Unit) {
    val ui = LocalUi.current
    val cancelFocus = remember { FocusRequester() }
    val removeFocus = remember { FocusRequester() }
    LaunchedEffect(app.pkg) {
        delay(150)
        runCatching { cancelFocus.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        GlassColumn(
            Modifier.width(560.dp),
            shape = RoundedCornerShape(24.dp),
            dim = 0.55f,
            padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 36.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Remove ${app.label} from Home?",
                color = inkFg(),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "The tile leaves Home. The app stays installed and can be added back from All apps.",
                color = inkMuted(0.9f),
                fontSize = 14.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                OptionCard(
                    selected = true,
                    w = 220.dp,
                    h = 56.dp,
                    modifier = Modifier.focusRequester(cancelFocus).dpad(right = removeFocus),
                    glassBackground = false,
                    onClick = onCancel,
                ) {
                    Box(
                        Modifier.fillMaxSize().background(ui.wp.accent, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Cancel",
                            color = ui.wp.dark,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                OptionCard(
                    selected = false,
                    w = 220.dp,
                    h = 56.dp,
                    modifier = Modifier.focusRequester(removeFocus).dpad(left = cancelFocus),
                    glassBackground = false,
                    onClick = onRemove,
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .border(1.dp, DangerRed.copy(alpha = 0.8f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Remove",
                            color = DangerRed,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

/** The pill at the bottom of Home while a favourite is being moved. */
@Composable
fun MoveHintBar(label: String, modifier: Modifier = Modifier) {
    val ui = LocalUi.current
    GlassRow(
        modifier,
        shape = RoundedCornerShape(24.dp),
        padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Moving $label:",
            color = inkFg(),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(14.dp))
        Icon(Icons.Rounded.KeyboardArrowLeft, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(18.dp))
        Icon(Icons.Rounded.KeyboardArrowRight, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(18.dp))
        Text(
            " move  ·  OK drop here  ·  Back cancel",
            color = inkMuted(0.9f),
            fontSize = 15.sp,
            maxLines = 1,
        )
    }
}
