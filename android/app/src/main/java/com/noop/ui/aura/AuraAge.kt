package com.noop.ui.aura

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.analytics.VitalityEngine
import com.noop.fork.LongAges
import com.noop.ui.AppViewModel
import com.noop.ui.NoopType
import com.noop.ui.Palette
import com.noop.ui.ProfileStore
import com.noop.ui.durationText
import com.noop.ui.rememberPoseStill
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import fitness.ui.R as FitR

/*
 * FORK: body age with its band and what is behind it (docs/FORK_CHANGES.md, FC-013 and FC-014). The number is the
 * stored one, the same row Health shows; the band is always drawn with it because it is part of the answer.
 */

/** The stored weekly numbers, oldest first. */
private data class StoredAge(val weeks: List<Pair<LocalDate, Double>>) {
    val latest: Pair<LocalDate, Double>? get() = weeks.lastOrNull()
}

/** The six months behind the stored ages, or null while there are too few nights for them. */
@Composable
internal fun rememberAgeReading(viewModel: AppViewModel): LongAges.Reading? {
    val context = LocalContext.current
    val days by viewModel.recentDays.collectAsStateWithLifecycle()
    val reading by produceState<LongAges.Reading?>(null, days) {
        value = LongAges.load(viewModel.repo, viewModel.activeStrapId, ProfileStore.from(context).age.toDouble(), LocalDate.now(), ZoneId.systemDefault())
    }
    return reading
}

/** The engine's name for an input, except where that name promises something the input does not measure. */
@Composable
internal fun ageFactorLabel(key: String, engineLabel: String): String = when (key) {
    "consistency" -> stringResource(FitR.string.aura_age_l_consistency)
    LongAges.CARDIO -> stringResource(FitR.string.aura_age_l_cardio)
    LongAges.STRENGTH -> stringResource(FitR.string.aura_age_l_strength)
    else -> engineLabel
}

@Composable
internal fun AuraAgeScreen(viewModel: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val days by viewModel.recentDays.collectAsStateWithLifecycle()
    val age = remember(days) { ProfileStore.from(context).age }
    val reading = rememberAgeReading(viewModel)
    val stored by produceState<StoredAge?>(null, days, reading) {
        val rows = viewModel.repo.metricSeriesComputedUnion(viewModel.activeStrapId, "body_age", "0000-01-01", "9999-12-31")
        value = StoredAge(rows.mapNotNull { r -> runCatching { LocalDate.parse(r.day) }.getOrNull()?.let { it to r.value } }.sortedBy { it.first })
    }
    val week = remember(days, age) { BodyAgeLogic.inputs(days, age) }
    val factors = remember(reading, week) { reading?.let { BodyAgeLogic.factors(it.long) } ?: BodyAgeLogic.factors(week) }
    val current = remember(reading, week) { if (reading != null) LongAges.bodyAge(reading.long) else BodyAgeLogic.current(week) }
    val latest = stored?.latest

    AuraPage(stringResource(FitR.string.aura_age_title), onBack) {
        Box(Modifier.fillMaxWidth().height(290.dp), contentAlignment = Alignment.Center) {
            Bloom(lit = latest != null, Modifier.size(290.dp))
            Text(latest?.second?.roundToInt()?.toString() ?: "–", style = AuraType.hero(92f, 200), color = Color.White)
        }
        if (stored == null) return@AuraPage
        if (latest == null) {
            Text(stringResource(FitR.string.aura_age_none), style = NoopType.title2, color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(stringResource(FitR.string.aura_age_none_body, VitalityEngine.minFactors, factors.size), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            return@AuraPage
        }
        val delta = age - latest.second.roundToInt()
        Text(ageGap(delta), style = AuraType.title(24f), color = gapColor(delta), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(
            reading?.long?.let { stringResource(FitR.string.aura_age_span, shortDay(it.from), shortDay(it.to), it.nights) } ?: stringResource(FitR.string.aura_age_week, shortDay(latest.first)),
            style = NoopType.subhead, color = Palette.textTertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        BandCard(latest.second, age)
        if (factors.isNotEmpty()) FactorsCard(factors, current, latest.second, age, sixMonths = reading != null)
        reading?.long?.training?.let { TrainingCard(it) }
        val recent = reading?.recent?.let { LongAges.bodyAge(it) }
        if (recent != null && current != null) HeadingCard(recent, current)
        val gains = BodyAgeLogic.gains(factors)
        if (gains.isNotEmpty()) GainsCard(gains)
        stored?.weeks?.takeIf { it.size >= 3 }?.let { TrendCard(it.takeLast(26)) }
        Text(stringResource(FitR.string.aura_age_method), style = NoopType.footnote, color = Palette.textTertiary)
    }
}

@Composable
private fun ageGap(delta: Int): String = when {
    delta == 0 -> stringResource(FitR.string.aura_age_same)
    delta > 0 -> pluralStringResource(FitR.plurals.aura_age_younger, delta, delta)
    else -> pluralStringResource(FitR.plurals.aura_age_older, -delta, -delta)
}

@Composable
private fun gapColor(delta: Int): Color = when {
    delta == 0 -> Palette.textPrimary
    delta > 0 -> Palette.statusPositive
    else -> Palette.statusWarning
}

/** A soft living ball of points in the recovery green. It stands still under Reduce Motion and battery saver. */
@Composable
private fun Bloom(lit: Boolean, modifier: Modifier) {
    val still = rememberPoseStill()
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        val from = withFrameNanos { it } - (time * 1e9).toLong()
        while (true) withFrameNanos { time = (it - from) / 1e9f }
    }
    val points = remember {
        // An even spread over a sphere (the golden-angle spiral), so no seams show as it turns.
        val golden = PI * (3 - sqrt(5.0))
        List(520) { i ->
            val y = 1 - 2 * (i + 0.5) / 520
            val r = sqrt(1 - y * y)
            floatArrayOf((cos(golden * i) * r).toFloat(), y.toFloat(), (sin(golden * i) * r).toFloat())
        }
    }
    val deep = AuraColors.glowAge
    val bright = if (lit) AuraColors.tileRecovery.first() else AuraColors.tileNeutral.first()
    Canvas(modifier.clearAndSetSemantics {}) {
        val r = size.minDimension * 0.34f
        drawCircle(Brush.radialGradient(0f to deep.copy(alpha = if (lit) 0.95f else 0.35f), 0.55f to deep.copy(alpha = if (lit) 0.45f else 0.15f), 1f to Color.Transparent, center = center, radius = r * 1.46f), r * 1.46f)
        val turn = time * 0.16f
        val c = cos(turn)
        val s = sin(turn)
        points.forEach { p ->
            val x = p[0] * c - p[2] * s
            val z = p[0] * s + p[2] * c
            val y = p[1]
            // Three slow waves over the surface make it swell instead of spin.
            val wave = 1f + 0.055f * sin(3f * x + time * 0.7f) + 0.045f * sin(4f * y - time * 0.5f) + 0.035f * sin(5f * z + time * 0.6f)
            val depth = (z + 1f) / 2f
            drawCircle(
                bright.copy(alpha = 0.10f + 0.62f * depth * depth),
                radius = (0.7f + 1.3f * depth).dp.toPx(),
                center = Offset(center.x + x * r * wave, center.y + y * r * wave),
            )
        }
        // The number sits on a darker heart so it reads in both themes.
        drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent), center = center, radius = r * 0.92f), r * 0.92f)
    }
}

/** Where the number sits against the real age, with the ± band drawn as part of it. */
@Composable
private fun BandCard(bodyAge: Double, age: Int) {
    val band = VitalityEngine.bandYears
    val low = minOf(bodyAge - band, age.toDouble()) - 4
    val high = maxOf(bodyAge + band, age.toDouble()) + 4
    val color = AuraColors.tileRecovery.last()
    val track = Palette.textPrimary.copy(alpha = 0.10f)
    val mark = Palette.textPrimary
    AuraCard(Modifier.fillMaxWidth()) {
        Column {
            AuraCardHeader(stringResource(FitR.string.aura_age_range), note = "${(bodyAge - band).roundToInt()} – ${(bodyAge + band).roundToInt()}")
            Spacer(Modifier.height(18.dp))
            Canvas(Modifier.fillMaxWidth().height(26.dp).clearAndSetSemantics {}) {
                fun x(v: Double) = (size.width * ((v - low) / (high - low))).toFloat()
                val h = 10.dp.toPx()
                val top = (size.height - h) / 2f
                val round = CornerRadius(h / 2f)
                drawRoundRect(track, Offset(0f, top), Size(size.width, h), round)
                drawRoundRect(color.copy(alpha = 0.35f), Offset(x(bodyAge - band), top), Size(x(bodyAge + band) - x(bodyAge - band), h), round)
                drawRoundRect(mark.copy(alpha = 0.75f), Offset(x(age.toDouble()) - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height), CornerRadius(1.dp.toPx()))
                drawCircle(color.copy(alpha = 0.30f), 13.dp.toPx(), Offset(x(bodyAge), center.y))
                drawCircle(color, 8.dp.toPx(), Offset(x(bodyAge), center.y))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(stringResource(FitR.string.aura_age_body, bodyAge.roundToInt()), style = NoopType.subhead, color = gapColor(age - bodyAge.roundToInt()), modifier = Modifier.weight(1f))
                Text(stringResource(FitR.string.aura_age_you, age), style = NoopType.subhead, color = Palette.textSecondary)
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(FitR.string.aura_age_band, band.roundToInt()), style = NoopType.footnote, color = Palette.textTertiary)
        }
    }
}

private fun factorIcon(key: String): ImageVector = when (key) {
    "rhr" -> Icons.Filled.Favorite
    "sleep" -> Icons.Filled.Bedtime
    "consistency" -> Icons.Filled.Schedule
    "hrv" -> Icons.Filled.MonitorHeart
    "steps" -> Icons.AutoMirrored.Filled.DirectionsWalk
    else -> Icons.Filled.Eco
}

private fun factorTile(key: String): List<Color> = when (key) {
    "rhr" -> AuraColors.tileHeart
    "sleep" -> AuraColors.tileSleep
    "consistency" -> AuraColors.tileMind
    "hrv" -> AuraColors.tileRecovery
    "steps" -> AuraColors.tileCardio
    LongAges.CARDIO -> AuraColors.tileCardio
    LongAges.STRENGTH -> AuraColors.tileStrength
    else -> AuraColors.tileNeutral
}

/** The input behind a factor in its own unit. */
@Composable
private fun factorValue(f: AgeFactor): String = when (f.key) {
    "rhr" -> stringResource(FitR.string.aura_age_v_rhr, f.value.roundToInt())
    "sleep" -> stringResource(FitR.string.aura_age_v_sleep, durationText((f.value * 60).roundToInt().toDouble()))
    "consistency" -> stringResource(FitR.string.aura_age_v_consistency, (f.value * 100).roundToInt())
    "hrv" -> stringResource(FitR.string.aura_age_v_hrv, f.value.roundToInt())
    "steps" -> stringResource(FitR.string.aura_age_v_steps, java.text.NumberFormat.getIntegerInstance().format(f.value.roundToInt()))
    LongAges.CARDIO -> stringResource(FitR.string.aura_age_v_cardio, f.value.roundToInt())
    LongAges.STRENGTH -> stringResource(FitR.string.aura_age_v_strength, f.value.roundToInt())
    else -> ""
}

/** "+0.4" and "−1.2", never "−0.0". */
internal fun signedYears(years: Double): String {
    val tenths = (years * 10).roundToInt()
    val text = String.format(Locale.getDefault(), "%.1f", abs(tenths) / 10.0)
    return if (tenths == 0) text else if (tenths > 0) "+$text" else "−$text"
}

/** Every input with its signed share in years. The bars start at the middle: left is younger, right is older. */
@Composable
private fun FactorsCard(factors: List<AgeFactor>, current: Double?, stored: Double, age: Int, sixMonths: Boolean) {
    val widest = factors.maxOf { abs(it.years) }.coerceAtLeast(1.0)
    val good = AuraColors.tileRecovery.last()
    val bad = AuraColors.now
    val track = Palette.textPrimary.copy(alpha = 0.08f)
    AuraCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
            AuraCardHeader(stringResource(FitR.string.aura_age_moving), note = stringResource(FitR.string.aura_age_in_years))
            factors.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AuraIconTile(factorIcon(f.key), factorTile(f.key), size = AuraMetrics.tileIconSmall)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(ageFactorLabel(f.key, f.label), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f), maxLines = 1)
                            Text(signedYears(f.years), style = NoopType.number(16f), color = if (f.years < 0) Palette.statusPositive else if (f.years >= 0.05) Palette.statusWarning else Palette.textSecondary)
                        }
                        Text(factorValue(f), style = NoopType.subhead, color = Palette.textTertiary, maxLines = 1)
                        Spacer(Modifier.height(7.dp))
                        Canvas(Modifier.fillMaxWidth().height(5.dp).clearAndSetSemantics {}) {
                            val round = CornerRadius(size.height / 2f)
                            drawRoundRect(track, cornerRadius = round)
                            val w = (size.width / 2f * (abs(f.years) / widest)).toFloat().coerceAtLeast(2.dp.toPx())
                            drawRoundRect(if (f.years < 0) good else bad, Offset(if (f.years < 0) center.x - w else center.x, 0f), Size(w, size.height), round)
                        }
                    }
                }
            }
            if (current != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (sixMonths) FitR.string.aura_age_sum_long else FitR.string.aura_age_sum, age, signedYears(factors.sumOf { it.years })), style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.weight(1f))
                    Text(String.format(Locale.getDefault(), "%.1f", current), style = NoopType.number(18f), color = Palette.textPrimary)
                }
                // The headline is written once a week's analysis; the factors are from the days on screen now.
                if (abs(current - stored) >= 0.5) {
                    Text(stringResource(FitR.string.aura_age_differs), style = NoopType.footnote, color = Palette.textTertiary)
                }
            }
        }
    }
}

/** Training as minutes a week against the published dose, with what of the cardio was hard enough to count. */
@Composable
private fun TrainingCard(training: LongAges.Training) {
    AuraCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AuraCardHeader(stringResource(FitR.string.aura_age_training), note = stringResource(FitR.string.aura_age_training_note))
            DoseRow(stringResource(FitR.string.aura_age_l_cardio), training.cardioMin, LongAges.CARDIO_DOSE_MIN, AuraColors.tileCardio)
            DoseRow(stringResource(FitR.string.aura_age_l_strength), training.strengthMin, LongAges.STRENGTH_DOSE_MIN, AuraColors.tileStrength)
            val all = training.cardioTotalMin.roundToInt()
            if (all > 0) {
                Text(stringResource(FitR.string.aura_age_training_body, all, training.cardioMin.roundToInt()), style = NoopType.subhead, color = Palette.textSecondary)
            }
        }
    }
}

@Composable
private fun DoseRow(label: String, minutes: Double, dose: Double, colors: List<Color>) {
    val track = Palette.textPrimary.copy(alpha = 0.08f)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f), maxLines = 1)
            Text(stringResource(FitR.string.aura_age_dose, minutes.roundToInt(), dose.roundToInt()), style = NoopType.number(15f), color = Palette.textSecondary)
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(10.dp).clearAndSetSemantics {}) {
            val round = CornerRadius(size.height / 2f)
            drawRoundRect(track, cornerRadius = round)
            val w = size.width * (minutes / dose).coerceIn(0.0, 1.0).toFloat()
            if (w > 0f) drawRoundRect(Brush.horizontalGradient(colors, endX = size.width), size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = round)
        }
    }
}

/** The last four weeks read the same way, so a change of habit shows before six months have turned over. */
@Composable
private fun HeadingCard(recent: Double, long: Double) {
    val gap = recent - long
    val word = stringResource(if (gap <= -0.5) FitR.string.aura_age_heading_down else if (gap >= 0.5) FitR.string.aura_age_heading_up else FitR.string.aura_age_heading_same)
    AuraCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(FitR.string.aura_age_heading), style = NoopType.headline, color = Palette.textPrimary)
                Spacer(Modifier.height(2.dp))
                Text(word, style = NoopType.subhead, color = Palette.textSecondary)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                String.format(Locale.getDefault(), "%.1f", recent),
                style = NoopType.number(28f),
                color = if (gap <= -0.5) Palette.statusPositive else if (gap >= 0.5) Palette.statusWarning else Palette.textPrimary,
            )
        }
    }
}

/** What each ageing input costs, as the years back if it alone reached the level named beside it. */
@Composable
private fun GainsCard(gains: List<AgeFactor>) {
    AuraCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AuraCardHeader(stringResource(FitR.string.aura_age_gain))
            gains.take(3).forEach { f ->
                Row {
                    Text(
                        stringResource(
                            when (f.key) {
                                "rhr" -> FitR.string.aura_age_g_rhr
                                "sleep" -> FitR.string.aura_age_g_sleep
                                "consistency" -> FitR.string.aura_age_g_consistency
                                "hrv" -> FitR.string.aura_age_g_hrv
                                LongAges.CARDIO -> FitR.string.aura_age_g_cardio
                                LongAges.STRENGTH -> FitR.string.aura_age_g_strength
                                else -> FitR.string.aura_age_g_steps
                            },
                        ),
                        style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(FitR.string.aura_age_years, signedYears(-f.years)), style = NoopType.number(16f), color = Palette.statusPositive)
                }
            }
            Text(stringResource(FitR.string.aura_age_gain_note), style = NoopType.footnote, color = Palette.textTertiary)
        }
    }
}

/** The weekly numbers as a line, with how far it moved in words. */
@Composable
private fun TrendCard(weeks: List<Pair<LocalDate, Double>>) {
    val color = AuraColors.tileRecovery.last()
    val low = weeks.minOf { it.second } - 1
    val high = weeks.maxOf { it.second } + 1
    val change = weeks.last().second - weeks.first().second
    AuraCard(Modifier.fillMaxWidth()) {
        Column {
            AuraCardHeader(stringResource(FitR.string.aura_age_weekly), note = stringResource(FitR.string.aura_age_years, signedYears(change)))
            Spacer(Modifier.height(16.dp))
            Canvas(Modifier.fillMaxWidth().height(110.dp).clearAndSetSemantics {}) {
                val first = weeks.first().first.toEpochDay()
                val span = (weeks.last().first.toEpochDay() - first).coerceAtLeast(1)
                fun at(p: Pair<LocalDate, Double>) = Offset(
                    size.width * (p.first.toEpochDay() - first) / span,
                    (size.height * (1 - (p.second - low) / (high - low))).toFloat(),
                )
                val line = Path().apply { weeks.forEachIndexed { i, p -> at(p).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
                val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.26f), Color.Transparent)))
                drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawCircle(color, 5.dp.toPx(), at(weeks.last()))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("${shortDay(weeks.first().first)} · ${weeks.first().second.roundToInt()}", style = NoopType.caption, color = Palette.textTertiary, modifier = Modifier.weight(1f))
                Text("${shortDay(weeks.last().first)} · ${weeks.last().second.roundToInt()}", style = NoopType.caption, color = Palette.textTertiary)
            }
        }
    }
}
