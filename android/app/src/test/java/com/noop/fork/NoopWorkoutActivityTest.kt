package com.noop.fork

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import com.noop.data.WorkoutRow
import fitness.daylog.FinishedWorkout
import fitness.daylog.WorkoutOverlap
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

/**
 * FORK: a finished gym workout as the strap app's workout (docs/FORK_CHANGES.md, FC-009; D-039), against a real
 * Room database with the strap app's schema. The view model call itself is the strap app's own save path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class NoopWorkoutActivityTest {

    private lateinit var db: WhoopDatabase
    private lateinit var repo: WhoopRepository

    @Before
    fun openDatabase() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            WhoopDatabase::class.java,
        ).allowMainThreadQueries().build()
        repo = WhoopRepository(db.whoopDao())
    }

    @After
    fun closeDatabase() {
        db.close()
    }

    @Test
    fun `a finished workout becomes a manual strength workout in seconds`() {
        val row = NoopWorkoutActivity.rowFor(STRAP, gymWorkout(), nowSeconds = END_S + 60)
        assertNotNull(row)
        row!!
        assertEquals(STRAP, row.deviceId)
        assertEquals(START_S, row.startTs)
        assertEquals(END_S, row.endTs)
        assertEquals("Strength", row.sport)
        assertEquals("manual", row.source)
        assertEquals((END_S - START_S).toDouble(), row.durationS!!, 0.0)
        assertEquals("Push A", row.notes)
        // Left for the strap app to score from its heart rate.
        assertNull(row.strain)
        assertNull(row.avgHr)
        assertNull(row.energyKcal)
    }

    @Test
    fun `a span the strap app would refuse is not passed on`() {
        val short = FinishedWorkout(START_S * 1000, (START_S + 30) * 1000, "Quick")
        assertNull(NoopWorkoutActivity.rowFor(STRAP, short, nowSeconds = END_S))
        assertNull(NoopWorkoutActivity.rowFor(STRAP, gymWorkout(), nowSeconds = END_S - 60))
    }

    @Test
    fun `a blank name leaves the notes empty`() {
        val row = NoopWorkoutActivity.rowFor(STRAP, gymWorkout(name = "  "), nowSeconds = END_S + 60)
        assertNull(row!!.notes)
    }

    @Test
    fun `a live workout on the strap screen over the same time counts as the same session`() = runBlocking {
        val row = NoopWorkoutActivity.rowFor(STRAP, gymWorkout(), nowSeconds = END_S + 60)!!
        repo.upsertWorkouts(listOf(WorkoutRow(STRAP, START_S + 120, END_S + 300, "Weightlifting", "manual")))
        val nearby = NoopWorkoutActivity.workoutsAround(repo, STRAP, row)
        assertTrue(WorkoutOverlap.covered(row.startTs, row.endTs, nearby.map { it.startTs to it.endTs }))
    }

    @Test
    fun `an imported workout over the same time counts as the same session`() = runBlocking {
        val row = NoopWorkoutActivity.rowFor(STRAP, gymWorkout(), nowSeconds = END_S + 60)!!
        repo.upsertWorkouts(listOf(WorkoutRow("health-connect", START_S - 60, END_S, "Strength", "health-connect")))
        val nearby = NoopWorkoutActivity.workoutsAround(repo, STRAP, row)
        assertTrue(WorkoutOverlap.covered(row.startTs, row.endTs, nearby.map { it.startTs to it.endTs }))
    }

    @Test
    fun `a walk before the workout and yesterday's run do not stop it`() = runBlocking {
        val row = NoopWorkoutActivity.rowFor(STRAP, gymWorkout(), nowSeconds = END_S + 60)!!
        repo.upsertWorkouts(
            listOf(
                WorkoutRow(STRAP, START_S - 1800, START_S + 300, "Walking", "manual"),
                WorkoutRow(STRAP, START_S - 86_400, START_S - 86_400 + 3600, "Running", "manual"),
            ),
        )
        val nearby = NoopWorkoutActivity.workoutsAround(repo, STRAP, row)
        assertEquals(2, nearby.size)
        assertFalse(WorkoutOverlap.covered(row.startTs, row.endTs, nearby.map { it.startTs to it.endTs }))
    }

    @Test
    fun `the copy is found again for removal, and only the copy`() = runBlocking {
        val row = NoopWorkoutActivity.rowFor(STRAP, gymWorkout(), nowSeconds = END_S + 60)!!
        repo.saveManualWorkout(row)
        val found = repo.workoutsUnion(STRAP, row.startTs, row.startTs)
        assertEquals(1, found.size)
        assertTrue(NoopWorkoutActivity.isCopyOf(found.single(), row))
        assertFalse(NoopWorkoutActivity.isCopyOf(found.single().copy(sport = "Running"), row))
        assertFalse(NoopWorkoutActivity.isCopyOf(found.single().copy(source = "health-connect"), row))
        assertFalse(NoopWorkoutActivity.isCopyOf(found.single().copy(startTs = row.startTs + 1), row))
    }

    private fun gymWorkout(name: String = "Push A") = FinishedWorkout(START_S * 1000 + 400, END_S * 1000 + 900, name)

    private companion object {
        const val STRAP = "my-whoop"
        const val START_S = 1_764_950_400L // 2025-12-05 16:00 UTC
        const val END_S = START_S + 50 * 60
    }
}
