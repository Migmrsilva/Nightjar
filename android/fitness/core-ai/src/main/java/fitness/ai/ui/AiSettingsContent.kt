package fitness.ai.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import fitness.ai.AiGraph
import fitness.ai.AiProviderKind
import fitness.ai.AiResult
import fitness.ai.AiTask
import fitness.ai.R
import fitness.ai.local.LocalServer
import fitness.ai.ondevice.HelperState
import fitness.ai.store.AiChoices
import fitness.ai.store.AiSettings
import fitness.ui.ChoiceDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessSpacing
import fitness.ui.NavRow
import fitness.ui.Secondary
import fitness.ui.SectionTitle
import kotlinx.coroutines.launch

/**
 * The AI settings (More, AI; D-046): which provider each task uses, then each provider's own setup. Drawn as
 * plain column content, so the app can host it in its ScreenScaffold and the Meals tab in a FitnessScreen.
 */
@Composable
fun AiSettingsContent() {
    val context = LocalContext.current
    val settings = remember { AiGraph.settings(context) }
    val choices by settings.choices.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
        Secondary(stringResource(R.string.ai_intro))
        SectionTitle(stringResource(R.string.ai_use_for))
        AiTask.entries.forEach { task -> TaskRow(task, choices, settings) }
        OnDeviceCard()
        LocalServerCard(choices, settings)
        ClaudeCard(choices, settings)
    }
}

@Composable
private fun TaskRow(task: AiTask, choices: AiChoices, settings: AiSettings) {
    var picking by remember { mutableStateOf(false) }
    val current = choices.provider(task)
    val subtitle = buildString {
        append(current?.let { stringResource(it.labelRes()) } ?: stringResource(R.string.ai_off))
        if (current?.cloud == true) append(" · ").append(stringResource(R.string.ai_kind_cloud_note))
    }
    NavRow(title = stringResource(task.labelRes()), subtitle = subtitle) { picking = true }
    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.ai_choose_for, stringResource(task.labelRes())),
            options = AiProviderKind.entries.filter { it.supports(task) },
            selected = current,
            label = { stringResource(it.labelRes()) },
            nullLabel = stringResource(R.string.ai_off),
            onPick = {
                settings.setProvider(task, it)
                picking = false
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun OnDeviceCard() {
    val context = LocalContext.current
    val helper = remember { AiGraph.helper(context) }
    var state by remember { mutableStateOf<HelperState?>(null) }
    var checks by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Checked again on every return to the screen, as the model is downloaded in the helper.
    LaunchedEffect(lifecycle, checks) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            state = null
            state = helper.state()
        }
    }

    SectionTitle(stringResource(R.string.ai_on_device_title))
    FitnessCard {
        Secondary(stringResource(R.string.ai_on_device_about))
        Text(
            stringResource(state.textRes()),
            style = MaterialTheme.typography.bodyLarge,
        )
        val open = helper.launchIntent()
        if (open != null && state != HelperState.UNTRUSTED) {
            OutlinedButton(onClick = { context.startSafely(open) }) { Text(stringResource(R.string.ai_open_helper)) }
        }
        TextButton(onClick = { checks++ }) { Text(stringResource(R.string.ai_check_again)) }
        TextButton(onClick = { context.startSafely(Intent(Intent.ACTION_VIEW, Uri.parse(GEMMA_LICENSE_URL))) }) {
            Text(stringResource(R.string.ai_gemma_license))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalServerCard(choices: AiChoices, settings: AiSettings) {
    val scope = rememberCoroutineScope()
    var url by rememberSaveable(choices.localUrl) { mutableStateOf(choices.localUrl) }
    var model by rememberSaveable(choices.localModel) { mutableStateOf(choices.localModel) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AiResult<List<String>>?>(null) }
    val validUrl = LocalServer.endpoint(url) != null

    SectionTitle(stringResource(R.string.ai_local_title))
    FitnessCard {
        Secondary(stringResource(R.string.ai_local_about))
        OutlinedTextField(
            value = url,
            onValueChange = {
                url = it
                result = null
            },
            label = { Text(stringResource(R.string.ai_local_url)) },
            placeholder = { Text(stringResource(R.string.ai_local_url_hint)) },
            isError = url.isNotBlank() && !validUrl,
            supportingText = if (url.isNotBlank() && !validUrl) {
                { Text(stringResource(R.string.ai_local_bad_url)) }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text(stringResource(R.string.ai_local_model)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            OutlinedButton(
                onClick = { settings.setLocal(url, model) },
                enabled = validUrl && (url.trim() != choices.localUrl || model.trim() != choices.localModel),
            ) { Text(stringResource(R.string.ai_save)) }
            TextButton(
                onClick = {
                    val engine = AiGraph.localServer(url, model) ?: return@TextButton
                    testing = true
                    scope.launch {
                        result = engine.models()
                        testing = false
                    }
                },
                enabled = validUrl && !testing,
            ) { Text(stringResource(if (testing) R.string.ai_testing else R.string.ai_test)) }
        }
        when (val tested = result) {
            is AiResult.Ok -> {
                if (tested.value.isEmpty()) {
                    Secondary(stringResource(R.string.ai_local_no_models))
                } else {
                    Secondary(stringResource(R.string.ai_local_models))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                        tested.value.forEach { name -> AssistChip(onClick = { model = name }, label = { Text(name) }) }
                    }
                }
            }
            is AiResult.Failed -> Text(failureText(tested), color = MaterialTheme.colorScheme.error)
            null -> Unit
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClaudeCard(choices: AiChoices, settings: AiSettings) {
    val scope = rememberCoroutineScope()
    // The key field starts empty every time: a saved key is never read back onto the screen.
    var key by remember { mutableStateOf("") }
    var model by rememberSaveable(choices.claudeModel) { mutableStateOf(choices.claudeModel) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AiResult<Unit>?>(null) }

    SectionTitle(stringResource(R.string.ai_claude_title))
    FitnessCard {
        Secondary(stringResource(R.string.ai_claude_about))
        Secondary(stringResource(R.string.ai_claude_fallback))
        if (choices.hasClaudeKey) Text(stringResource(R.string.ai_claude_key_saved), style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            value = key,
            onValueChange = {
                key = it
                result = null
            },
            label = { Text(stringResource(R.string.ai_claude_key)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrect = false),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = model,
            onValueChange = {
                model = it
                result = null
            },
            label = { Text(stringResource(R.string.ai_claude_model)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            OutlinedButton(
                onClick = {
                    if (key.isNotBlank()) settings.setClaudeKey(key)
                    settings.setClaudeModel(model)
                    key = ""
                },
                enabled = key.isNotBlank() || (model.isNotBlank() && model.trim() != choices.claudeModel),
            ) { Text(stringResource(if (key.isNotBlank()) R.string.ai_save_key else R.string.ai_save)) }
            TextButton(
                onClick = {
                    testing = true
                    scope.launch {
                        result = AiGraph.claude(settings)?.check()
                        testing = false
                    }
                },
                enabled = choices.hasClaudeKey && key.isBlank() && model.trim() == choices.claudeModel && !testing,
            ) { Text(stringResource(if (testing) R.string.ai_testing else R.string.ai_test)) }
            if (choices.hasClaudeKey) {
                TextButton(onClick = {
                    settings.setClaudeKey(null)
                    result = null
                }) { Text(stringResource(R.string.ai_remove_key), color = MaterialTheme.colorScheme.error) }
            }
        }
        when (val tested = result) {
            is AiResult.Ok -> Text(stringResource(R.string.ai_test_ok), style = MaterialTheme.typography.bodyLarge)
            is AiResult.Failed -> Text(failureText(tested), color = MaterialTheme.colorScheme.error)
            null -> Unit
        }
    }
}

private fun android.content.Context.startSafely(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // No browser or launcher for it; nothing to do.
    }
}

private const val GEMMA_LICENSE_URL = "https://ai.google.dev/gemma/docs/gemma_4_license"
