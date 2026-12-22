package fitness.gym.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import fitness.gym.library.Equipment
import fitness.gym.library.FreeExerciseDb
import fitness.gym.logic.CardioMachine
import fitness.gym.logic.IntervalLadder
import fitness.gym.logic.PreviousSet
import fitness.gym.logic.ProgramBuilder
import fitness.gym.logic.ProgramInputs
import fitness.gym.logic.ProgramSchedule
import fitness.gym.logic.SetTarget
import fitness.gym.logic.Split
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Phase 2 in the repository: programs, interval levels, start adjustments and the daily log. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class GymProgramRepositoryTest {
    private lateinit var db: GymDatabase
    private lateinit var repo: GymRepository

    // Wednesday 2 December 2026, 10:00 in Berlin.
    private var clock = 1_796_202_000_000L
    private val zone = ZoneId.of("Europe/Berlin")
    private val dataset = File("src/main/assets/${FreeExerciseDb.ASSET}").readText()

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, GymDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = GymRepository(db, now = { clock }, zone = { zone })
        runBlocking { repo.importLibraryIfNeeded { dataset } }
    }

    @After
    fun close() = db.close()

    private fun today(): LocalDate = java.time.Instant.ofEpochMilli(clock).atZone(zone).toLocalDate()

    private fun nextDay() {
        clock += 24 * 3600 * 1000L
    }

    /** Starts [routineId], completes [complete] sets of every exercise (all when null) and finishes it. */
    private suspend fun train(routineId: Long?, complete: Int? = null, adjust: StartAdjust = StartAdjust.NONE): Long {
        clock += 3600 * 1000L
        val id = repo.startSession(routineId, "Workout", adjust)
        repo.activeSession.first()!!.exercises.forEach { ex ->
            ex.sets.take(complete ?: ex.sets.size).forEach { set ->
                if (ex.workSeconds == null) { repo.setWeight(set.id, 50.0); repo.setReps(set.id, 8) }
                repo.setDone(set.id, true)
            }
        }
        repo.finishSession(id)
        return id
    }

    @Test
    fun `a built program becomes routines, and the week shows what is next`() = runBlocking<Unit> {
        assertNull(repo.programWeek.first())
        val inputs = ProgramInputs(Split.ONE_LEG_DAY, 3, optionalDay = true, sessionMinutes = 75, cardio = CardioMachine.TREADMILL, owned = Equipment.tickable.toSet())
        val plan = ProgramBuilder.build(inputs, repo.exercises.first())
        val ids = repo.createProgram(plan) { it.name }
        assertEquals(4, ids.size)

        val upperA = repo.routine(ids[1]).first()!!
        assertEquals("UPPER_A", upperA.routine.name)
        val intervals = upperA.items.last()
        assertEquals("Running_Treadmill", intervals.exercise.id)
        assertEquals(30, intervals.workSeconds)
        assertEquals(90, intervals.restSeconds)
        assertTrue(intervals.isInterval)
        assertTrue(repo.routine(ids[0]).first()!!.items.none { it.isInterval })

        var week = repo.programWeek.first()!!
        assertEquals(ProgramSchedule.Next(ids[0], optional = false), week.next)
        assertEquals(1, week.blockWeek)
        assertFalse(week.lighterWeek)
        assertEquals(listOf(false, false, false, true), week.days.map { it.optional })

        train(ids[0], complete = 1)
        week = repo.programWeek.first()!!
        assertEquals(ProgramSchedule.Next(ids[1], optional = false), week.next)
        assertTrue(week.days[0].doneThisWeek)

        train(ids[1], complete = 1); train(ids[2], complete = 1)
        assertEquals(ProgramSchedule.Next(ids[3], optional = true), repo.programWeek.first()!!.next)
        train(ids[3], complete = 1)
        assertNull(repo.programWeek.first()!!.next)

        // A new week starts over.
        repeat(5) { nextDay() }
        assertEquals(ProgramSchedule.Next(ids[0], optional = false), repo.programWeek.first()!!.next)
        assertEquals(2, repo.programWeek.first()!!.blockWeek)

        // A deleted routine drops out of the program.
        repo.deleteRoutine(ids[0])
        assertEquals(ProgramSchedule.Next(ids[1], optional = false), repo.programWeek.first()!!.next)

        repo.endProgram()
        assertNull(repo.programWeek.first())
    }

    @Test
    fun `a lighter week can be taken by hand and runs seven days`() = runBlocking<Unit> {
        val routine = repo.createRoutine("Upper")
        repo.addRoutineExercise(routine, "Barbell_Bench_Press_-_Medium_Grip")
        val plan = fitness.gym.logic.ProgramPlan(emptyList())
        repo.createProgram(plan) { it.name }
        assertNull(repo.programWeek.first()) // an empty program is no program

        db.settingsDao().put(GymSettingEntity(GymRepository.KEY_PROGRAM_ROUTINES, routine.toString()))
        db.settingsDao().put(GymSettingEntity(GymRepository.KEY_PROGRAM_START, today().toString()))
        assertFalse(repo.programWeek.first()!!.lighterWeek)
        repo.startLighterWeek()
        repeat(7) {
            assertTrue(repo.programWeek.first()!!.lighterWeek)
            nextDay()
        }
        assertFalse(repo.programWeek.first()!!.lighterWeek)
    }

    @Test
    fun `intervals move up a level after two full sessions, never on a red day`() = runBlocking<Unit> {
        val routine = repo.createRoutine("Upper")
        repo.addRoutineIntervals(routine, "Running_Treadmill")
        val level1 = IntervalLadder.byNumber(1)
        val level2 = IntervalLadder.byNumber(2)

        train(routine)
        train(routine, complete = level1.intervals - 1) // one short: does not count
        train(routine)
        repo.startSession(routine, "Workout").let { repo.discardSession(it) }
        assertEquals(level1.workSeconds, repo.routine(routine).first()!!.items.single().workSeconds)

        train(routine) // the second full session in a row
        // Red recovery keeps the level, and the routine with it.
        val red = repo.startSession(routine, "Workout", StartAdjust(dropOneSet = true, redRecovery = true))
        assertEquals(level1.workSeconds, repo.activeSession.first()!!.exercises.single().workSeconds)
        assertEquals(level1.intervals, repo.activeSession.first()!!.exercises.single().sets.size)
        repo.discardSession(red)

        repo.startSession(routine, "Workout")
        val ex = repo.activeSession.first()!!.exercises.single()
        assertEquals(level2.workSeconds, ex.workSeconds)
        assertEquals(level2.easySeconds, ex.restSeconds)
        assertEquals(level2.intervals, ex.sets.size)
        val item = repo.routine(routine).first()!!.items.single()
        assertEquals(level2.workSeconds, item.workSeconds)
        assertEquals(level2.easySeconds, item.restSeconds)
    }

    @Test
    fun `interval levels can be set by hand`() = runBlocking<Unit> {
        val routine = repo.createRoutine("Upper")
        val itemId = repo.addRoutineIntervals(routine, "Running_Treadmill")
        repo.setRoutineIntervalLevel(itemId, routine, IntervalLadder.byNumber(5))
        val item = repo.routine(routine).first()!!.items.single()
        assertEquals(5, item.targetSets)
        assertEquals(120, item.workSeconds)
        assertEquals(120, item.restSeconds)
    }

    @Test
    fun `a lighter week halves lifting sets and a red day drops one, leaving intervals alone`() = runBlocking<Unit> {
        val routine = repo.createRoutine("Upper")
        val bench = repo.addRoutineExercise(routine, "Barbell_Bench_Press_-_Medium_Grip")
        repo.updateRoutineItem(bench, routine, targetSets = 4, repMin = 6, repMax = 10, restSeconds = null)
        repo.addRoutineIntervals(routine, "Running_Treadmill")

        val lighter = repo.startSession(routine, "Workout", StartAdjust(lighterWeek = true))
        var exercises = repo.activeSession.first()!!.exercises
        assertEquals(2, exercises[0].sets.size)
        assertEquals(10, exercises[1].sets.size)
        assertEquals("lighter", repo.sessionAdjustment(lighter).first())
        repo.discardSession(lighter)

        val red = repo.startSession(routine, "Workout", StartAdjust(dropOneSet = true, redRecovery = true))
        exercises = repo.activeSession.first()!!.exercises
        assertEquals(3, exercises[0].sets.size)
        assertEquals(10, exercises[1].sets.size)
        assertEquals("red", repo.sessionAdjustment(red).first())
        repo.discardSession(red)

        val plain = repo.startSession(routine, "Workout")
        assertEquals(4, repo.activeSession.first()!!.exercises[0].sets.size)
        assertNull(repo.sessionAdjustment(plain).first())
    }

    @Test
    fun `history totals and the daily log leave intervals out of lifting numbers`() = runBlocking<Unit> {
        val routine = repo.createRoutine("Upper")
        repo.addRoutineExercise(routine, "Barbell_Bench_Press_-_Medium_Grip")
        repo.addRoutineIntervals(routine, "Running_Treadmill")
        val id = repo.startSession(routine, "Workout")
        val (bench, run) = repo.activeSession.first()!!.exercises
        bench.sets.forEach { repo.applyTarget(it.id, SetTarget(60.0, 8)); repo.setRir(it.id, 2); repo.setDone(it.id, true) }
        run.sets.take(4).forEach { repo.setSpeed(it.id, 9.5); repo.setIncline(it.id, 2.0); repo.setDone(it.id, true) }
        val logged = repo.activeSession.first()!!.exercises[1].sets.first()
        assertEquals(9.5, logged.speedKmh!!, 0.0)
        assertEquals(2.0, logged.inclinePct!!, 0.0)
        repo.finishSession(id)

        val summary = repo.history.first().single()
        assertEquals(bench.sets.size, summary.workingSets)
        assertEquals(60.0 * 8 * bench.sets.size, summary.volumeKg, 1e-9)

        val day = repo.trainingDays(today()).single()
        assertEquals(today(), day.date)
        assertEquals(bench.sets.size, day.workingSets)
        assertEquals(2.0, day.intervalHardMinutes, 1e-9) // 4 x 30 s
        assertEquals(2.0, day.averageRir!!, 1e-9)
        assertTrue(day.topE1rmByExercise.containsKey("Barbell_Bench_Press_-_Medium_Grip"))
        assertEquals(emptyList<Any>(), repo.trainingDays(today().plusDays(1)))
    }

    @Test
    fun `recent performances come newest first, without the current session or intervals`() = runBlocking<Unit> {
        val routine = repo.createRoutine("Upper")
        repo.addRoutineExercise(routine, "Barbell_Bench_Press_-_Medium_Grip")
        for (weight in listOf(50.0, 52.5, 55.0)) {
            val id = repo.startSession(routine, "Workout")
            repo.activeSession.first()!!.exercises.single().sets.forEach {
                repo.setWeight(it.id, weight); repo.setReps(it.id, 8); repo.setDone(it.id, true)
            }
            repo.finishSession(id)
            nextDay()
        }
        val current = repo.startSession(routine, "Workout")
        val recent = repo.recentPerformances("Barbell_Bench_Press_-_Medium_Grip", current)
        assertEquals(listOf(55.0, 52.5, 50.0), recent.map { it.first().weightKg })
        assertEquals(List(3) { PreviousSet(55.0, 8, null) }, recent.first())
        assertEquals(2, repo.recentPerformances("Barbell_Bench_Press_-_Medium_Grip", current, sessions = 2).size)
    }

    @Test
    fun `the recovery banner stays dismissed for the rest of the day`() = runBlocking<Unit> {
        assertNull(repo.recoveryBannerDismissedOn.first())
        repo.dismissRecoveryBannerToday()
        assertEquals(today(), repo.recoveryBannerDismissedOn.first())
        nextDay()
        assertTrue(repo.recoveryBannerDismissedOn.first()!! < today())
    }
}
