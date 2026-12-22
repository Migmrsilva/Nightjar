package com.noop.fork

import java.time.LocalTime

/** Something the user typed, understood well enough to log. */
internal sealed interface Draft {
    /** [each] is millilitres for water and tea, milligrams of caffeine for coffee; null when not said. */
    data class Drink(val kind: LogKind, val count: Int, val each: Double?) : Draft

    /** [minutes] is null when no length was said, so the screen asks instead of guessing. */
    data class Session(val sport: String, val minutes: Int?) : Draft

    data class Take(val name: String, val dose: String?) : Draft

    /** Food goes to the Meals screen, which knows portions. */
    data class Meal(val text: String) : Draft

    data class Note(val text: String) : Draft
}

/** A clock time as typed. [ambiguous] means no am/pm was given with an hour up to 12. */
internal data class SaidTime(val hour: Int, val minute: Int, val ambiguous: Boolean) {
    /** The latest moment of today at or before [now] this can mean, or its plain reading if both are ahead. */
    fun resolve(now: LocalTime): LocalTime {
        val plain = LocalTime.of(hour % 24, minute)
        if (!ambiguous) return plain
        val evening = LocalTime.of((hour % 12) + 12, minute)
        val morning = LocalTime.of(hour % 12, minute)
        return listOf(evening, morning).firstOrNull { !it.isAfter(now) } ?: morning
    }
}

internal data class ParsedEntry(val draft: Draft, val time: SaidTime?)

/**
 * FORK: turns "2 coffees and a 30 min run" into things to log (docs/FORK_CHANGES.md, FC-013). Plain rules on the
 * phone, no model and no network. What it cannot place becomes a note with the words as typed, and nothing is
 * saved before the user has seen how it was read.
 */
internal object LogParser {
    private val splitter = Regex("""\s*(?:,|;|\n|\+|&|\band\b|\bthen\b|\bplus\b)\s*""", RegexOption.IGNORE_CASE)
    private val clock = Regex("""\b(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b|\b(?:at\s+)(\d{1,2})(?::(\d{2}))?(?!\s*(?:min|m\b|h|km|ml|mg|g\b|l\b))|\b(\d{1,2}):(\d{2})\b""", RegexOption.IGNORE_CASE)
    private val volume = Regex("""(\d+(?:[.,]\d+)?)\s*(ml|cl|dl|litres?|liters?|l)\b""", RegexOption.IGNORE_CASE)
    private val caffeine = Regex("""(\d+)\s*mg\b""", RegexOption.IGNORE_CASE)
    private val dose = Regex("""(\d+(?:[.,]\d+)?)\s*(mg|mcg|µg|ug|g|iu)\b""", RegexOption.IGNORE_CASE)
    private val hours = Regex("""(\d+(?:[.,]\d+)?)\s*(?:h|hrs?|hours?)(?:\s*(\d{1,2})(?:\s*(?:m|mins?|minutes?))?)?\b""", RegexOption.IGNORE_CASE)
    private val minutes = Regex("""(\d+)\s*-?\s*(?:m|mins?|minutes?)\b""", RegexOption.IGNORE_CASE)
    private val count = Regex("""^(\d{1,2})\s*(?:x\s*)?(?=[a-z])""", RegexOption.IGNORE_CASE)

    private val numberWords = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "couple" to 2,
    )
    private val coffee = Regex("""\b(coffees?|espressos?|lattes?|cappuccinos?|americanos?|flat whites?|cortados?|macchiatos?)\b""", RegexOption.IGNORE_CASE)
    private val tea = Regex("""\b(teas?|matchas?)\b""", RegexOption.IGNORE_CASE)
    private val water = Regex("""\b(waters?|h2o)\b""", RegexOption.IGNORE_CASE)
    private val meal = Regex("""\b(breakfast|lunch|dinner|snacks?|meals?|ate|eat|brunch)\b""", RegexOption.IGNORE_CASE)
    private val glass = Regex("""\bglass(?:es)?\b""", RegexOption.IGNORE_CASE)
    private val bottle = Regex("""\bbottles?\b""", RegexOption.IGNORE_CASE)

    private val supplements = listOf(
        "Magnesium", "Creatine", "Vitamin D", "Vitamin C", "Vitamin B12", "Omega 3", "Fish oil", "Zinc", "Iron", "Melatonin",
        "Ashwagandha", "Collagen", "Multivitamin", "Probiotic", "Electrolytes", "L-theanine", "Glycine",
    )

    /** How sports are said, to NOOP's catalogue names. Longer phrases first. */
    private val sports: List<Pair<Regex, String>> = listOf(
        "treadmill" to "Treadmill run", "ran|run|runs|running|jog|jogged|jogging" to "Running",
        "walk|walked|walking|walks" to "Walking", "hike|hiked|hiking" to "Hiking",
        "indoor cycle|indoor bike|spin|spinning|stationary bike" to "Indoor cycle",
        "ride|rode|bike|biked|biking|cycle|cycled|cycling" to "Cycling",
        "swim|swam|swimming" to "Pool swim", "gym|lift|lifted|lifting|weights|strength|weight training" to "Strength",
        "yoga" to "Yoga", "pilates" to "Pilates", "stretch|stretched|stretching" to "Stretching",
        "rowing|rowed|row" to "Rowing", "hiit" to "HIIT", "padel" to "Padel", "tennis" to "Tennis",
        "football|soccer" to "Soccer", "basketball" to "Basketball", "boxing|boxed" to "Boxing", "climb|climbed|climbing|bouldering" to "Climbing",
        "surf|surfed|surfing" to "Surfing", "dance|danced|dancing" to "Dancing", "meditate|meditated|meditation" to "Meditation",
        "elliptical" to "Elliptical", "crossfit" to "CrossFit",
    ).map { (words, name) -> Regex("""\b(?:$words)\b""", RegexOption.IGNORE_CASE) to name }

    /** [known] are the names in the user's own stack, matched before the built-in list. */
    fun parse(text: String, known: List<String> = emptyList(), catalogue: List<String> = emptyList()): List<ParsedEntry> {
        val parts = text.split(splitter).map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<ParsedEntry>()
        for (part in parts) {
            val entry = read(part, known, catalogue)
            val last = out.lastOrNull()
            // "mac and cheese": two unknown halves were one note.
            if (entry.draft is Draft.Note && last?.draft is Draft.Note) {
                out[out.lastIndex] = ParsedEntry(Draft.Note(text.substringFrom((last.draft as Draft.Note).text, entry.draft.text)), last.time ?: entry.time)
            } else {
                out += entry
            }
        }
        return out
    }

    private fun String.substringFrom(first: String, last: String): String {
        val a = indexOf(first)
        val b = lastIndexOf(last)
        return if (a in 0..b) substring(a, b + last.length) else "$first, $last"
    }

    private fun read(raw: String, known: List<String>, catalogue: List<String>): ParsedEntry {
        val time = clock.find(raw)?.let { m ->
            val g = m.groupValues
            when {
                g[3].isNotEmpty() -> {
                    val h = g[1].toInt()
                    if (h !in 1..12) null else SaidTime((h % 12) + if (g[3].equals("pm", true)) 12 else 0, g[2].toIntOrNull() ?: 0, ambiguous = false)
                }
                g[4].isNotEmpty() -> clockOf(g[4].toInt(), g[5].toIntOrNull() ?: 0)
                else -> clockOf(g[6].toInt(), g[7].toInt())
            }?.takeIf { it.minute in 0..59 }
        }
        val s = (if (time != null) clock.replaceFirst(raw, " ") else raw).replace(Regex("\\s+"), " ").trim()
        return ParsedEntry(draft(s, raw, known, catalogue), time)
    }

    private fun clockOf(h: Int, m: Int): SaidTime? = if (h in 0..23) SaidTime(h, m, ambiguous = h in 1..12) else null

    private fun draft(s: String, raw: String, known: List<String>, catalogue: List<String>): Draft {
        val n = countOf(s)
        val ml = volume.find(s)?.let { m ->
            val v = m.groupValues[1].replace(',', '.').toDouble()
            when (m.groupValues[2].lowercase()) {
                "ml" -> v
                "cl" -> v * 10
                "dl" -> v * 100
                else -> v * 1000
            }
        } ?: if (bottle.containsMatchIn(s)) 500.0 else if (glass.containsMatchIn(s)) 250.0 else null

        (known + supplements).firstOrNull { name -> Regex("""\b${Regex.escape(name)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(s) }?.let { name ->
            return Draft.Take(name, dose.find(s)?.let { "${it.groupValues[1]} ${it.groupValues[2]}" })
        }
        if (coffee.containsMatchIn(s)) return Draft.Drink(LogKind.COFFEE, n, caffeine.find(s)?.groupValues?.get(1)?.toDouble())
        if (tea.containsMatchIn(s)) return Draft.Drink(LogKind.TEA, n, ml)
        if (water.containsMatchIn(s) || (ml != null && Regex("""^[\d.,\s]*(ml|cl|dl|l|litres?|liters?)$""", RegexOption.IGNORE_CASE).matches(s))) {
            return Draft.Drink(LogKind.WATER, n, ml)
        }
        val said = sports.firstOrNull { it.first.containsMatchIn(s) }?.second
            ?: catalogue.firstOrNull { it.length > 3 && Regex("""\b${Regex.escape(it)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(s) }
        if (said != null) return Draft.Session(said, lengthOf(s))
        if (meal.containsMatchIn(s)) return Draft.Meal(raw)
        return Draft.Note(raw)
    }

    private fun countOf(s: String): Int {
        count.find(s)?.let { m ->
            // "500ml water" and "30 min run" start with a number that is not a count.
            if (!volume.matchesAtStart(s) && !minutes.matchesAtStart(s) && !hours.matchesAtStart(s) && !dose.matchesAtStart(s)) {
                return m.groupValues[1].toInt().coerceIn(1, 12)
            }
        }
        return numberWords[s.substringBefore(' ').lowercase()] ?: 1
    }

    private fun Regex.matchesAtStart(s: String) = find(s)?.range?.first == 0

    internal fun lengthOf(s: String): Int? {
        if (Regex("""\bhalf (?:an |a )?hour\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return 30
        hours.find(s)?.let { m ->
            val h = m.groupValues[1].replace(',', '.').toDouble()
            return ((h * 60).toInt() + (m.groupValues[2].toIntOrNull() ?: 0)).takeIf { it in 1..1440 }
        }
        if (Regex("""\ban hour\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return 60
        return minutes.find(s)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..1440 }
    }
}
