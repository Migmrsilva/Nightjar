package fitness.gym.logic

import fitness.gym.library.Exercise

/** A library row as stored: the exercise plus whether the user changed its training fields. */
data class StoredExercise(val exercise: Exercise, val userEdited: Boolean)

/**
 * What a library import writes (docs/DECISIONS.md, D-017).
 *
 * - A new bundled exercise is added.
 * - A bundled exercise the user never edited takes the new snapshot's values.
 * - A bundled exercise the user edited takes the new text (name, instructions, muscles, equipment) but
 *   keeps the user's movement pattern, compound flag and increment.
 * - Custom exercises, and bundled ones a newer snapshot dropped, are left alone: logged sets refer to them.
 */
object LibraryMerge {

    fun rowsToWrite(existing: Map<String, StoredExercise>, incoming: List<Exercise>): List<StoredExercise> =
        incoming.mapNotNull { fresh ->
            val old = existing[fresh.id]
            when {
                old == null -> StoredExercise(fresh, userEdited = false)
                old.exercise.isCustom -> null
                !old.userEdited -> if (old.exercise == fresh) null else StoredExercise(fresh, userEdited = false)
                else -> {
                    val merged = fresh.copy(
                        movementPattern = old.exercise.movementPattern,
                        isCompound = old.exercise.isCompound,
                        incrementKg = old.exercise.incrementKg,
                    )
                    if (merged == old.exercise) null else StoredExercise(merged, userEdited = true)
                }
            }
        }

    /** Ids for custom exercises never collide with dataset ids, which use no such prefix. */
    const val CUSTOM_ID_PREFIX = "custom-"
}

