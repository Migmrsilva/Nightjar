package fitness.ai.helper

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs Gemma through LiteRT-LM, one request at a time.
 *
 * Loading the model takes seconds and about 1 to 2 GB of memory, so the engine stays loaded while requests keep
 * coming and is closed [IDLE_MS] after the last one. Each request gets a fresh conversation: no request sees
 * another's text.
 */
class GemmaRunner(context: Context, private val scope: CoroutineScope, private val store: ModelStore) {
    private val cacheDir = context.cacheDir.path
    private val lock = Mutex()
    private var engine: Engine? = null
    private var closer: Job? = null

    /** The pair of [BACKENDS] to start from, moved on when one loads but cannot answer. */
    private var backend = 0

    /** True once the loaded pair has answered: a later failure is then about the request, not about the phone. */
    private var proven = false

    /** The model's answer to [text] (with [imagePath], when given) under the [system] instruction. */
    suspend fun run(system: String, text: String, imagePath: String?): String = lock.withLock {
        closer?.cancel()
        try {
            var answer: String? = null
            while (answer == null) {
                val loaded = engine ?: open().also { engine = it }
                try {
                    answer = ask(loaded, system, text, imagePath)
                    proven = true
                } catch (e: Exception) {
                    // Some graphics chips load the model and only fail on the first request.
                    closeEngine()
                    if (proven || backend >= BACKENDS.lastIndex) throw e
                    Log.w(TAG, "Backend $backend loaded but could not answer; trying the next")
                    backend++
                }
            }
            answer
        } finally {
            closer = scope.launch {
                delay(IDLE_MS)
                lock.withLock { closeEngine() }
            }
        }
    }

    private fun ask(loaded: Engine, system: String, text: String, imagePath: String?): String {
        val config = ConversationConfig(
            systemInstruction = Contents.of(system),
            // Low temperature: the answers are lists and summaries, not creative writing.
            samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2),
            maxOutputToken = MAX_OUTPUT_TOKENS,
        )
        return loaded.createConversation(config).use { conversation ->
            val contents = if (imagePath != null) {
                Contents.of(Content.ImageFile(imagePath), Content.Text(text))
            } else {
                Contents.of(Content.Text(text))
            }
            val reply = conversation.sendMessage(contents)
            reply.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
        }
    }

    /** Frees the model's memory now. */
    suspend fun close() = lock.withLock { closeEngine() }

    private fun closeEngine() {
        engine?.close()
        engine = null
    }

    /** Loads the model on the first pair from [backend] on that takes it. */
    private fun open(): Engine {
        val path = store.file.path
        var last: Throwable? = null
        while (backend <= BACKENDS.lastIndex) {
            val (text, vision) = BACKENDS[backend]
            val config = EngineConfig(
                modelPath = path,
                backend = text,
                visionBackend = vision,
                maxNumImages = 1,
                cacheDir = cacheDir,
            )
            val candidate = Engine(config)
            try {
                candidate.initialize()
                return candidate
            } catch (e: Throwable) {
                if (e is OutOfMemoryError) throw e
                Log.w(TAG, "Backend ${text.javaClass.simpleName}/${vision.javaClass.simpleName} failed: ${e.message}")
                runCatching { candidate.close() }
                last = e
                backend++
            }
        }
        backend = 0
        throw IllegalStateException("No backend could load the model", last)
    }

    private companion object {
        const val TAG = "GemmaRunner"

        /**
         * For text and for images. The GPU first, as it is faster and needs less memory; then the CPU for text with
         * the GPU for images; then the CPU for both, for phones whose GPU the runtime cannot use.
         */
        val BACKENDS = listOf(
            Backend.GPU() to Backend.GPU(),
            Backend.CPU() to Backend.GPU(),
            Backend.CPU() to Backend.CPU(),
        )
        const val IDLE_MS = 3 * 60_000L

        /** Enough for a list of foods or a week's summary; a runaway answer stops here. */
        const val MAX_OUTPUT_TOKENS = 1024
    }
}
