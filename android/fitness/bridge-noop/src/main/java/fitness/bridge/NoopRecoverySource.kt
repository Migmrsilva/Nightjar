package fitness.bridge

import fitness.daylog.DailyMetrics
import fitness.daylog.RecoverySource
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

/**
 * [RecoverySource] backed by the strap app's stored daily metrics.
 *
 * [reader] returns the strap app's row for one local day, or null when there is none. [rangeReader], when
 * given, returns every row from one day to another in one read (the insights job reads weeks at a time).
 * Both are supplied by the app module (`com.noop.fork.NoopRecoveryReader`), the only code that touches
 * the strap app's classes. A failed read is reported to [onError] and returned as no data, so a broken read
 * degrades to "no strap data" instead of crashing a workout screen.
 */
class NoopRecoverySource(
    private val reader: suspend (LocalDate) -> NoopDayRow?,
    private val onError: (Throwable) -> Unit = {},
    private val rangeReader: (suspend (LocalDate, LocalDate) -> List<NoopDayRow>)? = null,
) : RecoverySource {

    override suspend fun dailyMetricsRange(from: LocalDate, to: LocalDate): Map<LocalDate, DailyMetrics> {
        val read = rangeReader ?: return super.dailyMetricsRange(from, to)
        val rows = try {
            read(from, to)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            return emptyMap()
        }
        val days = sortedMapOf<LocalDate, DailyMetrics>()
        for (row in rows) {
            val date = runCatching { LocalDate.parse(row.day) }.getOrNull() ?: continue
            if (date.isBefore(from) || date.isAfter(to)) continue
            NoopMetricsMapper.toDailyMetrics(date, row)?.let { days[date] = it }
        }
        return days
    }

    override suspend fun dailyMetrics(date: LocalDate): DailyMetrics? {
        val row = try {
            reader(date)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(e)
            return null
        }
        return NoopMetricsMapper.toDailyMetrics(date, row)
    }
}
