package fitness.gym.logic

import fitness.gym.library.Equipment
import fitness.gym.library.Exercise
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TrainingDaysTest {
    private fun exercise(id: String, muscle: Muscle, compound: Boolean) = Exercise(
        id = id, name = id, equipment = Equipment.BARBELL, primaryMuscles = listOf(muscle), secondaryMuscles = emptyList(),
        category = "strength", level = null, instructions = emptyList(),
        movementPattern = if (compound) MovementPattern.SQUAT else null, isCompound = compound, incrementKg = 2.5, isCustom = false,
    )

    private val squat = exercise("Squat", Muscle.QUADRICEPS, compound = true)
    private val curl = exercise("Curl", Muscle.BICEPS, compound = false)
    private val run = exercise("Run", Muscle.QUADRICEPS, compound = false)
    private val monday = LocalDate.of(2026, 11, 30)

    private fun row(day: LocalDate, e: Exercise?, w: Double?, reps: Int?, rir: Int? = null, warmup: Boolean = false, work: Int? = null) =
        TrainingDays.SetRow(day, e, work, w, reps, rir, warmup)

    @Test
    fun `Epley only from sets of ten reps or fewer`() {
        assertEquals(100.0 * (1 + 5 / 30.0), TrainingDays.e1rm(100.0, 5)!!, 1e-9)
        assertEquals(60.0 * (1 + 10 / 30.0), TrainingDays.e1rm(60.0, 10)!!, 1e-9)
        assertNull(TrainingDays.e1rm(60.0, 11))
        assertNull(TrainingDays.e1rm(60.0, 0))
        assertNull(TrainingDays.e1rm(null, 5))
        assertNull(TrainingDays.e1rm(0.0, 5))
    }

    @Test
    fun `a day sums working sets, volume and reps in reserve, leaving out warm-ups and intervals`() {
        val days = TrainingDays.of(
            listOf(
                row(monday, squat, 60.0, 5, warmup = true),
                row(monday, squat, 100.0, 6, rir = 2),
                row(monday, squat, 100.0, 5, rir = 1),
                row(monday, curl, 15.0, 12),
                row(monday, run, null, null, work = 30),
                row(monday, run, null, null, work = 30),
            ),
        )
        val d = days.single()
        assertEquals(monday, d.date)
        assertEquals(3, d.workingSets)
        assertEquals(100.0 * 6 + 100.0 * 5 + 15.0 * 12, d.volumeKg, 1e-9)
        assertEquals(1.5, d.averageRir!!, 1e-9)
        assertEquals(1.0, d.intervalHardMinutes, 1e-9)
        assertEquals(mapOf(Muscle.QUADRICEPS to 2, Muscle.BICEPS to 1), d.setsByMuscle)
        // Reps plus reps in reserve: 6 + 2 beats 5 + 1.
        assertEquals(mapOf("Squat" to 100.0 * (1 + 8 / 30.0)), d.topE1rmByExercise)
    }

    @Test
    fun `days come out in date order, and a day without reps in reserve has none`() {
        val tuesday = monday.plusDays(1)
        val days = TrainingDays.of(listOf(row(tuesday, curl, 10.0, 10), row(monday, null, 20.0, 10)))
        assertEquals(listOf(monday, tuesday), days.map { it.date })
        assertNull(days[0].averageRir)
        // An exercise missing from the library still counts as a set, with no muscles.
        assertEquals(1, days[0].workingSets)
        assertEquals(emptyMap<Muscle, Int>(), days[0].setsByMuscle)
    }

    @Test
    fun `estimated 1RM counts reps in reserve as reps to failure`() {
        assertEquals(100.0 * (1 + 8 / 30.0), TrainingDays.e1rm(100.0, 5, rir = 3)!!, 1e-9)
        assertEquals(100.0 * (1 + 5 / 30.0), TrainingDays.e1rm(100.0, 5, rir = null)!!, 1e-9)
        // 10 reps with 2 in reserve is 12 to failure, the most trusted; 3 in reserve is too far.
        assertEquals(60.0 * (1 + 12 / 30.0), TrainingDays.e1rm(60.0, 10, rir = 2)!!, 1e-9)
        assertNull(TrainingDays.e1rm(60.0, 10, rir = 3))
    }

    @Test
    fun `hard sets are those at 4 reps in reserve or fewer, or with none logged`() {
        val d = TrainingDays.of(
            listOf(
                row(monday, squat, 100.0, 6, rir = 1),
                row(monday, squat, 100.0, 6, rir = 4),
                row(monday, squat, 80.0, 6, rir = 5),
                row(monday, curl, 15.0, 12),
                row(monday, curl, 15.0, 12, rir = 3, warmup = true),
            ),
        ).single()
        assertEquals(4, d.workingSets)
        assertEquals(3, d.hardSets)
        assertEquals(mapOf(Muscle.QUADRICEPS to 2, Muscle.BICEPS to 1), d.hardSetsByMuscle)
    }

    private fun sessionRow(day: LocalDate, session: Long, start: Long, minutes: Long, effort: Int?, rir: Int?, work: Int? = null) =
        TrainingDays.SetRow(day, if (work == null) squat else run, work, if (work == null) 100.0 else null, if (work == null) 5 else null, rir, false,
            session, start, start + minutes * 60_000L, effort)

    @Test
    fun `session load is effort times minutes, from the rating, else reps in reserve, else a default`() {
        val d = TrainingDays.of(
            listOf(
                sessionRow(monday, 1, 0L, 60, effort = 8, rir = 2),
                sessionRow(monday, 2, 10_000_000L, 30, effort = null, rir = 3),
                sessionRow(monday, 2, 10_000_000L, 30, effort = null, rir = 1),
                sessionRow(monday, 3, 20_000_000L, 20, effort = null, rir = null, work = 60),
                // Left open for five hours: counts as three.
                sessionRow(monday, 4, 30_000_000L, 300, effort = 5, rir = 2),
            ),
        ).single()
        assertEquals(listOf(1L, 2L, 3L, 4L), d.sessions.map { it.id })
        assertEquals(8.0, d.sessions[0].loadEffort, 0.0)
        assertEquals(8.0, d.sessions[1].loadEffort, 1e-9)
        assertEquals(TrainingDays.DEFAULT_EFFORT, d.sessions[2].loadEffort, 0.0)
        assertEquals(180.0, d.sessions[3].minutes, 0.0)
        assertEquals(60 + 30 + 20 + 180.0, d.minutes, 1e-9)
        assertEquals(8 * 60 + 8 * 30 + 6 * 20 + 5 * 180.0, d.sessionLoad, 1e-9)
        assertTrue(d.sessions[0].rated)
        assertFalse(d.sessions[1].rated)
    }

    private fun loadDay(offset: Long, load: Double) = TrainingDay(
        monday.plusDays(offset), 1, 0.0, null, 0.0, emptyMap(), emptyMap(),
        sessions = listOf(TrainingSession(offset, 0L, (load * 60_000).toLong(), effort = 1, effortFromRir = null)),
    )

    @Test
    fun `acute and chronic loads are 7 and 28 day exponential averages, the ratio waiting for 28 days`() {
        // 60 units every other day for six weeks.
        val days = (0L until 42L step 2).map { loadDay(it, 60.0) }
        val series = TrainingLoad.series(days, monday.plusDays(41))
        assertEquals(42, series.size)
        assertEquals(60.0 * 2 / 8, series[0].acute, 1e-9)
        assertEquals(60.0 * 2 / 29, series[0].chronic, 1e-9)
        assertNull(series[26].ratio)
        assertNotNull(series[27].ratio)
        // A steady pattern settles near 1.
        assertEquals(1.0, series.last().ratio!!, 0.15)
        // A week of doubling on top pushes the ratio up.
        val spike = days + (42L until 49L).map { loadDay(it, 120.0) }
        val ratio = TrainingLoad.ratio(spike, monday.plusDays(48))!!
        assertTrue(ratio > TrainingLoad.HIGH_RATIO)
        assertNull(TrainingLoad.ratio(emptyList(), monday))
        // Today must be in the series: a ratio for a day before the history starts is null.
        assertNull(TrainingLoad.ratio(days, monday.minusDays(1)))
    }
}
