package fitness.ai

/**
 * A prompt file from core-ai/prompts: notes, then a `[system]` section and a `[user]` section. `{{name}}` in
 * the user section is filled in per request. A changed prompt gets a new file with the next version number,
 * so an answer can always be traced to the exact words that asked for it.
 */
class Prompt(val name: String, val system: String, private val userTemplate: String) {
    fun user(values: Map<String, String> = emptyMap()): String {
        val filled = values.entries.fold(userTemplate) { text, (key, value) -> text.replace("{{$key}}", value) }
        check(!placeholder.containsMatchIn(filled)) { "$name: no value for ${placeholder.find(filled)?.value}" }
        return filled
    }

    private companion object {
        // Every brace escaped: Android's ICU regex refuses a bare `}` that the JVM accepts (AndroidRegexTest).
        val placeholder = Regex("""\{\{\w+\}\}""")
    }
}

object Prompts {
    const val IDENTIFY_FOODS = "identify_foods.v1.txt"
    const val SUMMARIZE_WEEK = "summarize_week.v2.txt"
    const val DRAFT_PROGRAM = "draft_program.v1.txt"

    private val cache = mutableMapOf<String, Prompt>()

    /** Reads a prompt shipped as a Java resource (build.gradle.kts adds core-ai/prompts). */
    fun load(file: String): Prompt = synchronized(cache) {
        cache.getOrPut(file) {
            val stream = Prompts::class.java.classLoader?.getResourceAsStream(file) ?: error("Missing prompt $file")
            parse(file, stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        }
    }

    fun parse(name: String, text: String): Prompt {
        val sections = mutableMapOf<String, StringBuilder>()
        var current: StringBuilder? = null
        text.replace("\r\n", "\n").lines().forEach { line ->
            val header = Regex("""^\[(\w+)]\s*$""").find(line)?.groupValues?.get(1)
            when {
                header != null -> current = StringBuilder().also { sections[header] = it }
                current != null -> current!!.append(line).append('\n')
                line.isBlank() || line.startsWith("#") -> Unit
                else -> error("$name: text before [system]")
            }
        }
        val system = sections["system"]?.toString()?.trim() ?: error("$name: no [system] section")
        val user = sections["user"]?.toString()?.trim() ?: error("$name: no [user] section")
        require(sections.keys == setOf("system", "user")) { "$name: unknown section in ${sections.keys}" }
        return Prompt(name, system, user)
    }
}
