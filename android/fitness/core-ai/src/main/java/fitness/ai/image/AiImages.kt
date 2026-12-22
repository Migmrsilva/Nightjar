package fitness.ai.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A food photo made small for the AI: upright, at most [MAX_SIDE] pixels on its long side, JPEG. A phone photo
 * is several megabytes; this is a few hundred kilobytes, which every provider reads just as well, and the
 * EXIF data (place, time, phone) is not carried over.
 */
object AiImages {
    const val MAX_SIDE = 1024
    private const val TAG = "FitnessAiImages"
    private const val QUALITY = 85

    /** The power of two to decode at, so the decoded bitmap is the smallest one still at least [maxSide]. */
    fun sampleSize(width: Int, height: Int, maxSide: Int = MAX_SIDE): Int {
        var sample = 1
        while (max(width, height) / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    /** The size to scale a decoded [width] x [height] to, keeping its shape, so the long side is at most [maxSide]. */
    fun fitted(width: Int, height: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        val long = max(width, height)
        if (long <= maxSide) return width to height
        val scale = maxSide.toDouble() / long
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }

    /** Null when the picture cannot be read; why goes to the log (the reason only, never the picture). */
    suspend fun jpeg(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            // A bounds-only decode always returns null (the size lands in the options), so it cannot say
            // whether the picture opened: only a missing stream means that.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val stream = resolver.openInputStream(uri) ?: return@withContext unreadable("no picture at the address the app was given")
            stream.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext unreadable("not a picture this phone can decode")
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
            val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: return@withContext unreadable("decoding failed")
            val degrees = rotation(context, uri)
            val (width, height) = fitted(decoded.width, decoded.height)
            val matrix = Matrix().apply {
                postScale(width.toFloat() / decoded.width, height.toFloat() / decoded.height)
                postRotate(degrees.toFloat())
            }
            val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            ByteArrayOutputStream().use { out ->
                upright.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
                if (upright !== decoded) upright.recycle()
                decoded.recycle()
                out.toByteArray()
            }
        } catch (e: Exception) {
            unreadable(e.toString())
        } catch (e: OutOfMemoryError) {
            unreadable("out of memory")
        }
    }

    private fun unreadable(why: String): ByteArray? {
        Log.w(TAG, "Food photo could not be read: $why")
        return null
    }

    /** How far to turn the picture upright; 0 when its EXIF data cannot be read, which does not stop the photo. */
    private fun rotation(context: Context, uri: Uri): Int = try {
        context.contentResolver.openInputStream(uri)?.use { rotation(ExifInterface(it)) } ?: 0
    } catch (e: Exception) {
        0
    }

    private fun rotation(exif: ExifInterface): Int =
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
}
