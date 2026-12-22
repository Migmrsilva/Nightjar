package fitness.insights.ui

import android.content.Context
import fitness.insights.R
import fitness.insights.engine.Cause
import fitness.insights.engine.CauseKind
import fitness.insights.engine.Confidence
import fitness.insights.engine.Direction
import fitness.insights.engine.Effect
import fitness.insights.engine.ExperimentQuestion
import fitness.insights.engine.ExperimentResult
import fitness.insights.engine.Experiments
import fitness.insights.engine.Flag
import fitness.insights.engine.FlagKind
import fitness.insights.engine.Metric
import fitness.insights.engine.Outcome
import fitness.insights.engine.Record
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/** Number formatting for the insights, in the user's locale. Pure, so it is tested without Android. */
object InsightsFormat {
    fun number(value: Double, decimals: Int, locale: Locale, signed: Boolean = false): String {
        val format = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }
        val text = format.format(value)
        return if (signed && value > 0 && format.format(0.0) != text) "+$text" else text
    }

    /** Decimals each metric is shown with: whole numbers where a tenth would only be noise. */
    fun decimals(metric: Metric): Int = when (metric) {
        Metric.SLEEP_HOURS, Metric.DEEP_SLEEP_HOURS, Metric.REM_SLEEP_HOURS,
        Metric.RESP_RATE, Metric.SPO2, Metric.SKIN_TEMP_DEV, Metric.STRAIN -> 1
        Metric.RECOVERY, Metric.HRV, Metric.RESTING_HR, Metric.SLEEP_EFFICIENCY, Metric.STEPS,
        Metric.CALORIES, Metric.PROTEIN -> 0
        Metric.WEIGHT -> 1
    }
}

/**
 * The words for flags and effects, shared by the insights screen and the daily notification so the two say the
 * same thing.
 */
object InsightsText {
    private fun locale(context: Context): Locale = context.resources.configuration.locales[0] ?: Locale.getDefault()

    fun metric(context: Context, metric: Metric, value: Double, signed: Boolean = false): String {
        val n = InsightsFormat.number(value, InsightsFormat.decimals(metric), locale(context), signed || metric == Metric.SKIN_TEMP_DEV)
        return when (metric) {
            Metric.RECOVERY, Metric.SLEEP_EFFICIENCY, Metric.SPO2 -> context.getString(R.string.insights_v_percent, n)
            Metric.HRV -> context.getString(R.string.insights_v_ms, n)
            Metric.RESTING_HR -> context.getString(R.string.insights_v_bpm, n)
            Metric.SLEEP_HOURS, Metric.DEEP_SLEEP_HOURS, Metric.REM_SLEEP_HOURS -> context.getString(R.string.insights_v_hours, n)
            Metric.RESP_RATE -> context.getString(R.string.insights_v_per_min, n)
            Metric.SKIN_TEMP_DEV -> context.getString(R.string.insights_v_celsius, n)
            Metric.STRAIN, Metric.STEPS -> n
            Metric.CALORIES -> context.getString(R.string.insights_v_kcal, n)
            Metric.PROTEIN -> context.getString(R.string.insights_v_grams, n)
            Metric.WEIGHT -> context.getString(R.string.insights_v_kg, n)
        }
    }

    fun metricLabel(context: Context, metric: Metric): String = context.getString(
        when (metric) {
            Metric.RECOVERY -> R.string.insights_m_recovery
            Metric.HRV -> R.string.insights_m_hrv
            Metric.RESTING_HR -> R.string.insights_m_resting_hr
            Metric.SLEEP_HOURS -> R.string.insights_m_sleep
            Metric.DEEP_SLEEP_HOURS -> R.string.insights_m_deep
            Metric.REM_SLEEP_HOURS -> R.string.insights_m_rem
            Metric.SLEEP_EFFICIENCY -> R.string.insights_m_efficiency
            Metric.RESP_RATE -> R.string.insights_m_resp
            Metric.SPO2 -> R.string.insights_m_spo2
            Metric.SKIN_TEMP_DEV -> R.string.insights_m_skin_temp
            Metric.STRAIN -> R.string.insights_m_strain
            Metric.STEPS -> R.string.insights_m_steps
            Metric.CALORIES -> R.string.insights_m_calories
            Metric.PROTEIN -> R.string.insights_m_protein
            Metric.WEIGHT -> R.string.insights_m_weight
        },
    )

    fun flagTitle(context: Context, flag: Flag): String = when (flag.kind) {
        FlagKind.RED_STREAK -> context.getString(R.string.insights_flag_red_title, flag.days ?: 0)
        FlagKind.SHORT_SLEEP -> context.getString(R.string.insights_flag_sleep_title)
        FlagKind.RESP_RATE_UP -> context.getString(R.string.insights_flag_resp_title)
        FlagKind.RESTING_HR_UP -> context.getString(R.string.insights_flag_rhr_title)
        FlagKind.HRV_DOWN -> context.getString(R.string.insights_flag_hrv_title)
        FlagKind.PROTEIN_LOW -> context.getString(R.string.insights_flag_protein_title, flag.days ?: 0)
        FlagKind.WEIGHT_DRIFT -> context.getString(
            if ((flag.value ?: 0.0) >= (flag.reference ?: 0.0)) R.string.insights_flag_weight_up_title else R.string.insights_flag_weight_down_title,
        )
    }

    fun flagBody(context: Context, flag: Flag): String {
        fun v(metric: Metric, value: Double?) = value?.let { metric(context, metric, it) }.orEmpty()
        return when (flag.kind) {
            FlagKind.RED_STREAK -> context.getString(R.string.insights_flag_red_body)
            FlagKind.SHORT_SLEEP -> context.getString(
                R.string.insights_flag_sleep_body,
                v(Metric.SLEEP_HOURS, flag.value),
                v(Metric.SLEEP_HOURS, flag.reference),
            )
            FlagKind.RESP_RATE_UP -> context.getString(
                R.string.insights_flag_resp_body,
                v(Metric.RESP_RATE, flag.value),
                v(Metric.RESP_RATE, flag.reference),
            )
            FlagKind.RESTING_HR_UP -> context.getString(
                R.string.insights_flag_rhr_body,
                v(Metric.RESTING_HR, flag.value),
                v(Metric.RESTING_HR, flag.reference),
            )
            FlagKind.HRV_DOWN -> context.getString(
                R.string.insights_flag_hrv_body,
                v(Metric.HRV, flag.value),
                v(Metric.HRV, flag.reference),
            )
            FlagKind.PROTEIN_LOW -> context.getString(
                R.string.insights_flag_protein_body,
                v(Metric.PROTEIN, flag.value),
                v(Metric.PROTEIN, flag.reference),
            )
            FlagKind.WEIGHT_DRIFT -> context.getString(
                R.string.insights_flag_weight_body,
                v(Metric.WEIGHT, flag.reference),
                v(Metric.WEIGHT, flag.value),
                flag.days ?: 14,
            )
        }
    }

    /** The cause's name: a journal question in its own latest wording (D-052). */
    fun causeName(context: Context, cause: Cause): String = when (cause.kind) {
        CauseKind.JOURNAL -> cause.question ?: cause.journalKey.orEmpty()
        CauseKind.MOOD -> context.getString(R.string.insights_cause_mood)
        CauseKind.PROTEIN -> context.getString(R.string.insights_cause_protein)
        CauseKind.CALORIES -> context.getString(R.string.insights_cause_calories)
        CauseKind.LAST_MEAL -> context.getString(R.string.insights_cause_last_meal)
        CauseKind.SESSION_LOAD -> context.getString(R.string.insights_cause_session_load)
        CauseKind.HARD_SETS -> context.getString(R.string.insights_cause_hard_sets)
        CauseKind.LOAD_RATIO -> context.getString(R.string.insights_cause_load_ratio)
        CauseKind.STRAIN -> context.getString(R.string.insights_cause_strain)
        CauseKind.SLEEP -> context.getString(R.string.insights_cause_sleep)
    }

    /** "A yes is linked with recovery 9 points lower the next morning (range 5 to 13)." */
    fun effect(context: Context, effect: Effect): String {
        val s = EffectWords.size(effect)
        val locale = locale(context)
        return context.getString(
            R.string.insights_effect_line,
            effectSubject(context, effect), outcomeName(context, effect.outcome), amount(context, s), direction(context, s), timing(context, EffectWords.timing(effect)),
            InsightsFormat.number(s.low, s.decimals, locale), InsightsFormat.number(s.high, s.decimals, locale),
        )
    }

    /** What the amount is per: "A yes", "Each extra hour of sleep". */
    fun effectSubject(context: Context, effect: Effect): String = context.getString(
        when (effect.cause.kind) {
            CauseKind.JOURNAL -> R.string.insights_effect_yes
            CauseKind.MOOD -> R.string.insights_effect_step_mood
            CauseKind.PROTEIN -> R.string.insights_effect_step_protein
            CauseKind.CALORIES -> R.string.insights_effect_step_calories
            CauseKind.LAST_MEAL -> R.string.insights_effect_step_last_meal
            CauseKind.SESSION_LOAD -> R.string.insights_effect_step_session_load
            CauseKind.HARD_SETS -> R.string.insights_effect_step_hard_sets
            CauseKind.LOAD_RATIO -> R.string.insights_effect_step_load_ratio
            CauseKind.STRAIN -> R.string.insights_effect_step_strain
            CauseKind.SLEEP -> R.string.insights_effect_step_sleep
        },
    )

    /** "−9 points", from the same [EffectWords.size] as the sentence. */
    fun effectAmount(context: Context, effect: Effect): String =
        EffectWords.size(effect).let { (if (it.higher) "+" else "−") + amount(context, it) }

    /** "Recovery, the next morning". */
    fun effectWhere(context: Context, effect: Effect): String = context.getString(
        R.string.insights_effect_where,
        outcomeName(context, effect.outcome).replaceFirstChar { it.uppercase() }, timing(context, EffectWords.timing(effect)),
    )

    /** What to do about a flag, without the figures the card already draws. */
    fun flagAdvice(context: Context, flag: Flag): String = context.getString(
        when (flag.kind) {
            FlagKind.RED_STREAK -> R.string.insights_flag_red_body
            FlagKind.SHORT_SLEEP -> R.string.insights_advice_sleep
            FlagKind.RESP_RATE_UP -> R.string.insights_advice_resp
            FlagKind.RESTING_HR_UP -> R.string.insights_advice_rhr
            FlagKind.HRV_DOWN -> R.string.insights_advice_hrv
            FlagKind.PROTEIN_LOW -> R.string.insights_advice_protein
            FlagKind.WEIGHT_DRIFT -> R.string.insights_advice_weight
        },
    )

    /** "Doing it against your usual: sleep efficiency 2 points higher that night (range 0.4 to 3.8)." */
    fun experimentResult(context: Context, result: ExperimentResult): String {
        val e = result.experiment
        val s = EffectWords.size(e.outcome, result.difference!!, result.low!!, result.high!!)
        val locale = locale(context)
        return context.getString(
            R.string.insights_experiment_result,
            outcomeName(context, e.outcome), amount(context, s), direction(context, s),
            timing(context, EffectWords.timing(null, e.outcome, Experiments.lag(e.outcome).toInt())),
            InsightsFormat.number(s.low, s.decimals, locale), InsightsFormat.number(s.high, s.decimals, locale),
        )
    }

    fun outcomeName(context: Context, outcome: Outcome): String = context.getString(
        when (outcome) {
            Outcome.RECOVERY -> R.string.insights_outcome_recovery
            Outcome.HRV -> R.string.insights_outcome_hrv
            Outcome.RESTING_HR -> R.string.insights_outcome_resting_hr
            Outcome.SLEEP_EFFICIENCY -> R.string.insights_outcome_sleep_efficiency
            Outcome.MOOD -> R.string.insights_outcome_mood
        },
    )

    private fun amount(context: Context, s: EffectSize): String {
        val locale = locale(context)
        val amount = InsightsFormat.number(s.size, s.decimals, locale)
        return when (s.unit) {
            EffectUnit.POINTS, EffectUnit.MOOD_POINTS -> context.getString(
                if (amount == InsightsFormat.number(1.0, s.decimals, locale) && s.decimals == 0) R.string.insights_effect_point else R.string.insights_effect_points,
                amount,
            )
            EffectUnit.PERCENT -> context.getString(R.string.insights_effect_percent, amount)
            EffectUnit.BPM -> context.getString(R.string.insights_effect_bpm, amount)
        }
    }

    private fun direction(context: Context, s: EffectSize): String =
        context.getString(if (s.higher) R.string.insights_effect_higher else R.string.insights_effect_lower)

    private fun timing(context: Context, timing: EffectTiming): String = context.getString(
        when (timing) {
            EffectTiming.THAT_DAY -> R.string.insights_when_that_day
            EffectTiming.NEXT_DAY -> R.string.insights_when_next_day
            EffectTiming.TWO_DAYS -> R.string.insights_when_two_days
            EffectTiming.THAT_MORNING -> R.string.insights_when_that_morning
            EffectTiming.NEXT_MORNING -> R.string.insights_when_next_morning
            EffectTiming.TWO_MORNINGS -> R.string.insights_when_two_mornings
            EffectTiming.NIGHT_BEFORE -> R.string.insights_when_night_before
            EffectTiming.THAT_NIGHT -> R.string.insights_when_that_night
            EffectTiming.NEXT_NIGHT -> R.string.insights_when_next_night
            EffectTiming.NIGHT_LATER -> R.string.insights_when_night_later
            EffectTiming.TWO_NIGHTS_LATER -> R.string.insights_when_two_nights_later
        },
    )

    /** "followed by a below-normal recovery on 7 of 9 days (usually 3 in 10)": the record the spec asks for. */
    fun record(
        context: Context,
        record: Record,
        outcome: Outcome = Outcome.RECOVERY,
        direction: Direction = Direction.BELOW,
        sentence: Int = R.string.insights_record_line,
    ): String {
        val side = context.getString(
            if (direction == Direction.BELOW) R.string.insights_record_below else R.string.insights_record_above,
            outcomeName(context, outcome),
        )
        val usually = ((record.baseRate ?: 0.0) * 10).roundToInt()
        return context.getString(sentence, side, record.followed, record.flagged, usually)
    }

    fun flagKindName(context: Context, kind: FlagKind): String = context.getString(
        when (kind) {
            FlagKind.RED_STREAK -> R.string.insights_flag_kind_red
            FlagKind.SHORT_SLEEP -> R.string.insights_flag_kind_sleep
            FlagKind.RESP_RATE_UP -> R.string.insights_flag_kind_resp
            FlagKind.RESTING_HR_UP -> R.string.insights_flag_kind_rhr
            FlagKind.HRV_DOWN -> R.string.insights_flag_kind_hrv
            FlagKind.PROTEIN_LOW -> R.string.insights_flag_kind_protein
            FlagKind.WEIGHT_DRIFT -> R.string.insights_flag_kind_weight
        },
    )

    fun experimentQuestion(context: Context, question: ExperimentQuestion): String = context.getString(
        when (question) {
            ExperimentQuestion.LAST_MEAL_BY_20 -> R.string.insights_experiment_q_last_meal
            ExperimentQuestion.NO_CAFFEINE_AFTER_14 -> R.string.insights_experiment_q_caffeine
            ExperimentQuestion.NO_ALCOHOL -> R.string.insights_experiment_q_alcohol
            ExperimentQuestion.IN_BED_BY_23 -> R.string.insights_experiment_q_bed
            ExperimentQuestion.NO_SCREENS_LAST_HOUR -> R.string.insights_experiment_q_screens
        },
    )

    /** "High confidence · 214 days", with the yes and no days for a question. */
    fun effectBasis(context: Context, effect: Effect): String {
        val confidence = context.getString(
            when (effect.confidence) {
                Confidence.HIGH -> R.string.insights_effect_high
                Confidence.MEDIUM -> R.string.insights_effect_medium
                Confidence.LOW, null -> R.string.insights_effect_low
            },
        )
        val yes = effect.withDays
        val no = effect.withoutDays
        return if (yes != null && no != null) {
            context.getString(R.string.insights_effect_days_yes_no, confidence, yes, no)
        } else {
            context.getString(R.string.insights_effect_days, confidence, effect.days)
        }
    }
}
