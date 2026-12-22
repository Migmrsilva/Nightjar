package fitness.insights.ui

import fitness.insights.engine.Cause
import fitness.insights.engine.CauseKind
import fitness.insights.engine.Effect
import fitness.insights.engine.Outcome
import kotlin.math.abs
import kotlin.math.exp

/** When an outcome falls, from the cause's day: the screen and the weekly text word each the same way. */
enum class EffectTiming { THAT_DAY, NEXT_DAY, TWO_DAYS, THAT_MORNING, NEXT_MORNING, TWO_MORNINGS, NIGHT_BEFORE, THAT_NIGHT, NEXT_NIGHT, NIGHT_LATER, TWO_NIGHTS_LATER }

/** The unit an effect is shown in. */
enum class EffectUnit { POINTS, PERCENT, BPM, MOOD_POINTS }

/**
 * An effect as shown (D-052): its size and 90 % range as positive amounts in the outcome's own units, and
 * whether the outcome is higher or lower. HRV is fitted on ln RMSSD, so it is shown as a percentage.
 */
data class EffectSize(val size: Double, val low: Double, val high: Double, val higher: Boolean, val unit: EffectUnit, val decimals: Int)

/** The one funnel from an [Effect] to what is shown, so the screen and the weekly text cannot disagree. Pure. */
object EffectWords {
    fun size(effect: Effect): EffectSize = size(effect.outcome, effect.estimate, effect.low, effect.high)

    /** The same for any difference in [outcome]'s fitted units: an experiment's result reads the same way. */
    fun size(outcome: Outcome, estimate: Double, low: Double, high: Double): EffectSize {
        val unit = when (outcome) {
            Outcome.RECOVERY, Outcome.SLEEP_EFFICIENCY -> EffectUnit.POINTS
            Outcome.HRV -> EffectUnit.PERCENT
            Outcome.RESTING_HR -> EffectUnit.BPM
            Outcome.MOOD -> EffectUnit.MOOD_POINTS
        }
        fun shown(v: Double) = if (unit == EffectUnit.PERCENT) (exp(v) - 1) * 100 else v
        val shownEstimate = shown(estimate)
        val ends = listOf(abs(shown(low)), abs(shown(high))).sorted()
        val size = abs(shownEstimate)
        val decimals = when {
            unit == EffectUnit.MOOD_POINTS -> if (size < 0.1) 2 else 1
            size < 2 -> 1
            else -> 0
        }
        return EffectSize(size, ends[0], ends[1], shownEstimate > 0, unit, decimals)
    }

    /** Strap figures on a date are for the night ending that morning; journal, food and training are for the day. */
    fun timing(effect: Effect): EffectTiming = timing(effect.cause.kind, effect.outcome, effect.lag)

    /** [cause] null is a day's behaviour, as in an experiment. */
    fun timing(cause: CauseKind?, outcome: Outcome, lag: Int): EffectTiming = when {
        outcome == Outcome.MOOD -> listOf(EffectTiming.THAT_DAY, EffectTiming.NEXT_DAY, EffectTiming.TWO_DAYS)[lag]
        // Sleep is the night ending the cause's morning, so the next strap date is a night later.
        cause == CauseKind.SLEEP -> if (lag <= 1) EffectTiming.NIGHT_LATER else EffectTiming.TWO_NIGHTS_LATER
        outcome == Outcome.SLEEP_EFFICIENCY -> listOf(EffectTiming.NIGHT_BEFORE, EffectTiming.THAT_NIGHT, EffectTiming.NEXT_NIGHT)[lag]
        else -> listOf(EffectTiming.THAT_MORNING, EffectTiming.NEXT_MORNING, EffectTiming.TWO_MORNINGS)[lag]
    }

    /** English words for the weekly text (D-046), which a model reads whatever the phone's language. */
    fun english(effect: Effect, number: (Double, Int) -> String): String {
        val s = size(effect)
        val amount = number(s.size, s.decimals)
        val unit = when (s.unit) {
            EffectUnit.POINTS, EffectUnit.MOOD_POINTS -> if (amount == "1") " point" else " points"
            EffectUnit.PERCENT -> "%"
            EffectUnit.BPM -> " bpm"
        }
        val outcome = when (effect.outcome) {
            Outcome.RECOVERY -> "recovery"
            Outcome.HRV -> "HRV"
            Outcome.RESTING_HR -> "resting heart rate"
            Outcome.SLEEP_EFFICIENCY -> "sleep efficiency"
            Outcome.MOOD -> "mood (1 to 5)"
        }
        val subject = when (effect.cause.kind) {
            CauseKind.JOURNAL -> "A yes"
            CauseKind.MOOD -> "A mood one point higher"
            CauseKind.PROTEIN -> "Each extra 20 g of protein"
            CauseKind.CALORIES -> "Each extra 250 kcal"
            CauseKind.LAST_MEAL -> "A last meal an hour later"
            CauseKind.SESSION_LOAD -> "Each extra 100 of session load"
            CauseKind.HARD_SETS -> "Each 5 more hard sets"
            CauseKind.LOAD_RATIO -> "A load ratio 0.1 higher"
            CauseKind.STRAIN -> "Each extra point of strain"
            CauseKind.SLEEP -> "Each extra hour of sleep"
        }
        val timing = when (timing(effect)) {
            EffectTiming.THAT_DAY -> "that day"
            EffectTiming.NEXT_DAY -> "the next day"
            EffectTiming.TWO_DAYS -> "two days later"
            EffectTiming.THAT_MORNING -> "that morning"
            EffectTiming.NEXT_MORNING -> "the next morning"
            EffectTiming.TWO_MORNINGS -> "two mornings later"
            EffectTiming.NIGHT_BEFORE -> "the night before"
            EffectTiming.THAT_NIGHT -> "that night"
            EffectTiming.NEXT_NIGHT -> "the night after"
            EffectTiming.NIGHT_LATER -> "a night later"
            EffectTiming.TWO_NIGHTS_LATER -> "two nights later"
        }
        val direction = if (s.higher) "higher" else "lower"
        return "$subject is linked with $outcome $amount$unit $direction $timing " +
            "(90% range ${number(s.low, s.decimals)} to ${number(s.high, s.decimals)})"
    }

    /** The cause's English name for the weekly text; a journal question keeps its own wording. */
    fun englishCause(cause: Cause): String = when (cause.kind) {
        CauseKind.JOURNAL -> "Journal: \"${cause.question ?: cause.journalKey.orEmpty()}\""
        CauseKind.MOOD -> "Mood"
        CauseKind.PROTEIN -> "Protein"
        CauseKind.CALORIES -> "Calories"
        CauseKind.LAST_MEAL -> "Last meal time"
        CauseKind.SESSION_LOAD -> "Session load (effort times minutes)"
        CauseKind.HARD_SETS -> "Hard sets"
        CauseKind.LOAD_RATIO -> "Load ratio (7 against 28 days)"
        CauseKind.STRAIN -> "Day strain"
        CauseKind.SLEEP -> "Sleep (the night before)"
    }
}
