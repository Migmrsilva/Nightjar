package fitness.ai

/**
 * The optional AI layer (spec, "Optional AI layer"). Every answer is a suggestion the user confirms: a food
 * name is matched to a database food before anything is logged, a summary or a program draft is only shown.
 *
 * [summarizeWeek] takes the week as text that the insights module builds from its day logs ([WeekDigest]
 * there), the same text "Copy for Claude" copies, so the AI and a pasted conversation see the same data.
 */
interface AiProvider {
    val kind: AiProviderKind

    /** Foods visible in a photo ([jpeg], already shrunk with [fitness.ai.image.AiImages]). */
    suspend fun identifyFoods(jpeg: ByteArray): AiResult<List<FoodGuess>>

    suspend fun summarizeWeek(week: String): AiResult<String>

    suspend fun draftProgram(inputs: ProgramRequest): AiResult<String>
}

/** What the AI is used for. Each task has its own provider choice, off by default (D-046). */
enum class AiTask(val key: String) {
    FOOD_PHOTO("food_photo"),
    WEEK_SUMMARY("week_summary"),
    PROGRAM_DRAFT("program_draft"),
}

/** Where a request goes. [cloud] providers see the data on someone else's computer. */
enum class AiProviderKind(val key: String, val cloud: Boolean) {
    /** Gemma 4 E2B in the helper app, on the phone (D-044). */
    ON_DEVICE("on_device", cloud = false),

    /** Ollama, LM Studio or another OpenAI-compatible server on the user's own network (D-045). */
    LOCAL_SERVER("local_server", cloud = false),

    /** Claude with the user's own API key (D-045). */
    CLAUDE("claude", cloud = true);

    /** The spec's table: the small on-device model names foods and summarises; it does not draft programs. */
    fun supports(task: AiTask): Boolean = this != ON_DEVICE || task != AiTask.PROGRAM_DRAFT

    companion object {
        fun fromKey(key: String?): AiProviderKind? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A food the AI sees in a photo. Only [name] is relied on: the user matches it to a database food. The numbers
 * are the AI's estimate for the portion in the photo, offered only for restaurant mode and never logged
 * without the user accepting them.
 */
data class FoodGuess(
    val name: String,
    val grams: Double? = null,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
) {
    /** Enough for a restaurant-mode estimate: a portion and its calories. */
    val hasEstimate: Boolean get() = grams != null && kcal != null
}

/** The program builder's inputs (spec: days per week, session length, equipment, goal). */
data class ProgramRequest(
    val daysPerWeek: Int,
    val sessionMinutes: Int,
    val equipment: List<String>,
    val goal: String,
    val notes: String = "",
)

/** Why there is no answer. The UI says what to do about each. */
enum class AiFailure {
    /** No provider is chosen for this task. */
    OFF,

    /** The chosen provider is missing its address, model or key. */
    NOT_SET_UP,

    /** The chosen provider cannot do this task. */
    NOT_SUPPORTED,
    NO_HELPER,

    /** The helper is not signed like this app, so it is not sent anything. */
    HELPER_UNTRUSTED,

    /** The helper is older or newer than this app. */
    HELPER_VERSION,
    NO_MODEL,
    MODEL_DOWNLOADING,

    /** The helper needs Android 10. */
    OLD_ANDROID,
    NO_NETWORK,

    /** The local server's address is not on the home network or Tailscale. */
    NOT_LOCAL,
    BAD_KEY,
    BAD_MODEL,
    RATE_LIMITED,
    OVERLOADED,
    REFUSED,

    /** The answer ran out of room before it said anything usable. */
    CUT_OFF,

    /** The answer could not be read. */
    BAD_REPLY,
    TIMEOUT,
    FAILED,
}

sealed interface AiResult<out T> {
    data class Ok<out T>(val value: T) : AiResult<T>

    /** [detail] is for the user (a server's own error text), never a key or a request. */
    data class Failed(val failure: AiFailure, val detail: String? = null) : AiResult<Nothing>
}

inline fun <T, R> AiResult<T>.then(next: (T) -> AiResult<R>): AiResult<R> = when (this) {
    is AiResult.Ok -> next(value)
    is AiResult.Failed -> this
}
