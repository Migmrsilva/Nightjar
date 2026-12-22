package com.noop.fork

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.analytics.HydrationGoal
import com.noop.analytics.HydrationStore
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * FORK: the Meals tab's fluids through NOOP's own hydration store (docs/FORK_CHANGES.md, FC-012; D-060), against
 * a real Room database with the strap app's schema. The point is one fact: what Meals shows and adds is what
 * NOOP's Hydration screen and Today card read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class NoopFluidsTest {

    private lateinit var db: WhoopDatabase
    private lateinit var repo: WhoopRepository
    private val effort = MutableStateFlow<Double?>(null)
    private var sex = "male"
    private lateinit var fluids: NoopFluids

    @Before
    fun openDatabase() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            WhoopDatabase::class.java,
        ).allowMainThreadQueries().build()
        repo = WhoopRepository(db.whoopDao())
        fluids = NoopFluids(repo, sex = { sex }, effort = effort)
    }

    @After
    fun closeDatabase() {
        db.close()
    }

    @Test
    fun `an empty day against the strap app's goal`() = runBlocking {
        val day = fluids.today.first()
        assertEquals(0, day.drunkMl)
        assertEquals(HydrationGoal.dailyGoalMl("male", null), day.goalMl)
        assertEquals(3700, day.goalMl)
    }

    @Test
    fun `drinks added on Meals are NOOP's hydration total`() = runBlocking {
        fluids.add(250)
        fluids.add(500)
        assertEquals(750, fluids.today.first().drunkMl)
        assertEquals(750.0, HydrationStore.total(repo), 0.0)
    }

    @Test
    fun `a drink logged on NOOP's own screen shows on Meals`() = runBlocking {
        fluids.add(250)
        HydrationStore.log(repo, HydrationGoal.CUP_ML)
        assertEquals(250 + HydrationGoal.CUP_ML, fluids.today.first().drunkMl)
    }

    @Test
    fun `imported water counts, as on NOOP's screen`() = runBlocking {
        HydrationStore.setImported(repo, mapOf(HydrationStore.dayKey() to 300.0))
        fluids.add(500)
        assertEquals(800, fluids.today.first().drunkMl)
        assertEquals(HydrationStore.total(repo).toInt(), fluids.today.first().drunkMl)
    }

    @Test
    fun `undo takes the glass off and never goes below zero`() = runBlocking {
        fluids.add(500)
        fluids.remove(250)
        assertEquals(250, fluids.today.first().drunkMl)
        fluids.remove(500)
        assertEquals(0, fluids.today.first().drunkMl)
    }

    @Test
    fun `undo leaves imported water alone`() = runBlocking {
        HydrationStore.setImported(repo, mapOf(HydrationStore.dayKey() to 300.0))
        fluids.add(250)
        fluids.remove(250)
        assertEquals(300, fluids.today.first().drunkMl)
    }

    @Test
    fun `the goal follows today's effort and the profile`() = runBlocking {
        effort.value = 50.0
        assertEquals(HydrationGoal.dailyGoalMl("male", 50.0), fluids.today.first().goalMl)
        assertEquals(4050, fluids.today.first().goalMl)
        sex = "female"
        effort.value = 100.0
        assertEquals(3400, fluids.today.first().goalMl)
    }
}
