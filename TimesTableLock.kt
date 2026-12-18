package com.unwind.launcher

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

val LOCK_INTERVAL_CHOICES = listOf(0, 15, 30, 45, 60)

const val ACTION_LOCK_SCHEDULE = "com.unwind.launcher.LOCK_SCHEDULE"
const val ACTION_LOCK_PAUSE = "com.unwind.launcher.LOCK_PAUSE"
const val ACTION_LOCK_CLEAR = "com.unwind.launcher.LOCK_CLEAR"
const val EXTRA_LOCK_PKG = "lock_pkg"
const val EXTRA_LOCK_LABEL = "lock_label"
const val EXTRA_LOCK_INTERVAL = "lock_interval"

private const val LOCK_PREFS = "times_table_lock"
private const val PIN_SALT = "pin_salt"
private const val PIN_HASH = "pin_hash"
private const val PIN_ITERATIONS = "pin_iterations"
private const val SESSIONS_JSON = "sessions_json"
private const val PIN_ITERATION_COUNT = 100_000

// ---------- Parent PIN (salted hash only, never backed up) ----------

object ParentPin {
    fun isSet(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences(LOCK_PREFS, Context.MODE_PRIVATE)
        return !p.getString(PIN_SALT, null).isNullOrBlank() &&
            !p.getString(PIN_HASH, null).isNullOrBlank()
    }

    fun set(ctx: Context, pin: String) {
        require(pin.length == 4 && pin.all { it.isDigit() })
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin, salt, PIN_ITERATION_COUNT)
        ctx.getSharedPreferences(LOCK_PREFS, Context.MODE_PRIVATE).edit()
            .putString(PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(PIN_ITERATIONS, PIN_ITERATION_COUNT)
            .apply()
    }

    fun verify(ctx: Context, pin: String): Boolean {
        if (pin.length != 4 || !pin.all { it.isDigit() }) return false
        val p = ctx.getSharedPreferences(LOCK_PREFS, Context.MODE_PRIVATE)
        val salt64 = p.getString(PIN_SALT, null) ?: return false
        val hash64 = p.getString(PIN_HASH, null) ?: return false
        val iterations = p.getInt(PIN_ITERATIONS, PIN_ITERATION_COUNT)
        return try {
            val salt = Base64.decode(salt64, Base64.NO_WRAP)
            val expected = Base64.decode(hash64, Base64.NO_WRAP)
            MessageDigest.isEqual(expected, derive(pin, salt, iterations))
        } catch (e: Exception) {
            false
        }
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

// ---------- Interval sessions ----------

enum class LockSessionState { Active, Paused, Expired }

/**
 * Questions sessions re-lock when the interval ends. ParentPin sessions
 * are a true bypass: no warning, no re-lock, and they end as soon as
 * Unwind comes to the front again (Home or another app from Home).
 */
enum class LockSessionKind { Questions, ParentPin }

data class LockSession(
    val pkg: String,
    val label: String,
    val intervalMinutes: Int,
    val remainingMs: Long,
    val deadlineElapsed: Long,
    val state: LockSessionState,
    val dateKey: String,
    val bootCount: Int,
    val kind: LockSessionKind = LockSessionKind.Questions,
)

/**
 * One small session record per locked app. The existing prayer-banner
 * foreground service owns the Handler callbacks, so the lock adds no
 * service, thread or polling of its own. A session only counts down
 * while its app is in front: returning to Unwind pauses it, and the
 * remaining time resumes on the next open the same day.
 */
object LockSessions {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(LOCK_PREFS, Context.MODE_PRIVATE)

    private fun todayKey(): String =
        SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    private fun bootCount(ctx: Context): Int = try {
        Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1)
    } catch (e: Exception) {
        -1
    }

    @Synchronized
    private fun load(ctx: Context): MutableMap<String, LockSession> {
        val raw = prefs(ctx).getString(SESSIONS_JSON, null) ?: return mutableMapOf()
        val out = mutableMapOf<String, LockSession>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pkg = o.optString("pkg")
                if (pkg.isBlank()) continue
                out[pkg] = LockSession(
                    pkg = pkg,
                    label = o.optString("label", pkg),
                    intervalMinutes = o.optInt("interval", 30),
                    remainingMs = o.optLong("remaining", 0L),
                    deadlineElapsed = o.optLong("deadline", 0L),
                    state = runCatching {
                        LockSessionState.valueOf(o.optString("state", "Expired"))
                    }.getOrDefault(LockSessionState.Expired),
                    dateKey = o.optString("date", ""),
                    bootCount = o.optInt("boot", -1),
                    kind = runCatching {
                        LockSessionKind.valueOf(o.optString("kind", "Questions"))
                    }.getOrDefault(LockSessionKind.Questions),
                )
            }
        } catch (e: Exception) {
            return mutableMapOf()
        }
        return out
    }

    @Synchronized
    private fun save(ctx: Context, sessions: Map<String, LockSession>) {
        val arr = JSONArray()
        for (s in sessions.values) {
            arr.put(
                JSONObject()
                    .put("pkg", s.pkg)
                    .put("label", s.label)
                    .put("interval", s.intervalMinutes)
                    .put("remaining", s.remainingMs)
                    .put("deadline", s.deadlineElapsed)
                    .put("state", s.state.name)
                    .put("date", s.dateKey)
                    .put("boot", s.bootCount)
                    .put("kind", s.kind.name),
            )
        }
        prefs(ctx).edit().putString(SESSIONS_JSON, arr.toString()).apply()
    }

    /**
     * Drops sessions that must not carry over: another day, another boot
     * (TV sleep/restart), or an active deadline already passed. Returns
     * the cleaned map; callers hold no lock beyond this object.
     */
    @Synchronized
    fun validated(ctx: Context): Map<String, LockSession> {
        val sessions = load(ctx)
        val today = todayKey()
        val boot = bootCount(ctx)
        val now = SystemClock.elapsedRealtime()
        var changed = false
        val it = sessions.entries.iterator()
        while (it.hasNext()) {
            val s = it.next().value
            when {
                s.dateKey != today || (s.bootCount >= 0 && boot >= 0 && s.bootCount != boot) -> {
                    it.remove(); changed = true
                }
                s.state == LockSessionState.Active && s.deadlineElapsed <= now -> {
                    sessions[s.pkg] = s.copy(
                        remainingMs = 0L,
                        state = LockSessionState.Expired,
                    )
                    changed = true
                }
            }
        }
        if (changed) save(ctx, sessions)
        return sessions
    }

    fun get(ctx: Context, pkg: String): LockSession? = validated(ctx)[pkg]

    /**
     * Like [get] but without converting a past-deadline Active session to
     * Expired. The expiry callback in the service needs to see the session
     * still Active so it can launch the re-lock layer; [validated] would
     * mark it Expired first and the layer would never appear. Sessions
     * from another day or boot are still dropped.
     */
    @Synchronized
    fun getRaw(ctx: Context, pkg: String): LockSession? {
        val sessions = load(ctx)
        val s = sessions[pkg] ?: return null
        val boot = bootCount(ctx)
        if (s.dateKey != todayKey() ||
            (s.bootCount >= 0 && boot >= 0 && s.bootCount != boot)
        ) {
            sessions.remove(pkg)
            save(ctx, sessions)
            return null
        }
        return s
    }

    /** True when a paused session still has time left today. */
    fun hasTimeLeft(ctx: Context, pkg: String): Boolean {
        val s = get(ctx, pkg) ?: return false
        return s.kind == LockSessionKind.Questions &&
            s.state == LockSessionState.Paused && s.remainingMs > 0L
    }

    fun start(
        ctx: Context,
        pkg: String,
        label: String,
        intervalMinutes: Int,
        parentBypass: Boolean = false,
    ) {
        if (intervalMinutes <= 0 && !parentBypass) {
            clear(ctx, pkg)
            return
        }
        val now = SystemClock.elapsedRealtime()
        // A parent PIN session runs until Unwind returns to the front,
        // capped at midnight so it never carries overnight. No warning
        // or expiry callback is scheduled for it.
        val spanMs = if (parentBypass) {
            millisUntilMidnight()
        } else {
            intervalMinutes * 60_000L
        }
        val sessions = validated(ctx).toMutableMap()
        sessions[pkg] = LockSession(
            pkg = pkg,
            label = label,
            intervalMinutes = intervalMinutes,
            remainingMs = spanMs,
            deadlineElapsed = now + spanMs,
            state = LockSessionState.Active,
            dateKey = todayKey(),
            bootCount = bootCount(ctx),
            kind = if (parentBypass) {
                LockSessionKind.ParentPin
            } else {
                LockSessionKind.Questions
            },
        )
        save(ctx, sessions)
        notifyService(
            ctx,
            if (parentBypass) ACTION_LOCK_CLEAR else ACTION_LOCK_SCHEDULE,
            pkg,
        )
    }

    fun resume(ctx: Context, pkg: String): Boolean {
        val sessions = validated(ctx).toMutableMap()
        val s = sessions[pkg] ?: return false
        if (s.kind != LockSessionKind.Questions ||
            s.state != LockSessionState.Paused || s.remainingMs <= 0L
        ) return false
        sessions[pkg] = s.copy(
            deadlineElapsed = SystemClock.elapsedRealtime() + s.remainingMs,
            state = LockSessionState.Active,
        )
        save(ctx, sessions)
        notifyService(ctx, ACTION_LOCK_SCHEDULE, pkg)
        return true
    }

    /** Unwind is in front again, so no locked app is counting down. */
    fun pauseAll(ctx: Context) {
        val sessions = validated(ctx).toMutableMap()
        if (sessions.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        var changed = false
        for ((pkg, s) in sessions.toMap()) {
            if (s.kind == LockSessionKind.ParentPin) {
                // Unwind is in front: the parent bypass is over, so the
                // next open of a locked app asks again.
                sessions.remove(pkg)
                changed = true
                continue
            }
            if (s.state != LockSessionState.Active) continue
            val left = s.deadlineElapsed - now
            sessions[pkg] = if (left <= 0L) {
                s.copy(remainingMs = 0L, state = LockSessionState.Expired)
            } else {
                s.copy(remainingMs = left, state = LockSessionState.Paused)
            }
            changed = true
        }
        if (changed) {
            save(ctx, sessions)
            notifyService(ctx, ACTION_LOCK_PAUSE, null)
        }
    }

    fun markExpired(ctx: Context, pkg: String) {
        val sessions = validated(ctx).toMutableMap()
        val s = sessions[pkg] ?: return
        sessions[pkg] = s.copy(remainingMs = 0L, state = LockSessionState.Expired)
        save(ctx, sessions)
    }

    fun clear(ctx: Context, pkg: String) {
        val sessions = load(ctx)
        if (sessions.remove(pkg) != null) save(ctx, sessions)
        notifyService(ctx, ACTION_LOCK_CLEAR, pkg)
    }

    fun clearAll(ctx: Context) {
        if (load(ctx).isNotEmpty()) {
            prefs(ctx).edit().remove(SESSIONS_JSON).apply()
        }
        notifyService(ctx, ACTION_LOCK_CLEAR, null)
    }

    private fun notifyService(ctx: Context, action: String, pkg: String?) {
        runCatching {
            val i = Intent(ctx, PrayerBannerService::class.java).setAction(action)
            if (pkg != null) i.putExtra(EXTRA_LOCK_PKG, pkg)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i)
            } else {
                ctx.startService(i)
            }
        }
    }
}

/** Milliseconds from now until local midnight, when sessions expire. */
fun millisUntilMidnight(): Long {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, 1)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return (cal.timeInMillis - System.currentTimeMillis()).coerceAtLeast(1_000L)
}

// ---------- Questions ----------

data class TimesQuestion(val a: Int, val b: Int) {
    val answer: Int get() = a * b
}

fun newTimesQuestions(): List<TimesQuestion> {
    val pairs = ArrayList<TimesQuestion>()
    for (a in 2..12) for (b in 2..12) pairs += TimesQuestion(a, b)
    pairs.shuffle()
    val seen = HashSet<Int>()
    val out = ArrayList<TimesQuestion>(10)
    for (q in pairs) {
        val key = minOf(q.a, q.b) * 100 + maxOf(q.a, q.b)
        if (!seen.add(key)) continue
        out += q
        if (out.size == 10) break
    }
    return out
}

private fun digitForKey(key: Key): Int? = when (key) {
    Key.Zero, Key.NumPad0 -> 0
    Key.One, Key.NumPad1 -> 1
    Key.Two, Key.NumPad2 -> 2
    Key.Three, Key.NumPad3 -> 3
    Key.Four, Key.NumPad4 -> 4
    Key.Five, Key.NumPad5 -> 5
    Key.Six, Key.NumPad6 -> 6
    Key.Seven, Key.NumPad7 -> 7
    Key.Eight, Key.NumPad8 -> 8
    Key.Nine, Key.NumPad9 -> 9
    else -> null
}

// ---------- Shared pad and panels ----------

@Composable
private fun LockPanel(
    width: androidx.compose.ui.unit.Dp,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val ui = LocalUi.current
    val shape = RoundedCornerShape(28.dp)
    val liquid = ui.settings.glass == GlassStyle.Liquid
    GlassColumn(
        Modifier.width(width),
        shape = shape,
        dim = 0.78f,
        afterGlass = Modifier
            .background(
                Color(0xFF0B120D).copy(alpha = if (liquid) 0.34f else 0.72f),
                shape,
            )
            .then(
                if (liquid) {
                    Modifier
                } else {
                    Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), shape)
                },
            ),
        padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 34.dp, vertical = 28.dp),
        content = content,
    )
}

@Composable
private fun PadButton(
    label: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .size(64.dp, 52.dp)
            .clip(shape)
            .background(if (focused) ui.wp.accent else inkFg().copy(alpha = 0.09f), shape)
            .border(1.dp, inkFg().copy(alpha = if (focused) 0.9f else 0.14f), shape)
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
            color = if (focused) ui.wp.dark else inkFg(),
            fontSize = 19.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

/**
 * The on-screen pad. Remote number keys are handled by the dialog root,
 * so both ways of typing land in the same place.
 */
@Composable
private fun NumberPad(
    onDigit: (Int) -> Unit,
    onDelete: () -> Unit,
    onOk: () -> Unit,
    downTarget: FocusRequester? = null,
    centreFocus: FocusRequester? = null,
) {
    val reqs = remember { List(12) { FocusRequester() } }
    LaunchedEffect(Unit) {
        runCatching { reqs[4].requestFocus() }
    }
    val labels = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "Del", "0", "OK")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in 0..3) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (col in 0..2) {
                    val i = row * 3 + col
                    PadButton(
                        labels[i],
                        Modifier.focusRequester(reqs[i])
                            .then(
                                if (i == 4 && centreFocus != null) {
                                    Modifier.focusRequester(centreFocus)
                                } else {
                                    Modifier
                                },
                            )
                            .dpad(
                            left = if (col == 0) reqs[i] else null,
                            right = if (col == 2) reqs[i] else null,
                            up = if (row == 0) reqs[i] else null,
                            down = if (row == 3) (downTarget ?: reqs[i]) else null,
                        ),
                    ) {
                        when (labels[i]) {
                            "Del" -> onDelete()
                            "OK" -> onOk()
                            else -> onDigit(labels[i].toInt())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinDots(filled: Int, error: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(4) { i ->
            val isFilled = i < filled
            Box(
                Modifier
                    .size(17.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            error -> Color(0xFFFF8F7D)
                            isFilled -> inkFg()
                            else -> Color.Transparent
                        },
                    )
                    .border(
                        1.5.dp,
                        when {
                            error -> Color(0xFFFF8F7D)
                            isFilled -> inkFg()
                            else -> inkFg().copy(alpha = 0.75f)
                        },
                        CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun MyStarsCard(value: String, label: String, modifier: Modifier) {
    GlassBox(
        modifier.height(72.dp),
        shape = RoundedCornerShape(16.dp),
        dim = 0.45f,
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                value,
                color = inkFg(),
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(label, color = inkMuted(0.72f), fontSize = 11.sp, maxLines = 1)
        }
    }
}

private enum class LockMode { Questions, Pin, Passed, Failed }

/**
 * The question layer. Shown inside Unwind before a locked app opens,
 * and by TimesTableLockActivity over the app when the interval ends.
 * PIN digits are never rendered: only the filled-dot count reaches UI.
 */
@Composable
fun TimesTableLockDialog(
    appLabel: String,
    appIcon: ImageBitmap?,
    intervalMinutes: Int,
    relock: Boolean,
    pinSet: Boolean,
    appPkg: String = "",
    questionMode: LockQuestionMode = LockQuestionMode.Sifir,
    // True when the parent PIN opened the app, false for a passed set.
    onPass: (Boolean) -> Unit,
    onCancel: () -> Unit,
) {
    val ctx = LocalContext.current
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    var mode by remember(appLabel, relock) { mutableStateOf(LockMode.Questions) }
    var attempt by remember(appLabel, relock) { mutableIntStateOf(0) }
    val quiz = questionMode == LockQuestionMode.Random
    val questions = remember(appLabel, relock, attempt) { newTimesQuestions() }
    val quizQuestions = remember(appLabel, relock, attempt) {
        if (quiz) newQuizQuestions() else emptyList()
    }
    var selectedChoice by remember(appLabel, relock, attempt) {
        mutableStateOf<Int?>(null)
    }
    val quizResults = remember(appLabel, relock, attempt) {
        mutableListOf<Pair<QuizQuestion, Boolean>>()
    }
    var index by remember(appLabel, relock, attempt) { mutableIntStateOf(0) }
    var correct by remember(appLabel, relock, attempt) { mutableIntStateOf(0) }
    var answer by remember(appLabel, relock, attempt) { mutableStateOf("") }
    var feedback by remember(appLabel, relock, attempt) { mutableStateOf<Boolean?>(null) }
    var pinEntry by remember(appLabel, relock) { mutableStateOf("") }
    var pinError by remember(appLabel, relock) { mutableStateOf(false) }
    // Per-question results for statistics, written once when the set
    // finishes. The summary feeds the My stars screen after a pass.
    val results = remember(appLabel, relock, attempt) {
        mutableListOf<Pair<TimesQuestion, Boolean>>()
    }
    var stars by remember(appLabel, relock) { mutableStateOf<LockStatsSummary?>(null) }
    var finished by remember(appLabel, relock) { mutableStateOf(false) }
    val parentFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val failedParentFocus = remember { FocusRequester() }
    val passedFocus = remember { FocusRequester() }
    val padFocus = remember { FocusRequester() }
    val question = questions[index.coerceIn(0, questions.lastIndex)]

    // A failed set starts again with fresh questions.
    LaunchedEffect(attempt) {
        if (attempt > 0) mode = LockMode.Questions
    }

    fun finishPass(parentBypass: Boolean = false) {
        if (finished) return
        finished = true
        onPass(parentBypass)
    }

    fun submitAnswer() {
        if (mode != LockMode.Questions || feedback != null || answer.isEmpty()) return
        val right = answer.toIntOrNull() == question.answer
        feedback = right
        if (right) correct++
        results += question to right
        scope.launch {
            delay(900)
            if (index >= questions.lastIndex) {
                stars = LockStats.recordSession(ctx, appPkg, appLabel, results.toList())
                mode = if (correct >= 8) LockMode.Passed else LockMode.Failed
            } else {
                index++
                answer = ""
                feedback = null
            }
        }
    }

    fun advanceQuiz() {
        if (!quiz || mode != LockMode.Questions || feedback == null) return
        if (index >= quizQuestions.lastIndex) {
            stars = LockStats.recordQuizSession(
                ctx, appPkg, appLabel, quizResults.toList(),
            )
            mode = if (correct >= 8) LockMode.Passed else LockMode.Failed
        } else {
            index++
            selectedChoice = null
            feedback = null
        }
    }

    fun submitChoice(choice: Int) {
        if (!quiz || mode != LockMode.Questions || feedback != null) return
        val q = quizQuestions.getOrNull(index) ?: return
        val right = choice == q.correctIndex
        selectedChoice = choice
        feedback = right
        if (right) correct++
        quizResults += q to right
        if (right) {
            // Correct answers show briefly, then move on by themselves.
            scope.launch {
                delay(1300)
                advanceQuiz()
            }
        }
        // Wrong answers wait for OK, so the child reads the correct
        // answer instead of guessing what it was.
    }

    fun addDigit(d: Int) {
        when (mode) {
            LockMode.Questions -> {
                if (feedback != null || answer.length >= 3) return
                answer += d.toString()
                // Submit as soon as the answer has as many digits as the
                // real one, so remote number keys need no extra OK press.
                if (answer.length >= question.answer.toString().length) submitAnswer()
            }
            LockMode.Pin -> {
                if (pinError || pinEntry.length >= 4) return
                pinEntry += d.toString()
            }
            else -> {}
        }
    }

    fun deleteDigit() {
        when (mode) {
            LockMode.Questions -> if (feedback == null) answer = answer.dropLast(1)
            LockMode.Pin -> if (!pinError) pinEntry = pinEntry.dropLast(1)
            else -> {}
        }
    }

    LaunchedEffect(pinEntry, mode) {
        if (mode == LockMode.Pin && pinEntry.length == 4) {
            if (ParentPin.verify(ctx, pinEntry)) {
                pinEntry = ""
                LockStats.recordBypass(ctx, appPkg, appLabel)
                finishPass(parentBypass = true)
            } else {
                pinError = true
                delay(800)
                pinEntry = ""
                pinError = false
            }
        }
    }
    LaunchedEffect(mode) {
        if (mode == LockMode.Passed) {
            runCatching { passedFocus.requestFocus() }
            // Long enough to read My stars; OK skips straight through.
            delay(3600)
            finishPass()
        } else if (mode == LockMode.Failed) {
            runCatching { retryFocus.requestFocus() }
        }
    }

    BackHandler {
        if (mode == LockMode.Pin) {
            pinEntry = ""
            pinError = false
            mode = LockMode.Questions
        } else {
            onCancel()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.58f))
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) {
                    false
                } else {
                    val digit = digitForKey(e.key)
                    when {
                        digit != null -> { addDigit(digit); true }
                        e.key == Key.Delete || e.key == Key.Backspace -> { deleteDigit(); true }
                        e.key == Key.Enter || e.key == Key.NumPadEnter -> {
                            if (mode == LockMode.Passed) {
                                finishPass()
                            } else if (quiz) {
                                if (feedback != null) advanceQuiz()
                            } else if (mode == LockMode.Questions) {
                                submitAnswer()
                            }
                            true
                        }
                        else -> false
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (mode == LockMode.Pin) {
            LockPanel(440.dp) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(54.dp).clip(CircleShape)
                            .background(inkAccent(ui.wp.accent).copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Parent PIN", color = inkFg(), fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Enter the 4-digit PIN to open $appLabel",
                        color = inkMuted(0.82f),
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(22.dp))
                    PinDots(pinEntry.length, pinError)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (pinError) "That PIN didn't match. Try again." else "Digits stay hidden as you type",
                        color = if (pinError) Color(0xFFFF8F7D) else inkMuted(0.72f),
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(20.dp))
                    NumberPad(
                        onDigit = { addDigit(it) },
                        onDelete = { deleteDigit() },
                        onOk = {},
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Back · Return to questions",
                        color = inkMuted(0.72f),
                        fontSize = 13.sp,
                    )
                }
            }
        } else {
            LockPanel(if (quiz) 880.dp else 780.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                            .background(inkFg().copy(alpha = 0.10f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (appIcon != null) {
                            Image(
                                appIcon,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(24.dp))
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                mode == LockMode.Passed -> "My stars"
                                mode == LockMode.Failed -> if (quiz) "Cuba lagi!" else "Good try!"
                                quiz && relock -> "Masa untuk kuiz lagi"
                                quiz -> "$appLabel dikunci"
                                relock -> "Time for more times tables"
                                else -> "$appLabel is locked"
                            },
                            color = inkFg(),
                            fontSize = 27.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                mode == LockMode.Passed ->
                                    "+${stars?.starsToday ?: correct} stars today · great job! " +
                                        "Opening $appLabel..."
                                mode == LockMode.Failed && quiz ->
                                    "Kamu dapat $correct daripada 10. Dapat 8 betul untuk buka $appLabel."
                                mode == LockMode.Failed ->
                                    "You got $correct out of 10. Get 8 correct to open $appLabel."
                                quiz && relock && intervalMinutes > 0 ->
                                    "$intervalMinutes minit sudah tamat. Jawab 10 soalan baharu untuk $intervalMinutes minit lagi."
                                quiz && relock -> "Jawab 10 soalan baharu untuk terus menonton."
                                quiz -> "Jawab kuiz Tahun 3 untuk membukanya"
                                relock && intervalMinutes > 0 ->
                                    "$intervalMinutes minutes is up. Answer 10 new questions for another $intervalMinutes minutes."
                                relock -> "Answer 10 new questions to keep watching."
                                else -> "Answer the times tables to open it"
                            },
                            color = inkMuted(0.82f),
                            fontSize = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(inkDivider(0.14f)))
                Spacer(Modifier.height(20.dp))
                if (mode == LockMode.Passed) {
                    // My stars: calm progress for the child. No fail
                    // scores and no parent bypasses are shown here.
                    val s = stars
                    Column(
                        Modifier.fillMaxWidth()
                            .focusRequester(passedFocus)
                            .dpad(
                                left = passedFocus, right = passedFocus,
                                up = passedFocus, down = passedFocus,
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { finishPass() },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Rounded.Star,
                            contentDescription = null,
                            tint = Color(0xFFF2C14E),
                            modifier = Modifier.size(74.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${s?.totalStars ?: correct} stars",
                            color = inkFg(),
                            fontSize = 40.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MyStarsCard(
                                if ((s?.streakDays ?: 1) == 1) "1 day"
                                else "${s?.streakDays ?: 1} days",
                                "streak",
                                Modifier.weight(1f),
                            )
                            MyStarsCard("${s?.bestScore ?: correct} / 10", "best score", Modifier.weight(1f))
                            MyStarsCard(
                                String.format(Locale.US, "%.1f", s?.averageScore ?: correct.toDouble()),
                                "average",
                                Modifier.weight(1f),
                            )
                        }
                        if (s != null) {
                            Spacer(Modifier.height(16.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "Next milestone · ${s.nextMilestone} stars",
                                    color = inkFg(),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    "${s.nextMilestone - s.totalStars} to go",
                                    color = inkMuted(0.75f),
                                    fontSize = 12.sp,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier.fillMaxWidth().height(11.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(inkFg().copy(alpha = 0.14f)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(
                                            (s.totalStars.toFloat() / s.nextMilestone)
                                                .coerceIn(0f, 1f),
                                        )
                                        .height(11.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFFF2C14E)),
                                )
                            }
                        }
                    }
                } else if (mode == LockMode.Failed) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(10) { i ->
                                Icon(
                                    if (i < correct) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = null,
                                    tint = if (i < correct) Color(0xFFF2C14E) else inkFg().copy(alpha = 0.45f),
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                        }
                        if (mode == LockMode.Failed) {
                            Spacer(Modifier.height(26.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                ActionCard(
                                    if (quiz) "Cuba soalan baharu" else "Try new questions",
                                    Modifier.focusRequester(retryFocus).dpad(
                                        left = retryFocus,
                                        right = if (pinSet) failedParentFocus else retryFocus,
                                        up = retryFocus, down = retryFocus,
                                    ),
                                    220.dp,
                                ) { attempt++ }
                                if (pinSet) {
                                    ActionCard(
                                        "Parent PIN",
                                        Modifier.focusRequester(failedParentFocus).dpad(
                                            left = retryFocus,
                                            right = failedParentFocus,
                                            up = failedParentFocus,
                                            down = failedParentFocus,
                                        ),
                                        180.dp,
                                    ) { mode = LockMode.Pin }
                                }
                            }
                        }
                    }
                } else if (quiz) {
                    QuizQuestionBody(
                        question = quizQuestions[index.coerceIn(0, quizQuestions.lastIndex)],
                        index = index,
                        correct = correct,
                        selectedChoice = selectedChoice,
                        feedback = feedback,
                        pinSet = pinSet,
                        onChoice = { submitChoice(it) },
                        onAdvance = { advanceQuiz() },
                        onParentPin = { mode = LockMode.Pin },
                    )
                } else {
                    Row {
                        Column(Modifier.weight(1f).padding(end = 28.dp)) {
                            Text(
                                "Question ${index + 1} of 10",
                                color = inkAccent(ui.wp.accent),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                repeat(10) { i ->
                                    Icon(
                                        if (i < correct) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = null,
                                        tint = if (i < correct) Color(0xFFF2C14E) else inkFg().copy(alpha = 0.45f),
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(26.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "${question.a} × ${question.b} =",
                                    color = inkFg(),
                                    fontSize = 58.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.width(18.dp))
                                Box(
                                    Modifier.size(104.dp, 72.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(inkFg().copy(alpha = 0.09f))
                                        .border(
                                            1.dp,
                                            when (feedback) {
                                                true -> inkAccent(ui.wp.accent)
                                                false -> Color(0xFFFF8F7D)
                                                null -> inkFg().copy(alpha = 0.18f)
                                            },
                                            RoundedCornerShape(16.dp),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        answer.ifEmpty { "_" },
                                        color = inkFg(),
                                        fontSize = 38.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                            Text(
                                when (feedback) {
                                    true -> "Correct. Well done."
                                    false -> "Not quite. Next one."
                                    null -> "Take your time. You can do it."
                                },
                                color = when (feedback) {
                                    true -> inkAccent(ui.wp.accent)
                                    false -> Color(0xFFFF8F7D)
                                    null -> inkFg()
                                },
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                if (relock) {
                                    "Get 8 out of 10 to keep watching. Leaving to Home does not reset the lock."
                                } else {
                                    "Get 8 out of 10 to open $appLabel."
                                },
                                color = inkMuted(0.75f),
                                fontSize = 13.sp,
                                lineHeight = 17.sp,
                            )
                            Spacer(Modifier.height(18.dp))
                            if (pinSet) {
                                var parentFocused by remember { mutableStateOf(false) }
                                Row(
                                    Modifier
                                        .focusRequester(parentFocus)
                                        .dpad(
                                            left = parentFocus, right = parentFocus,
                                            up = padFocus, down = parentFocus,
                                        )
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(
                                            if (parentFocused) ui.wp.accent else inkFg().copy(alpha = 0.09f),
                                        )
                                        .border(1.dp, inkDivider(0.16f), RoundedCornerShape(22.dp))
                                        .onFocusChanged { parentFocused = it.isFocused }
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) { mode = LockMode.Pin }
                                        .padding(horizontal = 18.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = if (parentFocused) ui.wp.dark else inkFg().copy(alpha = 0.85f),
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(Modifier.width(9.dp))
                                    Text(
                                        "Parent PIN",
                                        color = if (parentFocused) ui.wp.dark else inkFg(),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            } else {
                                Text(
                                    "Parent PIN is not set. Parents can set it in Preferences.",
                                    color = inkMuted(0.72f),
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            NumberPad(
                                onDigit = { addDigit(it) },
                                onDelete = { deleteDigit() },
                                onOk = { submitAnswer() },
                                downTarget = if (pinSet) parentFocus else null,
                                centreFocus = padFocus,
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                "Remote number keys or D-pad + OK",
                                color = inkMuted(0.68f),
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}


/**
 * One Tahun 3 quiz question: four choices, D-pad and OK. A wrong
 * answer stays on screen with the correct answer marked until the
 * child presses OK, so nobody is left guessing.
 */
@Composable
private fun QuizQuestionBody(
    question: QuizQuestion,
    index: Int,
    correct: Int,
    selectedChoice: Int?,
    feedback: Boolean?,
    pinSet: Boolean,
    onChoice: (Int) -> Unit,
    onAdvance: () -> Unit,
    onParentPin: () -> Unit,
) {
    val ui = LocalUi.current
    val choiceFocus = remember { List(4) { FocusRequester() } }
    val okFocus = remember { FocusRequester() }
    val parentFocus = remember { FocusRequester() }
    LaunchedEffect(index) {
        runCatching { choiceFocus[0].requestFocus() }
    }
    LaunchedEffect(feedback) {
        if (feedback == false) {
            runCatching { okFocus.requestFocus() }
        }
    }
    val promptArabic = question.prompt.hasArabicScript()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.clip(RoundedCornerShape(16.dp))
                .background(inkAccent(ui.wp.accent).copy(alpha = 0.18f))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(
                question.subject,
                color = inkAccent(ui.wp.accent),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.width(16.dp))
        Text(
            "Soalan ${index + 1}/10",
            color = inkMuted(0.85f),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(10) { i ->
                Icon(
                    if (i < correct) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = null,
                    tint = if (i < correct) Color(0xFFF2C14E)
                    else inkFg().copy(alpha = 0.45f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    Text(
        question.prompt,
        color = inkFg(),
        fontSize = if (promptArabic) 34.sp else 30.sp,
        lineHeight = if (promptArabic) 46.sp else 38.sp,
        fontWeight = FontWeight.SemiBold,
        fontFamily = if (promptArabic) ArabicFontFamily else null,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(20.dp))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in 0..1) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (col in 0..1) {
                    val i = row * 2 + col
                    QuizChoiceCard(
                        label = "${'A' + i}",
                        text = question.choices[i],
                        state = when {
                            feedback == null -> QuizChoiceState.Idle
                            i == question.correctIndex -> QuizChoiceState.Correct
                            i == selectedChoice -> QuizChoiceState.Wrong
                            else -> QuizChoiceState.Dimmed
                        },
                        modifier = Modifier.weight(1f)
                            .focusRequester(choiceFocus[i])
                            .dpad(
                                left = if (col == 0) choiceFocus[i] else null,
                                right = if (col == 1) choiceFocus[i] else null,
                                up = if (row == 0) choiceFocus[i] else null,
                                down = when {
                                    row == 0 -> null
                                    pinSet -> parentFocus
                                    else -> choiceFocus[i]
                                },
                            ),
                        onClick = { onChoice(i) },
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                when (feedback) {
                    true -> "Betul! Jawapan ialah ${question.choices[question.correctIndex]}."
                    false -> "Tak apa, jawapan betul ialah " +
                        "${question.choices[question.correctIndex]}."
                    null -> "Pilih satu jawapan. Dapat 8 daripada 10 untuk lulus."
                },
                color = when (feedback) {
                    true -> inkAccent(ui.wp.accent)
                    false -> Color(0xFFFF8F7D)
                    null -> inkFg()
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (feedback == false) {
                Text(
                    "Tekan OK untuk soalan seterusnya",
                    color = inkMuted(0.75f),
                    fontSize = 13.sp,
                )
            }
        }
        if (feedback == false) {
            ActionCard(
                "OK",
                Modifier.focusRequester(okFocus).dpad(
                    left = okFocus,
                    right = if (pinSet) parentFocus else okFocus,
                    up = okFocus, down = okFocus,
                ),
                130.dp,
                onAdvance,
            )
            Spacer(Modifier.width(12.dp))
        }
        if (pinSet) {
            var parentFocused by remember { mutableStateOf(false) }
            Row(
                Modifier
                    .focusRequester(parentFocus)
                    .dpad(
                        left = if (feedback == false) okFocus else parentFocus,
                        right = parentFocus,
                        up = choiceFocus[2], down = parentFocus,
                    )
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        if (parentFocused) ui.wp.accent else inkFg().copy(alpha = 0.09f),
                    )
                    .border(1.dp, inkDivider(0.16f), RoundedCornerShape(22.dp))
                    .onFocusChanged { parentFocused = it.isFocused }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onParentPin() }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = if (parentFocused) ui.wp.dark else inkFg().copy(alpha = 0.85f),
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    "Parent PIN",
                    color = if (parentFocused) ui.wp.dark else inkFg(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

private enum class QuizChoiceState { Idle, Correct, Wrong, Dimmed }

@Composable
private fun QuizChoiceCard(
    label: String,
    text: String,
    state: QuizChoiceState,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val ui = LocalUi.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val arabic = text.hasArabicScript()
    val bg = when {
        state == QuizChoiceState.Correct -> inkAccent(ui.wp.accent).copy(alpha = 0.30f)
        state == QuizChoiceState.Wrong -> Color(0xFFFF8F7D).copy(alpha = 0.22f)
        focused -> ui.wp.accent
        else -> inkFg().copy(alpha = 0.08f)
    }
    val fg = when {
        focused && state == QuizChoiceState.Idle -> ui.wp.dark
        state == QuizChoiceState.Dimmed -> inkMuted(0.45f)
        else -> inkFg()
    }
    Row(
        modifier
            .height(64.dp)
            .clip(shape)
            .background(bg, shape)
            .border(
                1.5.dp,
                when (state) {
                    QuizChoiceState.Correct -> inkAccent(ui.wp.accent)
                    QuizChoiceState.Wrong -> Color(0xFFFF8F7D)
                    else -> inkFg().copy(alpha = if (focused) 0.9f else 0.14f)
                },
                shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape)
                .background(inkFg().copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text,
                color = fg,
                fontSize = if (arabic) 26.sp else 19.sp,
                lineHeight = if (arabic) 34.sp else 24.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = if (arabic) ArabicFontFamily else null,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (state == QuizChoiceState.Correct || state == QuizChoiceState.Wrong) {
                Text(
                    if (state == QuizChoiceState.Correct) "Jawapan betul"
                    else "Jawapan kamu",
                    color = if (state == QuizChoiceState.Correct) {
                        inkAccent(ui.wp.accent)
                    } else {
                        Color(0xFFFF8F7D)
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (state == QuizChoiceState.Correct || state == QuizChoiceState.Wrong) {
            Icon(
                if (state == QuizChoiceState.Correct) Icons.Rounded.Check
                else Icons.Rounded.Close,
                contentDescription = null,
                tint = if (state == QuizChoiceState.Correct) {
                    inkAccent(ui.wp.accent)
                } else {
                    Color(0xFFFF8F7D)
                },
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

enum class PinFlow { Verify, Setup, Change }

/**
 * Parent PIN entry for Preferences. Verify checks the current PIN;
 * Setup asks twice; Change asks current, then new twice. Digits are
 * held only in memory and rendered as dots, never as numbers.
 */
@Composable
fun ParentPinFlowDialog(
    flow: PinFlow,
    title: String,
    onVerify: (String) -> Boolean,
    onComplete: (String?) -> Unit,
    onCancel: () -> Unit,
) {
    val ui = LocalUi.current
    var stage by remember(flow) { mutableIntStateOf(0) }
    var entry by remember(flow) { mutableStateOf("") }
    var firstNew by remember(flow) { mutableStateOf("") }
    var error by remember(flow) { mutableStateOf<String?>(null) }

    val heading = when (flow) {
        PinFlow.Verify -> title
        PinFlow.Setup -> if (stage == 0) "Set parent PIN" else "Confirm parent PIN"
        PinFlow.Change -> when (stage) {
            0 -> "Current parent PIN"
            1 -> "New parent PIN"
            else -> "Confirm new PIN"
        }
    }
    val sub = when (flow) {
        PinFlow.Verify -> "Enter the 4-digit parent PIN"
        PinFlow.Setup -> if (stage == 0) {
            "Choose 4 digits. Children use times tables; parents use this PIN."
        } else {
            "Enter the same 4 digits again"
        }
        PinFlow.Change -> when (stage) {
            0 -> "Enter the current 4-digit PIN"
            1 -> "Choose 4 new digits"
            else -> "Enter the same 4 digits again"
        }
    }

    fun fail(message: String) {
        error = message
    }

    LaunchedEffect(entry, stage, flow) {
        if (entry.length != 4) return@LaunchedEffect
        val entered = entry
        when (flow) {
            PinFlow.Verify -> {
                if (onVerify(entered)) {
                    entry = ""
                    onComplete(null)
                } else {
                    fail("That PIN didn't match. Try again.")
                    delay(800)
                    entry = ""
                    error = null
                }
            }
            PinFlow.Setup -> {
                if (stage == 0) {
                    firstNew = entered
                    entry = ""
                    stage = 1
                } else if (entered == firstNew) {
                    entry = ""
                    onComplete(entered)
                } else {
                    fail("PINs didn't match. Start again.")
                    delay(800)
                    entry = ""
                    firstNew = ""
                    error = null
                    stage = 0
                }
            }
            PinFlow.Change -> {
                when (stage) {
                    0 -> {
                        if (onVerify(entered)) {
                            entry = ""
                            stage = 1
                        } else {
                            fail("That PIN didn't match. Try again.")
                            delay(800)
                            entry = ""
                            error = null
                        }
                    }
                    1 -> {
                        firstNew = entered
                        entry = ""
                        stage = 2
                    }
                    else -> {
                        if (entered == firstNew) {
                            entry = ""
                            onComplete(entered)
                        } else {
                            fail("PINs didn't match. Start again.")
                            delay(800)
                            entry = ""
                            firstNew = ""
                            error = null
                            stage = 1
                        }
                    }
                }
            }
        }
    }

    BackHandler { onCancel() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.58f))
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) {
                    false
                } else {
                    val digit = digitForKey(e.key)
                    when {
                        digit != null -> {
                            if (error == null && entry.length < 4) entry += digit.toString()
                            true
                        }
                        e.key == Key.Delete || e.key == Key.Backspace -> {
                            if (error == null) entry = entry.dropLast(1)
                            true
                        }
                        e.key == Key.Enter || e.key == Key.NumPadEnter -> true
                        else -> false
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        LockPanel(440.dp) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(54.dp).clip(CircleShape)
                        .background(inkAccent(ui.wp.accent).copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = inkAccent(ui.wp.accent), modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text(heading, color = inkFg(), fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    sub,
                    color = inkMuted(0.82f),
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(22.dp))
                PinDots(entry.length, error != null)
                Spacer(Modifier.height(12.dp))
                Text(
                    error ?: "Digits stay hidden as you type",
                    color = if (error != null) Color(0xFFFF8F7D) else inkMuted(0.72f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                NumberPad(
                    onDigit = { if (error == null && entry.length < 4) entry += it.toString() },
                    onDelete = { if (error == null) entry = entry.dropLast(1) },
                    onOk = {},
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "Back · Cancel",
                    color = inkMuted(0.72f),
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
fun LockedAppsPickerDialog(
    apps: List<AppEntry>,
    lockedApps: Set<String>,
    onToggle: (String) -> Unit,
    onDone: () -> Unit,
) {
    val ui = LocalUi.current
    val firstFocus = remember { FocusRequester() }
    val doneFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { firstFocus.requestFocus() }
    }
    BackHandler { onDone() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)),
        contentAlignment = Alignment.Center,
    ) {
        LockPanel(640.dp) {
            Text("Locked apps", color = inkFg(), fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Locked apps ask times-table questions before they open. " +
                    "YouTube Kids is a profile inside the YouTube app, so use YouTube's own parent code to guard profile switching.",
                color = inkMuted(0.82f),
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(18.dp))
            LazyColumn(
                Modifier.fillMaxWidth().height(300.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(apps, key = { _, a -> a.pkg }) { i, app ->
                    var focused by remember(app.pkg) { mutableStateOf(false) }
                    val locked = app.pkg in lockedApps
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(if (i == 0) Modifier.focusRequester(firstFocus) else Modifier)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                when {
                                    focused -> ui.wp.accent
                                    locked -> inkFg().copy(alpha = 0.12f)
                                    else -> inkFg().copy(alpha = 0.06f)
                                },
                            )
                            .border(1.dp, inkDivider(0.12f), RoundedCornerShape(14.dp))
                            .onFocusChanged { focused = it.isFocused }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onToggle(app.pkg) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                                .background(inkFg().copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                app.icon,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            app.label,
                            color = if (focused) ui.wp.dark else inkFg(),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (locked) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = if (focused) ui.wp.dark else inkAccent(ui.wp.accent),
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Locked",
                                color = if (focused) ui.wp.dark else inkAccent(ui.wp.accent),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        } else {
                            Text(
                                "Not locked",
                                color = if (focused) ui.wp.dark else inkMuted(0.62f),
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ActionCard("Done", Modifier.focusRequester(doneFocus), 160.dp, onDone)
            }
        }
    }
}

@Composable
fun ForgotPinDialog(onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { focus.requestFocus() }
    }
    BackHandler { onDone() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)),
        contentAlignment = Alignment.Center,
    ) {
        LockPanel(560.dp) {
            Text("Forgot the parent PIN?", color = inkFg(), fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            Text(
                "The PIN is stored only as a salted hash and is never included in a backup, " +
                    "so there is no code that can reveal or bypass it.",
                color = inkMuted(0.88f),
                fontSize = 14.sp,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "With physical access to this TV, clear Unwind's app data in Android Settings " +
                    "(Apps, then Unwind, then Storage, then Clear data). That resets launcher " +
                    "settings and favourites, and removes the PIN so a new one can be set. " +
                    "Export a backup first if you can; the backup keeps favourites and settings, but not the PIN.",
                color = inkMuted(0.82f),
                fontSize = 14.sp,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ActionCard("Got it", Modifier.focusRequester(focus), 160.dp, onDone)
            }
        }
    }
}

/**
 * The interval re-lock layer, shown over the locked app itself. The
 * activity is translucent so the app stays dimly visible behind the
 * glass panel; video may keep playing because a launcher cannot pause
 * another app, but the screen is covered until pass or parent PIN.
 */
class TimesTableLockActivity : ComponentActivity() {
    private var pkg by mutableStateOf("")
    private var label by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra(EXTRA_LOCK_PKG).orEmpty()
        label = intent.getStringExtra(EXTRA_LOCK_LABEL).orEmpty()
        setContent { LockActivityContent() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pkg = intent.getStringExtra(EXTRA_LOCK_PKG).orEmpty()
        label = intent.getStringExtra(EXTRA_LOCK_LABEL).orEmpty()
    }

    @Composable
    private fun LockActivityContent() {
        val ctx = LocalContext.current
        val settings = remember(pkg) { loadSettings(ctx) }
        var rootSize by remember { mutableStateOf(IntSize.Zero) }
        val wp = WALLPAPERS[settings.wallpaper.coerceIn(0, WALLPAPERS.lastIndex)]
        val ui = UiCtx(settings, wp, null, rootSize)
        val appLabel = label.ifBlank { pkg }
        val appIcon = remember(pkg) {
            runCatching {
                ctx.packageManager.getApplicationIcon(pkg).toBitmap(128, 128).asImageBitmap()
            }.getOrNull()
        }
        LaunchedEffect(pkg) {
            // Parents may have turned the lock off, unlocked this app or
            // set the interval to Off while the layer was coming up.
            if (!settings.lockEnabled || pkg !in settings.lockedApps ||
                settings.lockIntervalMinutes <= 0
            ) {
                LockSessions.clear(ctx, pkg)
                finish()
            }
        }
        Box(Modifier.fillMaxSize().onSizeChanged { rootSize = it }) {
            CompositionLocalProvider(LocalUi provides ui) {
                TimesTableLockDialog(
                    appLabel = appLabel,
                    appIcon = appIcon,
                    intervalMinutes = settings.lockIntervalMinutes,
                    relock = true,
                    pinSet = ParentPin.isSet(ctx),
                    appPkg = pkg,
                    questionMode = settings.lockQuestionMode,
                    onPass = { parentBypass ->
                        LockSessions.start(
                            ctx, pkg, appLabel, settings.lockIntervalMinutes,
                            parentBypass = parentBypass,
                        )
                        finish()
                    },
                    onCancel = {
                        // Leaving does not reset the lock: the session
                        // stays expired and questions return next open.
                        LockSessions.markExpired(ctx, pkg)
                        runCatching {
                            startActivity(
                                Intent(ctx, MainActivity::class.java)
                                    .addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or
                                            Intent.FLAG_ACTIVITY_CLEAR_TOP,
                                    ),
                            )
                        }
                        finish()
                    },
                )
            }
        }
    }
}
