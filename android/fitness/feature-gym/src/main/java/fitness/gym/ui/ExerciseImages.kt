package fitness.gym.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fitness.gym.R
import fitness.gym.logic.ImageSampling
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Exercise pictures, when the build has them (docs/DECISIONS.md, D-024): two per exercise, the start
 * and end position, as assets at `exercise-images/<exercise id>/<0|1>.webp`. Public builds carry none;
 * every screen then draws exactly what it drew before.
 */
internal object ExerciseImages {
    private const val TAG = "FitnessGym"
    private const val DIR = "exercise-images"

    private val _ids = MutableStateFlow<Set<String>?>(null)

    /** The exercises that have pictures; null until [prepare] has looked, empty in a public build. */
    val ids: StateFlow<Set<String>?> = _ids

    // Decoded pictures by path and sample size, capped by bytes (a list thumbnail is about 100 KB).
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun prepare(context: Context) {
        if (_ids.value != null) return
        _ids.value = withContext(Dispatchers.IO) {
            runCatching { context.assets.list(DIR)?.toSet() }.getOrNull().orEmpty()
        }
    }

    /** One frame, decoded no smaller than [widthPx] × [heightPx]; null if it is missing or unreadable. */
    suspend fun load(context: Context, id: String, frame: Int, widthPx: Int, heightPx: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            val path = "$DIR/$id/$frame.webp"
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
                val sample = ImageSampling.sampleSize(bounds.outWidth, bounds.outHeight, widthPx, heightPx)
                val key = "$path@$sample"
                cache.get(key) ?: context.assets.open(path).use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }?.also { cache.put(key, it) }
            }.onFailure { Log.w(TAG, "Could not read $path", it) }.getOrNull()
        }
}

/** The exercises that have pictures, empty until known and in a build without them. */
@Composable
internal fun rememberExercisePictureIds(): Set<String> = ExerciseImages.ids.collectAsState().value.orEmpty()

/** Width and height of a list thumbnail: 4:3, so the 3:2 photos lose little at the sides. */
internal val ThumbWidth = 64.dp
internal val ThumbHeight = 48.dp

/**
 * An exercise's start-position picture at list size. In a build with pictures, an exercise without one
 * (a custom exercise) gets a plain tile so rows still line up; in a build without, nothing is drawn.
 */
@Composable
internal fun ExerciseThumb(exerciseId: String, modifier: Modifier = Modifier) {
    val ids = rememberExercisePictureIds()
    if (ids.isEmpty()) return
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = with(density) { ThumbWidth.roundToPx() }
    val heightPx = with(density) { ThumbHeight.roundToPx() }
    val has = exerciseId in ids
    val picture by produceState<ImageBitmap?>(initialValue = null, exerciseId, has, widthPx) {
        value = if (has) ExerciseImages.load(context, exerciseId, 0, widthPx, heightPx)?.asImageBitmap() else null
    }
    Box(
        modifier
            .size(ThumbWidth, ThumbHeight)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val shown = picture
        if (shown != null) {
            Image(shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (!has) {
            Icon(Icons.Filled.FitnessCenter, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Widest the pair of pictures gets, so on the unfolded inner screen they are not stretched soft. */
private val PicturesMaxWidth = 640.dp

/**
 * Both pictures of an exercise side by side, captioned start and end. At half a phone's width the
 * 400 px pictures stay sharp. Draws nothing for an exercise without pictures.
 */
@Composable
internal fun ExercisePictures(exerciseId: String, modifier: Modifier = Modifier) {
    if (exerciseId !in rememberExercisePictureIds()) return
    val context = LocalContext.current
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val gap = FitnessSpacing.space8
        val width = minOf(maxWidth, PicturesMaxWidth)
        val eachPx = with(LocalDensity.current) { ((width - gap) / 2).roundToPx() }
        val frames by produceState<List<ImageBitmap>?>(initialValue = null, exerciseId, eachPx) {
            value = (0..1).mapNotNull { ExerciseImages.load(context, exerciseId, it, eachPx, 1)?.asImageBitmap() }
        }
        val loaded = frames.orEmpty()
        val ratio = loaded.firstOrNull()?.let { it.width.toFloat() / it.height } ?: (3f / 2f)
        val captions = listOf(stringResource(R.string.gym_picture_start), stringResource(R.string.gym_picture_end))
        Row(Modifier.width(width), horizontalArrangement = Arrangement.spacedBy(gap)) {
            captions.forEachIndexed { i, caption ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        loaded.getOrNull(i)?.let {
                            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    Secondary(caption)
                }
            }
        }
    }
}