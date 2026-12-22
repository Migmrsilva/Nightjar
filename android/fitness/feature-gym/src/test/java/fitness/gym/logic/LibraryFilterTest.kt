package fitness.gym.logic

import fitness.gym.library.Equipment
import fitness.gym.library.Exercise
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryFilterTest {

    private fun exercise(
        name: String,
        equipment: Equipment = Equipment.BARBELL,
        pattern: MovementPattern? = MovementPattern.SQUAT,
        muscle: Muscle = Muscle.QUADRICEPS,
        custom: Boolean = false,
    ) = Exercise(name, name, equipment, listOf(muscle), emptyList(), "strength", null, emptyList(), pattern, true, 2.5, custom)

    private val library = listOf(
        exercise("Barbell Full Squat"),
        exercise("Front Squat (Clean Grip)"),
        exercise("Pull-Up", Equipment.BODY_ONLY, MovementPattern.VERTICAL_PULL, Muscle.LATS),
        exercise("Squat Stretch", Equipment.BODY_ONLY, pattern = null),
        exercise("Dumbbell Squat", Equipment.DUMBBELL),
        exercise("My Belt Squat", Equipment.MACHINE, pattern = null, custom = true),
    )

    private fun names(query: LibraryFilter.Query) = LibraryFilter.apply(library, query).map { it.name }

    @Test
    fun `search matches every word in any order, and names starting with the first word come first`() {
        assertEquals(
            listOf("Squat Stretch", "Barbell Full Squat", "Front Squat (Clean Grip)", "Dumbbell Squat", "My Belt Squat"),
            names(LibraryFilter.Query(text = "squ", liftingOnly = false)),
        )
        assertEquals(listOf("Front Squat (Clean Grip)"), names(LibraryFilter.Query(text = "grip FRONT")))
        assertEquals(listOf("Pull-Up"), names(LibraryFilter.Query(text = "pull up")))
        assertEquals(emptyList<String>(), names(LibraryFilter.Query(text = "bench")))
    }

    @Test
    fun `lifting only hides exercises without a pattern but keeps custom ones`() {
        assertEquals(
            listOf("Barbell Full Squat", "Front Squat (Clean Grip)", "Pull-Up", "Dumbbell Squat", "My Belt Squat"),
            names(LibraryFilter.Query()),
        )
    }

    @Test
    fun `my equipment keeps bodyweight and drops what the gym lacks`() {
        assertEquals(
            listOf("Pull-Up", "Dumbbell Squat"),
            names(LibraryFilter.Query(owned = setOf(Equipment.DUMBBELL))),
        )
    }

    @Test
    fun `muscle filter uses the main muscle`() {
        assertEquals(listOf("Pull-Up"), names(LibraryFilter.Query(muscle = Muscle.LATS)))
    }
}
