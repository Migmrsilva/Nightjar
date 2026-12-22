package fitness.ai

import fitness.ai.cloud.ClaudeApi
import fitness.ai.cloud.ClaudeEngine
import fitness.ai.http.Http
import fitness.ai.http.HttpResponse
import fitness.ai.image.AiImages
import fitness.ai.local.LocalServer
import fitness.ai.local.LocalServerEngine
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.Base64

class EnginesTest {
    private val base64: (ByteArray) -> String = { Base64.getEncoder().encodeToString(it) }

    /** Records each request and answers with [answer]. */
    private class FakeHttp(val answer: (String) -> AiResult<HttpResponse>) : Http {
        val calls = mutableListOf<Triple<String, Map<String, String>, String?>>()

        override suspend fun send(url: String, headers: Map<String, String>, body: String?): AiResult<HttpResponse> {
            calls += Triple(url, headers, body)
            return answer(url)
        }
    }

    // --- Claude ---

    @Test
    fun claudeRequestHasThePhotoEffortAndRefusalFallback() = runTest {
        val http = FakeHttp { AiResult.Ok(HttpResponse(200, """{"stop_reason":"end_turn","content":[{"type":"text","text":"Hi"}]}""")) }
        val engine = ClaudeEngine(http, "sk-test", "claude-opus-5-5", base64)
        val result = engine.complete(AiRequest("Be brief.", "Name it", byteArrayOf(1, 2, 3), Effort.LOW))
        assertEquals(AiResult.Ok("Hi"), result)

        val (url, headers, body) = http.calls.single()
        assertEquals("https://api.anthropic.com/v1/messages", url)
        assertEquals("sk-test", headers["x-api-key"])
        assertEquals("2026-10-21", headers["anthropic-version"])
        assertEquals("server-side-fallback-2026-07-01", headers["anthropic-beta"])
        val json = JSONObject(body!!)
        assertEquals("claude-opus-5-5", json.getString("model"))
        assertEquals("Be brief.", json.getString("system"))
        assertEquals(16_000, json.getInt("max_tokens"))
        assertEquals("low", json.getJSONObject("output_config").getString("effort"))
        assertEquals("default", json.getString("fallbacks"))
        assertFalse(json.has("temperature"))
        val content = json.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        val image = content.getJSONObject(0)
        assertEquals("image", image.getString("type"))
        assertEquals("image/jpeg", image.getJSONObject("source").getString("media_type"))
        assertEquals("AQID", image.getJSONObject("source").getString("data"))
        assertEquals("Name it", content.getJSONObject(1).getString("text"))
    }

    @Test
    fun claudeFallbackAndEffortOnlyWhereTheModelTakesThem() {
        assertTrue(ClaudeApi.usesFallbacks("claude-sonnet-5-5"))
        assertTrue(ClaudeApi.usesFallbacks("claude-fable-5-2"))
        assertFalse(ClaudeApi.usesFallbacks("claude-haiku-5-5"))
        assertFalse(ClaudeApi.usesFallbacks("claude-haiku-4-5"))
        assertTrue(ClaudeApi.usesEffort("claude-haiku-5-5"))
        assertFalse(ClaudeApi.usesEffort("claude-haiku-4-5"))

        val haiku = JSONObject(ClaudeApi.body("claude-haiku-4-5", AiRequest("s", "t"), base64).toString())
        assertFalse(haiku.has("fallbacks"))
        assertFalse(haiku.has("output_config"))
        assertNull(ClaudeApi.headers("k", "claude-haiku-5-5")["anthropic-beta"])
        // Text only: one text block, no image.
        assertEquals(1, haiku.getJSONArray("messages").getJSONObject(0).getJSONArray("content").length())
    }

    @Test
    fun claudeRefusalIsCheckedBeforeContent() {
        val refused = HttpResponse(200, """{"stop_reason":"refusal","content":[]}""")
        assertEquals(AiResult.Failed(AiFailure.REFUSED), ClaudeApi.reply(refused))
        val partial = HttpResponse(200, """{"stop_reason":"refusal","content":[{"type":"text","text":"Partial"}]}""")
        assertEquals(AiResult.Failed(AiFailure.REFUSED), ClaudeApi.reply(partial))
    }

    @Test
    fun claudeJoinsTextBlocksAndSkipsOthers() {
        val reply = HttpResponse(
            200,
            """{"stop_reason":"end_turn","content":[{"type":"thinking","thinking":"..."},{"type":"fallback"},{"type":"text","text":"A"},{"type":"text","text":"B"}]}""",
        )
        assertEquals(AiResult.Ok("AB"), ClaudeApi.reply(reply))
        assertEquals(AiResult.Failed(AiFailure.CUT_OFF), ClaudeApi.reply(HttpResponse(200, """{"stop_reason":"max_tokens","content":[]}""")))
        assertEquals(AiResult.Failed(AiFailure.BAD_REPLY), ClaudeApi.reply(HttpResponse(200, "<html>")))
    }

    @Test
    fun claudeErrorsMapToWhatTheUserCanDo() {
        fun error(code: Int) = ClaudeApi.reply(HttpResponse(code, """{"type":"error","error":{"type":"x","message":"Said so"}}"""))
        assertEquals(AiResult.Failed(AiFailure.BAD_KEY, "Said so"), error(401))
        assertEquals(AiFailure.BAD_MODEL, (error(404) as AiResult.Failed).failure)
        assertEquals(AiFailure.RATE_LIMITED, (error(429) as AiResult.Failed).failure)
        assertEquals(AiFailure.OVERLOADED, (error(529) as AiResult.Failed).failure)
        assertEquals(AiResult.Failed(AiFailure.FAILED, null), ClaudeApi.reply(HttpResponse(400, "not json")))
    }

    @Test
    fun claudeCheckReadsTheModelWithoutAskingAnything() = runTest {
        val http = FakeHttp { AiResult.Ok(HttpResponse(200, "{}")) }
        assertEquals(AiResult.Ok(Unit), ClaudeEngine(http, "k", "claude-opus-5-5", base64).check())
        assertEquals("https://api.anthropic.com/v1/models/claude-opus-5-5", http.calls.single().first)
        assertNull(http.calls.single().third)
    }

    // --- Local server ---

    @Test
    fun localAddressesBecomeTheApiBase() {
        assertEquals("http://192.168.1.20:11434/v1", LocalServer.endpoint("192.168.1.20:11434"))
        assertEquals("http://desktop.local:1234/v1", LocalServer.endpoint(" http://desktop.local:1234/v1/ "))
        assertEquals("http://10.0.0.2:8080/v1", LocalServer.endpoint("10.0.0.2:8080/v1/chat/completions"))
        assertEquals("https://pc.tailnet.ts.net/v1", LocalServer.endpoint("https://pc.tailnet.ts.net"))
        assertEquals("http://box/api/v1", LocalServer.endpoint("box/api"))
        assertEquals("http://[fd7a:115c:a1e0::1]:11434/v1", LocalServer.endpoint("http://[fd7a:115c:a1e0::1]:11434"))
        assertNull(LocalServer.endpoint(""))
        assertNull(LocalServer.endpoint("ftp://host"))
        assertNull(LocalServer.endpoint("http://host/v1?x=1"))
        assertNull(LocalServer.endpoint("http:// bad"))
    }

    @Test
    fun onlyAddressesOnTheUsersOwnNetworkArePrivate() {
        fun ip(text: String) = InetAddress.getByName(text).address
        listOf(
            "127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.20", "169.254.10.10",
            "100.64.0.1", "100.101.102.103", "100.127.255.255", "::1", "fd7a:115c:a1e0::1", "fe80::1", "::ffff:192.168.0.2",
        ).forEach { assertTrue(it, LocalServer.isPrivate(ip(it))) }
        listOf(
            "8.8.8.8", "172.15.0.1", "172.32.0.1", "192.169.0.1", "100.63.255.255", "100.128.0.1", "1.1.1.1",
            "2606:4700::1111", "::ffff:8.8.8.8", "0.0.0.0",
        ).forEach { assertFalse(it, LocalServer.isPrivate(ip(it))) }
    }

    @Test
    fun aPublicAddressIsRefusedBeforeAnythingIsSent() = runTest {
        val http = FakeHttp { AiResult.Ok(HttpResponse(200, "{}")) }
        val public = LocalServerEngine(http, "http://example.com/v1", "m", base64) { listOf(InetAddress.getByName("93.184.216.34")) }
        assertEquals(AiResult.Failed(AiFailure.NOT_LOCAL), public.complete(AiRequest("s", "t")))
        // One private and one public address is still refused.
        val mixed = LocalServerEngine(http, "http://pc/v1", "m", base64) {
            listOf(InetAddress.getByName("192.168.1.2"), InetAddress.getByName("8.8.8.8"))
        }
        assertEquals(AiResult.Failed(AiFailure.NOT_LOCAL), mixed.models())
        val unknown = LocalServerEngine(http, "http://nowhere/v1", "m", base64) { emptyList() }
        assertEquals(AiResult.Failed(AiFailure.NO_NETWORK), unknown.complete(AiRequest("s", "t")))
        assertTrue(http.calls.isEmpty())
    }

    @Test
    fun localRequestIsOpenAiShaped() = runTest {
        val http = FakeHttp {
            AiResult.Ok(HttpResponse(200, """{"choices":[{"message":{"role":"assistant","content":"<think>x</think>Rice"},"finish_reason":"stop"}]}"""))
        }
        val engine = LocalServerEngine(http, "http://192.168.1.20:11434/v1", "gemma3:12b", base64) { listOf(InetAddress.getByName("192.168.1.20")) }
        assertEquals(AiResult.Ok("Rice"), engine.complete(AiRequest("sys", "What?", byteArrayOf(1, 2, 3))))
        val (url, _, body) = http.calls.single()
        assertEquals("http://192.168.1.20:11434/v1/chat/completions", url)
        val json = JSONObject(body!!)
        assertEquals("gemma3:12b", json.getString("model"))
        assertFalse(json.getBoolean("stream"))
        val messages = json.getJSONArray("messages")
        assertEquals("sys", messages.getJSONObject(0).getString("content"))
        val parts = messages.getJSONObject(1).getJSONArray("content")
        assertEquals("What?", parts.getJSONObject(0).getString("text"))
        assertEquals("data:image/jpeg;base64,AQID", parts.getJSONObject(1).getJSONObject("image_url").getString("url"))

        // Without a photo the user content is plain text.
        val text = JSONObject(LocalServer.body("m", AiRequest("s", "t"), base64).toString())
        assertEquals("t", text.getJSONArray("messages").getJSONObject(1).getString("content"))
    }

    @Test
    fun localRepliesModelsAndErrors() {
        assertEquals(
            AiResult.Ok(listOf("a", "b")),
            LocalServer.models(HttpResponse(200, """{"object":"list","data":[{"id":"b"},{"id":"a"},{"id":""}]}""")),
        )
        assertEquals(
            AiResult.Failed(AiFailure.CUT_OFF),
            LocalServer.reply(HttpResponse(200, """{"choices":[{"message":{"content":""},"finish_reason":"length"}]}""")),
        )
        assertEquals(
            AiResult.Failed(AiFailure.BAD_MODEL, "model 'x' not found"),
            LocalServer.reply(HttpResponse(404, """{"error":{"message":"model 'x' not found"}}""")),
        )
        // Ollama's plain {"error": "..."} and its 500 for a model without vision.
        assertEquals(
            AiResult.Failed(AiFailure.FAILED, "this model is missing data required for image input"),
            LocalServer.reply(HttpResponse(500, """{"error":"this model is missing data required for image input"}""")),
        )
        assertEquals(AiResult.Failed(AiFailure.BAD_REPLY), LocalServer.reply(HttpResponse(200, "{}")))
    }

    // --- Photos ---

    @Test
    fun photosShrinkToTheLongSide() {
        assertEquals(1, AiImages.sampleSize(1024, 768))
        assertEquals(1, AiImages.sampleSize(2000, 1500))
        assertEquals(2, AiImages.sampleSize(4000, 3000))
        assertEquals(8, AiImages.sampleSize(3000, 4096 * 2))
        assertEquals(4, AiImages.sampleSize(3000, 4095 * 2))
        assertEquals(1024 to 768, AiImages.fitted(2000, 1500))
        assertEquals(576 to 1024, AiImages.fitted(1080, 1920))
        assertEquals(800 to 600, AiImages.fitted(800, 600))
    }
}
