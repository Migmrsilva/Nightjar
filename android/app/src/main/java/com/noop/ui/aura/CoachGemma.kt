package com.noop.ui.aura

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.noop.ai.AiProvider
import com.noop.ui.CoachPrimaryButton
import com.noop.ui.CoachViewModel
import com.noop.ui.NoopType
import com.noop.ui.Palette
import fitness.ai.AiGraph
import fitness.ai.ondevice.HelperState
import fitness.ai.ui.textRes
import fitness.ai.R as AiR

/** The providers in the setup card's order: the one that costs nothing first (docs/DECISIONS.md, D-063). */
internal val COACH_PROVIDERS: List<AiProvider> = listOf(AiProvider.GEMMA) + AiProvider.entries.filter { it != AiProvider.GEMMA }

/**
 * FORK: the Coach's setup for Gemma (docs/FORK_CHANGES.md, FC-015): whether the model is on this phone, the one
 * permission it needs, and a button. No key field, because there is no key.
 */
@Composable
internal fun GemmaSetup(vm: CoachViewModel) {
    val context = LocalContext.current
    val helper = remember { AiGraph.helper(context) }
    val consent by vm.consent.collectAsStateWithLifecycle()
    var state by remember { mutableStateOf<HelperState?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Asked again on every return to the screen, as the model is downloaded in the helper.
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { state = helper.state() } }
    val ready = state == HelperState.READY

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(AiR.string.ai_coach_about), style = NoopType.subhead, color = Palette.textSecondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (ready) Palette.statusPositive else Palette.statusWarning))
            Text(stringResource(state.textRes()), style = NoopType.subhead, color = Palette.textPrimary, modifier = Modifier.weight(1f))
        }
        val open = remember(state) { helper.launchIntent() }
        if (state != null && !ready && open != null) {
            TextButton(onClick = { context.startActivity(open) }) {
                Text(stringResource(AiR.string.ai_open_helper), style = NoopType.subhead, color = Palette.accent)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(AiR.string.ai_coach_consent), style = NoopType.subhead, color = Palette.textPrimary)
                Text(stringResource(AiR.string.ai_coach_consent_note), style = NoopType.footnote, color = Palette.textTertiary)
            }
            Switch(checked = consent, onCheckedChange = { vm.setConsent(context, it) })
        }
        CoachPrimaryButton(label = stringResource(AiR.string.ai_coach_use), enabled = ready, onClick = { vm.connectOnDevice(context) })
        Text(stringResource(AiR.string.ai_coach_accuracy), style = NoopType.footnote, color = Palette.textTertiary)
    }
}

/** What Gemma sends (nothing) and how far to trust it, under the composer. */
@Composable
internal fun GemmaNote() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Filled.Lock, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(13.dp))
        Text(stringResource(AiR.string.ai_coach_privacy), style = NoopType.footnote, color = Palette.textTertiary)
    }
}
