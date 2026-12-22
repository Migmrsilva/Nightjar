package fitness.food.logic

/**
 * Something "what fits" can suggest: a saved meal, or a food the user eats often in the amount they usually
 * have. [foodIds] are every food in it, so a meal holding an excluded food is never suggested.
 */
data class FitCandidate(
    val key: String,
    val name: String,
    val macros: Macros,
    val foodIds: Set<Long>,
    val isSavedMeal: Boolean,
)

data class FitSuggestion(
    val candidate: FitCandidate,
    /** The share of the remaining protein it covers, 0 to 1. */
    val proteinFill: Double,
)

/**
 * "What fits" (spec, meal suggestions, rules only): ranks saved meals and frequent foods by how well they fill
 * the remaining protein without passing the calorie target. Pure Kotlin.
 */
object WhatFits {
    const val DEFAULT_LIMIT = 5

    /**
     * Candidates over the remaining calories, without protein, or holding an [excluded] food are left out. The
     * rest are ordered by the share of the remaining protein they cover; at the same share, the one with fewer
     * calories comes first, as it leaves more room. Empty once protein is met.
     */
    fun rank(
        candidates: List<FitCandidate>,
        remaining: Remaining,
        excluded: Set<Long> = emptySet(),
        limit: Int = DEFAULT_LIMIT,
    ): List<FitSuggestion> {
        if (remaining.proteinG <= 0 || remaining.kcal <= 0) return emptyList()
        return candidates.asSequence()
            .filter { it.foodIds.none(excluded::contains) }
            .filter { it.macros.proteinG > 0 && it.macros.kcal <= remaining.kcal }
            .map { FitSuggestion(it, (it.macros.proteinG / remaining.proteinG).coerceAtMost(1.0)) }
            .sortedWith(compareByDescending<FitSuggestion> { it.proteinFill }.thenBy { it.candidate.macros.kcal }.thenBy { it.candidate.name })
            .distinctBy { it.candidate.key }
            .take(limit)
            .toList()
    }
}
