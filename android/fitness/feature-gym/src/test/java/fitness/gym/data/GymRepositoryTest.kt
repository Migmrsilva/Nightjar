package fitness.gym.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import fitness.daylog.FinishedWorkout
import fitness.gym.library.Equipment
import fitness.gym.library.FreeExerciseDb
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle
import fitness.gym.logic.FinishPlan
import fitness.gym.logic.PreviousSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class GymRepositoryTest {

    private lateinit var db: GymDatabase
    private lateinit var repo: GymRepository
    private var clock = 1_700_000_000_000L
    private val dataset = File("src/main/assets/${FreeExerciseDb.ASSET}").readText()

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GymDatabase::class.java,
        ).allowMainThreadQueries().build()
        repo = GymRepository(db, now = { clock }, zone = { ZoneId.of("Europe/Berlin") })
        runBlocking { repo.importLibraryIfNeeded { dataset } }
    }

    @After
    fun close() = db.close()

    private fun tick(seconds: Long = 60) {
        clock += seconds * 1000
    }

    @Test
    fun `the library imports once and a newer snapshot keeps the user's edits`() = runBlocking<Unit> {
        assertEquals(880, repo.exercises.first().size)
        var read = false
        assertFalse(repo.importLibraryIfNeeded { read = true; dataset })
        assertFalse("an up-to-date library must not even read the file", read)

        repo.updateTrainingFields("Barbell_Squat", MovementPattern.SQUAT, isCompound = true, incrementKg = 2.5)
        // Pretend an older snapshot was imported, so the next launch re-imports.
        db.settingsDao().put(GymSettingEntity(GymRepository.KEY_LIBRARY_VERSION, "older"))
        assertTrue(repo.importLibraryIfNeeded { dataset })

        assertEquals(2.5, repo.exercise("Barbell_Squat")!!.incrementKg, 0.0)
        assertEquals(5.0, repo.exercise("Barbell_Deadlift")!!.incrementKg, 0.0)
        assertEquals(880, repo.exercises.first().size)
    }

    @Test
    fun `custom exercises get default fields and survive a re-import`() = runBlocking<Unit> {
        val id = repo.addCustomExercise("Belt squat", Equipment.MACHINE, Muscle.QUADRICEPS, MovementPattern.SQUAT, true)
        assertTrue(id.startsWith("custom-"))
        db.settingsDao().put(GymSettingEntity(GymRepository.KEY_LIBRARY_VERSION, "older"))
        repo.importLibraryIfNeeded { dataset }
        val custom = repo.exercise(id)!!
        assertEquals("Belt squat", custom.name)
        assertTrue(custom.isCustom)
        assertEquals(5.0, custom.incrementKg, 0.0)
        assertEquals(881, repo.exercises.first().size)
    }

    @Test
    fun `equipment profile and settings round-trip`() = runBlocking<Unit> {
        assertEquals(emptySet<Equipment>(), repo.ownedEquipment.first())
        assertFalse(repo.settings.first().equipmentConfigured)
        repo.setOwned(Equipment.BARBELL, true)
        repo.setOwned(Equipment.DUMBBELL, true)
        repo.setOwned(Equipment.DUMBBELL, false)
        repo.setOwned(Equipment.BODY_ONLY, true) // always available: never stored
        repo.markEquipmentConfigured()
        assertEquals(setOf(Equipment.BARBELL), repo.ownedEquipment.first())

        repo.setBar(15.0)
        repo.setPlates(listOf(5.0, 20.0, 20.0, 10.0))
        repo.setRestDefaults(fitness.gym.logic.RestDefaults(compoundSeconds = 180, accessorySeconds = 5))
        val settings = repo.settings.first()
        assertTrue(settings.equipmentConfigured)
        assertEquals(15.0, settings.barKg, 0.0)
        assertEquals(listOf(20.0, 10.0, 5.0), settings.platesKg)
        assertEquals(180, settings.rest.compoundSeconds)
        assertEquals(15, settings.rest.accessorySeconds) // clamped to the minimum
    }

    @Test
    fun `routines hold ordered exercises with the spec's default rep ranges`() = runBlocking<Unit> {
        val id = repo.createRoutine("  Upper A ")
        val bench = repo.addRoutineExercise(id, "Barbell_Bench_Press_-_Medium_Grip")
        repo.addRoutineExercise(id, "Bent_Over_Barbell_Row")
        val curl = repo.addRoutineExercise(id, "Barbell_Curl")
        repo.moveRoutineItem(id, curl, -1)
        repo.updateRoutineItem(bench, id, targetSets = 4, repMin = 5, repMax = 3, restSeconds = 150)

        val detail = repo.routine(id).first()!!
        assertEquals("Upper A", detail.routine.name)
        assertEquals(listOf("Barbell_Bench_Press_-_Medium_Grip", "Barbell_Curl", "Bent_Over_Barbell_Row"),
            detail.items.map { it.exercise.id })
        assertEquals(listOf(0, 1, 2), detail.items.map { it.position })
        val b = detail.items[0]
        assertEquals(4, b.targetSets)
        assertEquals(5, b.repMin)
        assertEquals(5, b.repMax) // a max below the min is raised to it
        assertEquals(150, b.restSeconds)
        val c = detail.items[1]
        assertEquals(8, c.repMin)
        assertEquals(15, c.repMax)
        assertEquals(1, repo.routines.first().size)
        assertEquals(3, repo.routines.first().single().exerciseCount)

        repo.deleteRoutine(id)
        assertNull(repo.routine(id).first())
    }

    @Test
    fun `a workout from a routine is logged, finished and shows up in history`() = runBlocking<Unit> {
        val routine = repo.createRoutine("Lower")
        repo.addRoutineExercise(routine, "Barbell_Squat")
        repo.addRoutineExercise(routine, "Leg_Extensions")

        val sessionId = repo.startSession(routine, emptyName = "Workout")
        // Only one workout at a time.
        assertEquals(sessionId, repo.startSession(null, emptyName = "Workout"))

        var active = repo.activeSession.first()!!
        assertEquals("Lower", active.session.name)
        assertEquals(LocalDate.of(2023, 11, 14), active.session.day)
        assertEquals(listOf(3, 3), active.exercises.map { it.sets.size })
        assertEquals(6, active.exercises[0].repMin)

        val squat = active.exercises[0]
        val warmup = repo.addSet(squat.id, warmup = true)
        repo.setWeight(warmup, 60.0); repo.setReps(warmup, 5); repo.setDone(warmup, true)
        squat.sets.take(2).forEach { s ->
            repo.setWeight(s.id, 100.0); repo.setReps(s.id, 6); repo.setRir(s.id, 2); repo.setDone(s.id, true); tick()
        }
        // The extension slot is never touched, and the third squat set is left unticked.
        active = repo.activeSession.first()!!
        assertEquals(FinishPlan(keptSets = 3, droppedSets = 4, droppedExercises = 1), repo.finishPlan(sessionId))

        tick(600)
        repo.finishSession(sessionId)
        assertNull(repo.activeSession.first())

        val finished = repo.session(sessionId).first()!!
        assertNotNull(finished.session.endedAt)
        assertEquals(1, finished.exercises.size)
        assertEquals(3, finished.exercises.single().sets.size)

        val history = repo.history.first()
        assertEquals(1, history.size)
        assertEquals(2, history.single().workingSets) // the warm-up does not count
        assertEquals(100.0 * 6 * 2, history.single().volumeKg, 1e-9)
        assertEquals(listOf("Barbell Squat"), history.single().exerciseNames)

        val squatHistory = repo.exerciseHistory("Barbell_Squat").first()
        assertEquals(1, squatHistory.size)
        assertEquals(3, squatHistory.single().sets.size)
        assertEquals(emptyList<Any>(), repo.exerciseHistory("Leg_Extensions").first())
    }

    @Test
    fun `a finished workout can be rated 1 to 10 and the rating taken away`() = runBlocking<Unit> {
        val id = repo.startSession(null, emptyName = "Workout")
        assertNull(repo.session(id).first()!!.session.effort)
        repo.setSessionEffort(id, 8)
        assertEquals(8, repo.session(id).first()!!.session.effort)
        repo.setSessionEffort(id, null)
        assertNull(repo.session(id).first()!!.session.effort)
        assertTrue(runCatching { repo.setSessionEffort(id, 11) }.isFailure)
        assertTrue(runCatching { repo.setSessionEffort(id, 0) }.isFailure)
    }

    @Test
    fun `last time shows the previous finished workout's working sets, never the current one`() = runBlocking<Unit> {
        val first = repo.startSession(null, "Workout")
        val slot = repo.addSessionExercise(first, "Barbell_Bench_Press_-_Medium_Grip", sets = 2)
        val sets = repo.activeSession.first()!!.exercises.single().sets
        val warm = repo.addSet(slot, warmup = true)
        repo.setWeight(warm, 40.0); repo.setReps(warm, 10); repo.setDone(warm, true)
        repo.setWeight(sets[0].id, 80.0); repo.setReps(sets[0].id, 8); repo.setRir(sets[0].id, 7); repo.setDone(sets[0].id, true)
        repo.setWeight(sets[1].id, 80.0); repo.setReps(sets[1].id, 7); repo.setDone(sets[1].id, true)
        tick(3600)
        repo.finishSession(first)

        tick(86_400)
        val second = repo.startSession(null, "Workout")
        val slot2 = repo.addSessionExercise(second, "Barbell_Bench_Press_-_Medium_Grip", sets = 1)
        val newSet = repo.activeSession.first()!!.exercises.single().sets.single()
        repo.setWeight(newSet.id, 85.0); repo.setReps(newSet.id, 5); repo.setDone(newSet.id, true)

        val previous = repo.lastPerformance("Barbell_Bench_Press_-_Medium_Grip", excludeSessionId = second)
        assertEquals(listOf(PreviousSet(80.0, 8, 3), PreviousSet(80.0, 7, null)), previous)

        // One tap copies last time's set into this one.
        repo.copyPrevious(newSet.id, previous[1])
        val copied = repo.activeSession.first()!!.exercises.single().sets.single()
        assertEquals(80.0, copied.weightKg!!, 0.0)
        assertEquals(7, copied.reps)
        assertTrue(copied.isDone)
        assertTrue(slot2 > slot)
    }

    @Test
    fun `a finished workout is what the strap app is told, and the backfill runs once over two weeks`() = runBlocking<Unit> {
        val old = finishWorkout("Legs", minutes = 40)
        tick(21L * 86_400)
        val startMs = clock
        val inProgress = repo.startSession(null, "Push A")
        assertNull("a workout in progress is not passed on", repo.finishedWorkout(inProgress))
        val recent = finishWorkout("Push A", minutes = 50, sessionId = inProgress)

        assertEquals(FinishedWorkout(startMs, startMs + 50 * 60_000, "Push A"), repo.finishedWorkout(recent))
        assertNotNull(repo.finishedWorkout(old))
        assertNull(repo.finishedWorkout(9_999))

        // Three weeks back is outside the strap app's rescoring window.
        assertEquals(listOf(repo.finishedWorkout(recent)), repo.activityBackfill())
        assertEquals("only once per install", emptyList<FinishedWorkout>(), repo.activityBackfill())
    }

    /** Starts (or takes) a workout, ticks one set, and finishes it [minutes] later. */
    private suspend fun finishWorkout(name: String, minutes: Long, sessionId: Long? = null): Long {
        val id = sessionId ?: repo.startSession(null, name)
        repo.addSessionExercise(id, "Pullups", sets = 1)
        val set = repo.activeSession.first()!!.exercises.single().sets.single()
        repo.setReps(set.id, 8)
        repo.setDone(set.id, true)
        tick(minutes * 60)
        repo.finishSession(id)
        return id
    }

    @Test
    fun `an empty workout is not finished, and discarding removes it`() = runBlocking<Unit> {
        val id = repo.startSession(null, "Workout")
        repo.addSessionExercise(id, "Pullups")
        val plan = repo.finishSession(id)!!
        assertTrue(plan.isEmpty)
        assertNotNull(repo.activeSession.first())
        repo.discardSession(id)
        assertNull(repo.activeSession.first())
        assertEquals(emptyList<Any>(), repo.history.first())
    }

    @Test
    fun `swap, remove and notes change the slot, not the logged numbers`() = runBlocking<Unit> {
        val id = repo.startSession(null, "Workout")
        val slot = repo.addSessionExercise(id, "Barbell_Bench_Press_-_Medium_Grip", sets = 1)
        val other = repo.addSessionExercise(id, "Pullups", sets = 1)
        val set = repo.activeSession.first()!!.exercises.first().sets.single()
        repo.setWeight(set.id, 30.0)
        repo.swapSessionExercise(slot, "Dumbbell_Bench_Press")
        repo.setExerciseNotes(slot, "Shoulder felt fine")
        repo.setExerciseRest(slot, 100)
        repo.setSessionNotes(id, "Short on time")
        repo.removeSessionExercise(other)

        val detail = repo.activeSession.first()!!
        assertEquals("Short on time", detail.session.notes)
        val ex = detail.exercises.single()
        assertEquals("Dumbbell_Bench_Press", ex.exercise.id)
        assertEquals("Shoulder felt fine", ex.notes)
        assertEquals(100, ex.restSeconds)
        assertEquals(30.0, ex.sets.single().weightKg!!, 0.0)

        repo.deleteSet(ex.sets.single().id)
        assertEquals(0, repo.activeSession.first()!!.exercises.single().sets.size)
    }

    @Test
    fun `a session's day is the local date it started`() = runBlocking<Unit> {
        // 2023-11-14 23:30 UTC is already 00:30 on the 15th in Berlin.
        clock = java.time.Instant.parse("2023-11-14T23:30:00Z").toEpochMilli()
        repo.startSession(null, "Late")
        assertEquals(LocalDate.of(2023, 11, 15), repo.activeSession.first()!!.session.day)
    }
}
