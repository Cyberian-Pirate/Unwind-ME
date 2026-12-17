package com.unwind.launcher

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import org.json.JSONArray
import kotlin.random.Random

/** Subjects in the Tahun 3 quiz, in settings order. Sifir joins them. */
val QUIZ_SUBJECTS = listOf(
    "Sifir",
    "Bahasa Melayu",
    "Bahasa Inggeris",
    "Sains",
    "Matematik",
    "Pendidikan Islam",
    "Bahasa Arab",
    "Jawi",
)

data class QuizQuestion(
    val subject: String,
    val prompt: String,
    val choices: List<String>,
    val correctIndex: Int,
    // Set only for sifir questions, so weakest-table stats still work.
    val sifirA: Int = 0,
    val sifirB: Int = 0,
)

/**
 * Bundled Noto Naskh Arabic (OFL) so Jawi and Bahasa Arab render the
 * same on every TV, whatever fonts the firmware ships.
 */
val ArabicFontFamily = FontFamily(Font(R.font.inter_arabic))

fun String.hasArabicScript(): Boolean = any { it in '؀'..'ۿ' }

private val bankBySubject: Map<String, List<QuizQuestion>> by lazy {
    val out = HashMap<String, MutableList<QuizQuestion>>()
    runCatching {
        val arr = JSONArray(QUIZ_BANK_JSON)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val subject = o.optString("subject")
            val prompt = o.optString("q")
            val choicesJson = o.optJSONArray("choices") ?: continue
            val choices = (0 until choicesJson.length()).map { choicesJson.optString(it) }
            val answer = o.optInt("answer", -1)
            if (subject !in QUIZ_SUBJECTS || prompt.isBlank() ||
                choices.size != 4 || choices.any { it.isBlank() } ||
                choices.distinct().size != 4 || answer !in 0..3
            ) {
                continue
            }
            out.getOrPut(subject) { ArrayList() } +=
                QuizQuestion(subject, prompt, choices, answer)
        }
    }
    out
}

private fun sifirMcq(random: Random): QuizQuestion {
    val a = random.nextInt(2, 13)
    val b = random.nextInt(2, 13)
    val answer = a * b
    val wrong = LinkedHashSet<Int>()
    val candidates = listOf(
        answer + a, answer - a, answer + b, answer - b,
        answer + 10, answer - 10, answer + 1, answer - 1,
        (a + 1) * b, a * (b + 1),
    ).shuffled(random)
    for (c in candidates) {
        if (c > 0 && c != answer) wrong += c
        if (wrong.size == 3) break
    }
    val choices = (wrong.map { it.toString() } + answer.toString()).shuffled(random)
    return QuizQuestion(
        subject = "Sifir",
        prompt = "$a × $b = ?",
        choices = choices,
        correctIndex = choices.indexOf(answer.toString()),
        sifirA = a,
        sifirB = b,
    )
}

private fun shuffledChoices(q: QuizQuestion, random: Random): QuizQuestion {
    val order = q.choices.indices.shuffled(random)
    return q.copy(
        choices = order.map { q.choices[it] },
        correctIndex = order.indexOf(q.correctIndex),
    )
}

/**
 * One set of 10: one question from each Tahun 3 subject, one extra
 * subject question, and two sifir questions, all shuffled together.
 * The bank is offline text in the APK; nothing is fetched.
 */
fun newQuizQuestions(random: Random = Random.Default): List<QuizQuestion> {
    val bank = bankBySubject
    val subjects = QUIZ_SUBJECTS.drop(1)
    val picked = ArrayList<QuizQuestion>()
    val usedPrompts = HashSet<String>()
    fun pick(subject: String) {
        val pool = bank[subject].orEmpty().filter { it.prompt !in usedPrompts }
        if (pool.isEmpty()) return
        val q = pool.random(random)
        usedPrompts += q.prompt
        picked += shuffledChoices(q, random)
    }
    for (subject in subjects.shuffled(random)) pick(subject)
    pick(subjects.random(random))
    val sifirSeen = HashSet<String>()
    while (picked.count { it.subject == "Sifir" } < 2) {
        val q = sifirMcq(random)
        val key = "${minOf(q.sifirA, q.sifirB)}x${maxOf(q.sifirA, q.sifirB)}"
        if (sifirSeen.add(key)) picked += q
    }
    // Bank trouble must never lock a child out of the set: top up with
    // sifir questions so the set is always 10.
    while (picked.size < 10) picked += sifirMcq(random)
    return picked.take(10).shuffled(random)
}
