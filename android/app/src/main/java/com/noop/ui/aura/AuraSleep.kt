package com.noop.ui.aura

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.ui.ClockPrefs
import com.noop.ui.NightNavActions
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.durationText
import kotlin.math.roundToInt

/*
 * FORK: the Sleep hero in the Aura look (docs/FORK_CHANGES.md, FC-013): a ring drawn from the night's stages that
 * closes at the sleep need, over the night sky. SleepScreen hands in the night it already resolved.
 */

@Composable
internal fun AuraSleepHero(
    night: NightReading?,
    segments: List<Pair<String, Float>>,
    inBedMin: Double?,
    score: Double?,
    sourceLabel: String,
    nightLabel: String,
    actions: NightNavActions,
    onOpenScore: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(fitness.ui.R.string.aura_sleep), style = AuraType.title(20f, 500), color = Palette.textPrimary, modifier = Modifier.padding(top = 6.dp))
        NightPager(nightLabel, actions)
        StageRing(night, segments)
        if (night != null) {
            Text(
                stringResource(fitness.ui.R.string.aura_ring_closes, durationText(night.needMin.toDouble())),
                style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center,
            )
            NightWindowCard(night)
        } else {
            Text(stringResource(fitness.ui.R.string.aura_no_night), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (actions.editTimes != null) {
                AuraQuietButton(stringResource(fitness.ui.R.string.aura_edit_times), Modifier.weight(1f), Icons.Filled.Edit, onClick = actions.editTimes)
            }
            actions.addNap?.let { SideAction(Icons.Filled.Add, stringResource(R.string.l10n_sleep_screen_add_a_nap_a1b3204f), it) }
            actions.delete?.let { SideAction(Icons.Filled.DeleteOutline, stringResource(R.string.l10n_sleep_screen_delete_this_sleep_session_6932e931), it) }
        }
        if (night != null && inBedMin != null) InBedCard(night, inBedMin)
        ScoreCard(score, sourceLabel, onOpenScore)
    }
}

/** ‹ LAST NIGHT ›: steps by recorded night; the label opens the date picker. */
@Composable
private fun NightPager(label: String, actions: NightNavActions) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (auraDark) 0.08f else 0.6f))
            .border(1.dp, Palette.textPrimary.copy(alpha = 0.07f), CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PagerArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.l10n_sleep_screen_previous_night_9f339047), actions.older)
        Text(
            label.uppercase(), style = NoopType.overline, color = Palette.textPrimary, maxLines = 1,
            modifier = Modifier
                .then(actions.pickDate?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier)
                .padding(horizontal = 8.dp, vertical = 12.dp),
        )
        PagerArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.l10n_sleep_screen_next_night_7deeb06b), actions.newer)
    }
}

@Composable
private fun PagerArrow(icon: ImageVector, label: String, onClick: (() -> Unit)?) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (onClick != null) Palette.textPrimary else Palette.textTertiary.copy(alpha = 0.45f), modifier = Modifier.size(22.dp))
    }
}

/**
 * The night as a three-quarter ring that closes at the need. Every asleep stretch keeps its order, length and
 * stage colour; the lengths are scaled so that together they are exactly the time asleep.
 */
@Composable
private fun StageRing(night: NightReading?, segments: List<Pair<String, Float>>) {
    val asleep = segments.filter { it.first != "wake" && it.first != "awake" && it.second > 0f }
    val total = asleep.sumOf { it.second.toDouble() }.toFloat()
    val sweep = rememberSweep(night?.fraction ?: 0f)
    val colors = mapOf("light" to Palette.sleepLight, "deep" to Palette.sleepDeep, "rem" to Palette.sleepREM)
    val track = if (auraDark) Color.White.copy(alpha = 0.10f) else Palette.textPrimary.copy(alpha = 0.10f)
    val spoken = night?.let { durationText(it.asleepMin.toDouble()) + " " + stringResource(fitness.ui.R.string.aura_asleep) + ", " + needText(it) }
        ?: stringResource(fitness.ui.R.string.aura_no_night)
    Box(Modifier.size(AuraMetrics.sleepDial).semantics(mergeDescendants = true) { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        val fallback = Palette.restColor
        Canvas(Modifier.fillMaxSize()) {
            val thin = size.minDimension * 0.040f
            val thick = size.minDimension * 0.062f
            stage(track, 0f, 1f, thin * 0.62f, thick, StrokeCap.Round)
            val shown = sweep.value
            if (shown <= 0f || night == null) return@Canvas
            if (total <= 0f) {
                stage(fallback, 0f, shown, thin, thick, StrokeCap.Round)
            } else {
                // Round ends for the whole arc, square joins between stages.
                stage(colors[asleep.first().first] ?: fallback, 0f, 0.002f, thin, thick, StrokeCap.Round)
                var at = 0f
                for ((name, minutes) in asleep) {
                    val next = at + minutes / total * night.fraction
                    val from = at.coerceAtMost(shown)
                    val to = next.coerceAtMost(shown)
                    if (to > from) stage(colors[name] ?: fallback, from, to, if (name == "deep") thick else thin, thick, StrokeCap.Butt)
                    at = next
                }
            }
            val tip = onCircle(center, size.minDimension / 2f - thick / 2f, DIAL_START + DIAL_SWEEP * shown)
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), tip, thick * 1.3f), thick * 1.3f, tip)
            drawCircle(Color.White, thick * 0.42f, tip)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clearAndSetSemantics {}) {
            Text(night?.let { durationText(it.asleepMin.toDouble()) } ?: "–", style = AuraType.hero(48f, 300), color = Palette.textPrimary, maxLines = 1)
            AuraLabel(stringResource(fitness.ui.R.string.aura_asleep), color = Palette.textSecondary)
            if (night != null) {
                Spacer(Modifier.height(10.dp))
                AuraTag(shortChip(night), if (night.shortMin > 0) Palette.statusWarning else Palette.statusPositive)
            }
        }
    }
}

private fun DrawScope.stage(color: Color, from: Float, to: Float, width: Float, widest: Float, cap: StrokeCap) {
    val pad = widest / 2f
    drawArc(
        color, DIAL_START + DIAL_SWEEP * from, DIAL_SWEEP * (to - from), false,
        Offset(pad, pad), Size(size.width - pad * 2, size.height - pad * 2), style = Stroke(width, cap = cap),
    )
}

@Composable
private fun shortChip(night: NightReading): String = when {
    night.shortMin > 0 -> stringResource(fitness.ui.R.string.aura_short, durationText(night.shortMin.toDouble()))
    night.shortMin == 0 -> stringResource(fitness.ui.R.string.aura_need_met)
    else -> stringResource(fitness.ui.R.string.aura_over, durationText(-night.shortMin.toDouble()))
}

@Composable
private fun NightWindowCard(night: NightReading) {
    val is24h = ClockPrefs.uses24Hour(LocalContext.current)
    AuraCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AuraIconTile(Icons.Filled.Bedtime, AuraColors.tileSleep)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                if (night.onsetTs != null && night.wakeTs != null) {
                    Text(
                        stringResource(fitness.ui.R.string.aura_asleep_window, clockText(night.onsetTs, is24h), clockText(night.wakeTs, is24h)),
                        style = NoopType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    when {
                        night.shortMin > 0 -> stringResource(fitness.ui.R.string.aura_ring_short, durationText(night.shortMin.toDouble()))
                        else -> stringResource(fitness.ui.R.string.aura_ring_closed)
                    },
                    style = NoopType.subhead, color = Palette.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun SideAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    AuraRoundButton(icon, label, size = 52.dp, tint = Palette.textSecondary, onClick = onClick)
}

/**
 * Asleep within the time in bed. The time awake and the efficiency are left to the stage card below, which counts
 * them itself: working them out here as well could give a second answer.
 */
@Composable
private fun InBedCard(night: NightReading, inBedMin: Double) {
    val inBed = maxOf(inBedMin.roundToInt(), night.asleepMin)
    AuraCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            AuraCardHeader(stringResource(fitness.ui.R.string.aura_in_bed_title))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AuraFigure(durationText(night.asleepMin.toDouble()), stringResource(fitness.ui.R.string.aura_fig_asleep), Modifier.weight(1f), color = Palette.restBright)
                AuraFigure(durationText(inBed.toDouble()), stringResource(fitness.ui.R.string.aura_fig_in_bed), Modifier.weight(1f))
            }
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Palette.restColor.copy(alpha = 0.18f))) {
                Box(Modifier.fillMaxWidth(if (inBed > 0) night.asleepMin / inBed.toFloat() else 0f).fillMaxHeight().clip(CircleShape).background(Palette.restColor))
            }
        }
    }
}

/** The night's sleep score, with where it comes from. */
@Composable
private fun ScoreCard(score: Double?, sourceLabel: String, onClick: () -> Unit) {
    AuraCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AuraMiniRing(((score ?: 0.0) / 100.0).toFloat(), Palette.restColor, size = 46.dp, stroke = 5.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(fitness.ui.R.string.aura_sleep_score), style = NoopType.headline, color = Palette.textPrimary)
                Text(sourceLabel, style = NoopType.caption, color = Palette.textTertiary)
            }
            Text(score?.let { "${it.roundToInt()}%" } ?: "–", style = AuraType.hero(30f, 300), color = Palette.textPrimary)
        }
    }
}
