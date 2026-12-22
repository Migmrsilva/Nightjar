package fitness.gym.logic

import fitness.gym.library.BundledDataset
import fitness.gym.library.Equipment
import fitness.gym.library.ExerciseClassifier
import fitness.gym.library.Muscle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgramBuilderTest {
    private val library = BundledDataset.raw.map { ExerciseClassifier.toExercise(it) }
    private val fullGym = Equipment.tickable.toSet()

    private fun inputs(
        split: Split = Split.ONE_LEG_DAY,
        days: Int = 3,
        optional: Boolean = true,
        minutes: Int = 75,
        cardio: CardioMachine? = CardioMachine.TREADMILL,
        level: IntervalLevel = IntervalLadder.first,
        owned: Set<Equipment> = fullGym,
    ) = ProgramInputs(split, days, optional, minutes, cardio, level, owned)

    @Test
    fun `every candidate exercise exists in the bundled library`() {
        val ids = library.map { it.id }.toSet()
        ProgramBuilder.Slot.entries.forEach { slot ->
            slot.candidates.forEach { assertTrue("${slot.name}: $it", it in ids) }
        }
        CardioMachine.entries.forEach { m -> m.exerciseIds.forEach { assertTrue("${m.name}: $it", it in ids) } }
    }

    @Test
    fun `one leg day, two upper days and an optional third`() {
        val plan = ProgramBuilder.build(inputs(), library)
        assertEquals(listOf(DayKind.LEGS, DayKind.UPPER_A, DayKind.UPPER_B, DayKind.UPPER_C), plan.days.map { it.kind })
        assertEquals(listOf(false, false, false, true), plan.days.map { it.optional })
        assertEquals(3, ProgramBuilder.build(inputs(optional = false), library).days.size)
    }

    @Test
    fun `intervals close every day except leg day, at the chosen level`() {
        val plan = ProgramBuilder.build(inputs(), library)
        val legs = plan.days.first()
        assertTrue(legs.items.none { it.workSeconds != null })
        plan.days.drop(1).forEach { day ->
            val last = day.items.last()
            assertEquals("Running_Treadmill", last.exercise.id)
            assertEquals(30, last.workSeconds)
            assertEquals(90, last.restSeconds)
            assertEquals(10, last.sets)
            assertEquals(1, day.items.count { it.workSeconds != null })
            // At least 15 minutes of interval work, hard and easy parts together.
            assertTrue(last.sets * (last.workSeconds!! + last.restSeconds!!) >= 15 * 60)
        }
    }

    @Test
    fun `no cardio means no intervals`() {
        val plan = ProgramBuilder.build(inputs(cardio = null), library)
        assertTrue(plan.days.flatMap { it.items }.none { it.workSeconds != null })
    }

    @Test
    fun `every day fits the session length, intervals included`() {
        for (minutes in listOf(45, 60, 75, 90)) {
            for (level in IntervalLadder.levels) {
                ProgramBuilder.build(inputs(minutes = minutes, level = level), library).days.forEach { day ->
                    assertTrue("$minutes min, level ${level.number}, ${day.kind}: ${day.estimatedMinutes}", day.estimatedMinutes <= minutes)
                    assertTrue(day.items.any { it.workSeconds == null })
                }
            }
        }
    }

    @Test
    fun `compound lifts come first, with the spec's rep ranges`() {
        ProgramBuilder.build(inputs(), library).days.forEach { day ->
            val lifts = day.items.filter { it.workSeconds == null }
            val firstAccessory = lifts.indexOfFirst { it.repMin == RepRange.ACCESSORY.min && it.repMax == RepRange.ACCESSORY.max }
            if (firstAccessory >= 0) {
                assertTrue(day.kind.name, lifts.drop(firstAccessory).all { it.repMax == RepRange.ACCESSORY.max })
            }
            assertTrue(lifts.first().repMin == RepRange.COMPOUND.min && lifts.first().repMax == RepRange.COMPOUND.max)
        }
    }

    @Test
    fun `no exercise twice in a day, and only lifts the equipment allows`() {
        for (owned in listOf(fullGym, setOf(Equipment.DUMBBELL), emptySet())) {
            ProgramBuilder.build(inputs(owned = owned), library).days.forEach { day ->
                val ids = day.items.map { it.exercise.id }
                assertEquals("${day.kind} with $owned", ids.size, ids.toSet().size)
                // The cardio machine is the user's own pick, so equipment does not filter it.
                assertTrue(day.items.filter { it.workSeconds == null }.all { it.exercise.isAvailableWith(owned) })
                assertTrue(day.items.any { it.workSeconds == null })
            }
        }
    }

    @Test
    fun `the full gym gets the named first choices`() {
        val legs = ProgramBuilder.build(inputs(), library).days.first().items.map { it.exercise.id }
        assertEquals("Barbell_Squat", legs.first())
        assertTrue("Romanian_Deadlift" in legs)
        val upperA = ProgramBuilder.build(inputs(), library).days[1].items.map { it.exercise.id }
        assertEquals("Barbell_Bench_Press_-_Medium_Grip", upperA.first())
    }

    @Test
    fun `weekly volume reaches the spec's range for the upper body and stays under its ceiling`() {
        val plan = ProgramBuilder.build(inputs(), library)
        val core = plan.weeklySets()
        val all = plan.weeklySets(includeOptional = true)
        assertTrue(all.values.all { it <= 20 })
        assertTrue("chest $all", (all[Muscle.CHEST] ?: 0) >= 10)
        assertTrue("back $core", (core[Muscle.LATS] ?: 0) + (core[Muscle.MIDDLE_BACK] ?: 0) >= 10)
        assertTrue("quads $core", (core[Muscle.QUADRICEPS] ?: 0) >= 6)
        assertTrue("hamstrings $core", (core[Muscle.HAMSTRINGS] ?: 0) >= 3)
    }

    @Test
    fun `the default split follows the spec by number of days`() {
        assertEquals(Split.FULL_BODY, Split.defaultFor(3))
        assertEquals(Split.UPPER_LOWER, Split.defaultFor(4))
        assertEquals(Split.PUSH_PULL_LEGS, Split.defaultFor(5))
        assertEquals(3, ProgramBuilder.days(inputs(split = Split.FULL_BODY)).size)
        assertEquals(4, ProgramBuilder.days(inputs(split = Split.UPPER_LOWER, days = 4)).size)
        assertEquals(6, ProgramBuilder.days(inputs(split = Split.PUSH_PULL_LEGS, days = 6)).size)
    }

    @Test
    fun `fit trims accessories before it touches compound lifts`() {
        val day = ProgramBuilder.build(inputs(cardio = null, minutes = 120), library).days[1]
        val trimmed = ProgramBuilder.fit(day.items, 40)
        assertTrue(ProgramBuilder.estimateMinutes(trimmed) <= 40)
        val compounds = day.items.filter { it.exercise.isCompound }
        assertNotNull(trimmed.firstOrNull { it.exercise.isCompound })
        assertEquals(compounds.first(), trimmed.first())
        assertNull(ProgramBuilder.fit(day.items, 500).firstOrNull { it !in day.items })
    }
}
