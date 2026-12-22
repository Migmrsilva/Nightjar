package fitness.food.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import fitness.ai.AiFailure
import fitness.ai.AiGraph
import fitness.ai.AiProviderKind
import fitness.ai.AiResult
import fitness.ai.AiTask
import fitness.ai.FoodGuess
import fitness.ai.image.AiImages
import fitness.ai.ondevice.AiFiles
import fitness.ai.ui.failureText
import fitness.ai.ui.labelRes
import fitness.food.R
import fitness.food.logic.Macros
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NoticeCard
import fitness.ui.Secondary
import fitness.ui.TextInputDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** How far one food the AI named has got. */
internal enum class PhotoDone { LOGGED, ESTIMATED }

/** One food the AI named; [name] is the user's to change. */
internal data class PhotoItem(val key: Int, val name: String, val guess: FoodGuess, val done: PhotoDone? = null) {
    /** The AI's portion and its totals, as the estimate dialog would log them untouched; null without one. */
    fun estimate(): Pair<Double, Macros>? {
        val grams = guess.grams?.takeIf { it > 0 } ?: return null
        val kcal = guess.kcal?.takeIf { it >= 0 } ?: return null
        fun macro(value: Double?) = value?.coerceAtLeast(0.0) ?: 0.0
        return grams to Macros(kcal, macro(guess.proteinG), macro(guess.carbsG), macro(guess.fatG))
    }
}

/**
 * The foods still open when the user presses Done: [estimable] can be logged as the AI's estimate if the user
 * accepts it (restaurant mode, never on its own: spec), [unestimable] only through Find food.
 */
internal class PhotoLeftovers(items: List<PhotoItem>) {
    val open = items.filter { it.done == null }
    val estimable = open.filter { it.estimate() != null }
    val unestimable = open.filter { it.estimate() == null }
}

internal sealed interface PhotoStep {
    data object Choose : PhotoStep
    data object Reading : PhotoStep
    data object Ready : PhotoStep

    /** [failure] is null when the picture itself could not be opened. */
    data class Failed(val failure: AiResult.Failed?) : PhotoStep
}

/**
 * The photo being worked through (spec, "Photo flow"). It lives in [MealsState], so going to search to match
 * a food and logging it comes back here with that food ticked off. The photo itself is kept only as the small
 * copy the AI saw, in memory, until the flow closes; the camera's full-size file is deleted once it is read.
 */
internal class PhotoSession(val target: FoodTarget.Log) {
    var step by mutableStateOf<PhotoStep>(PhotoStep.Choose)
    var preview by mutableStateOf<ImageBitmap?>(null)
    var provider by mutableStateOf<AiProviderKind?>(null)
    val items = mutableStateListOf<PhotoItem>()

    /** The item being matched in search; ticked off when that search ends in a log entry. */
    var matching: Int? = null
    private var jpeg: ByteArray? = null
    private var job: Job? = null
    private var nextKey = 0

    fun add(name: String, guess: FoodGuess = FoodGuess(name)) {
        items += PhotoItem(nextKey++, name, guess)
    }

    fun update(key: Int, change: (PhotoItem) -> PhotoItem) {
        val index = items.indexOfFirst { it.key == key }
        if (index >= 0) items[index] = change(items[index])
    }

    fun remove(key: Int) {
        items.removeAll { it.key == key }
    }

    /** Shrinks the picture at [uri], then asks the provider chosen for food photos. */
    fun read(context: Context, uri: Uri, scope: CoroutineScope) {
        job?.cancel()
        step = PhotoStep.Reading
        job = scope.launch {
            val small = AiImages.jpeg(context, uri)
            AiFiles.clearCamera(context)
            if (small == null) {
                step = PhotoStep.Failed(null)
                return@launch
            }
            jpeg = small
            preview = BitmapFactory.decodeByteArray(small, 0, small.size)?.asImageBitmap()
            ask(context)
        }
    }

    /** Asks again about the same photo. */
    fun retry(context: Context, scope: CoroutineScope) {
        if (jpeg == null) {
            step = PhotoStep.Choose
            return
        }
        job?.cancel()
        step = PhotoStep.Reading
        job = scope.launch { ask(context) }
    }

    /** Asks the chosen provider; anything it throws is shown as a failed read (and logged), not a crash. */
    private suspend fun ask(context: Context) {
        val photo = jpeg ?: return
        val found = try {
            when (val chosen = AiGraph.provider(context, AiTask.FOOD_PHOTO)) {
                is AiResult.Failed -> chosen
                is AiResult.Ok -> {
                    provider = chosen.value.kind
                    chosen.value.identifyFoods(photo)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Food photo: the AI step failed", e)
            AiResult.Failed(AiFailure.FAILED)
        } catch (e: LinkageError) {
            // A class that failed to initialise (as the prompt loader once did on Android only).
            Log.w(TAG, "Food photo: the AI step failed", e)
            AiResult.Failed(AiFailure.FAILED)
        }
        when (found) {
            is AiResult.Ok -> {
                items.clear()
                found.value.forEach { add(it.name, it) }
                step = PhotoStep.Ready
            }
            is AiResult.Failed -> step = PhotoStep.Failed(found)
        }
    }

    fun close(context: Context) {
        job?.cancel()
        jpeg = null
        preview = null
        AiFiles.clearCamera(context)
    }

    private companion object {
        const val TAG = "FitnessFoodPhoto"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoScreen(
    bottomInset: Dp,
    session: PhotoSession,
    scope: CoroutineScope,
    onBack: () -> Unit,
    onFind: (PhotoItem) -> Unit,
    onSetUpAi: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val food = LocalFood.current
    val settings = remember { AiGraph.settings(context) }
    val choices by settings.choices.collectAsState()
    val chosen = choices.provider(AiTask.FOOD_PHOTO)
    var notice by remember { mutableStateOf<Int?>(null) }
    var renaming by remember { mutableStateOf<PhotoItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    var estimating by remember { mutableStateOf<PhotoItem?>(null) }
    var finishing by remember { mutableStateOf(false) }
    var pendingCamera by rememberSaveable { mutableStateOf<String?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCamera?.let(Uri::parse) ?: return@rememberLauncherForActivityResult
        pendingCamera = null
        if (ok) session.read(context, uri, scope) else AiFiles.clearCamera(context)
    }

    fun shoot() {
        val (_, uri) = AiFiles.cameraTarget(context)
        pendingCamera = uri.toString()
        try {
            camera.launch(uri)
        } catch (e: ActivityNotFoundException) {
            pendingCamera = null
            notice = R.string.food_photo_no_camera
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) shoot() else notice = R.string.food_photo_camera_refused
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) session.read(context, uri, scope)
    }
    val takePhoto = {
        notice = null
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) shoot() else permission.launch(Manifest.permission.CAMERA)
    }
    val pickPhoto = {
        notice = null
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    FitnessScreen(title = stringResource(R.string.food_photo_title), bottomInset = bottomInset, onBack = onBack) {
        session.preview?.let { image ->
            item(key = "preview") {
                Image(
                    image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clip(RoundedCornerShape(FitnessSpacing.cardRadius)),
                )
            }
        }
        when (val step = session.step) {
            PhotoStep.Choose -> {
                item(key = "how") { Secondary(stringResource(R.string.food_photo_how)) }
                if (chosen == null) {
                    item(key = "off") {
                        NoticeCard(text = stringResource(R.string.food_photo_no_ai)) {
                            Button(onClick = onSetUpAi) { Text(stringResource(R.string.food_photo_set_up)) }
                        }
                    }
                } else {
                    item(key = "uses") { ProviderLine(chosen) }
                    item(key = "buttons") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                            Button(onClick = takePhoto) {
                                Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                                Spacer(Modifier.width(FitnessSpacing.space8))
                                Text(stringResource(R.string.food_photo_take))
                            }
                            OutlinedButton(onClick = pickPhoto) {
                                Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
                                Spacer(Modifier.width(FitnessSpacing.space8))
                                Text(stringResource(R.string.food_photo_pick))
                            }
                        }
                    }
                }
                notice?.let { item(key = "notice") { Secondary(stringResource(it)) } }
            }
            PhotoStep.Reading -> item(key = "reading") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(FitnessSpacing.space12))
                    Column {
                        Text(stringResource(R.string.food_photo_reading), style = MaterialTheme.typography.bodyLarge)
                        if (chosen == AiProviderKind.ON_DEVICE) Secondary(stringResource(R.string.food_photo_reading_on_device))
                    }
                }
            }
            is PhotoStep.Failed -> item(key = "failed") {
                FitnessCard {
                    Text(
                        step.failure?.let { failureText(it) } ?: stringResource(R.string.food_photo_unreadable),
                        color = MaterialTheme.colorScheme.error,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                        if (step.failure != null) {
                            Button(onClick = { session.retry(context, scope) }) { Text(stringResource(R.string.food_photo_try_again)) }
                        }
                        OutlinedButton(onClick = { session.step = PhotoStep.Choose }) { Text(stringResource(R.string.food_photo_another)) }
                        if (step.failure?.failure?.let { it in setOf(AiFailure.OFF, AiFailure.NOT_SET_UP, AiFailure.NOT_SUPPORTED) } == true) {
                            TextButton(onClick = onSetUpAi) { Text(stringResource(R.string.food_photo_set_up)) }
                        }
                    }
                }
            }
            PhotoStep.Ready -> {
                item(key = "found") {
                    Secondary(stringResource(if (session.items.isEmpty()) R.string.food_photo_none else R.string.food_photo_found))
                }
                items(session.items, key = { "item-${it.key}" }) { item ->
                    PhotoItemCard(
                        item = item,
                        onFind = { onFind(item) },
                        onEstimate = { estimating = item },
                        onRename = { renaming = item },
                        onRemove = { session.remove(item.key) },
                    )
                }
                item(key = "end") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                        OutlinedButton(onClick = { adding = true }) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(FitnessSpacing.space8))
                            Text(stringResource(R.string.food_photo_add_missed))
                        }
                        Button(onClick = { if (PhotoLeftovers(session.items).open.isEmpty()) onDone() else finishing = true }) {
                            Text(stringResource(R.string.food_photo_done))
                        }
                    }
                }
            }
        }
    }

    renaming?.let { item ->
        TextInputDialog(
            title = stringResource(R.string.food_photo_rename),
            initial = item.name,
            label = stringResource(R.string.food_photo_rename),
            onConfirm = { name ->
                session.update(item.key) { it.copy(name = name) }
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
    if (adding) {
        TextInputDialog(
            title = stringResource(R.string.food_photo_add_missed),
            initial = "",
            label = stringResource(R.string.food_photo_rename),
            onConfirm = { name ->
                session.add(name)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
    estimating?.let { item ->
        EstimateDialog(
            item = item,
            onLog = { grams, total ->
                val target = session.target
                food.write { logEstimate(target.day, target.slot, item.name, grams, total) }
                session.update(item.key) { it.copy(done = PhotoDone.ESTIMATED) }
                estimating = null
            },
            onDismiss = { estimating = null },
        )
    }
    if (finishing) {
        val left = PhotoLeftovers(session.items)
        LeftoversDialog(
            left = left,
            onLogEstimates = {
                val target = session.target
                for (item in left.estimable) {
                    val (grams, total) = item.estimate() ?: continue
                    food.write { logEstimate(target.day, target.slot, item.name, grams, total) }
                    session.update(item.key) { it.copy(done = PhotoDone.ESTIMATED) }
                }
                finishing = false
                onDone()
            },
            onLeaveOut = {
                finishing = false
                onDone()
            },
            onDismiss = { finishing = false },
        )
    }
}

/**
 * Done with foods not logged yet. Closing used to drop them without a word; now the user chooses: accept the AI's
 * estimates for those that have one (logged as estimates, marked ≈), leave them out, or go back to them.
 */
@Composable
private fun LeftoversDialog(left: PhotoLeftovers, onLogEstimates: () -> Unit, onLeaveOut: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.food_photo_left_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                Text(stringResource(R.string.food_photo_left_text, left.open.joinToString(", ") { it.name }))
                if (left.estimable.isNotEmpty()) {
                    Secondary(stringResource(R.string.food_photo_left_estimates, left.estimable.joinToString(", ") { it.name }))
                }
                if (left.unestimable.isNotEmpty()) {
                    Secondary(stringResource(R.string.food_photo_left_no_estimate, left.unestimable.joinToString(", ") { it.name }))
                }
            }
        },
        confirmButton = {
            if (left.estimable.isNotEmpty()) {
                TextButton(onClick = onLogEstimates) { Text(stringResource(R.string.food_photo_left_log)) }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onLeaveOut) { Text(stringResource(R.string.food_photo_left_skip)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.food_photo_left_back)) }
            }
        },
    )
}

@Composable
private fun ProviderLine(kind: AiProviderKind) {
    val where = when (kind) {
        AiProviderKind.ON_DEVICE -> R.string.food_photo_stays_on_phone
        AiProviderKind.LOCAL_SERVER -> R.string.food_photo_goes_to_server
        AiProviderKind.CLAUDE -> R.string.food_photo_goes_to_anthropic
    }
    Secondary(stringResource(R.string.food_photo_uses, stringResource(kind.labelRes()), stringResource(where)))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoItemCard(item: PhotoItem, onFind: () -> Unit, onEstimate: () -> Unit, onRename: () -> Unit, onRemove: () -> Unit) {
    FitnessCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (item.done == null) {
                IconButton(onClick = onRename) { Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.food_photo_rename)) }
                IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.food_photo_remove)) }
            } else {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        val guess = item.guess
        if (guess.hasEstimate) {
            Secondary(
                stringResource(
                    R.string.food_photo_estimate_line,
                    FoodFormat.grams(guess.grams ?: 0.0),
                    FoodFormat.kcal(guess.kcal ?: 0.0),
                    FoodFormat.gramsFine(guess.proteinG ?: 0.0),
                ),
            )
        }
        when (item.done) {
            PhotoDone.LOGGED -> Secondary(stringResource(R.string.food_photo_logged))
            PhotoDone.ESTIMATED -> Secondary(stringResource(R.string.food_photo_logged_estimate))
            null -> FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                FilledTonalButton(onClick = onFind) { Text(stringResource(R.string.food_photo_find)) }
                if (guess.hasEstimate) OutlinedButton(onClick = onEstimate) { Text(stringResource(R.string.food_photo_estimate)) }
            }
        }
    }
}

/**
 * Restaurant mode: the AI's estimate for the portion, which the user can correct before it is logged. It is
 * logged as an estimate, never as weighed food (spec).
 */
@Composable
private fun EstimateDialog(item: PhotoItem, onLog: (grams: Double, total: Macros) -> Unit, onDismiss: () -> Unit) {
    val guess = item.guess
    fun start(value: Double?) = value?.let { FoodFormat.gramsFine(it).replace(',', '.') }.orEmpty()
    var grams by rememberSaveable { mutableStateOf(guess.grams?.let { FoodFormat.grams(it) }.orEmpty()) }
    var kcal by rememberSaveable { mutableStateOf(guess.kcal?.let { FoodFormat.grams(it) }.orEmpty()) }
    var protein by rememberSaveable { mutableStateOf(start(guess.proteinG)) }
    var carbs by rememberSaveable { mutableStateOf(start(guess.carbsG)) }
    var fat by rememberSaveable { mutableStateOf(start(guess.fatG)) }
    val gramsValue = FoodFormat.parse(grams)?.takeIf { it > 0 }
    val kcalValue = FoodFormat.parse(kcal)?.takeIf { it >= 0 }
    fun optional(text: String) = if (text.isBlank()) 0.0 else FoodFormat.parse(text)?.takeIf { it >= 0 }
    val macros = listOf(protein, carbs, fat).map(::optional)
    val valid = gramsValue != null && kcalValue != null && macros.all { it != null }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.food_estimate_title, item.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                Secondary(stringResource(R.string.food_estimate_text))
                NumberField(stringResource(R.string.food_estimate_grams), grams) { grams = it }
                NumberField(stringResource(R.string.food_estimate_kcal), kcal) { kcal = it }
                NumberField(stringResource(R.string.food_estimate_protein), protein) { protein = it }
                NumberField(stringResource(R.string.food_estimate_carbs), carbs) { carbs = it }
                NumberField(stringResource(R.string.food_estimate_fat), fat) { fat = it }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onLog(gramsValue!!, Macros(kcalValue!!, macros[0]!!, macros[1]!!, macros[2]!!)) },
                enabled = valid,
            ) { Text(stringResource(R.string.food_estimate_log)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(fitness.ui.R.string.fitness_cancel)) } },
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = value.isNotBlank() && FoodFormat.parse(value) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}
