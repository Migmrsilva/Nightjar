package fitness.daylog

import java.time.LocalDate

/**
 * One journal answer as the strap app keeps it (docs/DECISIONS.md, D-048).
 *
 * [day] is the strap app's journal day: the morning whose recovery the previous 24 hours affected, so the
 * answers describe the day before it. The insights move them to that day themselves.
 */
data class JournalAnswer(
    val day: LocalDate,
    /** The behaviour: the question folded the strap app's way (trimmed, spaces collapsed, lower case). */
    val key: String,
    /** The question as last worded, to show the user. */
    val question: String,
    val yes: Boolean,
    /** A numeric answer (drinks, mg of caffeine), null for a plain yes or no. */
    val amount: Double? = null,
)

/**
 * What the user reports about themselves in the strap app: journal answers, WHOOP history included, and the
 * daily mood check-in. Like [RecoverySource] it is the only door to that data; the app supplies the reader.
 */
interface SelfReportSource {
    /** Every journal answer from [from] to [to], both included, one per day and behaviour. */
    suspend fun journal(from: LocalDate, to: LocalDate): List<JournalAnswer>

    /** The mood check-in, 1 (awful) to 5 (great), per day that has one. */
    suspend fun mood(from: LocalDate, to: LocalDate): Map<LocalDate, Double>
}

/** One heart-rate reading from the strap. */
data class HeartRateSample(val epochSecond: Long, val bpm: Int)

/** The strap's stored heart rate, for the load of a gym session (D-048). */
interface HeartRateHistory {
    /** The user's maximum heart rate from the strap app's profile. */
    val maxHr: Int?

    /** True for a woman, false for a man, null when the profile does not say; picks the TRIMP weighting. */
    val female: Boolean? get() = null

    /** Readings from [fromEpochSecond] to [toEpochSecond], oldest first; empty when the strap was not worn. */
    suspend fun samples(fromEpochSecond: Long, toEpochSecond: Long): List<HeartRateSample>
}
