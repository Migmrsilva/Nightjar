package fitness.food.logic

import kotlin.math.roundToInt

enum class Sex { MALE, FEMALE }

/** Activity multipliers for Mifflin-St Jeor, the usual five steps. */
enum class ActivityLevel(val factor: Double) {
    /** Desk job, little exercise. */
    SEDENTARY(1.2),

    /** Light exercise 1 to 3 days a week. */
    LIGHT(1.375),

    /** Exercise 3 to 5 days a week. */
    MODERATE(1.55),

    /** Hard exercise 6 to 7 days a week. */
    VERY(1.725),

    /** Physical job plus hard training. */
    EXTRA(1.9),
}

/** What onboarding asks (spec: personal stats are entered, never hardcoded). */
data class BodyStats(
    val sex: Sex,
    val age: Int,
    val heightCm: Double,
    val weightKg: Double,
)

/** The day's targets: the two bars on the food screen. */
data class FoodTargets(val kcal: Int, val proteinG: Int)

/** What is left of the day's targets; negative once a target is passed. */
data class Remaining(val kcal: Double, val proteinG: Double) {
    companion object {
        fun of(targets: FoodTargets, eaten: Macros) = Remaining(targets.kcal - eaten.kcal, targets.proteinG - eaten.proteinG)
    }
}

/** Calorie and protein targets (spec, "Targets"). Pure Kotlin. */
object Targets {
    /** The spec's suggested protein range, grams per kg of body weight. */
    const val PROTEIN_MIN_G_PER_KG = 1.6
    const val PROTEIN_MAX_G_PER_KG = 2.2

    /** Where the suggestion starts: the upper half of the range, for building muscle while losing fat. */
    const val PROTEIN_DEFAULT_G_PER_KG = 2.0

    /** Resting energy by Mifflin-St Jeor: 10 x kg + 6.25 x cm - 5 x age, +5 for men, -161 for women. */
    fun bmr(stats: BodyStats): Double =
        10 * stats.weightKg + 6.25 * stats.heightCm - 5 * stats.age + if (stats.sex == Sex.MALE) 5.0 else -161.0

    /** Maintenance calories: resting energy times the activity factor (spec). */
    fun maintenance(stats: BodyStats, activity: ActivityLevel): Double = bmr(stats) * activity.factor

    fun protein(weightKg: Double, gramsPerKg: Double): Double = weightKg * gramsPerKg

    /**
     * The suggested targets: maintenance plus [kcalAdjust] (0 for recomposition, the spec's default), rounded to
     * 10 kcal, and protein at [proteinPerKg] rounded to the gram. The user can change both afterwards.
     */
    fun suggest(
        stats: BodyStats,
        activity: ActivityLevel,
        proteinPerKg: Double = PROTEIN_DEFAULT_G_PER_KG,
        kcalAdjust: Int = 0,
    ): FoodTargets = FoodTargets(
        kcal = ((maintenance(stats, activity) + kcalAdjust) / 10).roundToInt() * 10,
        proteinG = protein(stats.weightKg, proteinPerKg).roundToInt(),
    )
}
