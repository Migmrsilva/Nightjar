package fitness.ai.ondevice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import androidx.core.content.FileProvider
import fitness.ai.AiEngine
import fitness.ai.AiFailure
import fitness.ai.AiRequest
import fitness.ai.AiResult
import fitness.ai.ModelText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Where the helper stands, for the settings screen. */
enum class HelperState { OLD_ANDROID, NOT_INSTALLED, UNTRUSTED, UNREACHABLE, WRONG_VERSION, NO_MODEL, DOWNLOADING, READY }

/**
 * Talks to the on-device AI helper app (D-044): binds its service, sends one [HelperProtocol] message and
 * unbinds. The helper is only used when it is signed with this app's key, so a look-alike app can never be
 * handed a photo. A photo goes over as a content URI that only the helper may read, for this one request.
 */
class HelperClient(context: Context) {
    private val app = context.applicationContext

    fun installed(): Boolean = try {
        app.packageManager.getPackageInfo(HelperProtocol.PACKAGE, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private fun trusted(): Boolean =
        app.packageManager.checkSignatures(app.packageName, HelperProtocol.PACKAGE) == PackageManager.SIGNATURE_MATCH

    /** Opens the helper, where the model is downloaded or removed. */
    fun launchIntent(): Intent? = app.packageManager.getLaunchIntentForPackage(HelperProtocol.PACKAGE)

    private fun precheck(): HelperState? = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> HelperState.OLD_ANDROID
        !installed() -> HelperState.NOT_INSTALLED
        !trusted() -> HelperState.UNTRUSTED
        else -> null
    }

    suspend fun state(): HelperState {
        precheck()?.let { return it }
        val answer = bound { service, lost -> ask(service, lost, HelperProtocol.MSG_STATUS, Bundle(), STATUS_TIMEOUT_MS) }
        val reply = (answer as? Answer.Reply)?.data ?: return HelperState.UNREACHABLE
        return when (reply.getString(HelperProtocol.KEY_ERROR)) {
            HelperProtocol.ERROR_VERSION -> HelperState.WRONG_VERSION
            HelperProtocol.ERROR_NOT_ALLOWED -> HelperState.UNTRUSTED
            null -> when (reply.getString(HelperProtocol.KEY_STATE)) {
                HelperProtocol.STATE_READY -> HelperState.READY
                HelperProtocol.STATE_DOWNLOADING -> HelperState.DOWNLOADING
                else -> HelperState.NO_MODEL
            }
            else -> HelperState.UNREACHABLE
        }
    }

    suspend fun run(request: AiRequest): AiResult<String> {
        when (precheck()) {
            HelperState.OLD_ANDROID -> return AiResult.Failed(AiFailure.OLD_ANDROID)
            HelperState.NOT_INSTALLED -> return AiResult.Failed(AiFailure.NO_HELPER)
            HelperState.UNTRUSTED -> return AiResult.Failed(AiFailure.HELPER_UNTRUSTED)
            else -> Unit
        }
        val photo = request.jpeg?.let { share(it) ?: return AiResult.Failed(AiFailure.FAILED) }
        try {
            val data = Bundle().apply {
                putString(HelperProtocol.KEY_SYSTEM, request.system)
                putString(HelperProtocol.KEY_TEXT, request.text)
                photo?.let { putString(HelperProtocol.KEY_IMAGE, it.uri.toString()) }
            }
            val answer = bound { service, lost -> ask(service, lost, HelperProtocol.MSG_RUN, data, RUN_TIMEOUT_MS) }
            val reply = when (answer) {
                is Answer.Reply -> answer.data
                Answer.TimedOut -> return AiResult.Failed(AiFailure.TIMEOUT)
                Answer.Lost, null -> return AiResult.Failed(AiFailure.FAILED)
            }
            if (reply.getBoolean(HelperProtocol.KEY_OK)) {
                val text = ModelText.clean(reply.getString(HelperProtocol.KEY_RESULT).orEmpty())
                return if (text.isNotBlank()) AiResult.Ok(text) else AiResult.Failed(AiFailure.BAD_REPLY)
            }
            return AiResult.Failed(
                when (reply.getString(HelperProtocol.KEY_ERROR)) {
                    HelperProtocol.ERROR_NO_MODEL -> AiFailure.NO_MODEL
                    HelperProtocol.ERROR_VERSION -> AiFailure.HELPER_VERSION
                    HelperProtocol.ERROR_NOT_ALLOWED -> AiFailure.HELPER_UNTRUSTED
                    else -> AiFailure.FAILED
                },
            )
        } finally {
            photo?.let { unshare(it) }
        }
    }

    private class SharedPhoto(val file: File, val uri: Uri)

    private suspend fun share(jpeg: ByteArray): SharedPhoto? = withContext(Dispatchers.IO) {
        try {
            val dir = File(app.cacheDir, AiFiles.HELPER_DIR).apply { mkdirs() }
            val file = File(dir, "${UUID.randomUUID()}.jpg").apply { writeBytes(jpeg) }
            val uri = FileProvider.getUriForFile(app, AiFiles.authority(app), file)
            app.grantUriPermission(HelperProtocol.PACKAGE, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            SharedPhoto(file, uri)
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun unshare(photo: SharedPhoto) = withContext(Dispatchers.IO) {
        runCatching { app.revokeUriPermission(HelperProtocol.PACKAGE, photo.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        photo.file.delete()
    }

    private sealed interface Answer {
        class Reply(val data: Bundle) : Answer
        data object TimedOut : Answer
        data object Lost : Answer
    }

    /** Binds the helper's service for [block]. Null when it cannot be bound. */
    private suspend fun <T> bound(block: suspend (Messenger, CompletableDeferred<Unit>) -> T): T? {
        val connected = CompletableDeferred<Messenger?>()
        val lost = CompletableDeferred<Unit>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                connected.complete(Messenger(service))
            }

            override fun onServiceDisconnected(name: ComponentName) {
                lost.complete(Unit)
            }

            override fun onBindingDied(name: ComponentName) {
                connected.complete(null)
                lost.complete(Unit)
            }

            override fun onNullBinding(name: ComponentName) {
                connected.complete(null)
            }
        }
        val intent = Intent(HelperProtocol.ACTION).setPackage(HelperProtocol.PACKAGE)
        val bound = try {
            app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            false
        }
        try {
            if (!bound) return null
            val service = withTimeoutOrNull(BIND_TIMEOUT_MS) { connected.await() } ?: return null
            return block(service, lost)
        } finally {
            // Also after a failed bind, as bindService's documentation asks.
            runCatching { app.unbindService(connection) }
        }
    }

    private suspend fun ask(service: Messenger, lost: CompletableDeferred<Unit>, what: Int, data: Bundle, timeoutMs: Long): Answer {
        val id = requestIds.incrementAndGet()
        // Completed with the reply, or with null when the helper's process goes away first.
        val reply = CompletableDeferred<Bundle?>()
        val replies = Messenger(
            Handler(Looper.getMainLooper()) { message ->
                if (message.what == what && message.arg1 == id) reply.complete(Bundle(message.data))
                true
            },
        )
        val message = Message.obtain(null, what, id, 0).apply {
            this.data = Bundle(data).apply { putInt(HelperProtocol.KEY_VERSION, HelperProtocol.VERSION) }
            replyTo = replies
        }
        val onLost = lost.invokeOnCompletion { reply.complete(null) }
        try {
            service.send(message)
            val answer = withTimeoutOrNull(timeoutMs) { reply.await() }
            return when {
                answer != null -> Answer.Reply(answer)
                reply.isCompleted -> Answer.Lost
                else -> Answer.TimedOut
            }
        } catch (e: RemoteException) {
            return Answer.Lost
        } finally {
            onLost.dispose()
        }
    }

    companion object {
        private val requestIds = AtomicInteger()
        private const val BIND_TIMEOUT_MS = 10_000L
        private const val STATUS_TIMEOUT_MS = 15_000L

        /** Loading the model and reading a photo on the phone's CPU can take minutes on a slow phone. */
        private const val RUN_TIMEOUT_MS = 300_000L
    }
}

/** The on-device provider: requests go to the helper app, nothing leaves the phone. */
class OnDeviceEngine(private val client: HelperClient) : AiEngine {
    override suspend fun complete(request: AiRequest): AiResult<String> = client.run(request)
}

/** Files the AI layer shares: photos for the helper, and the camera's output for the food photo flow. */
object AiFiles {
    /** Under the app's cache: a photo handed to the helper, deleted after the request. */
    const val HELPER_DIR = "ai_images"

    /** Under the app's cache: the food photo the camera writes, deleted when the photo flow closes. */
    const val CAMERA_DIR = "ai_camera"

    fun authority(context: Context): String = "${context.packageName}.fitness.ai"

    /** A fresh file for the camera to write the food photo into, and its content URI for the camera app. */
    fun cameraTarget(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, CAMERA_DIR).apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        return file to FileProvider.getUriForFile(context, authority(context), file)
    }

    fun clearCamera(context: Context) {
        File(context.cacheDir, CAMERA_DIR).listFiles()?.forEach { it.delete() }
    }
}

/** The AI layer's FileProvider; its own class, so its manifest entry cannot clash with another FileProvider. */
class AiFileProvider : FileProvider()
