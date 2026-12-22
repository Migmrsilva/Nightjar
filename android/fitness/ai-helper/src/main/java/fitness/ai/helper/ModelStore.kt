package fitness.ai.helper

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** The one model the helper runs: Gemma 4 E2B, instruction-tuned, as built for LiteRT-LM (Apache 2.0). */
object GemmaModel {
    const val FILE_NAME = "gemma-4-E2B-it.litertlm"

    /** Pinned to one revision of litert-community's repository, so [SHA256] always describes the file served. */
    const val REVISION = "2e12bfd869b2962984f97a1f2a26807316d534cc"
    const val URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/$REVISION/$FILE_NAME"
    const val SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"

    /** About 2.59 GB; the download asks for this much free space plus room to spare. */
    const val APPROX_BYTES = 2_590_000_000L
    const val SPARE_BYTES = 300_000_000L

    const val LICENSE_URL = "https://ai.google.dev/gemma/docs/gemma_4_license"
}

/** Where the model is in its life on this phone. */
sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val bytes: Long, val total: Long) : ModelState
    data object Checking : ModelState
    data object Ready : ModelState

    /** The last download did not end with a usable file; [reason] is shown, then the user can try again. */
    data class Failed(val reason: FailReason) : ModelState
}

enum class FailReason { DOWNLOAD, MISMATCH, NO_SPACE }

/**
 * The model file: downloaded once with Android's DownloadManager (it resumes over broken connections and
 * shows its own notification), checked against [GemmaModel.SHA256], then kept in the app's own external
 * files folder, which Android removes with the app.
 */
class ModelStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("model_store", Context.MODE_PRIVATE)
    private val downloads = app.getSystemService(DownloadManager::class.java)

    private val dir: File get() = File(app.getExternalFilesDir(null), DIR).also { it.mkdirs() }
    val file: File get() = File(dir, GemmaModel.FILE_NAME)
    private val partial: File get() = File(dir, GemmaModel.FILE_NAME + ".part")

    /** The state now. A finished download that is not checked yet reads as [ModelState.Checking]. */
    fun state(): ModelState {
        if (file.exists() && prefs.getBoolean(KEY_VERIFIED, false)) return ModelState.Ready
        val id = prefs.getLong(KEY_DOWNLOAD, -1L)
        if (id >= 0) {
            val row = query(id) ?: return failed(FailReason.DOWNLOAD)
            return when (row.status) {
                DownloadManager.STATUS_SUCCESSFUL -> ModelState.Checking
                DownloadManager.STATUS_FAILED -> failed(FailReason.DOWNLOAD)
                else -> ModelState.Downloading(row.bytes, row.total.takeIf { it > 0 } ?: GemmaModel.APPROX_BYTES)
            }
        }
        return prefs.getString(KEY_FAILED, null)?.let { name -> ModelState.Failed(FailReason.valueOf(name)) }
            ?: ModelState.Missing
    }

    /** Free space where the model goes, in bytes. */
    fun freeBytes(): Long = dir.usableSpace

    /** Starts the download over Wi-Fi only (2.6 GB is too much for most data plans). False when space is short. */
    fun startDownload(title: String, description: String): Boolean {
        if (freeBytes() < GemmaModel.APPROX_BYTES + GemmaModel.SPARE_BYTES) {
            prefs.edit().putString(KEY_FAILED, FailReason.NO_SPACE.name).apply()
            return false
        }
        partial.delete()
        val request = DownloadManager.Request(Uri.parse(GemmaModel.URL))
            .setTitle(title)
            .setDescription(description)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(false)
            .setAllowedOverRoaming(false)
            .setDestinationInExternalFilesDir(app, null, "$DIR/${partial.name}")
        val id = downloads.enqueue(request)
        prefs.edit().putLong(KEY_DOWNLOAD, id).remove(KEY_FAILED).putBoolean(KEY_VERIFIED, false).apply()
        return true
    }

    /** Stops a running download and forgets it. */
    fun cancelDownload() {
        val id = prefs.getLong(KEY_DOWNLOAD, -1L)
        if (id >= 0) downloads.remove(id)
        partial.delete()
        prefs.edit().remove(KEY_DOWNLOAD).remove(KEY_FAILED).apply()
    }

    /**
     * After a successful download: checks the file against [GemmaModel.SHA256] and keeps it only when it
     * matches. Safe to call from the screen and the service at once; the second caller waits and sees Ready.
     * [onProgress] gets the share checked so far, 0 to 1.
     */
    suspend fun finishDownload(onProgress: (Float) -> Unit = {}): ModelState = checking.withLock {
        val now = state()
        if (now != ModelState.Checking) return@withLock now
        val id = prefs.getLong(KEY_DOWNLOAD, -1L)
        val matches = withContext(Dispatchers.IO) {
            partial.exists() && sha256(partial, onProgress).equals(GemmaModel.SHA256, ignoreCase = true)
        }
        if (matches) {
            file.delete()
            if (!partial.renameTo(file)) return@withLock ModelState.Failed(FailReason.DOWNLOAD).also { record(it) }
            // Removing the download entry would delete the file with it, so the entry is only forgotten.
            prefs.edit().remove(KEY_DOWNLOAD).putBoolean(KEY_VERIFIED, true).remove(KEY_FAILED).apply()
            ModelState.Ready
        } else {
            if (id >= 0) downloads.remove(id) // Deletes the bad file with its entry.
            partial.delete()
            ModelState.Failed(FailReason.MISMATCH).also { record(it) }
        }
    }

    /** Deletes the model to free the space. */
    fun delete() {
        cancelDownload()
        file.delete()
        prefs.edit().putBoolean(KEY_VERIFIED, false).apply()
    }

    private fun failed(reason: FailReason): ModelState = ModelState.Failed(reason)

    private fun record(state: ModelState.Failed) {
        prefs.edit().remove(KEY_DOWNLOAD).putString(KEY_FAILED, state.reason.name).apply()
    }

    private data class Row(val status: Int, val bytes: Long, val total: Long)

    private fun query(id: Long): Row? = downloads.query(DownloadManager.Query().setFilterById(id))?.use { c ->
        if (!c.moveToFirst()) return null
        Row(
            status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
            bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
            total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
        )
    }

    companion object {
        private const val DIR = "models"
        private const val KEY_DOWNLOAD = "download_id"
        private const val KEY_VERIFIED = "verified"
        private const val KEY_FAILED = "failed"
        private val checking = Mutex()

        /** The file's SHA-256 as lowercase hex, read in 1 MB blocks. */
        fun sha256(file: File, onProgress: (Float) -> Unit = {}): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val size = file.length().coerceAtLeast(1)
            var read = 0L
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    read += n
                    onProgress(read.toFloat() / size)
                }
            }
            return hex(digest.digest())
        }

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    }
}
