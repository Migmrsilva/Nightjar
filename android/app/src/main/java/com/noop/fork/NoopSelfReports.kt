package com.noop.fork

import android.content.Context
import com.noop.NoopApplication
import com.noop.data.JournalEntry
import com.noop.data.MoodStore
import com.noop.data.WhoopRepository
import com.noop.ui.JOURNAL_DEVICE_ID
import com.noop.ui.ProfileStore
import com.noop.ui.mergeJournalEntries
import com.noop.ui.normJournalKey
import fitness.daylog.HeartRateHistory
import fitness.daylog.HeartRateSample
import fitness.daylog.JournalAnswer
import fitness.daylog.SelfReportSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * FORK: the journal, the mood check-in and the strap's stored heart rate for the fitness insights
 * (docs/FORK_CHANGES.md, FC-004; docs/DECISIONS.md, D-048).
 *
 * Lives in `:app` because it calls the strap app's own repository and journal helpers, which a library module
 * cannot see (D-007). It reads the journal the way the strap app's own insights do: the imported WHOOP history
 * and the answers logged here, the latter winning, with each wording folded onto one behaviour by [normJournalKey],
 * so a renamed or re-imported question stays one behaviour.
 */
internal class NoopSelfReports(
    private val repository: () -> WhoopRepository,
    private val deviceId: () -> String,
    private val profile: () -> Int?,
    private val sex: () -> String? = { null },
) : SelfReportSource, HeartRateHistory {

    constructor(app: NoopApplication) : this(
        repository = { app.repository },
        // The active strap is read on every call, so re-pairing needs no restart.
        deviceId = { app.activeDeviceId },
        profile = { maxHrOf(app) },
        sex = { sexOf(app) },
    )

    override suspend fun journal(from: LocalDate, to: LocalDate): List<JournalAnswer> = withContext(Dispatchers.IO) {
        val repo = repository()
        val first = from.toString()
        val last = to.toString()
        answers(repo.journal(IMPORTED_JOURNAL_ID, first, last), repo.journal(JOURNAL_DEVICE_ID, first, last))
    }

    override suspend fun mood(from: LocalDate, to: LocalDate): Map<LocalDate, Double> = withContext(Dispatchers.IO) {
        MoodStore(repository()).moodSeries(from.toString(), to.toString())
            .mapNotNull { (day, value) -> runCatching { LocalDate.parse(day) }.getOrNull()?.let { it to value } }
            .toMap()
    }

    override val maxHr: Int? get() = profile()

    override val female: Boolean? get() = when (sex()) {
        "female" -> true
        "male" -> false
        else -> null
    }

    override suspend fun samples(fromEpochSecond: Long, toEpochSecond: Long): List<HeartRateSample> =
        withContext(Dispatchers.IO) {
            repository().hrSamplesForDevice(deviceId(), fromEpochSecond, toEpochSecond, MAX_SAMPLES)
                .map { HeartRateSample(it.ts, it.bpm) }
        }

    companion object {
        /** The strap app's device id for imported WHOOP history, as its own insights read it. */
        const val IMPORTED_JOURNAL_ID = "my-whoop"

        /** Enough for a three-hour session at one reading a second. */
        const val MAX_SAMPLES = 12_000

        private fun maxHrOf(context: Context): Int? = ProfileStore.from(context).hrMax.takeIf { it in 100..240 }

        /** Only a sex the user saved: [ProfileStore] answers "male" for nobody (as in [NoopProfileHints]). */
        private fun sexOf(context: Context): String? {
            val prefs = context.getSharedPreferences(ProfileStore.PREFS, Context.MODE_PRIVATE)
            return ProfileStore(prefs).sex.takeIf { prefs.contains("sex") }
        }

        /**
         * One answer per day and behaviour, as [mergeJournalEntries] merges them and then folded by
         * [normJournalKey]: answers logged here win over imported ones for the same day, as in the strap app, and
         * the question shown is the latest wording of each behaviour.
         */
        fun answers(imported: List<JournalEntry>, native: List<JournalEntry>): List<JournalAnswer> {
            val ordered = imported + native
            val byDayAndKey = LinkedHashMap<Pair<String, String>, JournalEntry>()
            for (entry in ordered) {
                val key = normJournalKey(entry.question)
                if (key.isNotEmpty()) byDayAndKey[entry.day to key] = entry
            }
            val wording = ordered.sortedBy { it.day }.associate { normJournalKey(it.question) to it.question.trim() }
            return byDayAndKey.mapNotNull { (key, entry) ->
                val day = runCatching { LocalDate.parse(key.first) }.getOrNull() ?: return@mapNotNull null
                JournalAnswer(day, key.second, wording.getValue(key.second), entry.answeredYes, entry.numericValue)
            }.sortedWith(compareBy({ it.day }, { it.key }))
        }
    }
}
