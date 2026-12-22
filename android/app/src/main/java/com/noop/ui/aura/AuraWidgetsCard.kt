package com.noop.ui.aura

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.SettingsCard
import com.noop.widget.HrWidgetReceiver
import com.noop.widget.NoopWidgetReceiver
import com.noop.widget.SleepWidgetReceiver
import com.noop.widget.StepsWidgetReceiver
import com.noop.widget.StressWidgetReceiver
import com.noop.widget.VitalsWidgetReceiver
import fitness.ui.R as FitR

private class WidgetChoice(val icon: ImageVector, val stops: List<Color>, val name: Int, val about: Int, val receiver: Class<*>)

/**
 * FORK: the home-screen widgets with a button that asks the launcher to place one (docs/FORK_CHANGES.md, FC-013).
 * Nothing shows on a launcher that cannot take the request; its own widget list still has them all.
 */
@Composable
internal fun AuraWidgetsCard() {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) }
    if (!manager.isRequestPinAppWidgetSupported) return
    val choices = remember {
        listOf(
            WidgetChoice(Icons.Filled.DonutLarge, AuraColors.tileRecovery, FitR.string.aura_widget_scores, R.string.widget_description, NoopWidgetReceiver::class.java),
            WidgetChoice(Icons.Filled.Bedtime, AuraColors.tileSleep, FitR.string.aura_widget_sleep, FitR.string.aura_widget_sleep_about, SleepWidgetReceiver::class.java),
            WidgetChoice(Icons.AutoMirrored.Filled.DirectionsRun, AuraColors.tileCardio, FitR.string.aura_widget_steps, FitR.string.aura_widget_steps_about, StepsWidgetReceiver::class.java),
            WidgetChoice(Icons.Filled.MonitorHeart, AuraColors.tileMind, FitR.string.aura_widget_vitals, FitR.string.aura_widget_vitals_about, VitalsWidgetReceiver::class.java),
            WidgetChoice(Icons.Filled.Favorite, AuraColors.tileHeart, FitR.string.aura_widget_heart, R.string.widget_hr_description, HrWidgetReceiver::class.java),
            WidgetChoice(Icons.Filled.Spa, AuraColors.tileBolt, FitR.string.aura_widget_stress, R.string.widget_stress_description, StressWidgetReceiver::class.java),
        )
    }
    SettingsCard(Icons.Filled.Widgets, stringResource(FitR.string.aura_widgets), stringResource(FitR.string.aura_widgets_about)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            choices.forEach { c ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AuraIconTile(c.icon, c.stops, size = AuraMetrics.tileIconSmall)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(c.name), style = NoopType.headline, color = Palette.textPrimary, maxLines = 1)
                        Text(stringResource(c.about), style = NoopType.footnote, color = Palette.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(10.dp))
                    AuraChip(stringResource(FitR.string.aura_widget_add), selected = false) {
                        manager.requestPinAppWidget(ComponentName(context, c.receiver), null, null)
                    }
                }
            }
        }
    }
}
