package fitness.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android compiles regular expressions with ICU, which refuses a brace that is neither escaped nor part of a
 * `{n}` / `{n,m}` count. The JVM these tests run on accepts it, so such a pattern passes every unit test and
 * crashes on the phone (it did: the prompt placeholder pattern, the first time a food photo was read). This
 * reads every `Regex(...)` literal in the fitness modules and holds them to ICU's rule.
 */
class AndroidRegexTest {
    private val count = Regex("""\{\d+(?:,\d*)?\}""")

    /** True when every brace in [pattern] is escaped or closes a count, as ICU needs. */
    private fun icuSafe(pattern: String): Boolean {
        var i = 0
        while (i < pattern.length) {
            when (pattern[i]) {
                '\\' -> {
                    i++
                    // \p{L}, \P{M}, \x{263A}, \N{name}: the braces belong to the escape.
                    if (i + 1 < pattern.length && pattern[i] in "pPxN" && pattern[i + 1] == '{') {
                        i = pattern.indexOf('}', i).takeIf { it >= 0 } ?: return false
                    }
                }
                '{' -> {
                    val quantifier = count.matchAt(pattern, i) ?: return false
                    i = quantifier.range.last
                }
                '}' -> return false
            }
            i++
        }
        return true
    }

    private val literal = Regex("Regex\\(\\s*(?:\"\"\"(.*?)\"\"\"|\"((?:\\\\.|[^\"\\\\])*)\")", RegexOption.DOT_MATCHES_ALL)

    /** Every `Regex("...")` pattern in the fitness modules' main sources, as the regex engine sees it. */
    private fun patterns(): List<Pair<String, String>> {
        val root = File("..").canonicalFile
        val sources = root.listFiles().orEmpty()
            .map { File(it, "src/main/java") }
            .filter { it.isDirectory }
            .flatMap { dir -> dir.walk().filter { it.extension == "kt" }.toList() }
        return sources.flatMap { file ->
            literal.findAll(file.readText()).map { match ->
                val raw = match.groups[1]?.value
                val pattern = raw ?: match.groupValues[2].replace("\\\\", "\u0000").replace("\\\"", "\"")
                    .replace("\\$", "$").replace("\u0000", "\\")
                "${file.relativeTo(root)}: $pattern" to pattern
            }.toList()
        }
    }

    @Test
    fun checkerKnowsIcuBraces() {
        assertFalse(icuSafe("""\{\{\w+}}"""))
        assertFalse(icuSafe("""a{b"""))
        assertTrue(icuSafe("""\{\{\w+\}\}"""))
        assertTrue(icuSafe("""\d{2}-\d{1,3}x{4,}"""))
        assertTrue(icuSafe("""^\[(\w+)]\s*$"""))
        assertTrue(icuSafe("""[^\p{L}\p{N}]+"""))
        assertFalse(icuSafe("""\p{L}}"""))
    }

    @Test
    fun everyFitnessRegexCompilesOnAndroid() {
        val found = patterns()
        assertTrue("the scan found no patterns; is the working directory the module?", found.size > 10)
        assertEquals(emptyList<String>(), found.filterNot { icuSafe(it.second) }.map { it.first })
    }
}
