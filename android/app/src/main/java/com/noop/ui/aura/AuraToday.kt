package com.noop.ui.aura

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.Baselines
import com.noop.ui.AutoSizeValue
import com.noop.analytics.ClockFormat
import com.noop.ui.ClockPrefs
import com.noop.ui.EffortScale
import com.noop.ui.HeaderBatteryDisplay
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.SyncChipState
import com.noop.ui.UnitFormatter
import com.noop.ui.durationText
import com.noop.ui.logicalDayNow
import com.noop.ui.optimalFractionRange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/*
 * FORK: the top of Today in the Aura look (docs/FORK_CHANGES.md, FC-013). TodayScreen resolves every reading with its
 * own rules and hands the results in, so nothing here loads or computes a score.
 */

// MARK: - Scores

/** The three scores in the app's order: Charge, Effort, Rest. The inputs are the ones the classic hero takes. */
@Composable
internal fun auraScores(
    recovery: Double?,
    carriedCharge: Double?,
    calibratingNights: Int?,
    strain: Double?,
    rest: Double?,
    effortScale: EffortScale,
    restPendingSync: Boolean = false,
    onCharge: (() -> Unit)? = null,
    onEffort: (() -> Unit)? = null,
    onRest: (() -> Unit)? = null,
    onChargeInfo: (() -> Unit)? = null,
    onEffortInfo: (() -> Unit)? = null,
    onRestInfo: (() -> Unit)? = null,
): List<AuraScore> {
    val noData = stringResource(R.string.today_no_data)
    val carried = if (recovery == null && calibratingNights == null) carriedCharge else null
    val charge = recovery ?: carried
    val chargeColor = Palette.recoveryColor(charge ?: 0.0)
    return listOf(
        AuraScore(
            label = stringResource(R.string.today_metric_charge),
            value = charge?.roundToInt()?.toString(), unit = "%",
            fraction = ((charge ?: 0.0) / 100.0).toFloat(),
            colors = listOf(chargeColor, lerp(chargeColor, Color.White, 0.38f)), flat = chargeColor,
            placeholder = calibratingNights?.let {
                stringResource(R.string.l10n_today_screen_calibratingnights_of_baselines_minnightsseed_3b76e55c, it, Baselines.minNightsSeed)
            } ?: noData,
            caption = when {
                calibratingNights != null -> stringResource(R.string.l10n_today_screen_calibrating_37c2c9bd)
                carried != null -> stringResource(fitness.ui.R.string.aura_last_score)
                else -> null
            },
            carried = carried != null, onTap = onCharge, onInfo = onChargeInfo,
        ),
        AuraScore(
            label = stringResource(R.string.today_metric_effort),
            value = strain?.let { effortText(it, effortScale) }, unit = null,
            fraction = ((strain ?: 0.0) / 100.0).toFloat(),
            colors = listOf(Palette.effortDeep, Palette.effortBright), flat = Palette.effortColor,
            placeholder = noData, target = optimalFractionRange(recovery), onTap = onEffort, onInfo = onEffortInfo,
        ),
        AuraScore(
            label = stringResource(R.string.today_metric_rest),
            value = rest?.roundToInt()?.toString(), unit = "%",
            fraction = ((rest ?: 0.0) / 100.0).toFloat(),
            colors = listOf(Palette.restDeep, Palette.restBright), flat = Palette.restColor,
            // A Charge without a scored night is a daily import; say that instead of a bare "No data" (#898).
            placeholder = if (recovery != null) stringResource(R.string.l10n_today_screen_needs_a_tracked_night_ccfd532a) else noData,
            caption = if (restPendingSync) stringResource(R.string.l10n_today_screen_pending_sync_cbe01f9e) else null,
            onTap = onRest, onInfo = onRestInfo,
        ),
    )
}

/** Effort as the hero prints it: a whole number out of 100, one decimal out of 21. */
internal fun effortText(strain: Double, scale: EffortScale): String = UnitFormatter.effortDisplay(strain, scale)

/** Where the day's effort stands against the range today's Charge suggests, or null without a range. */
internal fun effortStanding(strain: Double?, recovery: Double?): Int? {
    val range = optimalFractionRange(recovery) ?: return null
    val f = ((strain ?: return null) / 100.0).toFloat()
    return when {
        f < range.start -> fitness.ui.R.string.aura_effort_under
        f > range.endInclusive -> fitness.ui.R.string.aura_effort_over
        else -> fitness.ui.R.string.aura_effort_on
    }
}

// MARK: - Header

/** The header: day and date with the sync line under it, then battery and the buttons. */
@Composable
internal fun AuraTodayHeader(
    dayTitle: String,
    date: LocalDate,
    selectedDay: LocalDate,
    battery: HeaderBatteryDisplay.State,
    syncText: String?,
    onSync: (() -> Unit)?,
    unread: Int,
    onPickDay: (Int) -> Unit,
    onAdd: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDevices: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by remember { mutableStateOf(false) }
    if (picking) DayPicker(selectedDay, onPickDay) { picking = false }
    val shortDate = date.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
    val change = stringResource(R.string.today_action_change_day)
    Row(modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = change, role = Role.Button) { picking = true }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutoSizeValue("$dayTitle, $shortDate", style = AuraType.title(21f, 500), color = Palette.textPrimary, modifier = Modifier.weight(1f, fill = false), minScale = 0.72f)
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.padding(start = 2.dp).size(18.dp))
            }
            if (syncText != null) {
                Text(
                    syncText,
                    style = NoopType.caption, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .then(onSync?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            BatteryCapsule(battery, onOpenDevices)
            AuraRoundButton(Icons.Filled.Add, stringResource(R.string.l10n_today_screen_quick_actions_e47e8042), size = 36.dp, onClick = onAdd)
            AuraRoundButton(
                Icons.Filled.Notifications, stringResource(R.string.l10n_updates_inbox_screen_updates_c76d1807),
                size = 36.dp, badge = unread, onClick = onOpenUpdates,
            )
            AuraRoundButton(Icons.Filled.Settings, stringResource(R.string.l10n_today_screen_profile_and_settings_9b3d12f2), size = 36.dp, onClick = onOpenSettings)
        }
    }
}

/** The line under the date: what the strap link is doing, or null when there is nothing to say yet. */
@Composable
internal fun auraSyncText(state: SyncChipState, connected: Boolean, scanning: Boolean): String? = when {
    state is SyncChipState.Syncing -> stringResource(fitness.ui.R.string.aura_syncing)
    scanning -> stringResource(fitness.ui.R.string.aura_scanning)
    !connected -> stringResource(fitness.ui.R.string.aura_strap_away)
    state is SyncChipState.Synced ->
        if (state.agoText.startsWith("<")) stringResource(fitness.ui.R.string.aura_synced_now)
        else stringResource(fitness.ui.R.string.aura_synced, state.agoText)
    state is SyncChipState.ExperimentalLive -> stringResource(fitness.ui.R.string.aura_live)
    else -> null
}

@Composable
private fun DayPicker(selected: LocalDate, onPickDay: (Int) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(selected) {
        val anchor = logicalDayNow()
        val dialog = DatePickerDialog(
            context,
            { _, y, m, d ->
                onPickDay(ChronoUnit.DAYS.between(LocalDate.of(y, m + 1, d), anchor).toInt().coerceAtLeast(0))
                onDone()
            },
            selected.year, selected.monthValue - 1, selected.dayOfMonth,
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
            setOnDismissListener { onDone() }
        }
        dialog.show()
        onDispose { runCatching { dialog.dismiss() } }
    }
}

/** The active device's charge in a small capsule; nothing when no device of ours reports one. */
@Composable
private fun BatteryCapsule(battery: HeaderBatteryDisplay.State, onClick: () -> Unit) {
    if (battery == HeaderBatteryDisplay.State.NotActiveDevice) return
    val pct = (battery as? HeaderBatteryDisplay.State.Charge)?.pct?.coerceIn(0.0, 100.0)
    val isRing = (battery as? HeaderBatteryDisplay.State.Charge)?.isRing == true
    val label = pct?.let {
        stringResource(if (isRing) R.string.today_ring_battery_percent else R.string.today_strap_battery_percent, it.roundToInt())
    } ?: stringResource(R.string.today_strap_battery)
    val color = when {
        pct == null -> Palette.textTertiary
        pct < 15 -> Palette.statusCritical
        pct < 35 -> Palette.statusWarning
        else -> Palette.statusPositive
    }
    Row(
        Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(Palette.textPrimary.copy(alpha = 0.06f))
            .border(1.dp, Palette.textPrimary.copy(alpha = 0.06f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(width = 20.dp, height = 11.dp)) {
            val body = androidx.compose.ui.geometry.Size(size.width * 0.88f, size.height)
            val corner = androidx.compose.ui.geometry.CornerRadius(size.height * 0.30f)
            drawRoundRect(color.copy(alpha = 0.55f), size = body, cornerRadius = corner, style = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
            drawRoundRect(
                color.copy(alpha = 0.55f), topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.93f, size.height * 0.30f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.07f, size.height * 0.40f), cornerRadius = corner,
            )
            if (pct != null) {
                val pad = 2.4.dp.toPx()
                drawRoundRect(
                    color, topLeft = androidx.compose.ui.geometry.Offset(pad, pad),
                    size = androidx.compose.ui.geometry.Size((body.width - pad * 2) * (pct / 100.0).toFloat().coerceAtLeast(0.06f), body.height - pad * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.4.dp.toPx()),
                )
            }
        }
        Text(pct?.let { "${it.roundToInt()}%" } ?: "–", style = NoopType.number(13f), color = Palette.textPrimary)
    }
}

// MARK: - Hero

/** The scores in the chosen style, then the sleep and effort pills and the Last night card. */
@Composable
internal fun AuraTodayHero(
    style: HeroStyle,
    scores: List<AuraScore>,
    night: NightReading?,
    strain: Double?,
    recovery: Double?,
    sourceLabel: String?,
    isToday: Boolean,
    onOpenBreathe: () -> Unit,
    onOpenSleep: () -> Unit,
    modifier: Modifier = Modifier,
    date: LocalDate = LocalDate.now(),
    dayCard: @Composable () -> Unit = {},
) {
    val (charge, effort) = scores
    var sharing by remember { mutableStateOf(false) }
    if (sharing) AuraShareSheet(dayShare(date, scores, night)) { sharing = false }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (style) {
            HeroStyle.ORB, HeroStyle.CLASSIC -> Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.TopCenter) {
                AuraOrb(charge.fraction.takeIf { charge.value != null }, charge.flat, onClick = onOpenBreathe)
                ChargeChip(charge, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
            }
            HeroStyle.GLOW -> AuraGlowRings(scores, Modifier.padding(vertical = 10.dp))
            HeroStyle.RINGS -> AuraFlatRings(scores, Modifier.padding(horizontal = 6.dp, vertical = 14.dp))
            HeroStyle.DIALS -> AuraCard { AuraDials(scores) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AuraPill(
                Icons.Filled.Bedtime, AuraColors.tileSleep,
                value = night?.let { durationText(it.asleepMin.toDouble()) } ?: "–",
                label = stringResource(fitness.ui.R.string.aura_sleep),
                progress = night?.fraction ?: 0f, progressColor = Palette.restColor,
                modifier = Modifier.weight(1f), onClick = onOpenSleep,
            )
            AuraPill(
                Icons.Filled.Bolt, AuraColors.tileBolt,
                value = effort.value ?: "–",
                label = effortStanding(strain, recovery)?.let { stringResource(it) } ?: effort.label,
                progress = effort.fraction, progressColor = Palette.effortColor, target = effort.target,
                modifier = Modifier.weight(1f), onClick = effort.onTap,
                contentDescription = "${effort.label}, ${effort.value ?: effort.placeholder}",
            )
        }
        if (night != null) LastNightCard(night, isToday, onOpenSleep)
        dayCard()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (sourceLabel != null) {
                Text(
                    stringResource(fitness.ui.R.string.aura_scores_from, sourceLabel),
                    style = NoopType.footnote, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            // A day without a score has nothing to put on a card.
            if (scores.any { it.value != null }) AuraChip(stringResource(fitness.ui.R.string.aura_share), selected = false, icon = Icons.Filled.IosShare) { sharing = true }
        }
    }
}

/** The way into the page editor, at the end of Today. */
@Composable
internal fun AuraEditTodayButton(onClick: () -> Unit) {
    AuraQuietButton(stringResource(fitness.ui.R.string.aura_edit_today), Modifier.fillMaxWidth(), icon = Icons.Filled.Tune, onClick = onClick)
}

/** The Charge reading in the dial's opening; opens what shaped it. */
@Composable
private fun ChargeChip(charge: AuraScore, modifier: Modifier = Modifier) {
    val text = charge.value?.let { "${charge.label} $it${charge.unit.orEmpty()}" } ?: "${charge.label} · ${charge.placeholder}"
    Row(
        modifier
            .clip(CircleShape)
            .background(Palette.surfaceRaised)
            .border(1.dp, charge.flat.copy(alpha = if (charge.value != null) 0.35f else 0f), CircleShape)
            .then(charge.onTap?.let { Modifier.clickable(role = Role.Button, onClick = it) } ?: Modifier)
            .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (charge.value != null) charge.flat else Palette.textTertiary))
        Spacer(Modifier.width(8.dp))
        Text(text, style = NoopType.number(15f), color = Palette.textPrimary, maxLines = 1)
        if (charge.carried) Text(" · ${charge.caption}", style = NoopType.footnote, color = Palette.textTertiary, maxLines = 1)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Palette.textTertiary, modifier = Modifier.size(18.dp))
    }
}

/** Bed and wake time, time asleep, and how far from the need. */
@Composable
private fun LastNightCard(night: NightReading, isToday: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val window = if (night.onsetTs != null && night.wakeTs != null) {
        "${clockText(night.onsetTs, ClockPrefs.uses24Hour(context))} – ${clockText(night.wakeTs, ClockPrefs.uses24Hour(context))}"
    } else {
        null
    }
    AuraCard(tint = Palette.restColor, onClick = onClick) {
        Column {
            AuraCardHeader(
                stringResource(if (isToday) fitness.ui.R.string.aura_last_night else fitness.ui.R.string.aura_the_night),
                icon = Icons.Filled.Bedtime, tint = Palette.restColor, note = window, chevron = true,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(durationText(night.asleepMin.toDouble()), style = AuraType.hero(38f, 300), color = Palette.textPrimary)
                Text(
                    stringResource(fitness.ui.R.string.aura_asleep), style = NoopType.subhead, color = Palette.textSecondary,
                    modifier = Modifier.padding(start = 8.dp, bottom = 7.dp), maxLines = 1,
                )
            }
            Text(needText(night), style = NoopType.subhead, color = if (night.shortMin > 0) Palette.textSecondary else Palette.statusPositive)
        }
    }
}

/** "49m short of your need", "Need met", or by how much it was passed. */
@Composable
internal fun needText(night: NightReading): String = when {
    night.shortMin > 0 -> stringResource(fitness.ui.R.string.aura_short_of_need, durationText(night.shortMin.toDouble()))
    night.shortMin == 0 -> stringResource(fitness.ui.R.string.aura_need_met)
    else -> stringResource(fitness.ui.R.string.aura_over_need, durationText(-night.shortMin.toDouble()))
}

/** A wall-clock time in the reader's chosen clock. */
internal fun shortDay(day: LocalDate): String =
    day.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))

internal fun clockText(ts: Long, is24h: Boolean): String =
    Instant.ofEpochSecond(ts).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(ClockFormat.hourMinutePattern(is24h), Locale.getDefault()))

// MARK: - Style picker

/** Chips for how Today draws the scores; applies at once. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun HeroStylePicker(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AuraLabel(stringResource(fitness.ui.R.string.aura_hero_style))
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroStyle.entries.forEach { s ->
                AuraChip(stringResource(s.label), selected = AuraPrefs.heroStyle == s) { AuraPrefs.setHeroStyle(context, s) }
            }
        }
    }
}
