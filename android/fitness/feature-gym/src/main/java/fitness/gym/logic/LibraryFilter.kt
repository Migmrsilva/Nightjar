package fitness.gym.logic

import fitness.gym.library.Equipment
import fitness.gym.library.Exercise
import fitness.gym.library.Muscle
import java.util.Locale

/** The library screen's search and filters. */
object LibraryFilter {

    data class Query(
        /** Words to find in the name, in any order, ignoring case and punctuation. */
        val text: String = "",
        /** Only exercises usable with this equipment (D-018); null means any equipment. */
        val owned: Set<Equipment>? = null,
        /** Hide stretches, cardio and drills: only exercises with a movement pattern. Custom ones always show. */
        val liftingOnly: Boolean = true,
        /** Only exercises with this as a main muscle. */
        val muscle: Muscle? = null,
    )

    /**
     * The exercises matching [query]. Without search text the input order is kept (the library is sorted by
     * name). With text, names that start with the first word come first, then the other matches, each group
     * keeping the input order.
     */
    fun apply(exercises: List<Exercise>, query: Query): List<Exercise> {
        val words = words(query.text)
        val matches = exercises.filter { e ->
            (query.owned == null || e.isAvailableWith(query.owned)) &&
                (!query.liftingOnly || e.movementPattern != null || e.isCustom) &&
                (query.muscle == null || query.muscle in e.primaryMuscles) &&
                (words.isEmpty() || words(e.name).let { name -> words.all { w -> name.any { it.startsWith(w) } } })
        }
        if (words.isEmpty()) return matches
        val (first, rest) = matches.partition { words(it.name).firstOrNull()?.startsWith(words.first()) == true }
        return first + rest
    }

    /** Lower-case words; hyphens and other punctuation split words, so "pull up" finds "Pull-Up". */
    internal fun words(text: String): List<String> =
        text.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
}
