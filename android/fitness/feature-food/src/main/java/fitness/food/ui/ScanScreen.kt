package fitness.food.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import fitness.food.R
import fitness.food.barcode.Barcode
import fitness.food.barcode.Gtin
import fitness.food.off.FoodDraft
import fitness.food.off.OffResult
import fitness.food.off.OpenFoodFactsClient
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NoticeCard
import fitness.ui.Secondary
import kotlinx.coroutines.launch

private sealed interface LookupState {
    data object Idle : LookupState
    data class Looking(val code: String) : LookupState
    data class Failed(val barcode: Barcode) : LookupState
}

/**
 * Barcode logging (spec, logging flow): the camera reads the code, or the user types it. A code already looked
 * up is answered from the phone; a new one is asked of Open Food Facts once and kept. Not found, or found
 * without all its values, opens the new-food form with the barcode filled in.
 */
@Composable
internal fun ScanScreen(
    bottomInset: Dp,
    onBack: () -> Unit,
    onFood: (Long) -> Unit,
    onNewFood: (String, FoodDraft?) -> Unit,
) {
    val context = LocalContext.current
    val food = LocalFood.current
    val scope = rememberCoroutineScope()
    val client = remember { OpenFoodFactsClient() }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var typed by rememberSaveable { mutableStateOf("") }
    var typedInvalid by remember { mutableStateOf(false) }
    var lookup by remember { mutableStateOf<LookupState>(LookupState.Idle) }
    var torch by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf(false) }
    var scanner by remember { mutableStateOf<CameraScanner?>(null) }

    fun find(barcode: Barcode) {
        if (lookup is LookupState.Looking) return
        lookup = LookupState.Looking(barcode.digits)
        scope.launch {
            for (code in barcode.lookupCodes) {
                val known = food.repository.foodForBarcode(code)
                if (known != null) {
                    onFood(known.id)
                    return@launch
                }
            }
            when (val result = client.lookup(barcode)) {
                is OffResult.Found -> food.writeThen({ saveProduct(result.product) }) { onFood(it) }
                is OffResult.Incomplete -> onNewFood(result.code, result.draft)
                OffResult.NotFound -> onNewFood(barcode.digits, null)
                is OffResult.Failed -> lookup = LookupState.Failed(barcode)
            }
        }
    }

    FitnessScreen(
        title = stringResource(R.string.food_scan_title),
        bottomInset = bottomInset,
        onBack = onBack,
        actions = {
            if (granted && !cameraError) {
                IconButton(onClick = { torch = !torch }) {
                    Icon(
                        if (torch) Icons.Filled.FlashlightOff else Icons.Filled.FlashlightOn,
                        contentDescription = stringResource(if (torch) R.string.food_torch_off else R.string.food_torch_on),
                    )
                }
            }
        },
    ) {
        item(key = "camera") {
            when {
                !granted -> NoticeCard(
                    title = stringResource(R.string.food_camera_title),
                    text = stringResource(R.string.food_camera_text),
                    action = {
                        Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) {
                            Text(stringResource(R.string.food_camera_allow))
                        }
                    },
                )
                cameraError -> NoticeCard(text = stringResource(R.string.food_camera_error))
                else -> Box(
                    Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(FitnessSpacing.cardRadius)),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).also { view ->
                                scanner = CameraScanner(ctx, view, onCode = { find(it) }, onError = { cameraError = true })
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Where to hold the barcode.
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .size(width = 260.dp, height = 140.dp)
                            .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(FitnessSpacing.cornerSm)),
                    )
                }
            }
        }
        item(key = "status") {
            when (val l = lookup) {
                LookupState.Idle -> if (granted && !cameraError) Secondary(stringResource(R.string.food_scan_hint))
                is LookupState.Looking -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(FitnessSpacing.space12))
                    Text(stringResource(R.string.food_scan_looking, l.code), style = MaterialTheme.typography.bodyLarge)
                }
                is LookupState.Failed -> FitnessCard {
                    Text(stringResource(R.string.food_scan_failed_title), style = MaterialTheme.typography.titleSmall)
                    Secondary(stringResource(R.string.food_scan_failed_text, l.barcode.digits))
                    Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                        Button(onClick = {
                            lookup = LookupState.Idle
                            find(l.barcode)
                        }) { Text(stringResource(R.string.food_try_again)) }
                        OutlinedButton(onClick = { onNewFood(l.barcode.digits, null) }) { Text(stringResource(R.string.food_add_yourself)) }
                    }
                    OutlinedButton(onClick = {
                        lookup = LookupState.Idle
                        scanner?.resume()
                    }) { Text(stringResource(R.string.food_scan_again)) }
                }
            }
        }
        item(key = "typed") {
            FitnessCard {
                Text(stringResource(R.string.food_type_code_title), style = MaterialTheme.typography.titleSmall)
                Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                    val submit = {
                        val barcode = Gtin.parseTyped(typed)
                        typedInvalid = barcode == null
                        if (barcode != null) find(barcode)
                    }
                    OutlinedTextField(
                        value = typed,
                        onValueChange = {
                            typed = it
                            typedInvalid = false
                        },
                        label = { Text(stringResource(R.string.food_type_code)) },
                        singleLine = true,
                        isError = typedInvalid,
                        supportingText = if (typedInvalid) ({ Text(stringResource(R.string.food_code_invalid)) }) else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = submit, enabled = typed.isNotBlank() && lookup !is LookupState.Looking) {
                        Text(stringResource(R.string.food_look_up))
                    }
                }
            }
        }
        item(key = "attribution") { Secondary(stringResource(R.string.food_attribution_off), Modifier.padding(top = FitnessSpacing.space8)) }
    }

    LaunchedEffect(torch, scanner) { scanner?.torch = torch }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = scanner
    DisposableEffect(current, lifecycle, granted) {
        if (current == null || !granted) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> current.start()
                Lifecycle.Event.ON_PAUSE -> current.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            current.stop()
        }
    }
}
