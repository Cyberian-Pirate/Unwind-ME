package com.unwind.launcher

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val STATS_PREFS = "times_table_lock"
private const val STATS_RECORDS = "stats_records"
private const val STATS_TOTAL_STARS = "stats_total_stars"
private const val STATS_BEST_SCORE = "stats_best_score"
private const val STATS_PASS_DAYS = "stats_pass_days"
private const val STATS_MAX_RECORDS = 500
private const val STATS_RETENTION_MS = 90L * 24 * 60 * 60 * 1000
private const val STATS_MIN_TRIES = 10

/** One finished question set, or one parent-PIN bypass (score -1). */
data class LockStatRecord(
    val ts: Long,
    val pkg: String,
    val label: String,
    val score: Int,
    val bypass: Boolean,
    // factor -> (attempts, correct); a 7 x 8 question counts for both.
    val factors: Map<Int, Pair<Int, Int>>,
    // subject -> (attempts, correct) for the Tahun 3 quiz mode.
    val subjects: Map<String, Pair<Int, Int>> = emptyMap(),
    val quizMode: String = "Sifir",
) {
    val passed: Boolean get() = !bypass && score >= 8
}

data class LockStatsSummary(
    val totalStars: Int,
    val starsToday: Int,
    val streakDays: Int,
    val bestScore: Int,
    val averageScore: Double,
    val nextMilestone: Int,
)

/**
 * Session statistics for the times-table lock. Records are written
 * once, when a question set finishes or a parent bypasses with the
 * PIN, so there is no service, thread or polling. Detail records are
 * kept for 90 days (capped); lifetime stars, best score and pass days
 * are kept as small aggregates so a child's stars never shrink when
 * old detail records age out. The parent PIN is never stored here.
 */
object LockStats {
    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(STATS_PREFS, Context.MODE_PRIVATE)

    private fun dayKey(ts: Long): String =
        SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(ts))

    @Synchronized
    fun records(ctx: Context): List<LockStatRecord> {
        val raw = prefs(ctx).getString(STATS_RECORDS, null) ?: return emptyList()
        val parsed = runCatching { parseRecords(JSONArray(raw)) }.getOrDefault(emptyList())
        val cutoff = System.currentTimeMillis() - STATS_RETENTION_MS
        return parsed.filter { it.ts >= cutoff }
            .sortedByDescending { it.ts }
            .take(STATS_MAX_RECORDS)
    }

    private fun parseRecords(arr: JSONArray): List<LockStatRecord> {
        val out = ArrayList<LockStatRecord>()
        for (i in 0 until minOf(arr.length(), STATS_MAX_RECORDS)) {
            val o = arr.optJSONObject(i) ?: continue
            val ts = o.optLong("ts", 0L)
            if (ts <= 0L) continue
            val bypass = o.optBoolean("bypass", false)
            val score = if (bypass) -1 else o.optInt("score", -1).coerceIn(0, 10)
            val factors = HashMap<Int, Pair<Int, Int>>()
            val f = o.optJSONObject("factors")
            if (f != null) {
                for (factor in 2..12) {
                    val pair = f.optJSONArray(factor.toString()) ?: continue
                    val attempts = pair.optInt(0, 0).coerceIn(0, 20)
                    val correct = pair.optInt(1, 0).coerceIn(0, attempts)
                    if (attempts > 0) factors[factor] = attempts to correct
                }
            }
            val subjects = HashMap<String, Pair<Int, Int>>()
            val sj = o.optJSONObject("subjects")
            if (sj != null) {
                for (name in QUIZ_SUBJECTS) {
                    val pair = sj.optJSONArray(name) ?: continue
                    val attempts = pair.optInt(0, 0).coerceIn(0, 10)
                    val correct = pair.optInt(1, 0).coerceIn(0, attempts)
                    if (attempts > 0) subjects[name] = attempts to correct
                }
            }
            out += LockStatRecord(
                ts = ts,
                pkg = o.optString("pkg").take(255),
                label = o.optString("label").take(60),
                score = score,
                bypass = bypass,
                factors = factors,
                subjects = subjects,
                quizMode = if (o.optString("quizMode") == "Random") "Random" else "Sifir",
            )
        }
        return out
    }

    private fun recordsJson(records: List<LockStatRecord>): JSONArray {
        val arr = JSONArray()
        for (r in records) {
            val factors = JSONObject()
            for ((factor, pair) in r.factors) {
                factors.put(factor.toString(), JSONArray().put(pair.first).put(pair.second))
            }
            val subjects = JSONObject()
            for ((name, pair) in r.subjects) {
                subjects.put(name, JSONArray().put(pair.first).put(pair.second))
            }
            arr.put(
                JSONObject()
                    .put("ts", r.ts)
                    .put("pkg", r.pkg)
                    .put("label", r.label)
                    .put("score", r.score)
                    .put("bypass", r.bypass)
                    .put("factors", factors)
                    .put("subjects", subjects)
                    .put("quizMode", r.quizMode),
            )
        }
        return arr
    }

    private fun passDays(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(STATS_PASS_DAYS, emptySet())?.toSet() ?: emptySet()

    /**
     * Records one finished set. Returns the summary the My stars
     * screen shows, already including this session.
     */
    @Synchronized
    fun recordSession(
        ctx: Context,
        pkg: String,
        label: String,
        results: List<Pair<TimesQuestion, Boolean>>,
    ): LockStatsSummary {
        val score = results.count { it.second }
        val factors = HashMap<Int, Pair<Int, Int>>()
        for ((q, right) in results) {
            for (factor in setOf(q.a, q.b)) {
                val (attempts, correct) = factors[factor] ?: (0 to 0)
                factors[factor] = (attempts + 1) to (correct + if (right) 1 else 0)
            }
        }
        val now = System.currentTimeMillis()
        val record = LockStatRecord(now, pkg, label, score, false, factors)
        val p = prefs(ctx)
        val edit = p.edit()
            .putString(STATS_RECORDS, recordsJson(listOf(record) + records(ctx)).toString())
        if (score >= 8) {
            // One star per correct answer in a passed set; stars are
            // never taken away for a failed set.
            edit.putInt(STATS_TOTAL_STARS, p.getInt(STATS_TOTAL_STARS, 0) + score)
            if (score > p.getInt(STATS_BEST_SCORE, 0)) {
                edit.putInt(STATS_BEST_SCORE, score)
            }
            val days = (passDays(ctx) + dayKey(now)).sorted().takeLast(400).toSet()
            edit.putStringSet(STATS_PASS_DAYS, days)
        }
        edit.apply()
        return summary(ctx)
    }

    /**
     * Records one finished Tahun 3 quiz set. Sifir questions inside the
     * set still feed the weakest-table stats; every question feeds its
     * subject. Stars and streak work exactly like a sifir set.
     */
    @Synchronized
    fun recordQuizSession(
        ctx: Context,
        pkg: String,
        label: String,
        results: List<Pair<QuizQuestion, Boolean>>,
    ): LockStatsSummary {
        val score = results.count { it.second }
        val factors = HashMap<Int, Pair<Int, Int>>()
        val subjects = HashMap<String, Pair<Int, Int>>()
        for ((q, right) in results) {
            val (sa, sc) = subjects[q.subject] ?: (0 to 0)
            subjects[q.subject] = (sa + 1) to (sc + if (right) 1 else 0)
            if (q.sifirA > 0 && q.sifirB > 0) {
                for (factor in setOf(q.sifirA, q.sifirB)) {
                    val (attempts, correct) = factors[factor] ?: (0 to 0)
                    factors[factor] = (attempts + 1) to (correct + if (right) 1 else 0)
                }
            }
        }
        val now = System.currentTimeMillis()
        val record = LockStatRecord(
            now, pkg, label, score, false, factors, subjects, "Random",
        )
        val p = prefs(ctx)
        val edit = p.edit()
            .putString(STATS_RECORDS, recordsJson(listOf(record) + records(ctx)).toString())
        if (score >= 8) {
            edit.putInt(STATS_TOTAL_STARS, p.getInt(STATS_TOTAL_STARS, 0) + score)
            if (score > p.getInt(STATS_BEST_SCORE, 0)) {
                edit.putInt(STATS_BEST_SCORE, score)
            }
            val days = (passDays(ctx) + dayKey(now)).sorted().takeLast(400).toSet()
            edit.putStringSet(STATS_PASS_DAYS, days)
        }
        edit.apply()
        return summary(ctx)
    }

    /** A parent PIN bypass is recorded apart; it earns no stars. */
    @Synchronized
    fun recordBypass(ctx: Context, pkg: String, label: String) {
        val record = LockStatRecord(
            System.currentTimeMillis(), pkg, label, -1, true, emptyMap(),
        )
        prefs(ctx).edit()
            .putString(STATS_RECORDS, recordsJson(listOf(record) + records(ctx)).toString())
            .apply()
    }

    fun summary(ctx: Context): LockStatsSummary {
        val all = records(ctx)
        val child = all.filter { !it.bypass }
        val today = dayKey(System.currentTimeMillis())
        val totalStars = prefs(ctx).getInt(STATS_TOTAL_STARS, 0)
        return LockStatsSummary(
            totalStars = totalStars,
            starsToday = child.filter { it.passed && dayKey(it.ts) == today }
                .sumOf { it.score },
            streakDays = streakDays(passDays(ctx)),
            bestScore = prefs(ctx).getInt(STATS_BEST_SCORE, 0),
            averageScore = if (child.isEmpty()) 0.0
            else child.sumOf { it.score }.toDouble() / child.size,
            nextMilestone = nextMilestone(totalStars),
        )
    }

    /**
     * Consecutive days with at least one child pass, ending today.
     * Before today's first pass the streak still counts through
     * yesterday, so it does not read as broken every morning.
     */
    private fun streakDays(days: Set<String>): Int {
        if (days.isEmpty()) return 0
        val cal = Calendar.getInstance()
        if (dayKey(cal.timeInMillis) !in days) cal.add(Calendar.DAY_OF_YEAR, -1)
        var streak = 0
        while (dayKey(cal.timeInMillis) in days) {
            streak++
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return streak
    }

    private fun nextMilestone(totalStars: Int): Int {
        var milestone = 50
        while (milestone <= totalStars) {
            milestone = when (milestone) {
                50 -> 100
                100 -> 150
                150 -> 250
                else -> milestone + 250
            }
        }
        return milestone
    }

    @Synchronized
    fun reset(ctx: Context) {
        prefs(ctx).edit()
            .remove(STATS_RECORDS)
            .remove(STATS_TOTAL_STARS)
            .remove(STATS_BEST_SCORE)
            .remove(STATS_PASS_DAYS)
            .apply()
    }

    /** Statistics travel in the family backup; the PIN never does. */
    fun exportJson(ctx: Context): JSONObject {
        val p = prefs(ctx)
        return JSONObject()
            .put("records", recordsJson(records(ctx)))
            .put("totalStars", p.getInt(STATS_TOTAL_STARS, 0))
            .put("bestScore", p.getInt(STATS_BEST_SCORE, 0))
            .put("passDays", JSONArray(passDays(ctx).sorted()))
    }

    /**
     * Validates statistics from a backup file. Returns null when the
     * backup has none (older backups), so restore leaves the current
     * stars alone instead of wiping them.
     */
    fun sanitize(json: JSONObject?): JSONObject? {
        if (json == null) return null
        val now = System.currentTimeMillis()
        val cutoff = now - STATS_RETENTION_MS
        val parsed = runCatching {
            parseRecords(json.optJSONArray("records") ?: JSONArray())
        }.getOrDefault(emptyList())
        val clean = parsed
            .filter { it.ts in cutoff..(now + 24 * 60 * 60 * 1000L) }
            .sortedByDescending { it.ts }
            .take(STATS_MAX_RECORDS)
        val dayFormat = Regex("^\\d{8}$")
        val days = ArrayList<String>()
        val daysJson = json.optJSONArray("passDays") ?: JSONArray()
        for (i in 0 until minOf(daysJson.length(), 400)) {
            val day = daysJson.optString(i)
            if (dayFormat.matches(day)) days += day
        }
        return JSONObject()
            .put("records", recordsJson(clean))
            .put("totalStars", json.optInt("totalStars", 0).coerceIn(0, 1_000_000))
            .put("bestScore", json.optInt("bestScore", 0).coerceIn(0, 10))
            .put("passDays", JSONArray(days.distinct().sorted().takeLast(400)))
    }

    @Synchronized
    fun restore(ctx: Context, json: JSONObject) {
        val clean = sanitize(json) ?: return
        prefs(ctx).edit()
            .putString(STATS_RECORDS, clean.getJSONArray("records").toString())
            .putInt(STATS_TOTAL_STARS, clean.optInt("totalStars", 0))
            .putInt(STATS_BEST_SCORE, clean.optInt("bestScore", 0))
            .putStringSet(
                STATS_PASS_DAYS,
                (0 until clean.getJSONArray("passDays").length())
                    .map { clean.getJSONArray("passDays").optString(it) }
                    .toSet(),
            )
            .apply()
    }
}

// ---------- Parent statistics (H1) ----------

@Composable
private fun StatCard(label: String, value: String, sub: String, modifier: Modifier) {
    GlassBox(
        modifier.height(86.dp),
        shape = RoundedCornerShape(16.dp),
        dim = 0.45f,
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(label, color = inkMuted(0.8f), fontSize = 12.sp, maxLines = 1)
            Text(
                value,
                color = inkFg(),
                fontSize = 27.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(sub, color = inkMuted(0.7f), fontSize = 11.sp, maxLines = 1)
        }
    }
}

private fun sessionWhen(ts: Long): String {
    val time = SimpleDateFormat("h:mm a", Locale.US).format(Date(ts)).lowercase(Locale.US)
    val cal = Calendar.getInstance()
    val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(cal.time)
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterday = SimpleDateFormat("yyyyMMdd", Locale.US).format(cal.time)
    val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(ts))
    return when (day) {
        today -> "Today · $time"
        yesterday -> "Yesterday · $time"
        else -> SimpleDateFormat("d MMM", Locale.US).format(Date(ts)) + " · $time"
    }
}

/**
 * Parent view, reached only after the parent PIN in Preferences.
 * Children never see this screen; they see My stars after passing.
 */
@Composable
fun LockStatsDialog(onDone: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ui = LocalUi.current
    var tick by remember { mutableIntStateOf(0) }
    var confirmReset by remember { androidx.compose.runtime.mutableStateOf(false) }
    val doneFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { doneFocus.requestFocus() }
    }
    LaunchedEffect(confirmReset) {
        if (confirmReset) {
            delay(150)
            runCatching { cancelFocus.requestFocus() }
        }
    }
    BackHandler {
        if (confirmReset) confirmReset = false else onDone()
    }

    val all = remember(tick) { LockStats.records(ctx) }
    val summary = remember(tick) { LockStats.summary(ctx) }
    val child = all.filter { !it.bypass }
    val now = System.currentTimeMillis()
    val todayKey = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))
    val todayCount = all.count {
        SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(it.ts)) == todayKey
    }
    val weekCount = all.count { it.ts >= now - 7L * 24 * 60 * 60 * 1000 }
    val passRate = if (child.isEmpty()) 0
    else (child.count { it.passed } * 100 + child.size / 2) / child.size
    // Weakest tables first, but only once a table has enough tries
    // for the percentage to mean anything.
    val weakest = remember(tick) {
        val totals = HashMap<Int, Pair<Int, Int>>()
        for (r in child) {
            for ((factor, pair) in r.factors) {
                val (attempts, correct) = totals[factor] ?: (0 to 0)
                totals[factor] = (attempts + pair.first) to (correct + pair.second)
            }
        }
        totals.entries
            .filter { it.value.first >= STATS_MIN_TRIES }
            .map { Triple(it.key, it.value.first, it.value.second) }
            .sortedBy { it.third.toDouble() / it.second }
            .take(2)
    }
    // Weakest Tahun 3 subjects from quiz-mode sessions.
    val weakestSubjects = remember(tick) {
        val totals = HashMap<String, Pair<Int, Int>>()
        for (r in child) {
            for ((name, pair) in r.subjects) {
                val (attempts, correct) = totals[name] ?: (0 to 0)
                totals[name] = (attempts + pair.first) to (correct + pair.second)
            }
        }
        totals.entries
            .filter { it.value.first >= 5 }
            .map { Triple(it.key, it.value.first, it.value.second) }
            .sortedBy { it.third.toDouble() / it.second }
            .take(2)
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.58f)),
        contentAlignment = Alignment.Center,
    ) {
        GlassColumn(
            Modifier.width(884.dp),
            shape = RoundedCornerShape(28.dp),
            dim = 0.78f,
            afterGlass = Modifier
                .background(
                    Color(0xFF0B120D).copy(
                        alpha = if (ui.settings.glass == GlassStyle.Liquid) 0.34f else 0.72f,
                    ),
                    RoundedCornerShape(28.dp),
                )
                .then(
                    if (ui.settings.glass == GlassStyle.Liquid) Modifier
                    else Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(28.dp)),
                ),
            padding = PaddingValues(horizontal = 30.dp, vertical = 22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Preferences  ›  Times-table lock",
                        color = inkMuted(0.75f),
                        fontSize = 12.sp,
                    )
                    Text(
                        "Statistics",
                        color = inkFg(),
                        fontSize = 30.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Parent view · PIN required, same as lock settings",
                        color = inkMuted(0.8f),
                        fontSize = 13.sp,
                    )
                }
                Box(
                    Modifier.size(46.dp).clip(CircleShape)
                        .background(inkAccent(ui.wp.accent).copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = inkAccent(ui.wp.accent),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Today", "$todayCount", "sessions", Modifier.weight(1f))
                StatCard("This week", "$weekCount", "sessions", Modifier.weight(1f))
                StatCard(
                    "Average score",
                    if (child.isEmpty()) "–" else String.format(Locale.US, "%.1f", summary.averageScore),
                    "out of 10",
                    Modifier.weight(1f),
                )
                StatCard(
                    "Pass rate",
                    if (child.isEmpty()) "–" else "$passRate%",
                    "8 or more correct",
                    Modifier.weight(1f),
                )
                StatCard(
                    "Streak",
                    if (summary.streakDays == 1) "1 day" else "${summary.streakDays} days",
                    "a pass every day",
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassBox(
                    Modifier.weight(1f).height(196.dp),
                    shape = RoundedCornerShape(16.dp),
                    dim = 0.45f,
                ) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Text(
                            "Needs more practice",
                            color = inkFg(),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Sifir paling lemah dan subjek paling lemah",
                            color = inkMuted(0.75f),
                            fontSize = 11.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        if (weakest.isEmpty() && weakestSubjects.isEmpty()) {
                            Text(
                                "Belum cukup percubaan. Sifir muncul selepas " +
                                    "$STATS_MIN_TRIES percubaan, subjek selepas 5.",
                                color = inkMuted(0.8f),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                            )
                        } else {
                            weakest.forEach { (factor, attempts, correct) ->
                                val pct = (correct * 100 + attempts / 2) / attempts
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 5.dp),
                                ) {
                                    Text(
                                        "× $factor",
                                        color = inkFg(),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.width(44.dp),
                                    )
                                    Box(
                                        Modifier.weight(1f).height(11.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(inkFg().copy(alpha = 0.14f)),
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth(pct / 100f)
                                                .height(11.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    if (pct < 70) Color(0xFFF2C14E)
                                                    else inkAccent(ui.wp.accent),
                                                ),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "$pct%",
                                        color = inkFg(),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "$attempts tries",
                                        color = inkMuted(0.7f),
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            weakestSubjects.forEach { (name, attempts, correct) ->
                                val pct = (correct * 100 + attempts / 2) / attempts
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 5.dp),
                                ) {
                                    Text(
                                        name,
                                        color = inkFg(),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(104.dp),
                                    )
                                    Box(
                                        Modifier.weight(1f).height(11.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(inkFg().copy(alpha = 0.14f)),
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth(pct / 100f)
                                                .height(11.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    if (pct < 70) Color(0xFFF2C14E)
                                                    else inkAccent(ui.wp.accent),
                                                ),
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        "$pct%",
                                        color = inkFg(),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "$attempts tries",
                                        color = inkMuted(0.7f),
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                GlassBox(
                    Modifier.weight(1.15f).height(196.dp),
                    shape = RoundedCornerShape(16.dp),
                    dim = 0.45f,
                ) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                        Text(
                            "Recent sessions",
                            color = inkFg(),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Child passes and parent bypasses, marked apart",
                            color = inkMuted(0.75f),
                            fontSize = 11.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (all.isEmpty()) {
                            Text(
                                "No sessions yet. They appear here after the " +
                                    "first locked app is opened.",
                                color = inkMuted(0.8f),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                            )
                        } else {
                            all.take(5).forEach { r ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(vertical = 4.dp),
                                ) {
                                    Text(
                                        sessionWhen(r.ts),
                                        color = inkMuted(0.85f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        modifier = Modifier.width(128.dp),
                                    )
                                    Text(
                                        r.label.ifBlank { r.pkg },
                                        color = inkFg(),
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        when {
                                            r.bypass -> "Parent PIN"
                                            else -> "${r.score} / 10"
                                        },
                                        color = if (r.bypass) Color(0xFFF2C14E) else inkFg(),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    val tag = when {
                                        r.bypass -> "Bypass"
                                        r.passed -> "Pass"
                                        else -> "Try again"
                                    }
                                    Box(
                                        Modifier.width(82.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                when {
                                                    r.bypass -> Color(0xFFF2C14E)
                                                    r.passed -> inkAccent(ui.wp.accent)
                                                    else -> inkFg().copy(alpha = 0.16f)
                                                },
                                            )
                                            .padding(vertical = 3.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            tag,
                                            color = if (r.bypass || r.passed) {
                                                Color(0xFF14200F)
                                            } else {
                                                inkFg()
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            if (confirmReset) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Reset all statistics? Stars, streak and session " +
                            "history will be cleared.",
                        color = inkFg(),
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    ActionCard("Cancel", Modifier.focusRequester(cancelFocus), 150.dp) {
                        confirmReset = false
                    }
                    Spacer(Modifier.width(12.dp))
                    ActionCard("Reset", Modifier, 150.dp) {
                        LockStats.reset(ctx)
                        tick++
                        confirmReset = false
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActionCard("Reset statistics", Modifier, 210.dp) { confirmReset = true }
                    ActionCard("Done", Modifier.focusRequester(doneFocus), 170.dp, onDone)
                }
            }
        }
    }
}
