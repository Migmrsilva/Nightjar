package fitness.gym.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class FreeExerciseDbTest {

    /**
     * The bundled file is the snapshot named in [FreeExerciseDb.VERSION] and fitness/feature-gym/DATA_SOURCES.md.
     * Replacing it means updating all three, so the library re-imports and the source stays documented.
     */
    @Test
    fun `the bundled file is the documented snapshot`() {
        val sha = MessageDigest.getInstance("SHA-256").digest(BundledDataset.file.readBytes())
            .joinToString("") { "%02x".format(it) }
        assertEquals("213242e1b38e1f4519e1b65824c8af1a188e19693477fdfced65e063c4fb1069", sha)
        assertEquals("free-exercise-db@1932bd84", FreeExerciseDb.VERSION)
    }

    @Test
    fun `every entry parses with a unique id and a name`() {
        val raw = BundledDataset.raw
        assertEquals(880, raw.size)
        assertEquals(raw.size, raw.map { it.id }.toSet().size)
        assertTrue(raw.all { it.name.isNotBlank() })
    }

    @Test
    fun `fields come through as the file has them`() {
        val bench = BundledDataset.byId("Barbell_Bench_Press_-_Medium_Grip")
        assertEquals("Barbell Bench Press - Medium Grip", bench.name)
        assertEquals("push", bench.force)
        assertEquals("compound", bench.mechanic)
        assertEquals("barbell", bench.equipment)
        assertEquals(listOf("chest"), bench.primaryMuscles)
        assertEquals(listOf("shoulders", "triceps"), bench.secondaryMuscles)
        assertEquals(5, bench.instructions.size)
        assertEquals("strength", bench.category)
    }

    @Test
    fun `nulls and missing fields read as absent, not as the word null`() {
        val raw = FreeExerciseDb.parse(
            """[{"id":"x","name":" Thing ","force":null,"equipment":null,"mechanic":"",
               "primaryMuscles":["chest",null," "],"instructions":null},
               {"name":"no id"},{"id":"no name"}]""",
        )
        assertEquals(1, raw.size)
        val x = raw.single()
        assertEquals("Thing", x.name)
        assertNull(x.force)
        assertNull(x.equipment)
        assertNull(x.mechanic)
        assertNull(x.category)
        assertEquals(listOf("chest"), x.primaryMuscles)
        assertEquals(emptyList<String>(), x.instructions)
        assertEquals(emptyList<String>(), x.secondaryMuscles)
    }

    @Test
    fun `every equipment and muscle name in the file is known`() {
        val raw = BundledDataset.raw
        val unknownEquipment = raw.mapNotNull { it.equipment }.filter { e -> Equipment.entries.none { it.key == e } }
        assertEquals(emptyList<String>(), unknownEquipment.distinct())
        val unknownMuscles = raw.flatMap { it.primaryMuscles + it.secondaryMuscles }.filter { Muscle.fromKey(it) == null }
        assertEquals(emptyList<String>(), unknownMuscles.distinct())
    }
}
