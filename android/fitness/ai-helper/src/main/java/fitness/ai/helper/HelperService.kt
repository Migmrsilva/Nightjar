package fitness.ai.helper

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/**
 * The fitness app binds here and sends [HelperProtocol] messages. Requests run one at a time on the model.
 *
 * Only an app signed with the helper's own key gets an answer ([trusted]); anything else is told
 * [HelperProtocol.ERROR_NOT_ALLOWED]. The photo arrives as a content URI the fitness app granted read access
 * to; it is copied to this app's cache for the runtime and deleted after the request.
 */
class HelperService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var store: ModelStore
    private lateinit var runner: GemmaRunner
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { message -> receive(message); true })

    override fun onCreate() {
        super.onCreate()
        store = ModelStore(this)
        runner = GemmaRunner(this, scope, store)
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        scope.launch { runner.close() }.invokeOnCompletion { scope.cancel() }
        super.onDestroy()
    }

    /** Copies what is needed out of [message]: the framework recycles it when this returns. */
    private fun receive(message: Message) {
        val replyTo = message.replyTo ?: return
        val what = message.what
        val requestId = message.arg1
        val data = Bundle(message.data)
        val reply = { fields: Bundle -> send(replyTo, what, requestId, fields) }

        if (!trusted(this, message.sendingUid)) return reply(failure(HelperProtocol.ERROR_NOT_ALLOWED))
        if (data.getInt(HelperProtocol.KEY_VERSION, 0) != HelperProtocol.VERSION) {
            return reply(failure(HelperProtocol.ERROR_VERSION))
        }
        when (what) {
            HelperProtocol.MSG_STATUS -> scope.launch { reply(Bundle().apply { putString(HelperProtocol.KEY_STATE, state()) }) }
            HelperProtocol.MSG_RUN -> scope.launch { reply(run(data)) }
            else -> reply(failure(HelperProtocol.ERROR_FAILED))
        }
    }

    private suspend fun state(): String {
        val now = store.state().let { if (it == ModelState.Checking) store.finishDownload() else it }
        return when (now) {
            ModelState.Ready -> HelperProtocol.STATE_READY
            is ModelState.Downloading, ModelState.Checking -> HelperProtocol.STATE_DOWNLOADING
            else -> HelperProtocol.STATE_NO_MODEL
        }
    }

    private suspend fun run(data: Bundle): Bundle {
        if (state() != HelperProtocol.STATE_READY) return failure(HelperProtocol.ERROR_NO_MODEL)
        val system = data.getString(HelperProtocol.KEY_SYSTEM).orEmpty()
        val text = data.getString(HelperProtocol.KEY_TEXT).orEmpty()
        val image = data.getString(HelperProtocol.KEY_IMAGE)?.let { uri ->
            copyImage(Uri.parse(uri)) ?: return failure(HelperProtocol.ERROR_IMAGE)
        }
        return try {
            val answer = runner.run(system, text, image?.path)
            Bundle().apply {
                putBoolean(HelperProtocol.KEY_OK, true)
                putString(HelperProtocol.KEY_RESULT, answer)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Request failed: ${e.javaClass.simpleName}")
            failure(HelperProtocol.ERROR_FAILED)
        } finally {
            image?.delete()
        }
    }

    private fun copyImage(uri: Uri): File? {
        val target = File.createTempFile("photo", ".jpg", cacheDir)
        return try {
            val input = contentResolver.openInputStream(uri) ?: throw IOException("no stream")
            input.use { source -> target.outputStream().use { source.copyTo(it) } }
            target
        } catch (e: Exception) {
            Log.w(TAG, "Photo unreadable: ${e.javaClass.simpleName}")
            target.delete()
            null
        }
    }

    private fun failure(error: String) = Bundle().apply {
        putBoolean(HelperProtocol.KEY_OK, false)
        putString(HelperProtocol.KEY_ERROR, error)
    }

    private fun send(to: Messenger, what: Int, requestId: Int, fields: Bundle) {
        val message = Message.obtain(null, what, requestId, 0).apply { data = fields }
        try {
            to.send(message)
        } catch (e: RemoteException) {
            Log.w(TAG, "The app went away before the answer")
        }
    }

    companion object {
        private const val TAG = "HelperService"

        /** True when [uid] belongs to an app signed with this app's own certificate. */
        fun trusted(context: Context, uid: Int): Boolean =
            uid >= 0 && context.packageManager.checkSignatures(Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH
    }
}
