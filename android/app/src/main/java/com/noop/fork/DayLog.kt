package com.noop.fork

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import fitness.ui.DayLogFile
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** What one line of the day log is about. [raw] is stored, so it never changes. */
internal enum class LogKind(val raw: String) {
    WATER("water"), COFFEE("coffee"), TEA("tea"), SUPPLEMENT("supplement"), NOTE("note");

    companion object {
        fun of(raw: String?): LogKind? = entries.firstOrNull { it.raw == raw }
    }
}

/**
 * One thing logged at a moment. [amount] is millilitres for water and tea and milligrams of caffeine for coffee
 * (null when not given). [ref] is the id of the matching row in NOOP's caffeine log, so removing one removes both.
 */
internal data class LogEvent(
    val id: String,
    val ts: Long,
    val kind: LogKind,
    val name: String? = null,
    val amount: Double? = null,
    val ref: String? = null,
)

/** When a supplement is meant to be taken. */
internal enum class StackSlot(val raw: String) { MORNING("morning"), EVENING("evening") }

/** One supplement in the stack. A day's intake is a [LogEvent] of kind SUPPLEMENT carrying this [name]. */
internal data class Supplement(val id: String, val name: String, val dose: String?, val slot: StackSlot)

/**
 * FORK: what was logged and when, for the Timeline, plus the supplement stack (docs/FORK_CHANGES.md, FC-013).
 *
 * NOOP keeps a day's water as one total, and caffeine for 48 hours; neither can draw a day in order. This keeps
 * the moments, in the fork's own preference file, one key per day. It is never a second source for a total: the
 * day's water is always read from NOOP's hydration store (D-061). The file is part of the fitness backup.
 */
internal class DayLog(private val prefs: SharedPreferences, private val zone: () -> ZoneId = ZoneId::systemDefault) {

    fun day(day: LocalDate): List<LogEvent> = decodeEvents(prefs.getString(dayKey(day), null)).sortedBy { it.ts }

    fun add(event: LogEvent) {
        val day = Instant.ofEpochSecond(event.ts).atZone(zone()).toLocalDate()
        write(day, day(day) + event)
    }

    fun remove(event: LogEvent) {
        val day = Instant.ofEpochSecond(event.ts).atZone(zone()).toLocalDate()
        write(day, day(day).filterNot { it.id == event.id })
    }

    fun stack(): List<Supplement> = decodeStack(prefs.getString(KEY_STACK, null))

    fun setStack(items: List<Supplement>) {
        prefs.edit().putString(KEY_STACK, encodeStack(items)).apply()
        revision++
    }

    private fun write(day: LocalDate, events: List<LogEvent>) {
        prefs.edit().apply {
            if (events.isEmpty()) remove(dayKey(day)) else putString(dayKey(day), encodeEvents(events.sortedBy { it.ts }))
        }.apply()
        revision++
    }

    companion object {
        private const val KEY_STACK = "stack"
        private fun dayKey(day: LocalDate) = "day:$day"

        /** Goes up on every change, so a screen reading the log redraws. */
        var revision by mutableIntStateOf(0)
            private set

        fun of(context: Context) = DayLog(context.applicationContext.getSharedPreferences(DayLogFile.NAME, Context.MODE_PRIVATE))

        fun newId(): String = UUID.randomUUID().toString()

        fun encodeEvents(events: List<LogEvent>): String = JSONArray().apply {
            events.forEach { e ->
                put(
                    JSONObject().put("id", e.id).put("ts", e.ts).put("kind", e.kind.raw)
                        .putOpt("name", e.name).putOpt("amount", e.amount).putOpt("ref", e.ref),
                )
            }
        }.toString()

        /** Reads what it can; a damaged line is skipped rather than losing the day. */
        fun decodeEvents(raw: String?): List<LogEvent> = objects(raw).mapNotNull { o ->
            val ts = o.optLong("ts", 0L).takeIf { it > 0 } ?: return@mapNotNull null
            LogEvent(
                id = o.optString("id").ifEmpty { return@mapNotNull null },
                ts = ts,
                kind = LogKind.of(o.optString("kind")) ?: return@mapNotNull null,
                name = o.optString("name").ifEmpty { null },
                amount = if (o.has("amount")) o.optDouble("amount").takeIf { it.isFinite() } else null,
                ref = o.optString("ref").ifEmpty { null },
            )
        }

        fun encodeStack(items: List<Supplement>): String = JSONArray().apply {
            items.forEach { put(JSONObject().put("id", it.id).put("name", it.name).putOpt("dose", it.dose).put("slot", it.slot.raw)) }
        }.toString()

        fun decodeStack(raw: String?): List<Supplement> = objects(raw).mapNotNull { o ->
            Supplement(
                id = o.optString("id").ifEmpty { return@mapNotNull null },
                name = o.optString("name").ifEmpty { return@mapNotNull null },
                dose = o.optString("dose").ifEmpty { null },
                slot = StackSlot.entries.firstOrNull { it.raw == o.optString("slot") } ?: StackSlot.MORNING,
            )
        }

        private fun objects(raw: String?): List<JSONObject> {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }
    }
}
