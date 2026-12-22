package fitness.gym.data

import fitness.gym.logic.BodyDay
import fitness.gym.logic.BodyTrends
import fitness.gym.logic.Measurement
import fitness.gym.logic.MeasurementKind
import fitness.gym.logic.ProgressPhoto
import fitness.gym.logic.WeighIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Body tracking (spec; D-040): weigh-ins, measurements and progress photos, in the gym database. Reached as
 * [GymRepository.body], so its writes go through the gym's one write queue (D-019).
 *
 * The photos' files are not handled here: this stores only their names, and the screen's photo store keeps the
 * files in app-private storage.
 */
class BodyRepository internal constructor(
    db: GymDatabase,
    private val now: () -> Long,
    private val zone: () -> ZoneId,
) {
    private val dao = db.bodyDao()

    val weighIns: Flow<List<WeighIn>> = dao.weightsFlow().map { rows -> rows.map { it.toWeighIn() } }

    val measurements: Flow<List<Measurement>> =
        dao.measurementsFlow().map { rows -> rows.mapNotNull { it.toMeasurement() } }

    val photos: Flow<List<ProgressPhoto>> = dao.photosFlow().map { rows -> rows.map { it.toPhoto() } }

    fun today(): LocalDate = dayOf(now())

    /** Weigh-ins from [from] to [to], both included. */
    suspend fun weighIns(from: LocalDate, to: LocalDate): List<WeighIn> =
        dao.weights(from.toString(), to.toString()).map { it.toWeighIn() }

    /**
     * One [BodyDay] per date from [from] to [to] for the daily log. Reads the six days before [from] as well, so
     * the first day's 7-day average is the same as the Body screen's.
     */
    suspend fun bodyDays(from: LocalDate, to: LocalDate): List<BodyDay> =
        BodyTrends.days(weighIns(from.minusDays(BodyTrends.AVERAGE_DAYS - 1L), to), from, to)

    /** The weigh-in for [day], replacing one already there. A weight outside [BodyTrends.WEIGHT_RANGE_KG] is ignored. */
    suspend fun setWeight(day: LocalDate, kg: Double) {
        if (kg !in BodyTrends.WEIGHT_RANGE_KG) return
        dao.upsertWeight(BodyWeightEntity(day.toString(), kg, now()))
    }

    suspend fun deleteWeight(day: LocalDate) = dao.deleteWeight(day.toString())

    /** [kind] measured on [day], replacing one already there. A length outside [BodyTrends.LENGTH_RANGE_CM] is ignored. */
    suspend fun setMeasurement(day: LocalDate, kind: MeasurementKind, cm: Double) {
        if (cm !in BodyTrends.LENGTH_RANGE_CM) return
        dao.upsertMeasurement(BodyMeasurementEntity(day.toString(), kind.key, cm, now()))
    }

    suspend fun deleteMeasurement(day: LocalDate, kind: MeasurementKind) = dao.deleteMeasurement(day.toString(), kind.key)

    /** Records the photo file [fileName], taken at [takenAt] (epoch milliseconds). Returns its id. */
    suspend fun addPhoto(fileName: String, takenAt: Long = now()): Long =
        dao.insertPhoto(ProgressPhotoEntity(day = dayOf(takenAt).toString(), takenAt = takenAt, fileName = fileName))

    /** Forgets photo [id] and returns its file name, so the caller can delete the file; null when there is none. */
    suspend fun deletePhoto(id: Long): String? {
        val photo = dao.photo(id) ?: return null
        dao.deletePhoto(id)
        return photo.fileName
    }

    /** Every photo file the database knows, so files it does not know (a cancelled camera shot) can be cleaned up. */
    suspend fun photoFileNames(): Set<String> = dao.photoFileNames().toSet()

    private fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()
}

private fun BodyWeightEntity.toWeighIn() = WeighIn(LocalDate.parse(day), kg)

private fun BodyMeasurementEntity.toMeasurement(): Measurement? =
    MeasurementKind.of(kind)?.let { Measurement(LocalDate.parse(day), it, cm) }

private fun ProgressPhotoEntity.toPhoto() = ProgressPhoto(id, LocalDate.parse(day), takenAt, fileName)
