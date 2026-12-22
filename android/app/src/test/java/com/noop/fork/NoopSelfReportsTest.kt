package com.noop.fork

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.HrSample
import com.noop.data.JournalEntry
import com.noop.data.MoodStore
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import com.noop.ui.JOURNAL_DEVICE_ID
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
import java.time.LocalDate

/**
 * FORK: the journal, mood and heart-rate read path below the UI (docs/FORK_CHANGES.md, FC-004; D-048).
 *
 * A real Room database with the strap app's own schema, read through the same [NoopSelfReports] the insights
 * use, so the imported WHOOP journal, the answers logged here and the mood check-in arrive as the strap app
 * stores them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class NoopSelfReportsTest {

    private lateinit var db: WhoopDatabase
    private lateinit var repo: WhoopRepository
    private lateinit var reports: NoopSelfReports

    @Before
    fun openDatabase() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            WhoopDatabase::class.java,
        ).allowMainThreadQueries().build()
        repo = WhoopRepository(db.whoopDao())
        reports = NoopSelfReports(repository = { repo }, deviceId = { STRAP }, profile = { 191 })
    }

    @After
    fun closeDatabase() {
        db.close()
    }

    @Test
    fun `imported and native answers merge into one behaviour per day, native winning`() = runBlocking<Unit> {
        repo.upsertJournal(
            listOf(
                imported("2026-12-01", "Drank alcohol?", yes = true),
                imported("2026-12-02", "Drank  Alcohol? ", yes = true),
                imported("2026-12-02", "Caffeine after 2pm?", yes = false),
                imported("2026-12-09", "Drank alcohol?", yes = true),
            ),
        )
        repo.upsertJournal(
            listOf(
                JournalEntry(JOURNAL_DEVICE_ID, "2026-12-02", "drank alcohol?", answeredYes = true, numericValue = 3.0),
                JournalEntry(JOURNAL_DEVICE_ID, "2026-12-03", "Drank alcohol?", answeredYes = false),
            ),
        )

        val answers = reports.journal(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3))

        assertEquals(4, answers.size)
        val alcohol = answers.filter { it.key == "drank alcohol?" }
        assertEquals(listOf("2026-12-01", "2026-12-02", "2026-12-03"), alcohol.map { it.day.toString() })
        // The native answer wins on the 2nd, amount and all.
        assertEquals(3.0, alcohol[1].amount!!, 0.0)
        assertFalse(alcohol[2].yes)
        // The latest wording names the behaviour.
        assertTrue(alcohol.all { it.question == "Drank alcohol?" })
        val caffeine = answers.single { it.key == "caffeine after 2pm?" }
        assertFalse(caffeine.yes)
        assertNull(caffeine.amount)
    }

    @Test
    fun `mood reads the check-in by day`() = runBlocking<Unit> {
        val store = MoodStore(repo)
        store.setMood("2026-12-01", 2.0)
        store.setMood("2026-12-03", 5.0)
        store.setMood("2026-12-09", 4.0)

        val mood = reports.mood(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3))

        assertEquals(mapOf(LocalDate.of(2026, 12, 1) to 2.0, LocalDate.of(2026, 12, 3) to 5.0), mood)
    }

    @Test
    fun `heart rate reads the active strap's samples in the span`() = runBlocking<Unit> {
        repo.insertHr(
            listOf(
                HrSample(STRAP, 1_000, 90),
                HrSample(STRAP, 1_060, 140),
                HrSample(STRAP, 5_000, 70),
                HrSample("other-strap", 1_030, 150),
            ),
        )

        val samples = reports.samples(900, 2_000)

        assertEquals(listOf(1_000L to 90, 1_060L to 140), samples.map { it.epochSecond to it.bpm })
        assertEquals(191, reports.maxHr)
        // Sex only when the profile holds one.
        assertNull(reports.female)
        assertEquals(true, NoopSelfReports({ repo }, { STRAP }, { 191 }, sex = { "female" }).female)
        assertEquals(false, NoopSelfReports({ repo }, { STRAP }, { 191 }, sex = { "male" }).female)
    }

    private fun imported(day: String, question: String, yes: Boolean) =
        JournalEntry(NoopSelfReports.IMPORTED_JOURNAL_ID, day, question, answeredYes = yes)

    private companion object {
        const val STRAP = "strap-1"
    }
}
