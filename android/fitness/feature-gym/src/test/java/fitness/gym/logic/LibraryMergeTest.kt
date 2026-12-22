package fitness.gym.logic

import fitness.gym.library.Equipment
import fitness.gym.library.Exercise
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryMergeTest {

    private fun exercise(id: String, name: String = id, pattern: MovementPattern? = MovementPattern.SQUAT,
                         increment: Double = 5.0, custom: Boolean = false, equipment: Equipment = Equipment.BARBELL) =
        Exercise(id, name, equipment, listOf(Muscle.QUADRICEPS), emptyList(), "strength", "beginner",
            listOf("Step one."), pattern, true, increment, custom)

    @Test
    fun `a first import adds everything`() {
        val rows = LibraryMerge.rowsToWrite(emptyMap(), listOf(exercise("a"), exercise("b")))
        assertEquals(listOf("a", "b"), rows.map { it.exercise.id })
        assertTrue(rows.none { it.userEdited })
    }

    @Test
    fun `an unedited exercise takes the new snapshot, and an unchanged one is not rewritten`() {
        val existing = mapOf(
            "a" to StoredExercise(exercise("a", name = "Old name"), userEdited = false),
            "b" to StoredExercise(exercise("b"), userEdited = false),
        )
        val rows = LibraryMerge.rowsToWrite(existing, listOf(exercise("a", name = "New name"), exercise("b")))
        assertEquals(listOf(StoredExercise(exercise("a", name = "New name"), userEdited = false)), rows)
    }

    @Test
    fun `an edited exercise takes new text but keeps the user's pattern, compound flag and increment`() {
        val edited = exercise("a", name = "Old", pattern = MovementPattern.LUNGE, increment = 2.5).copy(isCompound = false)
        val rows = LibraryMerge.rowsToWrite(
            mapOf("a" to StoredExercise(edited, userEdited = true)),
            listOf(exercise("a", name = "New")),
        )
        val row = rows.single()
        assertTrue(row.userEdited)
        assertEquals("New", row.exercise.name)
        assertEquals(MovementPattern.LUNGE, row.exercise.movementPattern)
        assertFalse(row.exercise.isCompound)
        assertEquals(2.5, row.exercise.incrementKg, 0.0)
    }

    @Test
    fun `custom exercises and exercises a snapshot dropped are left alone`() {
        val existing = mapOf(
            "custom-1" to StoredExercise(exercise("custom-1", custom = true), userEdited = true),
            "gone" to StoredExercise(exercise("gone"), userEdited = false),
        )
        assertEquals(emptyList<StoredExercise>(), LibraryMerge.rowsToWrite(existing, emptyList()))
    }

    @Test
    fun `equipment availability follows the profile, and bodyweight or unknown is always available`() {
        val owned = setOf(Equipment.DUMBBELL)
        assertTrue(exercise("a", equipment = Equipment.DUMBBELL).isAvailableWith(owned))
        assertFalse(exercise("a", equipment = Equipment.BARBELL).isAvailableWith(owned))
        assertTrue(exercise("a", equipment = Equipment.BODY_ONLY).isAvailableWith(emptySet()))
        assertTrue(exercise("a", equipment = Equipment.OTHER).isAvailableWith(emptySet()))
    }
}
