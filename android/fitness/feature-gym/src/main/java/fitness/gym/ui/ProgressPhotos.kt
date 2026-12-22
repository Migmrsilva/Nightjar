package fitness.gym.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import fitness.gym.R
import fitness.gym.logic.ProgressPhoto
import fitness.ui.FitnessSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The provider that lets the camera app write a progress photo straight into the app's private photo folder
 * (D-041). Not exported; the camera gets write access to that one file for that one shot.
 */
class ProgressPhotoProvider : FileProvider()

/**
 * Progress photo files (D-041): in `files/progress_photos`, the app's private storage. Nothing here sends a photo
 * anywhere, and the strap app's backup rules leave the app's files out of Android backup and device transfer.
 */
internal object PhotoFiles {
    private const val DIR = "progress_photos"
    private const val TAG = "FitnessGym"

    /** A file is only cleaned up once it is this old, so a shot the camera is still writing is never touched. */
    private const val ORPHAN_AGE_MS = 6 * 60 * 60 * 1000L

    fun dir(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

    fun file(context: Context, name: String): File = File(dir(context), name)

    fun newFile(context: Context): File = File(dir(context), "photo-${System.currentTimeMillis()}.jpg")

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fitness.photos", file)

    /** Copies a picked picture into the private folder. Returns the new file and when the photo was taken, or null. */
    suspend fun copyIn(context: Context, uri: Uri): Pair<File, Long?>? = withContext(Dispatchers.IO) {
        val target = newFile(context)
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
                ?: return@withContext null
            if (target.length() == 0L) {
                target.delete()
                null
            } else {
                target to takenAt(target)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not copy the picked photo", e)
            target.delete()
            null
        }
    }

    /** When the picture says it was taken (its EXIF date, local time), or null. */
    private fun takenAt(file: File): Long? = runCatching {
        val text = ExifInterface(file.path).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: return null
        LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()?.takeIf { it <= System.currentTimeMillis() }

    /** Deletes files in the folder that no photo row names (a cancelled shot, a failed save). */
    suspend fun cleanUp(context: Context, known: Set<String>) = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - ORPHAN_AGE_MS
        dir(context).listFiles()?.filter { it.name !in known && it.lastModified() < cutoff }?.forEach { it.delete() }
    }

    /** The picture in [file], upright and at most about [maxPx] on its longer side; null when it cannot be read. */
    suspend fun load(file: File, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
            val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return@runCatching null
            upright(bitmap, file).asImageBitmap()
        }.getOrNull()
    }

    private fun upright(bitmap: Bitmap, file: File): Bitmap {
        val degrees = when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
    }
}

/** What the photo buttons can do: take a shot with the camera app, or pick a picture already on the phone. */
internal class PhotoActions(val takePhoto: () -> Unit, val pickPhoto: () -> Unit)

/**
 * The camera and picker launchers. [onSaved] gets the new file's name and when it was taken, once the picture is
 * in the private folder. The camera needs the camera permission, which is asked for when the user taps the
 * button, never before; a refusal is reported through [onCameraRefused].
 */
@Composable
internal fun rememberPhotoActions(
    onSaved: (fileName: String, takenAt: Long?) -> Unit,
    onCameraRefused: () -> Unit,
    onNoCamera: () -> Unit,
): PhotoActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by rememberSaveable { mutableStateOf<String?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val name = pending ?: return@rememberLauncherForActivityResult
        pending = null
        val file = PhotoFiles.file(context, name)
        if (ok && file.length() > 0) onSaved(name, null) else file.delete()
    }

    fun shoot() {
        val file = PhotoFiles.newFile(context)
        pending = file.name
        try {
            camera.launch(PhotoFiles.uriFor(context, file))
        } catch (e: ActivityNotFoundException) {
            pending = null
            file.delete()
            onNoCamera()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) shoot() else onCameraRefused()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { PhotoFiles.copyIn(context, uri)?.let { (file, takenAt) -> onSaved(file.name, takenAt) } }
    }

    return remember(camera, permission, picker) {
        PhotoActions(
            takePhoto = {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (granted) shoot() else permission.launch(Manifest.permission.CAMERA)
            },
            pickPhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        )
    }
}

/** A square crop of [photo], [size] on each side. */
@Composable
internal fun PhotoThumbnail(photo: ProgressPhoto, size: Dp, onClick: () -> Unit) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val image by produceState<ImageBitmap?>(null, photo.fileName) { value = PhotoFiles.load(PhotoFiles.file(context, photo.fileName), px) }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(FitnessSpacing.cornerSm))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
    ) {
        image?.let { Image(it, contentDescription = dateText(photo.date), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

/** [photo] full screen, with its date and a way to delete it. */
@Composable
internal fun PhotoViewer(photo: ProgressPhoto, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val px = 1600
    val image by produceState<ImageBitmap?>(null, photo.fileName) { value = PhotoFiles.load(PhotoFiles.file(context, photo.fileName), px) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(FitnessSpacing.space16), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space12)) {
                Text(dateText(photo.date), style = MaterialTheme.typography.titleMedium)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    image?.let { Image(it, contentDescription = dateText(photo.date), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                        ?: Text(stringResource(R.string.gym_body_photo_unreadable), style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.gym_delete), color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.gym_body_close)) }
                }
            }
        }
    }
}
