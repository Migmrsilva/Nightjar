package fitness.gym.library

import fitness.gym.library.ExerciseClassifier.LOWER_BODY_INCREMENT_KG
import fitness.gym.library.ExerciseClassifier.UPPER_BODY_INCREMENT_KG
import fitness.gym.library.MovementPattern.CARRY
import fitness.gym.library.MovementPattern.CORE
import fitness.gym.library.MovementPattern.HINGE
import fitness.gym.library.MovementPattern.HORIZONTAL_PULL
import fitness.gym.library.MovementPattern.HORIZONTAL_PUSH
import fitness.gym.library.MovementPattern.ISOLATION
import fitness.gym.library.MovementPattern.LUNGE
import fitness.gym.library.MovementPattern.SQUAT
import fitness.gym.library.MovementPattern.VERTICAL_PULL
import fitness.gym.library.MovementPattern.VERTICAL_PUSH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseClassifierTest {

    private fun classify(id: String) = ExerciseClassifier.classify(BundledDataset.byId(id))

    @Test
    fun `the main lifts get the pattern a coach would give them`() {
        val expected = mapOf(
            "Barbell_Squat" to SQUAT,
            "Front_Squat_Clean_Grip" to SQUAT,
            "Leg_Press" to SQUAT,
            "Barbell_Deadlift" to HINGE,
            "Romanian_Deadlift" to HINGE,
            "Barbell_Hip_Thrust" to HINGE,
            "Kettlebell_One-Legged_Deadlift" to HINGE,
            "Power_Clean" to HINGE,
            "Clean_and_Jerk" to HINGE,
            "Dumbbell_Lunges" to LUNGE,
            "Barbell_Bench_Press_-_Medium_Grip" to HORIZONTAL_PUSH,
            "Dumbbell_Bench_Press" to HORIZONTAL_PUSH,
            "Pushups" to HORIZONTAL_PUSH,
            "Dips_-_Chest_Version" to HORIZONTAL_PUSH,
            "Standing_Military_Press" to VERTICAL_PUSH,
            "Dumbbell_Shoulder_Press" to VERTICAL_PUSH,
            "Pullups" to VERTICAL_PULL,
            "Chin-Up" to VERTICAL_PULL,
            "Wide-Grip_Lat_Pulldown" to VERTICAL_PULL,
            "Bent_Over_Barbell_Row" to HORIZONTAL_PULL,
            "Seated_Cable_Rows" to HORIZONTAL_PULL,
            "One-Arm_Dumbbell_Row" to HORIZONTAL_PULL,
            "Face_Pull" to HORIZONTAL_PULL,
            "Sled_Row" to HORIZONTAL_PULL,
            "Farmers_Walk" to CARRY,
            "Barbell_Curl" to ISOLATION,
            "Drag_Curl" to ISOLATION,
            "Leg_Extensions" to ISOLATION,
            "Lying_Leg_Curls" to ISOLATION,
            "Side_Lateral_Raise" to ISOLATION,
            "Triceps_Pushdown" to ISOLATION,
            "Standing_Calf_Raises" to ISOLATION,
            "Calf_Press_On_The_Leg_Press_Machine" to ISOLATION,
            "Plank" to CORE,
            "Hanging_Leg_Raise" to CORE,
        )
        val wrong = expected.mapNotNull { (id, pattern) ->
            val got = classify(id).movementPattern
            if (got == pattern) null else "$id: expected $pattern, got $got"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `stretching, cardio and plyometrics never get a pattern`() {
        val nonLifting = BundledDataset.raw.filter { it.category in setOf("stretching", "cardio", "plyometrics") }
        assertTrue(nonLifting.size > 150)
        assertTrue(nonLifting.all { ExerciseClassifier.classify(it).movementPattern == null })
        assertNull(classify("Hamstring_Stretch").movementPattern)
    }

    @Test
    fun `every lifting exercise gets a pattern, except conditioning drills`() {
        val unplaced = BundledDataset.raw
            .filter { it.category !in setOf("stretching", "cardio", "plyometrics") }
            .filter { ExerciseClassifier.classify(it).movementPattern == null }
            .map { it.id }
        assertEquals(listOf("Battling_Ropes"), unplaced)
    }

    @Test
    fun `compound follows the dataset, but an isolation or core pattern is never compound`() {
        assertTrue(classify("Barbell_Squat").isCompound)
        assertTrue(classify("Farmers_Walk").isCompound)
        assertFalse(classify("Barbell_Curl").isCompound)
        // The dataset calls these compound; they are single-joint work.
        assertFalse(classify("Drag_Curl").isCompound)
        for (raw in BundledDataset.raw) {
            val c = ExerciseClassifier.classify(raw)
            if (c.movementPattern == ISOLATION || c.movementPattern == CORE) {
                assertFalse("${raw.id} is ${c.movementPattern} but compound", c.isCompound)
            }
        }
    }

    @Test
    fun `increments are 5 kg for lower body and 2,5 kg for upper body`() {
        assertEquals(LOWER_BODY_INCREMENT_KG, classify("Barbell_Squat").incrementKg, 0.0)
        assertEquals(LOWER_BODY_INCREMENT_KG, classify("Barbell_Deadlift").incrementKg, 0.0)
        assertEquals(LOWER_BODY_INCREMENT_KG, classify("Leg_Extensions").incrementKg, 0.0)
        assertEquals(LOWER_BODY_INCREMENT_KG, classify("Standing_Calf_Raises").incrementKg, 0.0)
        assertEquals(UPPER_BODY_INCREMENT_KG, classify("Barbell_Bench_Press_-_Medium_Grip").incrementKg, 0.0)
        assertEquals(UPPER_BODY_INCREMENT_KG, classify("Pullups").incrementKg, 0.0)
        assertEquals(UPPER_BODY_INCREMENT_KG, classify("Barbell_Curl").incrementKg, 0.0)
        assertTrue(BundledDataset.raw.all {
            ExerciseClassifier.classify(it).incrementKg in setOf(UPPER_BODY_INCREMENT_KG, LOWER_BODY_INCREMENT_KG)
        })
    }

    @Test
    fun `rule order on made-up names`() {
        fun pattern(name: String, primary: String = "chest", mechanic: String? = "compound", category: String = "strength") =
            ExerciseClassifier.classify(
                RawExercise("t", name, "push", null, mechanic, "barbell", listOf(primary), emptyList(), emptyList(), category),
            ).movementPattern

        // A keyword is a whole word: "rowing" matches, "arrow" does not.
        assertEquals(HORIZONTAL_PULL, pattern("Machine Rowing", primary = "middle back"))
        assertEquals(HORIZONTAL_PUSH, pattern("Arrow Press"))
        // An isolation keyword on an abdominals exercise means core.
        assertEquals(CORE, pattern("Lying Leg Raise", primary = "abdominals"))
        // Calves before squat keywords; carry keywords before calves.
        assertEquals(ISOLATION, pattern("Squat Calf Hold", primary = "calves", mechanic = null))
        assertEquals(CARRY, pattern("Heavy Suitcase Carry", primary = "forearms"))
        // No keyword and no mechanic: no guess.
        assertNull(pattern("Mystery Move", mechanic = null))
        // A stretch named like a lift is still a stretch.
        assertNull(pattern("Squat Stretch", primary = "quadriceps", category = "stretching"))
    }

    @Test
    fun `toExercise maps the dataset strings to typed values`() {
        val e = ExerciseClassifier.toExercise(BundledDataset.byId("Farmers_Walk"))
        assertEquals(Equipment.OTHER, e.equipment)
        assertEquals(CARRY, e.movementPattern)
        assertFalse(e.isCustom)
        val bench = ExerciseClassifier.toExercise(BundledDataset.byId("Barbell_Bench_Press_-_Medium_Grip"))
        assertEquals(Equipment.BARBELL, bench.equipment)
        assertTrue(bench.usesBarbell)
        assertEquals(listOf(Muscle.CHEST), bench.primaryMuscles)
        assertEquals(listOf(Muscle.SHOULDERS, Muscle.TRICEPS), bench.secondaryMuscles)
    }
}
