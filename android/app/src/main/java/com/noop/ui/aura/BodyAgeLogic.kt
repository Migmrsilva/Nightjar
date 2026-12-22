package com.noop.ui.aura

import com.noop.analytics.VitalityEngine
import com.noop.data.DailyMetric
import com.noop.fork.LongAges
import kotlin.math.abs

/** One input's share of the body age, in years: negative makes it younger. [value] is the input itself. */
internal data class AgeFactor(val key: String, val label: String, val years: Double, val value: Double)

/**
 * FORK: the working behind body age (docs/FORK_CHANGES.md, FC-013 and FC-014). The headline is always the stored
 * number; this splits it into years per input, over the same six months ([LongAges]). Until there are enough nights
 * for those, it is NOOP's own seven days and the engine's own contributions.
 */
internal object BodyAgeLogic {
    /**
     * Years per unit of log hazard: the engine's overlap correction (0.75) over its ageing rate (ln 2 per 8 years).
     * Both are private there; BodyAgeLogicTest holds this to what the engine returns.
     */
    const val YEARS_PER_LN_HAZARD = 0.75 * 8.0 / 0.6931471805599453

    /** The same week and the same averages as IntelligenceEngine: medians for heart figures, means for the rest. */
    fun inputs(days: List<DailyMetric>, age: Int): VitalityEngine.Inputs {
        val week = days.sortedBy { it.day }.takeLast(7)
        val nights = week.mapNotNull { it.totalSleepMin }.map { it / 60.0 }.filter { it > 0 }
        return VitalityEngine.Inputs(
            chronoAge = age.toDouble(),
            restingHR = median(week.mapNotNull { it.restingHr?.toDouble() }),
            sleepHours = nights.takeIf { it.isNotEmpty() }?.average(),
            sleepConsistency = VitalityEngine.sleepConsistency(nights),
            rmssd = median(week.mapNotNull { it.avgHrv }),
            rmssdNorm = VitalityEngine.rmssdNorm(age.toDouble()),
            steps = week.mapNotNull { it.steps?.toDouble() }.takeIf { it.isNotEmpty() }?.average(),
        )
    }

    /** Every input with its years, the largest effect first. */
    fun factors(inputs: VitalityEngine.Inputs): List<AgeFactor> = VitalityEngine.contributions(inputs).map { c ->
        AgeFactor(c.key, c.label, c.lnHazard * YEARS_PER_LN_HAZARD, valueOf(c.key, inputs) ?: 0.0)
    }.sortedByDescending { abs(it.years) }

    /** The same for the six months, training included. */
    fun factors(w: LongAges.Window): List<AgeFactor> = LongAges.contributions(w).map { c ->
        val value = when (c.key) {
            LongAges.CARDIO -> w.training?.cardioMin
            LongAges.STRENGTH -> w.training?.strengthMin
            else -> valueOf(c.key, w.inputs)
        }
        AgeFactor(c.key, c.label, c.lnHazard * YEARS_PER_LN_HAZARD, value ?: 0.0)
    }.sortedByDescending { abs(it.years) }

    /** The factors' own answer, for telling whether they still explain the stored number. */
    fun current(inputs: VitalityEngine.Inputs): Double? = VitalityEngine.compute(inputs)?.bodyAge

    /**
     * The years to win back per input, as [AgeFactor.years], by moving that one input and leaving the rest alone:
     * to where the method calls it neutral, and for training to the full published dose, which is worth more than
     * neutral. Nothing here is a forecast of what a habit will do.
     */
    fun gains(factors: List<AgeFactor>): List<AgeFactor> = factors.map { f ->
        val best = when (f.key) {
            LongAges.CARDIO -> LongAges.BEST_CARDIO_YEARS
            LongAges.STRENGTH -> LongAges.BEST_STRENGTH_YEARS
            else -> 0.0
        }
        f.copy(years = f.years - best)
    }.filter { it.years >= 0.05 }.sortedByDescending { it.years }

    private fun valueOf(key: String, i: VitalityEngine.Inputs): Double? = when (key) {
        "rhr" -> i.restingHR
        "sleep" -> i.sleepHours
        "consistency" -> i.sleepConsistency
        "hrv" -> i.rmssd
        "steps" -> i.steps
        "vo2max" -> i.vo2max
        else -> null
    }

    private fun median(xs: List<Double>): Double? {
        if (xs.isEmpty()) return null
        val s = xs.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }
}
