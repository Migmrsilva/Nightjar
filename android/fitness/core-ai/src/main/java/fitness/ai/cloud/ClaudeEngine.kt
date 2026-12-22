package fitness.ai.cloud

import android.util.Base64
import fitness.ai.AiEngine
import fitness.ai.AiFailure
import fitness.ai.AiRequest
import fitness.ai.AiResult
import fitness.ai.ModelText
import fitness.ai.http.Http
import fitness.ai.http.HttpResponse
import fitness.ai.then
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Claude through the Messages API with the user's own key (spec, "User's own API key"; D-045). Raw HTTP, as the
 * app has no Kotlin SDK for it and adds no dependency. The key goes only in the `x-api-key` header.
 */
class ClaudeEngine(
    private val http: Http,
    private val apiKey: String,
    private val model: String,
    /** Encodes the photo; the JVM tests pass java.util.Base64 because android.util.Base64 is a stub there. */
    private val base64: (ByteArray) -> String = { Base64.encodeToString(it, Base64.NO_WRAP) },
) : AiEngine {
    override suspend fun complete(request: AiRequest): AiResult<String> =
        http.send(ClaudeApi.MESSAGES, ClaudeApi.headers(apiKey, model), ClaudeApi.body(model, request, base64).toString())
            .then(ClaudeApi::reply)

    /** Checks the key and the model name without asking anything, so a test costs nothing. */
    suspend fun check(): AiResult<Unit> =
        http.send(ClaudeApi.modelUrl(model), ClaudeApi.headers(apiKey, model), null).then { response ->
            if (response.code == 200) AiResult.Ok(Unit) else ClaudeApi.failure(response)
        }
}

object ClaudeApi {
    const val MESSAGES = "https://api.anthropic.com/v1/messages"
    private const val MODELS = "https://api.anthropic.com/v1/models"
    const val VERSION = "2026-10-21"
    const val FALLBACK_BETA = "server-side-fallback-2026-07-01"
    const val DEFAULT_MODEL = "claude-opus-5-5"

    /**
     * Refusal fallbacks (`fallbacks: "default"`): when a safety classifier declines, the API re-runs the
     * request on the model Anthropic recommends, in the same call. Opus, Sonnet, Fable and Mythos 5.x take it;
     * Haiku 5.5 has none, and older models do not know the field.
     */
    fun usesFallbacks(model: String): Boolean = Regex("^claude-(opus|sonnet|fable|mythos)-5").containsMatchIn(model)

    /** `output_config.effort` exists on the 5.x models; older ones reject it. */
    fun usesEffort(model: String): Boolean = Regex("^claude-(opus|sonnet|haiku|fable|mythos)-5").containsMatchIn(model)

    fun modelUrl(model: String): String = "$MODELS/${java.net.URLEncoder.encode(model, "UTF-8")}"

    fun headers(apiKey: String, model: String): Map<String, String> = buildMap {
        put("content-type", "application/json")
        put("x-api-key", apiKey)
        put("anthropic-version", VERSION)
        if (usesFallbacks(model)) put("anthropic-beta", FALLBACK_BETA)
    }

    fun body(model: String, request: AiRequest, base64: (ByteArray) -> String): JSONObject {
        val content = JSONArray()
        request.jpeg?.let { jpeg ->
            content.put(
                JSONObject()
                    .put("type", "image")
                    .put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", base64(jpeg))),
            )
        }
        content.put(JSONObject().put("type", "text").put("text", request.text))
        return JSONObject().apply {
            put("model", model)
            put("max_tokens", request.maxTokens)
            put("system", request.system)
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
            if (usesEffort(model)) put("output_config", JSONObject().put("effort", request.effort.key))
            if (usesFallbacks(model)) put("fallbacks", "default")
        }
    }

    /** The text of a reply. A refusal is checked before the content is read (it may be empty). */
    fun reply(response: HttpResponse): AiResult<String> {
        if (response.code != 200) return failure(response)
        val json = try {
            JSONObject(response.body)
        } catch (e: JSONException) {
            return AiResult.Failed(AiFailure.BAD_REPLY)
        }
        val stop = json.optString("stop_reason")
        if (stop == "refusal") return AiResult.Failed(AiFailure.REFUSED)
        val blocks = json.optJSONArray("content") ?: JSONArray()
        val text = (0 until blocks.length())
            .mapNotNull { blocks.optJSONObject(it) }
            .filter { it.optString("type") == "text" }
            .joinToString("") { it.optString("text") }
            .let(ModelText::clean)
        return when {
            text.isNotBlank() -> AiResult.Ok(text)
            stop == "max_tokens" -> AiResult.Failed(AiFailure.CUT_OFF)
            else -> AiResult.Failed(AiFailure.BAD_REPLY)
        }
    }

    fun failure(response: HttpResponse): AiResult.Failed {
        val message = try {
            JSONObject(response.body).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        } catch (e: JSONException) {
            null
        }
        val failure = when (response.code) {
            401, 403 -> AiFailure.BAD_KEY
            404 -> AiFailure.BAD_MODEL
            429 -> AiFailure.RATE_LIMITED
            500, 502, 503, 529 -> AiFailure.OVERLOADED
            else -> AiFailure.FAILED
        }
        return AiResult.Failed(failure, message)
    }
}
