package fitness.ai

/** How hard a cloud model thinks. Claude's `output_config.effort`; local models ignore it. */
enum class Effort(val key: String) {
    LOW("low"),
    MEDIUM("medium"),
}

/** One question to a model: instructions, the question and optionally a photo (JPEG). */
class AiRequest(
    val system: String,
    val text: String,
    val jpeg: ByteArray? = null,
    val effort: Effort = Effort.MEDIUM,
    val maxTokens: Int = DEFAULT_MAX_TOKENS,
) {
    companion object {
        const val DEFAULT_MAX_TOKENS = 16_000
    }
}

/** A way to reach a model: the helper app, a local server or a cloud API. */
fun interface AiEngine {
    suspend fun complete(request: AiRequest): AiResult<String>
}

/** The three tasks on top of any [AiEngine], with the prompts from core-ai/prompts. */
class Assistant(override val kind: AiProviderKind, private val engine: AiEngine) : AiProvider {
    override suspend fun identifyFoods(jpeg: ByteArray): AiResult<List<FoodGuess>> {
        val prompt = Prompts.load(Prompts.IDENTIFY_FOODS)
        return engine.complete(AiRequest(prompt.system, prompt.user(), jpeg, Effort.LOW)).then { reply ->
            FoodGuesses.parse(reply)?.let { AiResult.Ok(it) } ?: AiResult.Failed(AiFailure.BAD_REPLY)
        }
    }

    override suspend fun summarizeWeek(week: String): AiResult<String> {
        val prompt = Prompts.load(Prompts.SUMMARIZE_WEEK)
        return engine.complete(AiRequest(prompt.system, prompt.user(mapOf("week" to week)))).then(::text)
    }

    override suspend fun draftProgram(inputs: ProgramRequest): AiResult<String> {
        if (!kind.supports(AiTask.PROGRAM_DRAFT)) return AiResult.Failed(AiFailure.NOT_SUPPORTED)
        val prompt = Prompts.load(Prompts.DRAFT_PROGRAM)
        return engine.complete(AiRequest(prompt.system, prompt.user(programValues(inputs)))).then(::text)
    }

    private fun text(reply: String): AiResult<String> =
        ModelText.clean(reply).takeIf { it.isNotBlank() }?.let { AiResult.Ok(it) } ?: AiResult.Failed(AiFailure.BAD_REPLY)

    companion object {
        /** The program prompt's values, shared with [Pastes.programDraft] so both ask the same question. */
        fun programValues(inputs: ProgramRequest): Map<String, String> = mapOf(
            "days" to inputs.daysPerWeek.toString(),
            "minutes" to inputs.sessionMinutes.toString(),
            "equipment" to inputs.equipment.joinToString(", ").ifBlank { "bodyweight only" },
            "goal" to inputs.goal,
            "notes" to inputs.notes.ifBlank { "none" },
        )
    }
}

/**
 * "Copy for Claude" (spec): the same prompt the providers get, as one message to paste into the Claude app, so
 * the answer there follows the same rules. Built on the phone; nothing is sent.
 */
object Pastes {
    fun weekReview(week: String): String = paste(Prompts.load(Prompts.SUMMARIZE_WEEK), mapOf("week" to week))

    fun programDraft(inputs: ProgramRequest): String =
        paste(Prompts.load(Prompts.DRAFT_PROGRAM), Assistant.programValues(inputs))

    fun paste(prompt: Prompt, values: Map<String, String>): String = prompt.system + "\n\n" + prompt.user(values)
}

/** Cleaning up a model's text answer. */
object ModelText {
    private val thinking = Regex("<think>.*?</think>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    /** Drops a reasoning model's `<think>` block (some local models send it inline) and outer blank lines. */
    fun clean(reply: String): String = reply.replace(thinking, "").trim()
}
