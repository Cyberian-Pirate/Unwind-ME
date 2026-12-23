package com.unwind.launcher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

// Pinned to Home the first time it runs (only apps that are installed show up).
private val DEFAULT_FAVS = listOf(    "com.google.android.youtube.tv",
    "com.netflix.ninja",
    "com.amazon.amazonvideo.livingroom",
    "in.startv.hotstar",
    "in.startv.hotstar.dplus.tv",
    "com.jio.media.ondemand",
    "com.apple.atve.androidtv.appletv",
    "com.spotify.tv.android",
)

/** The long-press menu, anchored to the tile it was opened from. */
private class MenuState(
    val app: AppEntry,
    val anchor: TileAnchor,
    val fromHome: Boolean,
)

/** A Preferences change that needs the parent PIN first. */
private sealed class LockSettingsAction {
    object Toggle : LockSettingsAction()
    object PickApps : LockSettingsAction()
    object Restore : LockSettingsAction()
    object Statistics : LockSettingsAction()
    class Interval(val minutes: Int) : LockSettingsAction()
    class QuestionMode(val mode: LockQuestionMode) : LockSettingsAction()
}

/** A favourite being moved along the Home row; [current] is shown live, [original] is the cancel target. */
private class Reorder(
    val pkg: String,
    val original: List<String>,
    val current: List<String>,
)

// True only while Home is the foreground activity. Every Home-only
// loop and animation keys off this: a launcher sitting behind
// YouTube has no business waking up every 20 seconds to tick a
// clock nobody can see, and on a 2 GB TV those wake-ups compete
// with the video decoder. The prayer banner and lock timers live
// in PrayerBannerService and deliberately ignore this flag.
object HomeResumed {
    var value by mutableStateOf(false)
}

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)
    private var homeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The 30-second prayer banner lives in this same app as a foreground service.
        runCatching {
            val i = Intent(this, PrayerBannerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i)
            } else {
                startService(i)
            }
        }
        // Pressing Home while Unwind is already open should bring you back to the Home page.
        addOnNewIntentListener { intent ->
            if (intent.hasCategory(Intent.CATEGORY_HOME)) homeTick++
        }
        setContent { LauncherApp(resumeTick, homeTick) }
    }

    override fun onResume() {
        super.onResume()
        HomeResumed.value = true
        resumeTick++
    }

    override fun onPause() {
        // Another app is taking the screen. Flipping this stops the
        // Home loops and lets LauncherApp drop its large bitmaps;
        // the banner/lock service keeps running untouched.
        HomeResumed.value = false
        super.onPause()
    }
}

@Composable
fun WallpaperLayer(wall: WallData?, night: Float = 0f, dim: NightDim = NightLevel.Standard.dim()) {
    // Night mode darkens and cools the picture itself (red pulled down
    // most), instead of laying a flat black sheet over the whole screen.
    val filter = if (night > 0.005f) {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    1f - (1f - dim.wallR) * night, 0f, 0f, 0f, 0f,
                    0f, 1f - (1f - dim.wallG) * night, 0f, 0f, 0f,
                    0f, 0f, 1f - (1f - dim.wallB) * night, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
    } else {
        null
    }
    Crossfade(targetState = wall, animationSpec = tween(700), label = "wallpaper") { w ->
        if (w != null) {
            Image(
                w.image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                colorFilter = filter,
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color(0xFFD9A760), Color(0xFF8FA27A), Color(0xFF2F4A35), Color(0xFF101C12)),
                    ),
                ),
            )
        }
    }
}

@Composable
fun LauncherApp(tick: Int, homeTick: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE) }

    var apps by remember { mutableStateOf(emptyList<AppEntry>()) }
    var saved by remember {
        mutableStateOf(prefs.getString("favs", null)?.split(",")?.filter { it.isNotBlank() })
    }
    var settings by remember { mutableStateOf(loadSettings(ctx)) }
    var screen by remember { mutableStateOf(Screen.Home) }
    var popup by remember { mutableStateOf(Popup.None) }
    var focusKick by remember { mutableIntStateOf(0) }
    var permTick by remember { mutableIntStateOf(0) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var backdrops by remember { mutableStateOf<Backdrops?>(null) }
    var wall by remember { mutableStateOf<WallData?>(null) }
    var wallVersion by remember { mutableIntStateOf(0) }
    var wallStatus by remember { mutableStateOf("") }
    var backupStatus by remember { mutableStateOf("") }
    var pendingRestore by remember { mutableStateOf<BackupData?>(null) }
    var settingsFocusReturn by remember { mutableStateOf<String?>(null) }
    var gallery by remember { mutableStateOf<List<GalleryItem>?>(null) }
    var wifi by remember { mutableStateOf<WifiState?>(null) }
    var inputs by remember { mutableStateOf(emptyList<InputItem>()) }
    // The welcome screen shows the very first time Unwind opens (and again from Preferences)
    var showIntro by remember { mutableStateOf(!prefs.getBoolean("introSeen", false)) }
    var greetPart by remember { mutableStateOf(DayPart.Morning) }
    var folderMap by remember { mutableStateOf(loadFolderMap(prefs)) }
    var openFolder by remember { mutableStateOf<String?>(null) }
    // Prayer card and news ticker data for Home. Both load from cache first,
    // then refresh from the network on their own schedule.
    var prayerToday by remember { mutableStateOf<PrayerDay?>(null) }
    var headlines by remember { mutableStateOf<List<String>>(emptyList()) }
    // Malaysian holidays beside the Home date, from Google's public
    // "Holidays in Malaysia" calendar; same cache-first pattern.
    var holidays by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    // The date line beside the greeting, rebuilt every clock tick so it
    // stays right across midnight: "November 11, 2026 • Wednesday",
    // plus " | Christmas" on a holiday day.
    val dateLine = remember(tick, holidays) { formatDateLine(Date(), holidays[todayKey()]) }
    var moveApp by remember { mutableStateOf<AppEntry?>(null) }
    val moveFocus = remember { FocusRequester() }
    // Long-press menu, its uninstall confirmation, and Home reorder mode
    var menu by remember { mutableStateOf<MenuState?>(null) }
    var confirmUninstall by remember { mutableStateOf<AppEntry?>(null) }
    var confirmRemoveHome by remember { mutableStateOf<AppEntry?>(null) }
    var reorder by remember { mutableStateOf<Reorder?>(null) }
    // After dropping a moved tile with OK, the matching key release must
    // not fall through to the tile and launch the app.
    var swallowOk by remember { mutableStateOf(false) }
    // Which Home tile focus returns to when the menu closes
    var homeFocusIndex by remember { mutableIntStateOf(0) }
    // Times-table lock: the app waiting on questions, and the parent
    // PIN / locked-apps dialogs over Preferences.
    var lockApp by remember { mutableStateOf<AppEntry?>(null) }
    var pinFlow by remember { mutableStateOf<PinFlow?>(null) }
    var pinFlowTitle by remember { mutableStateOf("Parent PIN") }
    var pendingLockAction by remember { mutableStateOf<LockSettingsAction?>(null) }
    var showLockedAppsPicker by remember { mutableStateOf(false) }
    var showForgotPin by remember { mutableStateOf(false) }
    var showLockStats by remember { mutableStateOf(false) }
    var showZonePicker by remember { mutableStateOf(false) }
    var pinSetTick by remember { mutableIntStateOf(0) }
    val pinSet = remember(pinSetTick, settings) { ParentPin.isSet(ctx) }
    val lockOverlayOpen = lockApp != null || pinFlow != null ||
        showLockedAppsPicker || showForgotPin || showLockStats || showZonePicker
    val resumed = HomeResumed.value

    // While another app is in front, Home drops only its large
    // bitmaps: the wallpaper and its blurred glass copies. The app
    // list and favourite icons stay in memory; dropping them saved
    // little RAM and left Home with no tiles for seconds on every
    // return, which Azuan rightly called annoying. References are
    // dropped rather than recycled, because Compose may still hold
    // the same bitmaps in a fading layer and drawing a recycled
    // bitmap crashes. The wallpaper reloads on return; tiles are
    // already there.
    LaunchedEffect(resumed) {
        if (!resumed) {
            wall = null
            backdrops = null
            gallery = null
        }
    }

    val wp = wall?.wp ?: WALLPAPERS[settings.wallpaper.coerceIn(0, WALLPAPERS.lastIndex)]
    val storagePerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
    else Manifest.permission.READ_EXTERNAL_STORAGE
    val locOk = remember(permTick) { hasPerm(ctx, Manifest.permission.ACCESS_FINE_LOCATION) }
    val storageOk = remember(permTick) { hasPerm(ctx, storagePerm) }
    val isHome = remember(tick, homeTick) { isDefaultHome(ctx) }
    val popupFocus = remember { FocusRequester() }

    // Focus targets for moving around with the D-pad
    val railReqs = remember { List(4) { FocusRequester() } }
    val pillReq = remember { FocusRequester() }
    val contentReq = remember { FocusRequester() }

    val locationLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }
    val storageLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }

    fun updateSettings(s: LauncherSettings) {
        val old = settings
        settings = s
        saveSettings(ctx, s)
        // Turning the lock off, setting the interval to Off, or
        // unlocking an app ends its session straight away.
        if ((old.lockEnabled && !s.lockEnabled) ||
            (old.lockIntervalMinutes > 0 && s.lockIntervalMinutes <= 0)
        ) {
            LockSessions.clearAll(ctx)
        } else {
            for (pkg in old.lockedApps - s.lockedApps) LockSessions.clear(ctx, pkg)
        }
    }

    fun applyPicked(uri: Uri) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { saveCustomWallpaper(ctx, uri) }
            if (ok) {
                updateSettings(settings.copy(wallSource = WallSource.Custom))
                wallVersion++
                settingsFocusReturn = "customWallpaper"
                screen = Screen.Settings
                focusKick++
            } else {
                Toast.makeText(ctx, "Couldn't open that picture", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val docLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) applyPicked(uri)
        }
    val restoreLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) {
                settingsFocusReturn = "backupRestore"
                focusKick++
            } else {
                scope.launch {
                    try {
                        pendingRestore = withContext(Dispatchers.IO) { readBackup(ctx, uri) }
                    } catch (e: Exception) {
                        backupStatus = "That file is not a valid Unwind backup."
                        settingsFocusReturn = "backupRestore"
                        focusKick++
                        Toast.makeText(ctx, "That file is not a valid Unwind backup", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

    LaunchedEffect(tick) {
        // Unwind is in front, so no locked app is counting down.
        LockSessions.pauseAll(ctx)
        apps = withContext(Dispatchers.Default) { loadApps(ctx) }
    }
    // Prayer times: load once, then re-check every five minutes (the
    // cache itself only refetches from JAKIM when it is a day old). The
    // short interval keeps the card and night mode on the right day
    // across midnight.
    // A zone change clears the card at once; per-zone cache files
    // mean the old zone's times can never show for the new zone.
    LaunchedEffect(settings.prayerZone) { prayerToday = null }
    LaunchedEffect(resumed, settings.prayerZone) {
        if (!resumed) return@LaunchedEffect
        prayerToday = withContext(Dispatchers.IO) { loadPrayer(ctx, settings.prayerZone) }
        while (true) {
            delay(5 * 60 * 1000L)
            prayerToday = withContext(Dispatchers.IO) { loadPrayer(ctx, settings.prayerZone) }
        }
    }
    // A minute clock for night mode, so the Isyak and Subuh edges are
    // caught while Home sits open. Checking every 20 seconds keeps the
    // edge inside the prayer minute without waking the TV often.
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(resumed) {
        if (!resumed) return@LaunchedEffect
        // Refresh at once on return so night mode and the date line
        // are right immediately, not up to 20 seconds later.
        nowMillis = System.currentTimeMillis()
        while (true) {
            delay(20_000L)
            nowMillis = System.currentTimeMillis()
        }
    }
    // News: load once, then refresh every 10 minutes. A failed fetch keeps
    // the old headlines, so the ticker never goes empty on a bad network day.
    LaunchedEffect(resumed) {
        if (!resumed) return@LaunchedEffect
        while (true) {
            headlines = withContext(Dispatchers.IO) { loadNews(ctx) }
            delay(10 * 60 * 1000L)
        }
    }
    // Holidays: load once, then re-check every hour. The day's holiday
    // only changes at midnight, and the cache itself refetches weekly.
    LaunchedEffect(resumed) {
        if (!resumed) return@LaunchedEffect
        while (true) {
            holidays = withContext(Dispatchers.IO) { loadHolidays(ctx) }
            delay(60 * 60 * 1000L)
        }
    }
    LaunchedEffect(homeTick) {
        if (homeTick > 0) {
            screen = Screen.Home
            popup = Popup.None
            lockApp = null
            pinFlow = null
            pendingLockAction = null
            showLockedAppsPicker = false
            showForgotPin = false
            showLockStats = false
            showZonePicker = false
            menu = null
            confirmUninstall = null
            confirmRemoveHome = null
            reorder = null
            focusKick++
        }
    }

    // Load whichever wallpaper is selected (stock, Bing daily, or your own picture)
    LaunchedEffect(settings.wallSource, settings.wallpaper, wallVersion, resumed) {
        if (!resumed) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { loadWallpaper(ctx, settings) }
        if (loaded != null) wall = loaded
    }
    // Glass needs blurred copies of the wallpaper, cut to the screen's
    // shape. The Liquid copy also carries the launcher scrims below,
    // so its panels and ink sampler see the real backdrop.
    val scrimA = (0.45f + 0.35f * wp.luma).coerceIn(0.45f, 0.85f)
    LaunchedEffect(wall, rootSize, scrimA, resumed) {
        if (!resumed) return@LaunchedEffect
        val w = wall
        if (w != null && rootSize.width > 0 && rootSize.height > 0) {
            val aspect = rootSize.width.toFloat() / rootSize.height
            backdrops = withContext(Dispatchers.Default) { makeBackdrops(w.bitmap, aspect, scrimA) }
        }
    }
    // Bing image of the day: check when opened and then every half hour while the launcher is up
    LaunchedEffect(settings.wallSource, tick, resumed) {
        if (!resumed) return@LaunchedEffect
        if (settings.wallSource == WallSource.Bing) {
            if (wallStatus.isBlank()) wallStatus = "Checking for today's wallpaper..."
            while (true) {
                val r = withContext(Dispatchers.IO) { refreshBing(ctx) }
                wallStatus = when {
                    !r.ok -> r.message
                    r.message.isBlank() -> "Today's wallpaper"
                    else -> "Today: ${r.message}"
                }
                if (r.changed) wallVersion++
                delay(if (r.ok) 30 * 60 * 1000L else 2 * 60 * 1000L)
            }
        } else {
            wallStatus = ""
        }
    }
    LaunchedEffect(screen, storageOk, resumed) {
        if (resumed && screen == Screen.Gallery && storageOk) {
            gallery = null
            gallery = withContext(Dispatchers.IO) { queryImages(ctx) }
        }
    }
    LaunchedEffect(popup, permTick, resumed) {
        if (!resumed) return@LaunchedEffect
        when (popup) {
            Popup.Wifi -> {
                while (true) {
                    wifi = withContext(Dispatchers.IO) { readWifi(ctx) }
                    delay(3000)
                }
            }
            Popup.Inputs -> {
                inputs = withContext(Dispatchers.IO) { readInputs(ctx) }
            }
            Popup.None -> {}
        }
    }
    LaunchedEffect(popup, wifi?.nets?.size, inputs.size, locOk) {
        if (popup != Popup.None) {
            delay(150)
            runCatching { popupFocus.requestFocus() }
        }
    }

    val installed = apps.map { it.pkg }.toSet()
    val baseFavPkgs: List<String> = saved ?: DEFAULT_FAVS.filter { it in installed }
    // While a favourite is being moved, Home shows the live order; it is
    // only saved when the tile is dropped.
    val favPkgs: List<String> = reorder?.current ?: baseFavPkgs
    val favApps = favPkgs.mapNotNull { p -> apps.firstOrNull { it.pkg == p } }

    fun saveFavs(next: List<String>) {
        saved = next
        prefs.edit().putString("favs", next.joinToString(",")).apply()
    }

    fun toggleFav(pkg: String) {
        saveFavs(if (pkg in baseFavPkgs) baseFavPkgs - pkg else baseFavPkgs + pkg)
    }

    // ---------- Long-press menu and Home reorder ----------

    fun openMenu(app: AppEntry, anchor: TileAnchor, fromHome: Boolean, homeIndex: Int = 0) {
        if (fromHome) homeFocusIndex = homeIndex
        // The menu opens while OK is still held from the long press.
        // Swallow the rest of that press at the root, or its release
        // lands as a click on the first focused item (Move) before
        // the user has read the menu.
        swallowOk = true
        menu = MenuState(app, anchor, fromHome)
    }

    fun closeMenu(refocus: Boolean = true) {
        menu = null
        confirmUninstall = null
        confirmRemoveHome = null
        if (refocus) focusKick++
    }

    fun startMove(app: AppEntry) {
        menu = null
        reorder = Reorder(app.pkg, baseFavPkgs, baseFavPkgs)
        // Focus lands on the tile being moved, wherever it sits in the row
        homeFocusIndex = baseFavPkgs.indexOf(app.pkg).coerceAtLeast(0)
        focusKick++
    }

    fun shiftMove(dir: Int) {
        val r = reorder ?: return
        val i = r.current.indexOf(r.pkg)
        val j = i + dir
        if (i < 0 || j !in r.current.indices) return
        val next = r.current.toMutableList()
        val tmp = next[i]; next[i] = next[j]; next[j] = tmp
        reorder = Reorder(r.pkg, r.original, next)
        homeFocusIndex = j
    }

    fun dropMove() {
        val r = reorder ?: return
        saveFavs(r.current)
        reorder = null
    }

    fun cancelMove() {
        reorder = null
    }

    fun menuItems(state: MenuState): List<MenuItem> {
        val app = state.app
        val isFav = app.pkg in baseFavPkgs
        val items = mutableListOf<MenuItem>()
        if (state.fromHome) {
            items += MenuItem(Icons.Rounded.OpenWith, "Move") { startMove(app) }
        }
        if (isFav) {
            items += MenuItem(Icons.Rounded.RemoveCircleOutline, "Remove from Home") {
                swallowOk = true
                confirmRemoveHome = app
            }
        } else {
            items += MenuItem(Icons.Rounded.AddCircleOutline, "Add to Home") {
                toggleFav(app.pkg)
                closeMenu()
            }
        }
        items += MenuItem(Icons.Rounded.Info, "App info") {
            closeMenu()
            openAppInfo(ctx, app.pkg)
        }
        items += MenuItem(Icons.Rounded.Delete, "Uninstall", danger = true) {
            swallowOk = true
            confirmUninstall = app
        }
        return items
    }

    // ---------- Times-table lock ----------

    fun requestLaunch(app: AppEntry) {
        // Returning from this app should land focus back on its
        // tile, not on the first tile or nowhere.
        val favIndex = baseFavPkgs.indexOf(app.pkg)
        if (favIndex >= 0) homeFocusIndex = favIndex
        if (!settings.lockEnabled || app.pkg !in settings.lockedApps) {
            launchApp(ctx, app)
            return
        }
        // A force-stopped app counts as closed: its remaining interval
        // does not carry into the next open.
        val stopped = runCatching {
            val flags = ctx.packageManager.getApplicationInfo(app.pkg, 0).flags
            flags and android.content.pm.ApplicationInfo.FLAG_STOPPED != 0
        }.getOrDefault(false)
        if (stopped) LockSessions.clear(ctx, app.pkg)
        if (!stopped && LockSessions.hasTimeLeft(ctx, app.pkg) &&
            LockSessions.resume(ctx, app.pkg)
        ) {
            launchApp(ctx, app)
        } else {
            lockApp = app
        }
    }

    fun requestLocation() {
        locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun exportBackup() {
        val currentSettings = settings
        val currentFavourites = favPkgs
        val currentFolders = folderMap
        scope.launch {
            try {
                val fileName = withContext(Dispatchers.IO) {
                    exportBackupToDownloads(ctx, currentSettings, currentFavourites, currentFolders)
                }
                backupStatus = "Saved to Downloads: $fileName"
                Toast.makeText(ctx, "Backup saved to Downloads", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                backupStatus = "Couldn't save the backup to Downloads."
                Toast.makeText(ctx, "Couldn't save the backup", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun openRestorePicker() {
        try {
            restoreLauncher.launch(
                arrayOf(
                    "application/zip",
                    "application/x-zip-compressed",
                    "application/octet-stream",
                ),
            )
        } catch (e: Exception) {
            backupStatus = "This TV has no file browser for choosing a backup."
            Toast.makeText(ctx, "This TV has no file browser", Toast.LENGTH_LONG).show()
        }
    }

    fun executeLockAction(action: LockSettingsAction) {
        when (action) {
            LockSettingsAction.Toggle -> {
                val enabling = !settings.lockEnabled
                updateSettings(settings.copy(lockEnabled = enabling))
                if (enabling && settings.lockedApps.isEmpty()) {
                    settingsFocusReturn = "lockedApps"
                    showLockedAppsPicker = true
                }
            }
            LockSettingsAction.PickApps -> {
                settingsFocusReturn = "lockedApps"
                showLockedAppsPicker = true
            }
            LockSettingsAction.Restore -> openRestorePicker()
            LockSettingsAction.Statistics -> {
                settingsFocusReturn = "lockStats"
                showLockStats = true
            }
            is LockSettingsAction.Interval ->
                updateSettings(settings.copy(lockIntervalMinutes = action.minutes))
            is LockSettingsAction.QuestionMode ->
                updateSettings(settings.copy(lockQuestionMode = action.mode))
        }
    }

    fun requireParentPin(action: LockSettingsAction, title: String) {
        if (ParentPin.isSet(ctx)) {
            pendingLockAction = action
            pinFlowTitle = title
            pinFlow = PinFlow.Verify
        } else {
            // First setup: choose the PIN, then carry on with the action.
            pendingLockAction = action
            pinFlow = PinFlow.Setup
        }
    }

    fun cancelRestore() {
        pendingRestore = null
        settingsFocusReturn = "backupRestore"
        focusKick++
    }

    fun applyRestore(backup: BackupData) {
        // A backup carries night mode and its level, but not tonight's
        // "Keep bright tonight" override, which belongs to this TV and
        // this night only.
        val restored = backup.settings.copy(nightBrightKey = settings.nightBrightKey)
        settings = restored
        saveSettings(ctx, restored)
        // Sessions belong to this TV and this day, never to a backup.
        // The parent PIN is not in the backup either: an existing PIN
        // on this TV stays, and a TV without one sets a new PIN in
        // Preferences before parents can bypass.
        LockSessions.clearAll(ctx)
        // Statistics in the backup replace the current ones so the
        // child's stars come back; an older backup without them
        // leaves current statistics alone. PIN is never restored.
        backup.lockStats?.let { LockStats.restore(ctx, it) }
        pinSetTick++
        saved = backup.favourites
        prefs.edit().putString("favs", backup.favourites.joinToString(",")).apply()
        folderMap = backup.folderMap
        saveFolderMap(prefs, backup.folderMap)
        wallVersion++
        backupStatus = "Restored ${backup.fileName}"
        pendingRestore = null
        settingsFocusReturn = "backupRestore"
        focusKick++
        Toast.makeText(
            ctx,
            if (restored.lockEnabled && !ParentPin.isSet(ctx)) {
                "Backup restored. Set a parent PIN in Times-table lock."
            } else {
                "Backup restored"
            },
            Toast.LENGTH_LONG,
        ).show()
    }

    fun openGallery() {
        settingsFocusReturn = "customWallpaper"
        screen = Screen.Gallery
        if (!storageOk) storageLauncher.launch(storagePerm)
    }

    fun browseFiles() {
        try {
            docLauncher.launch(arrayOf("image/*"))
        } catch (e: Exception) {
            Toast.makeText(ctx, "This TV has no file browser. Use the picture list instead.", Toast.LENGTH_LONG).show()
        }
    }

    fun openPopup(p: Popup) {
        popup = p
        if (p == Popup.Wifi && !locOk) requestLocation()
    }

    fun closePopup() {
        popup = Popup.None
        focusKick++
    }

    BackHandler(enabled = screen != Screen.Home && pendingRestore == null && !lockOverlayOpen) {
        val returningToSettings = screen == Screen.Gallery || screen == Screen.Greeting
        screen = if (returningToSettings) Screen.Settings else Screen.Home
        focusKick++
    }
    BackHandler(enabled = pendingRestore != null) { cancelRestore() }
    // Inside a folder, Back goes to the folder list first
    BackHandler(enabled = screen == Screen.Apps && openFolder != null && settings.appsView == AppsView.Folders) {
        openFolder = null
        focusKick++
    }
    BackHandler(enabled = moveApp != null) { moveApp = null }
    // Back closes the uninstall confirmation back to the menu first,
    // then the menu itself, then cancels a move in progress.
    BackHandler(enabled = confirmUninstall != null) { confirmUninstall = null }
    BackHandler(enabled = confirmRemoveHome != null) { confirmRemoveHome = null }
    BackHandler(enabled = menu != null && confirmUninstall == null && confirmRemoveHome == null) { closeMenu() }
    BackHandler(enabled = reorder != null) { cancelMove() }
    // When Unwind is the Home app, Back on the Home page does nothing (it shouldn't close the launcher)
    BackHandler(
        enabled = isHome && screen == Screen.Home && popup == Popup.None &&
            menu == null && reorder == null && confirmUninstall == null && confirmRemoveHome == null && !lockOverlayOpen,
    ) { }
    BackHandler(enabled = popup != Popup.None) { closePopup() }

    LaunchedEffect(screen) {
        if (screen != Screen.Apps) openFolder = null
        // Leaving Home abandons any menu or half-finished move
        if (screen != Screen.Home) {
            menu = null
            confirmUninstall = null
            confirmRemoveHome = null
            reorder = null
        }
    }

    fun moveTo(app: AppEntry, folder: String?) {
        val next = if (folder == null || folder == app.folder) folderMap - app.pkg else folderMap + (app.pkg to folder)
        folderMap = next
        saveFolderMap(prefs, next)
        moveApp = null
    }

    // Night mode: the target flips at Isyak and Subuh, and the fraction
    // eases over a few seconds so nobody watching sees a sudden switch.
    // On first composition the fraction starts at the target, so opening
    // Home at night is already dim instead of fading from bright.
    val nowCal = remember(nowMillis, tick) { Calendar.getInstance() }
    val nightDim = settings.nightLevel.dim()
    val nightGoal = nightTarget(settings, prayerToday, nowCal)
    val night by animateFloatAsState(
        targetValue = nightGoal,
        animationSpec = tween(durationMillis = 4000),
        label = "nightMode",
    )
    val ui = UiCtx(
        settings, wp, backdrops, rootSize,
        night = night,
        nightGlass = nightDim.glass * night,
        nightText = 1f - (1f - nightDim.text) * night,
    )
    val railSel = when (screen) {
        Screen.Home -> 0
        Screen.Search -> 1
        Screen.Apps, Screen.Edit -> 2
        Screen.Settings, Screen.Gallery, Screen.Greeting -> 3
    }
    val nav = Nav(contentReq, pillReq, railReqs[railSel])
    val title = when (screen) {
        Screen.Home -> "Home"
        Screen.Search -> "Search"
        Screen.Apps -> "Apps"
        Screen.Edit -> "Favorites"
        Screen.Settings, Screen.Gallery, Screen.Greeting -> "Preferences"
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { rootSize = it }
            // While a favourite is being moved, Left/Right swap it along
            // the row and OK drops it. Intercepted here, before the tile,
            // so focus never wanders and OK never launches the app.
            .onPreviewKeyEvent { e ->
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                when {
                    swallowOk && ok -> {
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                            // A fresh press, not the held one being
                            // swallowed (its release was already seen or
                            // missed). Let it through so the first real
                            // OK in a menu or dialog always works.
                            swallowOk = false
                            false
                        } else {
                            if (e.type == KeyEventType.KeyUp) swallowOk = false
                            true
                        }
                    }
                    reorder != null -> when {
                        e.key == Key.DirectionLeft && e.type == KeyEventType.KeyDown -> {
                            shiftMove(-1); true
                        }
                        e.key == Key.DirectionRight && e.type == KeyEventType.KeyDown -> {
                            shiftMove(1); true
                        }
                        ok -> {
                            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                                dropMove()
                                swallowOk = true
                            }
                            true
                        }
                        e.key == Key.DirectionUp || e.key == Key.DirectionDown -> true
                        else -> false
                    }
                    else -> false
                }
            },
    ) {
        CompositionLocalProvider(LocalUi provides ui) {
            // While a popup or menu is open, nothing behind it can take focus.
            Box(
                Modifier.fillMaxSize().focusProperties {
                    canFocus = popup == Popup.None && !showIntro && moveApp == null &&
                        pendingRestore == null && menu == null && confirmUninstall == null && confirmRemoveHome == null &&
                        !lockOverlayOpen
                }.focusGroup(),
            ) {
                WallpaperLayer(wall, night, nightDim)
                // Soft scrims keep text readable on any wallpaper (stronger on bright pictures)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(0f to Color.Black.copy(alpha = scrimA), 0.62f to Color.Transparent),
                    ),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = scrimA * 0.9f)),
                    ),
                )

                when (screen) {
                    Screen.Home -> HomeContent(
                        favApps = favApps,
                        focusKick = focusKick,
                        resumeTick = tick,
                        nav = nav,
                        prayer = prayerToday,
                        headlines = headlines,
                        dateLine = dateLine,
                        movingPkg = reorder?.pkg,
                        focusIndex = homeFocusIndex,
                        lockedApps = if (settings.lockEnabled) settings.lockedApps else emptySet(),
                        onLaunch = { requestLaunch(it) },
                        onAdd = { screen = Screen.Edit },
                        onMenu = { app, index, anchor -> openMenu(app, anchor, fromHome = true, homeIndex = index) },
                        onFocusIndex = { homeFocusIndex = it },
                    )
                    Screen.Apps -> if (settings.appsView == AppsView.Folders) {
                        AppFolders(
                            apps = apps,
                            folderMap = folderMap,
                            openFolder = openFolder,
                            focusKick = focusKick,
                            nav = nav,
                            onOpenFolder = { openFolder = it },
                            lockedApps = if (settings.lockEnabled) settings.lockedApps else emptySet(),
                            onLaunch = { requestLaunch(it) },
                            // Same held-OK swallow as the long-press menu:
                            // the release must not pick the first folder.
                            onMove = { swallowOk = true; moveApp = it },
                        )
                    } else {
                        AppGrid(
                            apps, false, favPkgs.toSet(), focusKick, nav,
                            lockedApps = if (settings.lockEnabled) settings.lockedApps else emptySet(),
                            onMenu = { app, anchor -> openMenu(app, anchor, fromHome = false) },
                        ) { requestLaunch(it) }
                    }
                    Screen.Edit -> AppGrid(apps, true, favPkgs.toSet(), focusKick, nav) { toggleFav(it.pkg) }
                    Screen.Search -> SearchScreen(
                        apps, focusKick, nav,
                        lockedApps = if (settings.lockEnabled) settings.lockedApps else emptySet(),
                        onMenu = { app, anchor -> openMenu(app, anchor, fromHome = false) },
                    ) { requestLaunch(it) }
                    Screen.Settings -> SettingsScreen(
                        settings = settings,
                        apps = apps,
                        pinSet = pinSet,
                        prayer = prayerToday,
                        nightKey = nightKey(prayerToday, nowCal),
                        focusKick = focusKick,
                        nav = nav,
                        wallVersion = wallVersion,
                        wallStatus = wallStatus,
                        backupStatus = backupStatus,
                        focusReturn = settingsFocusReturn,
                        onFocusReturnConsumed = { settingsFocusReturn = null },
                        onChange = { updateSettings(it) },
                        onLockToggle = {
                            settingsFocusReturn = "lockToggle"
                            requireParentPin(LockSettingsAction.Toggle, "Parent PIN")
                        },
                        onPickLockedApps = {
                            settingsFocusReturn = "lockedApps"
                            requireParentPin(LockSettingsAction.PickApps, "Parent PIN")
                        },
                        onParentPin = {
                            settingsFocusReturn = "parentPin"
                            pendingLockAction = null
                            pinFlow = if (ParentPin.isSet(ctx)) PinFlow.Change else PinFlow.Setup
                        },
                        onLockInterval = { minutes ->
                            settingsFocusReturn = "lockInterval"
                            if (minutes != settings.lockIntervalMinutes) {
                                if (ParentPin.isSet(ctx)) {
                                    requireParentPin(
                                        LockSettingsAction.Interval(minutes),
                                        "Parent PIN",
                                    )
                                } else {
                                    updateSettings(
                                        settings.copy(lockIntervalMinutes = minutes),
                                    )
                                }
                            }
                        },
                        onLockQuestionMode = { mode ->
                            settingsFocusReturn = "lockQuestionMode"
                            if (mode != settings.lockQuestionMode) {
                                if (ParentPin.isSet(ctx)) {
                                    requireParentPin(
                                        LockSettingsAction.QuestionMode(mode),
                                        "Parent PIN",
                                    )
                                } else {
                                    updateSettings(
                                        settings.copy(lockQuestionMode = mode),
                                    )
                                }
                            }
                        },
                        onForgotPin = {
                            settingsFocusReturn = "parentPin"
                            showForgotPin = true
                        },
                        onLockStats = {
                            settingsFocusReturn = "lockStats"
                            requireParentPin(LockSettingsAction.Statistics, "Parent PIN")
                        },
                        onExportBackup = { exportBackup() },
                        onRestoreBackup = {
                            // A restore could otherwise switch the lock
                            // off, so it needs the parent PIN while the
                            // lock is in use.
                            if (ParentPin.isSet(ctx) &&
                                (settings.lockEnabled || settings.lockedApps.isNotEmpty())
                            ) {
                                requireParentPin(LockSettingsAction.Restore, "Parent PIN")
                            } else {
                                openRestorePicker()
                            }
                        },
                        onPickCustom = {
                            if (customFile(ctx).exists() && settings.wallSource != WallSource.Custom) {
                                updateSettings(settings.copy(wallSource = WallSource.Custom))
                            } else {
                                openGallery()
                            }
                        },
                        onOpenHomeSettings = { openHomeSettings(ctx) },
                        onEditGreeting = {
                            greetPart = it
                            settingsFocusReturn = "greeting:${it.name}"
                            screen = Screen.Greeting
                        },
                        onReplayIntro = { showIntro = true },
                        onPickPrayerZone = {
                            settingsFocusReturn = "prayerZone"
                            showZonePicker = true
                        },
                    )
                    Screen.Greeting -> GreetingEditor(
                        part = greetPart,
                        initial = settings.greetings[greetPart] ?: DEFAULT_GREETINGS.getValue(greetPart),
                        nav = nav,
                        dateLine = dateLine,
                        onSave = { g ->
                            updateSettings(settings.copy(greetings = settings.greetings + (greetPart to g)))
                            screen = Screen.Settings
                            focusKick++
                        },
                        onCancel = {
                            screen = Screen.Settings
                            focusKick++
                        },
                    )
                    Screen.Gallery -> GalleryScreen(
                        items = gallery,
                        hasPerm = storageOk,
                        nav = nav,
                        onGrant = { storageLauncher.launch(storagePerm) },
                        onBrowse = { browseFiles() },
                        onPick = { applyPicked(it.uri) },
                    )
                }

                // Header: always says which screen you're on
                Crossfade(
                    targetState = title,
                    animationSpec = tween(220),
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 33.dp, top = 26.dp),
                    label = "header",
                ) { t ->
                    Text(
                        t,
                        color = Color.White.copy(alpha = ui.nightText),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = 0.3.sp,
                        style = TextStyle(shadow = Shadow(Color(0x66000000), blurRadius = 12f)),
                    )
                }
                TopPill(
                    nav = nav,
                    onSearch = { screen = Screen.Search },
                    onSystem = { openSystemSettings(ctx) },
                    onWifi = { openPopup(Popup.Wifi) },
                    onInputs = { openPopup(Popup.Inputs) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 24.dp),
                )
                Rail(
                    selected = railSel,
                    onClick = { i ->
                        when (i) {
                            0 -> screen = Screen.Home
                            1 -> screen = Screen.Search
                            2 -> screen = Screen.Apps
                            3 -> screen = Screen.Settings
                            else -> {}
                        }
                    },
                    reqs = railReqs,
                    toContent = contentReq,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 33.dp, top = 24.dp),
                )
            }

            // A light cool veil over Home at night. Kept thin so text and
            // the focused icon stay clear; the wallpaper and glass carry
            // most of the dimming. Popups and menus draw above it.
            if (night > 0.005f) {
                Box(
                    Modifier.fillMaxSize()
                        .background(Color(0xFF0A1226).copy(alpha = nightDim.overlay * night)),
                )
            }

            if (popup != Popup.None) {
                PopupLayer(popup, onDismiss = { closePopup() }) {
                    when (popup) {
                        Popup.Wifi -> WifiPopup(
                            state = wifi,
                            locOk = locOk,
                            focus = popupFocus,
                            onGrant = { requestLocation() },
                            onSettings = { openWifiSettings(ctx) },
                        )
                        Popup.Inputs -> InputsPopup(
                            items = inputs,
                            focus = popupFocus,
                            onPick = { switchInput(ctx, it); closePopup() },
                            onSettings = { openSystemSettings(ctx) },
                        )
                        Popup.None -> {}
                    }
                }
            }

            pendingRestore?.let { backup ->
                RestoreWarningDialog(
                    backup = backup,
                    onCancel = { cancelRestore() },
                    onRestore = { applyRestore(backup) },
                )
            }

            if (showZonePicker) {
                PrayerZonePicker(
                    currentCode = settings.prayerZone,
                    onDismiss = {
                        showZonePicker = false
                        focusKick++
                    },
                    onPick = { zone ->
                        showZonePicker = false
                        updateSettings(settings.copy(prayerZone = zone.code))
                        focusKick++
                    },
                )
            }

            moveApp?.let { a ->
                MoveAppDialog(
                    app = a,
                    currentFolder = folderMap[a.pkg] ?: a.folder,
                    isManual = folderMap.containsKey(a.pkg),
                    focus = moveFocus,
                    onPick = { moveTo(a, it) },
                    onAuto = { moveTo(a, null) },
                    onDismiss = { moveApp = null },
                )
            }

            // The menu stays composed under the uninstall confirmation so
            // Back or Cancel returns to it; only one is visible at a time.
            menu?.let { state ->
                if (confirmUninstall == null && confirmRemoveHome == null) {
                    AppMenuDialog(
                        app = state.app,
                        anchor = state.anchor,
                        items = menuItems(state),
                        onDismiss = { closeMenu() },
                    )
                }
            }

            confirmRemoveHome?.let { app ->
                RemoveFromHomeDialog(
                    app = app,
                    onCancel = { confirmRemoveHome = null },
                    onRemove = {
                        toggleFav(app.pkg)
                        closeMenu()
                    },
                )
            }

            confirmUninstall?.let { app ->
                UninstallDialog(
                    app = app,
                    onCancel = { confirmUninstall = null },
                    onUninstall = {
                        closeMenu()
                        requestUninstall(ctx, app.pkg)
                    },
                )
            }

            reorder?.let { r ->
                val moving = favApps.firstOrNull { it.pkg == r.pkg }
                if (moving != null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        MoveHintBar(
                            label = moving.label,
                            modifier = Modifier.padding(
                                bottom = if (settings.showTicker) 52.dp else 28.dp,
                            ),
                        )
                    }
                }
            }

            lockApp?.let { app ->
                TimesTableLockDialog(
                    appLabel = app.label,
                    appIcon = app.icon,
                    intervalMinutes = settings.lockIntervalMinutes,
                    relock = false,
                    pinSet = pinSet,
                    appPkg = app.pkg,
                    questionMode = settings.lockQuestionMode,
                    onPass = { parentBypass ->
                        lockApp = null
                        LockSessions.start(
                            ctx, app.pkg, app.label, settings.lockIntervalMinutes,
                            parentBypass = parentBypass,
                        )
                        launchApp(ctx, app)
                    },
                    onCancel = {
                        lockApp = null
                        focusKick++
                    },
                )
            }

            pinFlow?.let { flow ->
                ParentPinFlowDialog(
                    flow = flow,
                    title = pinFlowTitle,
                    onVerify = { ParentPin.verify(ctx, it) },
                    onComplete = { newPin ->
                        if (newPin != null) {
                            ParentPin.set(ctx, newPin)
                            pinSetTick++
                            if (flow == PinFlow.Change) {
                                Toast.makeText(
                                    ctx, "Parent PIN changed", Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                        pinFlow = null
                        val action = pendingLockAction
                        pendingLockAction = null
                        if (action != null) executeLockAction(action) else focusKick++
                    },
                    onCancel = {
                        pinFlow = null
                        pendingLockAction = null
                        focusKick++
                    },
                )
            }

            if (showLockedAppsPicker) {
                LockedAppsPickerDialog(
                    apps = apps,
                    lockedApps = settings.lockedApps,
                    onToggle = { pkg ->
                        val next = if (pkg in settings.lockedApps) {
                            settings.lockedApps - pkg
                        } else {
                            settings.lockedApps + pkg
                        }
                        updateSettings(settings.copy(lockedApps = next))
                    },
                    onDone = {
                        showLockedAppsPicker = false
                        focusKick++
                    },
                )
            }

            if (showForgotPin) {
                ForgotPinDialog {
                    showForgotPin = false
                    focusKick++
                }
            }

            if (showLockStats) {
                LockStatsDialog {
                    showLockStats = false
                    focusKick++
                }
            }

            AnimatedVisibility(visible = showIntro, enter = fadeIn(tween(400)), exit = fadeOut(tween(600))) {
                IntroScreen(
                    onDone = {
                        prefs.edit().putBoolean("introSeen", true).apply()
                        showIntro = false
                        focusKick++
                    },
                )
            }
        }
    }
}
