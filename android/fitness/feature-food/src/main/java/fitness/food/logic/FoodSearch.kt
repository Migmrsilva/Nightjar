package fitness.food.logic

import java.text.Normalizer

/** A food as search sees it. */
data class SearchItem(val id: Long, val name: String, val brand: String?)

/**
 * Food search (spec: "Recent and frequent foods sit at the top of search"). Pure Kotlin.
 *
 * Every word typed must appear somewhere in the name or brand, ignoring case and accents, so "kip fil" finds
 * "Kipfilet" and "creme" finds "crème fraîche"; a plural also finds the singular ("eggs" finds "Egg").
 * Foods the user has logged come first, then how well the name matches, then foods named as eaten
 * (cooked, roasted, canned) before dry or raw forms, then how often they were logged, then shorter names.
 */
object FoodSearch {
    const val DEFAULT_LIMIT = 60

    private val marks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    /** Named as it is eaten. */
    private val READY = setOf(
        "cooked", "boiled", "roasted", "baked", "grilled", "steamed", "fried", "braised", "broiled", "stewed",
        "poached", "scrambled", "canned", "prepared", "toasted", "gebakken", "gekookt",
    )

    /** Named as it comes from the box or the field before cooking. */
    private val NOT_READY = setOf("dry", "uncooked", "unprepared", "crude", "flour", "powder", "dehydrated", "mix", "rauw")

    /** Lower case, accents removed, anything but letters and digits turned into single spaces. */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(marks, "")
            .lowercase()
            .replace(separators, " ")
            .trim()

    /** Foods with their names normalized once, so each keystroke only compares. */
    class Prepared internal constructor(internal val entries: List<Entry>)

    internal class Entry(val item: SearchItem, val name: String, val haystack: String, val form: Int)

    fun prepare(items: List<SearchItem>): Prepared = Prepared(
        items.map { item ->
            val name = normalize(item.name)
            val haystack = if (item.brand.isNullOrBlank()) name else name + " " + normalize(item.brand)
            Entry(item, name, haystack, formOf(name))
        },
    )

    fun rank(
        items: List<SearchItem>,
        query: String,
        uses: Map<Long, Int> = emptyMap(),
        limit: Int = DEFAULT_LIMIT,
    ): List<SearchItem> = rank(prepare(items), query, uses, limit)

    fun rank(
        prepared: Prepared,
        query: String,
        uses: Map<Long, Int> = emptyMap(),
        limit: Int = DEFAULT_LIMIT,
    ): List<SearchItem> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ')
        // Typing "raw", "dry" or "cooked" says which form is wanted: then form does not reorder.
        val formMatters = words.none { it in READY || it in NOT_READY || it == "raw" }
        return prepared.entries.asSequence()
            .mapNotNull { e ->
                val matched = words.map { w -> matchedForm(e.haystack, w) ?: return@mapNotNull null }
                Scored(e.item, matchScore(e.name, matched.joinToString(" "), matched[0]), if (formMatters) e.form else 0, e.name.length)
            }
            .sortedWith(
                compareByDescending<Scored> { (uses[it.item.id] ?: 0) > 0 }
                    .thenByDescending { it.score }
                    .thenByDescending { it.form }
                    .thenByDescending { uses[it.item.id] ?: 0 }
                    .thenBy { it.nameLength }
                    .thenBy { it.item.name },
            )
            .take(limit)
            .map { it.item }
            .toList()
    }

    /** The word as typed when it appears; else its singular ("eggs" to "egg"); null when neither does. */
    private fun matchedForm(haystack: String, word: String): String? = when {
        haystack.contains(word) -> word
        word.length > 3 && word.endsWith('s') && haystack.contains(word.dropLast(1)) -> word.dropLast(1)
        else -> null
    }

    /**
     * 4: the name starts with what was typed, as whole words; 3: it starts with it ("egg" in "eggplant");
     * 2: a word of the name starts with the first word; 1: elsewhere.
     */
    private fun matchScore(name: String, query: String, firstWord: String): Int = when {
        name == query || name.startsWith("$query ") -> 4
        name.startsWith(query) -> 3
        name.split(' ').any { it.startsWith(firstWord) } -> 2
        else -> 1
    }

    /** 1: named as eaten; -1: named dry or uncooked; 0: neither or both. */
    private fun formOf(name: String): Int {
        val words = name.split(' ')
        val ready = words.any { it in READY }
        val notReady = words.any { it in NOT_READY }
        return when {
            ready && !notReady -> 1
            notReady && !ready -> -1
            else -> 0
        }
    }

    private data class Scored(val item: SearchItem, val score: Int, val form: Int, val nameLength: Int)
}
