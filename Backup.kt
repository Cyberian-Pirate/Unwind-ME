package com.unwind.launcher

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val BACKUP_FORMAT = "unwind-me-backup"
private const val BACKUP_VERSION = 1
private const val BACKUP_ENTRY = "backup.json"
private const val MAX_BACKUP_JSON_BYTES = 1_000_000
private const val MAX_FAVOURITES = 200
private const val MAX_FOLDER_ASSIGNMENTS = 500
private val PACKAGE_NAME = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$")

class BackupData(
    val settings: LauncherSettings,
    val favourites: List<String>,
    val folderMap: Map<String, String>,
    val fileName: String = "",
    // Sanitised times-table statistics, or null for older backups.
    val lockStats: JSONObject? = null,
)

private fun settingsJson(s: LauncherSettings): JSONObject {
    val greetings = JSONObject()
    for (part in DayPart.values()) {
        val g = s.greetings[part] ?: DEFAULT_GREETINGS.getValue(part)
        greetings.put(
            part.name,
            JSONObject()
                .put("top", g.top)
                .put("line1", g.line1)
                .put("line2", g.line2),
        )
    }
    return JSONObject()
        .put("wallpaper", s.wallpaper)
        .put("wallSource", s.wallSource.name)
        .put("shape", s.shape.name)
        .put("showNames", s.showNames)
        .put("iconStyle", s.iconStyle.name)
        .put("glass", s.glass.name)
        .put("homeLayout", s.homeLayout.name)
        .put("dock", s.dock)
        .put("dockPos", s.dockPos.name)
        .put("appsView", s.appsView.name)
        .put("showPrayer", s.showPrayer)
        .put("prayerZone", prayerZone(s.prayerZone).code)
        .put("showTicker", s.showTicker)
        .put("nightMode", s.nightMode)
        .put("nightLevel", s.nightLevel.name)
        // Lock choices travel in the backup; the parent PIN and its hash
        // never do, so a backup file cannot become a way past the lock.
        .put("lockEnabled", s.lockEnabled)
        .put("lockedApps", JSONArray(s.lockedApps.sorted()))
        .put("lockIntervalMinutes", s.lockIntervalMinutes)
        .put("lockQuestionMode", s.lockQuestionMode.name)
        .put("greetings", greetings)
}

private fun backupJson(
    ctx: Context,
    settings: LauncherSettings,
    favourites: List<String>,
    folderMap: Map<String, String>,
): JSONObject {
    val folders = JSONObject()
    for ((pkg, folder) in folderMap) folders.put(pkg, folder)
    return JSONObject()
        .put("format", BACKUP_FORMAT)
        .put("version", BACKUP_VERSION)
        .put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
        .put("favourites", JSONArray(favourites))
        .put("folderMap", folders)
        .put("settings", settingsJson(settings))
        // Family statistics travel with the backup so stars survive a
        // TV change. The parent PIN and its hash never do.
        .put("lockStats", LockStats.exportJson(ctx))
}

private fun backupBytes(
    ctx: Context,
    settings: LauncherSettings,
    favourites: List<String>,
    folderMap: Map<String, String>,
): ByteArray {
    val json = backupJson(ctx, settings, favourites, folderMap).toString(2).toByteArray(Charsets.UTF_8)
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        zip.putNextEntry(ZipEntry(BACKUP_ENTRY))
        zip.write(json)
        zip.closeEntry()
    }
    return out.toByteArray()
}

/**
 * Writes one backup zip to the TV Downloads folder and returns its file name.
 * Call from a background thread.
 */
fun exportBackupToDownloads(
    ctx: Context,
    settings: LauncherSettings,
    favourites: List<String>,
    folderMap: Map<String, String>,
): String {
    val stamp = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date())
    val fileName = "unwind-backup-$stamp.zip"
    val bytes = backupBytes(ctx, settings, favourites, folderMap)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Downloads folder is not available")
        try {
            ctx.contentResolver.openOutputStream(uri, "w")?.use { it.write(bytes) }
                ?: throw IllegalStateException("Could not open the backup file")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            ctx.contentResolver.update(uri, values, null, null)
        } catch (e: Exception) {
            runCatching { ctx.contentResolver.delete(uri, null, null) }
            throw e
        }
    } else {
        // Older Android versions cannot write to shared Downloads without a
        // broad storage permission, so keep the file in the app Downloads folder.
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
        if (!dir.exists()) dir.mkdirs()
        File(dir, fileName).outputStream().use { it.write(bytes) }
    }
    return fileName
}

private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) throw IllegalArgumentException("Backup file is too large")
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

private fun cleanPackage(value: String): String? {
    val pkg = value.trim()
    return pkg.takeIf { it.length in 3..255 && PACKAGE_NAME.matches(it) }
}

private fun cleanText(value: String?, maxLength: Int): String =
    value.orEmpty().take(maxLength)

private inline fun <reified T : Enum<T>> backupEnum(value: String?, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == value } ?: fallback

private fun parseSettings(json: JSONObject): LauncherSettings {
    val d = LauncherSettings()
    val greetingsJson = json.optJSONObject("greetings")
    val greetings = DayPart.values().associateWith { part ->
        val g = greetingsJson?.optJSONObject(part.name)
        if (g == null) {
            DEFAULT_GREETINGS.getValue(part)
        } else {
            Greeting(
                top = cleanText(g.optString("top"), 100),
                line1 = cleanText(g.optString("line1"), 100),
                line2 = cleanText(g.optString("line2"), 100),
            )
        }
    }
    return LauncherSettings(
        wallpaper = json.optInt("wallpaper", d.wallpaper).coerceIn(0, WALLPAPERS.lastIndex),
        wallSource = backupEnum(json.optString("wallSource"), d.wallSource),
        shape = backupEnum(json.optString("shape"), d.shape),
        showNames = json.optBoolean("showNames", d.showNames),
        iconStyle = backupEnum(json.optString("iconStyle"), d.iconStyle),
        glass = parseGlassStyle(json.optString("glass"), d.glass),
        homeLayout = backupEnum(json.optString("homeLayout"), d.homeLayout),
        dock = json.optBoolean("dock", d.dock),
        dockPos = backupEnum(json.optString("dockPos"), d.dockPos),
        appsView = backupEnum(json.optString("appsView"), d.appsView),
        greetings = greetings,
        showPrayer = json.optBoolean("showPrayer", d.showPrayer),
        prayerZone = prayerZone(json.optString("prayerZone", d.prayerZone)).code,
        showTicker = json.optBoolean("showTicker", d.showTicker),
        nightMode = json.optBoolean("nightMode", d.nightMode),
        nightLevel = backupEnum(json.optString("nightLevel"), d.nightLevel),
        lockEnabled = json.optBoolean("lockEnabled", d.lockEnabled),
        lockedApps = run {
            val arr = json.optJSONArray("lockedApps") ?: JSONArray()
            val out = LinkedHashSet<String>()
            for (i in 0 until minOf(arr.length(), MAX_FAVOURITES)) {
                cleanPackage(arr.optString(i))?.let { out.add(it) }
            }
            out
        },
        lockIntervalMinutes = json.optInt("lockIntervalMinutes", d.lockIntervalMinutes)
            .takeIf { it in LOCK_INTERVAL_CHOICES } ?: d.lockIntervalMinutes,
        lockQuestionMode = backupEnum(json.optString("lockQuestionMode"), d.lockQuestionMode),
    )
}

private fun displayName(ctx: Context, uri: Uri): String {
    var name: String? = null
    try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0)
        }
    } catch (e: Exception) {
        // The warning can still show a plain label without a provider name.
    }
    return name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "backup file"
}

/**
 * Reads and validates a backup without changing any launcher setting.
 * Call from a background thread.
 */
fun readBackup(ctx: Context, uri: Uri): BackupData {
    val input = ctx.contentResolver.openInputStream(uri)
        ?: throw IllegalArgumentException("Could not open that file")
    val jsonText = input.use { stream ->
        ZipInputStream(stream).use { zip ->
            val entry = zip.nextEntry ?: throw IllegalArgumentException("That is not an Unwind backup")
            if (entry.isDirectory || entry.name != BACKUP_ENTRY) {
                throw IllegalArgumentException("That is not an Unwind backup")
            }
            val bytes = readLimited(zip, MAX_BACKUP_JSON_BYTES)
            if (zip.nextEntry != null) throw IllegalArgumentException("That is not an Unwind backup")
            bytes.toString(Charsets.UTF_8)
        }
    }

    val root = JSONObject(jsonText)
    if (root.optString("format") != BACKUP_FORMAT || root.optInt("version", -1) != BACKUP_VERSION) {
        throw IllegalArgumentException("That is not an Unwind backup")
    }
    val settingsJson = root.optJSONObject("settings")
        ?: throw IllegalArgumentException("Backup settings are missing")

    val favouritesJson = root.optJSONArray("favourites") ?: JSONArray()
    if (favouritesJson.length() > MAX_FAVOURITES) {
        throw IllegalArgumentException("Backup has too many favourites")
    }
    val favourites = LinkedHashSet<String>()
    for (i in 0 until favouritesJson.length()) {
        cleanPackage(favouritesJson.optString(i))?.let { favourites.add(it) }
    }

    val foldersJson = root.optJSONObject("folderMap") ?: JSONObject()
    if (foldersJson.length() > MAX_FOLDER_ASSIGNMENTS) {
        throw IllegalArgumentException("Backup has too many folder assignments")
    }
    val folderMap = LinkedHashMap<String, String>()
    val keys = foldersJson.keys()
    while (keys.hasNext()) {
        val pkg = cleanPackage(keys.next()) ?: continue
        val folder = foldersJson.optString(pkg)
        if (folder in FOLDER_ORDER) folderMap[pkg] = folder
    }

    return BackupData(
        settings = parseSettings(settingsJson),
        favourites = favourites.toList(),
        folderMap = folderMap,
        fileName = displayName(ctx, uri),
        lockStats = LockStats.sanitize(root.optJSONObject("lockStats")),
    )
}

/** Restore is deliberately safe by default: Cancel receives focus first. */
@Composable
fun RestoreWarningDialog(
    backup: BackupData,
    onCancel: () -> Unit,
    onRestore: () -> Unit,
) {
    val ui = LocalUi.current
    val cancelFocus = remember { FocusRequester() }
    val restoreFocus = remember { FocusRequester() }
    LaunchedEffect(backup.fileName) {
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
                tint = inkAccent(ui.wp.accent),
                modifier = Modifier.size(46.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "Restore this backup?",
                color = inkFg(),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                backup.fileName,
                color = inkMuted(0.82f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "This will replace your current favourites and order, wallpaper, glass, theme, " +
                    "icon style, prayer card, ticker and times-table lock settings" +
                    (if (backup.lockStats != null) {
                        ", including times-table statistics and stars"
                    } else {
                        ""
                    }) +
                    ". The parent PIN is not in the backup and is not changed.",
                color = inkMuted(0.9f),
                fontSize = 14.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Nothing changes until you choose Restore.",
                color = inkAccent(ui.wp.accent),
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
                    modifier = Modifier.focusRequester(cancelFocus).dpad(right = restoreFocus),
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
                    modifier = Modifier.focusRequester(restoreFocus).dpad(left = cancelFocus),
                    glassBackground = false,
                    onClick = onRestore,
                ) {
                    GlassBox(
                        Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(16.dp),
                        dim = 0.55f,
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Restore",
                            color = inkFg(),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
