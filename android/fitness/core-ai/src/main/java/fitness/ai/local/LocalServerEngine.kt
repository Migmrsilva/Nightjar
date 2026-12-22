package fitness.ai.local

import android.util.Base64
import fitness.ai.AiEngine
import fitness.ai.AiFailure
import fitness.ai.AiRequest
import fitness.ai.AiResult
import fitness.ai.ModelText
import fitness.ai.http.Http
import fitness.ai.http.HttpResponse
import fitness.ai.then
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException

/**
 * A model on the user's own computer: Ollama, LM Studio or anything else with an OpenAI-compatible
 * `/v1/chat/completions` (spec, "Local server"; D-045). It is reached over home Wi-Fi or Tailscale, so the
 * address must resolve to a private, link-local, loopback or Tailscale address ([LocalServer.isPrivate]);
 * anything else is refused before a byte is sent, which keeps this provider from becoming a cloud one.
 */
class LocalServerEngine(
    private val http: Http,
    private val endpoint: String,
    private val model: String,
    private val base64: (ByteArray) -> String = { Base64.encodeToString(it, Base64.NO_WRAP) },
    private val resolve: suspend (String) -> List<InetAddress> = LocalServer::resolve,
) : AiEngine {
    override suspend fun complete(request: AiRequest): AiResult<String> = guarded {
        http.send("$endpoint/chat/completions", LocalServer.HEADERS, LocalServer.body(model, request, base64).toString())
            .then(LocalServer::reply)
    }

    /** The models the server offers, for the settings screen. Also the connection test. */
    suspend fun models(): AiResult<List<String>> = guarded {
        http.send("$endpoint/models", LocalServer.HEADERS, null).then(LocalServer::models)
    }

    private suspend fun <T> guarded(block: suspend () -> AiResult<T>): AiResult<T> {
        val host = URI(endpoint).host ?: return AiResult.Failed(AiFailure.NOT_SET_UP)
        val addresses = resolve(host)
        if (addresses.isEmpty()) return AiResult.Failed(AiFailure.NO_NETWORK)
        if (!addresses.all { LocalServer.isPrivate(it.address) }) return AiResult.Failed(AiFailure.NOT_LOCAL)
        return block()
    }
}

object LocalServer {
    internal val HEADERS = mapOf("content-type" to "application/json")

    /**
     * The API base from what the user typed: "192.168.1.20:11434", "http://desktop.local:1234/v1" or a full
     * ".../v1/chat/completions" all become "http://host:port/v1". Null when it is not an address.
     */
    fun endpoint(input: String): String? {
        var text = input.trim()
        if (text.isEmpty()) return null
        if (!text.contains("://")) text = "http://$text"
        val uri = try {
            URI(text)
        } catch (e: Exception) {
            return null
        }
        if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.rawQuery != null) return null
        var path = (uri.rawPath ?: "").trimEnd('/')
        path = path.removeSuffix("/chat/completions").removeSuffix("/models")
        if (!path.endsWith("/v1")) path = "$path/v1"
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val host = if (uri.host.contains(':')) "[${uri.host.trim('[', ']')}]" else uri.host
        return "${uri.scheme}://$host$port$path"
    }

    /**
     * True for addresses that stay on the user's own network: loopback, the private IPv4 ranges, link-local,
     * the 100.64/10 range Tailscale uses, and IPv6 loopback, unique-local (fc00::/7, Tailscale's too) and
     * link-local (fe80::/10).
     */
    fun isPrivate(address: ByteArray): Boolean {
        val b = address.map { it.toInt() and 0xFF }
        return when (b.size) {
            4 -> b[0] == 127 || b[0] == 10 ||
                (b[0] == 172 && b[1] in 16..31) ||
                (b[0] == 192 && b[1] == 168) ||
                (b[0] == 169 && b[1] == 254) ||
                (b[0] == 100 && b[1] in 64..127)
            16 -> b.take(15).all { it == 0 } && b[15] == 1 ||
                (b[0] and 0xFE) == 0xFC ||
                (b[0] == 0xFE && (b[1] and 0xC0) == 0x80) ||
                // An IPv4 address written as IPv6 (::ffff:a.b.c.d) is judged as the IPv4 address.
                (b.take(10).all { it == 0 } && b[10] == 0xFF && b[11] == 0xFF && isPrivate(address.copyOfRange(12, 16)))
            else -> false
        }
    }

    internal suspend fun resolve(host: String): List<InetAddress> = withContext(Dispatchers.IO) {
        try {
            InetAddress.getAllByName(host).toList()
        } catch (e: UnknownHostException) {
            emptyList()
        }
    }

    fun body(model: String, request: AiRequest, base64: (ByteArray) -> String): JSONObject {
        val jpeg = request.jpeg
        // Plain text content where there is no photo: every server takes that form.
        val user: Any = if (jpeg == null) {
            request.text
        } else {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", request.text))
                .put(
                    JSONObject().put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + base64(jpeg))),
                )
        }
        return JSONObject()
            .put("model", model)
            .put("stream", false)
            .put("max_tokens", request.maxTokens)
            .put("temperature", 0.2)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", request.system))
                    .put(JSONObject().put("role", "user").put("content", user)),
            )
    }

    fun reply(response: HttpResponse): AiResult<String> {
        if (response.code != 200) return failure(response)
        return try {
            val choice = JSONObject(response.body).getJSONArray("choices").getJSONObject(0)
            val text = ModelText.clean(choice.getJSONObject("message").optString("content"))
            when {
                text.isNotBlank() -> AiResult.Ok(text)
                choice.optString("finish_reason") == "length" -> AiResult.Failed(AiFailure.CUT_OFF)
                else -> AiResult.Failed(AiFailure.BAD_REPLY)
            }
        } catch (e: JSONException) {
            AiResult.Failed(AiFailure.BAD_REPLY)
        }
    }

    fun models(response: HttpResponse): AiResult<List<String>> {
        if (response.code != 200) return failure(response)
        return try {
            val data = JSONObject(response.body).getJSONArray("data")
            AiResult.Ok((0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id")?.takeIf(String::isNotBlank) }.sorted())
        } catch (e: JSONException) {
            AiResult.Failed(AiFailure.BAD_REPLY)
        }
    }

    private fun failure(response: HttpResponse): AiResult.Failed {
        val message = try {
            JSONObject(response.body).let { json ->
                json.optJSONObject("error")?.optString("message") ?: json.optString("error")
            }.takeIf { it.isNotBlank() }
        } catch (e: JSONException) {
            response.body.take(200).takeIf { it.isNotBlank() }
        }
        val failure = when (response.code) {
            401, 403 -> AiFailure.BAD_KEY
            404 -> AiFailure.BAD_MODEL
            429 -> AiFailure.RATE_LIMITED
            // Not 500: Ollama answers most problems with it ("this model has no vision"), and its text says more.
            502, 503 -> AiFailure.OVERLOADED
            else -> AiFailure.FAILED
        }
        return AiResult.Failed(failure, message)
    }
}
