package com.noop.fork

import android.content.Context
import com.noop.ai.ChatMsg
import com.noop.analytics.RecoveryScorer
import com.noop.data.DailyMetric
import com.noop.data.WorkoutRow
import com.noop.ui.WorkoutEditing
import com.noop.ui.aura.TrainingLog
import fitness.ai.AiGraph
import fitness.ai.AiRequest
import fitness.ai.AiResult
import fitness.ai.ui.messageRes
import fitness.daylog.UsualRange
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * FORK: the Coach on Gemma, in the on-device AI helper app (docs/DECISIONS.md, D-063; docs/FORK_CHANGES.md, FC-015).
 * No key, no account, no network: the question and the figures go to the helper over its signed-only service (D-044)
 * and the answer comes back.
 *
 * The model is small, so it gets a different prompt from the cloud providers'. Every comparison it might want is
 * already worked out here ("lower than usual", the averages, the days since the last workout), because it copies
 * figures well and does arithmetic badly. The whole prompt is kept short, because its window is short.
 */
object GemmaCoach {
    const val MODEL = "Gemma 4 E2B"

    /**
     * The longest data, conversation and question together, in characters. The model holds 4,096 tokens, of which the
     * helper keeps 1,024 for the answer and [SYSTEM] takes about 350; figures cost a token per digit, so two
     * characters a token is the safe count.
     */
    const val MAX_CHARS = 5_200

    /** Earlier turns sent with a question, and how much of each: enough for "tell me more about that". */
    const val HISTORY_TURNS = 2
    const val TURN_CHARS = 500
    const val QUESTION_CHARS = 1_200

    private const val TABLE_DAYS = 7
    private const val SESSIONS = 5

    /** A week within 5 % of the month is called the same: one beat of resting heart rate is not a change. */
    private const val SAME = 0.05
    private const val RULES =
        "How to answer:\n" +
            "- The first sentence answers the question itself, with the numbers it is about.\n" +
            "- Then, when it helps, a reason that DATA shows and one thing to do.\n" +
            "- 1 to 4 short sentences, then stop. When the user asks for a plan: 3 or 4 bullets.\n" +
            "- Do not repeat what the conversation already says, and leave out readings the question is not about.\n" +
            "- Use only numbers that are in DATA and copy them exactly. Never calculate or invent a number.\n" +
            "- DATA already says what is low, high, better or worse. Use those words and do not judge a number yourself.\n" +
            "- Speak to the user as \"you\" and never say the word DATA.\n" +
            "- If DATA does not hold the answer, say so.\n" +
            "- Simple Markdown: **bold** for the key numbers. No headings and no tables."

    const val SYSTEM =
        "You are a friendly recovery and fitness coach. The user asks a question, and DATA is their own body data from " +
            "the strap they wear.\n" + RULES + "\n" +
            "Good to know:\n" +
            "- Charge says how recovered the body is. Effort says how hard a day was for the heart.\n" +
            "- HRV drops with short sleep, hard training, alcohol, illness, travel or stress. Rest and regular sleep bring it back.\n" +
            "- A higher resting heart rate has the same causes. DATA does not show which cause it was, so ask the user about them.\n" +
            "- Light movement is fine on a low day. Hard training belongs on a high day.\n" +
            "You are not a doctor: do not diagnose, and suggest one for real health worries."

    const val NO_DATA = "DATA: none. The user has not let you read their data. Answer in general, use no numbers about them, and say they can turn on the Coach's access to their data in its settings."
    const val EMPTY_DATA = "DATA: none yet. No night or day has been recorded. Answer in general and use no numbers about the user."

    /** Said last, where a small model listens best. */
    const val REMINDER = "\n\n(Answer only this question, with its exact numbers in **bold**. Use bullets only when it asks for a plan.)"

    /** The user's own instructions when they wrote some, with the rules a small model needs after them. */
    fun system(custom: String): String = if (custom.isBlank()) SYSTEM else custom.trim() + "\n\n" + RULES

    /** The user's figures as short lines. [days] is the merged daily list and [workouts] the sessions the app shows. */
    fun data(days: List<DailyMetric>, workouts: List<WorkoutRow>, now: ZonedDateTime): String {
        val today = now.toLocalDate()
        val byDay = days.mapNotNull { d -> runCatching { LocalDate.parse(d.day) }.getOrNull()?.let { it to d } }.filter { !it.first.isAfter(today) }.sortedBy { it.first }
        val latest = byDay.lastOrNull() ?: return EMPTY_DATA
        val (date, d) = latest
        val map = byDay.toMap()
        val sb = StringBuilder("DATA\n")

        sb.append(if (date == today) "Today, ${dayName(date)}" else "The newest day, ${dayName(date)} (nothing for today yet)").append(":\n")
        fun line(m: Line) {
            val (read, text) = m.read to m.text
            val value = read(d) ?: return
            sb.append("- ${m.name}: ${text(value)}")
            // The range is given only outside it: shown a range, the model called a usual reading near its top high.
            if (m.compared) UsualRange.before(date, map.mapNotNull { (k, v) -> read(v)?.let { k to it } }.toMap())?.let { usual ->
                sb.append(
                    when {
                        value < usual.low -> ". This is lower than usual (usual is ${text(usual.low)} to ${text(usual.high)})"
                        value > usual.high -> ". This is higher than usual (usual is ${text(usual.low)} to ${text(usual.high)})"
                        else -> ". This is normal for the user"
                    },
                )
            }
            sb.append('\n')
        }
        d.recovery?.let { sb.append("- Advice for this charge: ${chargeAdvice(it)}\n") }
        METRICS.forEach(::line)
        // Still counting up, so it is given without a comparison that would call every morning low.
        d.strain?.let { sb.append("- Effort${if (date == today) " so far today" else ""}: ${one(it)}\n") }

        val before = byDay.filter { it.first < date }.takeLast(TABLE_DAYS).filter { ChronoUnit.DAYS.between(it.first, date) <= TABLE_DAYS }
        if (before.isNotEmpty()) {
            sb.append("The days before, newest first:\n")
            before.reversed().forEach { (day, m) ->
                val parts = METRICS.filter { it.inTable }.mapNotNull { x -> x.read(m)?.let { "${if (x.name == "HRV") x.name else x.name.lowercase(Locale.ROOT)} ${x.text(it)}" } } +
                    listOfNotNull(m.strain?.let { "effort ${one(it)}" })
                if (parts.isNotEmpty()) sb.append("- ${dayName(day)}: ${parts.joinToString(", ")}\n")
            }
        }

        // The windows and the HRV mean of Fitness insights (its Baselines), so both name the same week: seven days with
        // today in it, or the seven before today for Effort, which is still counting; and the 30 days before today.
        fun mean(ago: LongRange, m: Line): Double? {
            val values = byDay.filter { ChronoUnit.DAYS.between(it.first, today) in ago }.mapNotNull { m.read(it.second) }
            if (values.isEmpty()) return null
            return if (m.name == "HRV" && values.all { it > 0 }) exp(values.map { ln(it) }.average()) else values.average()
        }
        val averages = (METRICS.filter { it.inTable } + EFFORT).mapNotNull { m ->
            val week = mean(if (m === EFFORT) 1L..7L else 0L..6L, m) ?: return@mapNotNull null
            val month = mean(1L..30L, m) ?: return@mapNotNull null
            val change = when {
                abs(week - month) < SAME * month -> "about the same"
                week > month -> "higher" + m.higherIsBetter.let { if (it == null) "" else if (it) ", which is better" else ", which is worse" }
                else -> "lower" + m.higherIsBetter.let { if (it == null) "" else if (it) ", which is worse" else ", which is better" }
            }
            "- ${m.name}: ${m.text(week)} this week against ${m.text(month)} this month: $change\n"
        }
        if (averages.isNotEmpty()) sb.append("The average of the last 7 days against the last 30:\n").append(averages.joinToString(""))

        sb.append(training(workouts, now))
        return sb.toString().trim()
    }

    private fun training(workouts: List<WorkoutRow>, now: ZonedDateTime): String {
        val rows = workouts.map { TrainingLog.dayOf(it, now.zone) to it }.sortedByDescending { it.second.startTs }
        if (rows.isEmpty()) return "Workouts: none recorded.\n"
        fun ago(day: LocalDate) = ChronoUnit.DAYS.between(day, now.toLocalDate())
        fun total(span: Int) = rows.filter { ago(it.first) < span }.map { it.second }.let { if (it.isEmpty()) "none" else "${it.size}, ${TrainingLog.minutes(it)} minutes in all" }
        val last = ago(rows.first().first)
        val sb = StringBuilder("Last workout: ").append(when { last <= 0L -> "today"; last == 1L -> "yesterday"; else -> "$last days ago" }).append('\n')
        sb.append("Workouts in the last 7 days: ${total(7)}\nWorkouts in the last 30 days: ${total(30)}\nThe newest workouts:\n")
        rows.take(SESSIONS).forEach { (day, w) ->
            val parts = listOfNotNull(
                WorkoutEditing.displaySport(w.sport), TrainingLog.lengthText(w), w.strain?.let { "effort ${one(it)}" }, w.avgHr?.let { "average heart rate $it" },
            )
            sb.append("- ${dayName(day)}: ${parts.joinToString(", ")}\n")
        }
        return sb.toString()
    }

    /** One text from the data, the last few turns and the question; the oldest turns go first when it gets too long. */
    fun prompt(history: List<ChatMsg>, data: String): String {
        val question = history.last().text.trim().take(QUESTION_CHARS)
        val earlier = history.dropLast(1).filter { it.text.isNotBlank() }.takeLast(HISTORY_TURNS)
            .map { (if (it.role == "user") "User: " else "Coach: ") + it.text.trim().let { t -> if (t.length > TURN_CHARS) t.take(TURN_CHARS) + "…" else t } }
        val end = "\n\nQuestion: $question$REMINDER"
        val room = MAX_CHARS - end.length
        var turns = earlier
        fun talk() = if (turns.isEmpty()) "" else "\n\nThe conversation so far:\n" + turns.joinToString("\n")
        while (turns.isNotEmpty() && data.length + talk().length > room) turns = turns.drop(1)
        return data.take(room.coerceAtLeast(0)) + talk() + end
    }

    /** Asks the helper. Throws with a sentence for the user when there is no answer, as the cloud providers do. */
    suspend fun answer(ctx: Context, system: String, prompt: String): String =
        when (val reply = AiGraph.helper(ctx).run(AiRequest(system, prompt))) {
            is AiResult.Ok -> reply.value.trim()
            is AiResult.Failed -> throw Exception(ctx.getString(reply.failure.messageRes()))
        }

    private class Line(
        val name: String,
        val inTable: Boolean,
        val read: (DailyMetric) -> Double?,
        val compared: Boolean = true,
        val higherIsBetter: Boolean? = true,
        val text: (Double) -> String,
    )

    private val METRICS = listOf(
        Line("Charge", true, { it.recovery }) { "${it.roundToInt()} %" },
        Line("Sleep", true, { it.totalSleepMin }) { hours(it) },
        Line("HRV", true, { it.avgHrv }) { "${it.roundToInt()} ms" },
        Line("Resting heart rate", true, { it.restingHr?.toDouble() }, higherIsBetter = false) { "${it.roundToInt()} bpm" },
        Line("Deep sleep", false, { it.deepMin }) { hours(it) },
        Line("REM sleep", false, { it.remMin }) { hours(it) },
        // Not compared: an imported history and the strap measure it about 2 a minute apart, so "usual" would be the import's.
        Line("Breathing rate", false, { it.respRateBpm }, compared = false) { "${one(it)} a minute" },
    )
    private val EFFORT = Line("Effort of a whole day", false, { it.strain }, higherIsBetter = null) { one(it) }

    /** NOOP's own bands on the unrounded score, so 33.6, shown as 34 %, is low here as it is in the Coach's suggestions. */
    private fun chargeAdvice(charge: Double): String = when {
        charge >= RecoveryScorer.bandYellowMax -> "it is high, so this is a good day to train hard"
        charge >= RecoveryScorer.bandRedMax -> "it is in the middle, so train but keep it controlled"
        else -> "it is low, so rest or move very easily"
    }

    private fun dayName(day: LocalDate): String = day.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
    private fun one(v: Double): String = String.format(Locale.US, "%.1f", v)
    private fun hours(minutes: Double): String = minutes.roundToInt().let { "${it / 60}h ${it % 60}m" }
}
