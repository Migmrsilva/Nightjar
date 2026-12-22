package fitness.gym.logic

import java.time.LocalDate
import kotlin.math.sin

/**
 * Made-up body data, for seeing the Body screen's trends before weeks of real entries exist (D-042). It is
 * never stored and nothing else reads it: the insights and the daily log only see real entries. Deterministic,
 * so the same day always draws the same sample.
 */
object BodySample {
    const val DAYS = 56

    /** Main lifts of the sample, by library id, with a starting and an ending estimated 1RM in kg. */
    private val LIFTS = listOf(
        Triple("Barbell_Bench_Press_-_Medium_Grip", 90.0, 97.5),
        Triple("Barbell_Squat", 120.0, 132.5),
        Triple("Barbell_Deadlift", 150.0, 165.0),
    )

    /** Eight weeks of morning weigh-ins: a slow drift up for a month, then level, with daily swings; a day in six missed. */
    fun weighIns(today: LocalDate): List<WeighIn> = (DAYS - 1 downTo 0).mapNotNull { back ->
        if (back % 6 == 4) return@mapNotNull null
        val day = DAYS - 1 - back
        val trend = 80.0 + 0.03 * minOf(day, 28)
        WeighIn(today.minusDays(back.toLong()), round1(trend + 0.5 * wobble(day)))
    }

    /** A waist measurement each week, slowly down, and the optional ones once a month. */
    fun measurements(today: LocalDate): List<Measurement> {
        val weeks = DAYS / 7
        val waist = (0 until weeks).map { week ->
            Measurement(today.minusDays(((weeks - 1 - week) * 7).toLong()), MeasurementKind.WAIST, round1(86.5 - 0.15 * week + 0.2 * wobble(week)))
        }
        val monthly = listOf(DAYS - 1, 27, 0).flatMap { back ->
            val date = today.minusDays(back.toLong())
            val grow = (DAYS - 1 - back) / DAYS.toDouble()
            listOf(
                Measurement(date, MeasurementKind.CHEST, round1(102.0 + grow)),
                Measurement(date, MeasurementKind.ARM, round1(37.0 + 0.5 * grow)),
            )
        }
        return waist + monthly
    }

    /** Two sessions a week, each with one or two of the main lifts, their best set creeping up. */
    fun trainingDays(today: LocalDate): List<TrainingDay> = (DAYS - 1 downTo 0).mapNotNull { back ->
        val day = DAYS - 1 - back
        if (day % 7 != 1 && day % 7 != 4) return@mapNotNull null
        val progress = day / (DAYS - 1).toDouble()
        val lifts = if (day % 7 == 1) LIFTS.take(2) else listOf(LIFTS[0], LIFTS[2])
        TrainingDay(
            date = today.minusDays(back.toLong()),
            workingSets = 12,
            volumeKg = 6000.0,
            averageRir = 2.0,
            intervalHardMinutes = 0.0,
            setsByMuscle = emptyMap(),
            topE1rmByExercise = lifts.associate { (id, start, end) ->
                id to round1(start + (end - start) * progress + 1.5 * wobble(day + id.length))
            },
        )
    }

    /** A repeatable swing between -1 and 1. */
    private fun wobble(i: Int): Double = sin(i * 2.399) * 0.7 + sin(i * 0.731) * 0.3

    private fun round1(x: Double): Double = Math.round(x * 10) / 10.0
}
