package fitness.ai.http

import fitness.ai.AiFailure
import fitness.ai.AiResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** A response: the status code and the body as text. */
class HttpResponse(val code: Int, val body: String)

/** The network as the providers see it, so tests can stand in for it. */
interface Http {
    /** [body] null sends a GET. Headers carry the key; nothing here logs them. */
    suspend fun send(url: String, headers: Map<String, String>, body: String?): AiResult<HttpResponse>
}

/**
 * HttpURLConnection, which Android has built in, so no HTTP library is added (D-045). A model can take a
 * while to answer, hence the long read timeout.
 */
class UrlConnectionHttp(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 180_000,
) : Http {
    override suspend fun send(url: String, headers: Map<String, String>, body: String?): AiResult<HttpResponse> =
        withContext(Dispatchers.IO) {
            val connection = try {
                URL(url).openConnection() as HttpURLConnection
            } catch (e: IOException) {
                return@withContext AiResult.Failed(AiFailure.FAILED)
            }
            try {
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                if (body != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.outputStream.use { it.write(bytes) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                AiResult.Ok(HttpResponse(code, text))
            } catch (e: SocketTimeoutException) {
                AiResult.Failed(AiFailure.TIMEOUT)
            } catch (e: UnknownHostException) {
                AiResult.Failed(AiFailure.NO_NETWORK)
            } catch (e: ConnectException) {
                AiResult.Failed(AiFailure.NO_NETWORK)
            } catch (e: NoRouteToHostException) {
                AiResult.Failed(AiFailure.NO_NETWORK)
            } catch (e: IOException) {
                AiResult.Failed(AiFailure.FAILED, e.javaClass.simpleName)
            } finally {
                connection.disconnect()
            }
        }
}
