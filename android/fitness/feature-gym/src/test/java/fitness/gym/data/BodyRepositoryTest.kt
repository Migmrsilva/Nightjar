package fitness.gym.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import fitness.gym.logic.BodyTrends
import fitness.gym.logic.MeasurementKind
import fitness.gym.logic.WeighIn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class BodyRepositoryTest {
    private lateinit var db: GymDatabase
    private lateinit var body: BodyRepository

    // 2026-12-06 23:30 in Berlin (22:30 UTC): late in the day, still the 6th locally.
    private var clock = 1_796_596_200_000L
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 6)

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            GymDatabase::class.java,
        ).allowMainThreadQueries().build()
        body = GymRepository(db, now = { clock }, zone = { zone }).body
    }

    @After
    fun close() = db.close()

    @Test
    fun `today is the local date`() {
        assertEquals(today, body.today())
    }

    @Test
    fun `one weigh-in a day, the second replacing the first`() = runBlocking<Unit> {
        body.setWeight(today, 81.6)
        body.setWeight(today, 81.2)
        body.setWeight(today.minusDays(1), 81.9)
        assertEquals(listOf(WeighIn(today.minusDays(1), 81.9), WeighIn(today, 81.2)), body.weighIns.first())
        body.deleteWeight(today.minusDays(1))
        assertEquals(listOf(WeighIn(today, 81.2)), body.weighIns(today.minusDays(30), today))
    }

    @Test
    fun `a weight or length outside the range is not stored`() = runBlocking<Unit> {
        body.setWeight(today, 8.0)
        body.setMeasurement(today, MeasurementKind.WAIST, 3.0)
        assertEquals(emptyList<Any>(), body.weighIns.first())
        assertEquals(emptyList<Any>(), body.measurements.first())
    }

    @Test
    fun `one measurement of each kind a day`() = runBlocking<Unit> {
        body.setMeasurement(today, MeasurementKind.WAIST, 86.0)
        body.setMeasurement(today, MeasurementKind.WAIST, 85.5)
        body.setMeasurement(today, MeasurementKind.ARM, 38.0)
        val list = body.measurements.first()
        assertEquals(2, list.size)
        assertEquals(85.5, list.first { it.kind == MeasurementKind.WAIST }.cm, 0.0)
        body.deleteMeasurement(today, MeasurementKind.ARM)
        assertEquals(listOf(MeasurementKind.WAIST), body.measurements.first().map { it.kind })
    }

    @Test
    fun `a photo's day is the local date it was taken, and deleting hands back its file`() = runBlocking<Unit> {
        val id = body.addPhoto("photo-1.jpg")
        val photo = body.photos.first().single()
        assertEquals(today, photo.date)
        assertEquals(clock, photo.takenAt)
        assertEquals(setOf("photo-1.jpg"), body.photoFileNames())
        assertEquals("photo-1.jpg", body.deletePhoto(id))
        assertNull(body.deletePhoto(id))
        assertEquals(emptySet<String>(), body.photoFileNames())
    }

    @Test
    fun `the daily log's first day averages over the week before it, like the screen`() = runBlocking<Unit> {
        // Two weeks of weigh-ins, the first week heavier.
        (0..13).forEach { back -> body.setWeight(today.minusDays(back.toLong()), if (back >= 7) 83.0 else 81.0) }
        val days = body.bodyDays(today.minusDays(3), today)
        assertEquals(4, days.size)
        val all = body.weighIns.first()
        days.forEach { assertEquals(BodyTrends.average7(all, it.date)!!.kg, it.average7Kg!!, 1e-9) }
        // Three days back the week reaches into the heavier one.
        assertEquals((3 * 83.0 + 4 * 81.0) / 7, days.first().average7Kg!!, 1e-9)
        assertEquals(81.0, days.last().average7Kg!!, 1e-9)
    }
}
