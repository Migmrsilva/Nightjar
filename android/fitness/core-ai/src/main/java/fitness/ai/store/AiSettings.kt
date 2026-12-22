package fitness.ai.store

import android.content.Context
import fitness.ai.AiProviderKind
import fitness.ai.AiTask
import fitness.ai.cloud.ClaudeApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The AI choices: a provider per task (none by default) and each provider's own settings. */
data class AiChoices(
    val forTask: Map<AiTask, AiProviderKind> = emptyMap(),
    /** As typed; [fitness.ai.local.LocalServer.endpoint] turns it into the API base. */
    val localUrl: String = "",
    val localModel: String = "",
    val claudeModel: String = ClaudeApi.DEFAULT_MODEL,
    val hasClaudeKey: Boolean = false,
) {
    fun provider(task: AiTask): AiProviderKind? = forTask[task]

    /** True when some task sends data to a cloud provider. */
    val anyCloud: Boolean get() = forTask.values.any { it.cloud }
}

/**
 * Stored in the app's own preferences file `fitness_ai`; the API key is kept apart in [SecretStore]. One
 * instance per process, so every screen sees a change at once.
 */
class AiSettings private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val secrets = SecretStore(context)
    private val state = MutableStateFlow(read())

    val choices: StateFlow<AiChoices> = state.asStateFlow()

    fun setProvider(task: AiTask, kind: AiProviderKind?) = edit {
        if (kind == null) remove(taskKey(task)) else putString(taskKey(task), kind.key)
    }

    fun setLocal(url: String, model: String) = edit {
        putString(KEY_LOCAL_URL, url.trim())
        putString(KEY_LOCAL_MODEL, model.trim())
    }

    fun setClaudeModel(model: String) = edit {
        putString(KEY_CLAUDE_MODEL, model.trim().ifBlank { ClaudeApi.DEFAULT_MODEL })
    }

    fun setClaudeKey(key: String?) {
        if (key.isNullOrBlank()) secrets.remove(SECRET_CLAUDE) else secrets.put(SECRET_CLAUDE, key.trim())
        state.value = read()
    }

    /** The key itself, read only when a request is sent. */
    fun claudeKey(): String? = secrets.get(SECRET_CLAUDE)

    private fun edit(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        state.value = read()
    }

    private fun read() = AiChoices(
        forTask = AiTask.entries.mapNotNull { task ->
            AiProviderKind.fromKey(prefs.getString(taskKey(task), null))?.takeIf { it.supports(task) }?.let { task to it }
        }.toMap(),
        localUrl = prefs.getString(KEY_LOCAL_URL, null).orEmpty(),
        localModel = prefs.getString(KEY_LOCAL_MODEL, null).orEmpty(),
        claudeModel = prefs.getString(KEY_CLAUDE_MODEL, null) ?: ClaudeApi.DEFAULT_MODEL,
        hasClaudeKey = secrets.has(SECRET_CLAUDE),
    )

    companion object {
        /** The preferences file; the fitness backup copies it (D-057). The API key is not in it. */
        const val FILE = "fitness_ai"
        private const val KEY_LOCAL_URL = "local.url"
        private const val KEY_LOCAL_MODEL = "local.model"
        private const val KEY_CLAUDE_MODEL = "claude.model"
        private const val SECRET_CLAUDE = "claude.key"

        private fun taskKey(task: AiTask) = "task.${task.key}"

        @Volatile
        private var instance: AiSettings? = null

        fun get(context: Context): AiSettings =
            instance ?: synchronized(this) { instance ?: AiSettings(context).also { instance = it } }
    }
}
