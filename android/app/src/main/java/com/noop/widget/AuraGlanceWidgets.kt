package com.noop.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.noop.NoopApplication
import com.noop.R
import com.noop.ui.ClockPrefs
import com.noop.ui.MainActivity
import com.noop.ui.aura.AuraColors
import com.noop.ui.aura.AuraDarkTokens
import com.noop.ui.aura.NightReading
import com.noop.ui.aura.clockText
import com.noop.ui.aura.shortDay
import com.noop.ui.durationText
import com.noop.ui.logicalDayNow
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.TextStyle as DayStyle
import java.util.Locale
import kotlin.math.roundToInt
import fitness.ui.R as FitR

/*
 * FORK: the Sleep, Steps and Vitals widgets (docs/FORK_CHANGES.md, FC-013). They read the app's store when they
 * are drawn, through [AuraWidgetData], and say which day a figure is from whenever it is not the current one.
 */

private val light = FontFamily("sans-serif-light")

private fun style(color: Color, size: Int, bold: Boolean = false, thin: Boolean = false) = TextStyle(
    color = ColorProvider(color), fontSize = size.sp,
    fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal, fontFamily = if (thin) light else null,
)

/** Loads once before the first frame and again on every redraw, keeping the old figures until the new are in. */
@Composable
private fun <T> live(first: T, load: suspend () -> T): T {
    val version by AuraWidgets.version.collectAsState()
    val value by produceState(first, version) { runCatching { load() }.onSuccess { value = it } }
    return value
}

private fun app(context: Context) = context.applicationContext as NoopApplication

@Composable
private fun WidgetCard(modifier: GlanceModifier = GlanceModifier, content: @Composable () -> Unit) {
    val context = LocalContext.current
    Column(
        GlanceModifier
            .fillMaxSize()
            .background(WidgetColors.surface(WidgetTheme.isDark(context)))
            .cornerRadius(24.dp)
            .then(modifier)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun NoData(text: String, color: Color) {
    Text(text, style = style(color, 13))
}

class SleepGlanceWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = runCatching { AuraWidgetData.night(app(context)) }.getOrNull()
        provideContent { Content(live(first) { AuraWidgetData.night(app(context)) }) }
    }

    /** Always the night scene, like the Sleep screen's ring, so its text takes the dark colours in both themes. */
    @Composable
    private fun Content(night: NightReading?) {
        val context = LocalContext.current
        val ink = AuraDarkTokens
        val wide = LocalSize.current.width >= WIDE.width
        WidgetCard(GlanceModifier.background(ImageProvider(R.drawable.aura_widget_night), ContentScale.FillBounds)) {
            if (night == null) {
                NoData(context.getString(FitR.string.aura_widget_no_night), ink.textSecondary)
                return@WidgetCard
            }
            val day = LocalDate.parse(night.day)
            val asleep = durationText(night.asleepMin.toDouble())
            val need = context.getString(FitR.string.aura_widget_of_need, durationText(night.needMin.toDouble()))
            val title = if (day == logicalDayNow()) context.getString(FitR.string.aura_last_night) else shortDay(day)
            val side = if (wide) 104.dp else 96.dp
            val ring = @Composable {
                Box(GlanceModifier.size(side), contentAlignment = Alignment.Center) {
                    Image(
                        ImageProvider(AuraWidgetArt.ring(night.fraction, ink.restColor, Color.White.copy(alpha = 0.10f), px(context, side), 0.085f)),
                        contentDescription = null, modifier = GlanceModifier.size(side),
                    )
                    Text(
                        if (wide) "${(night.fraction * 100).roundToInt()}%" else asleep,
                        style = style(ink.textPrimary, 19, thin = true),
                        modifier = GlanceModifier.semantics { contentDescription = "$title: $asleep, $need" },
                    )
                }
            }
            if (!wide) {
                Column(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    ring()
                    Spacer(GlanceModifier.height(7.dp))
                    Text(need, style = style(ink.textSecondary, 12), maxLines = 1)
                }
                return@WidgetCard
            }
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Text(title, style = style(ink.restBright, 13, bold = true), maxLines = 1)
                    Text(asleep, style = style(ink.textPrimary, 34, thin = true), maxLines = 1)
                    Text(
                        when {
                            night.shortMin > 0 -> context.getString(FitR.string.aura_short_of_need, durationText(night.shortMin.toDouble()))
                            night.shortMin == 0 -> context.getString(FitR.string.aura_need_met)
                            else -> context.getString(FitR.string.aura_over_need, durationText(-night.shortMin.toDouble()))
                        },
                        style = style(ink.textSecondary, 13), maxLines = 1,
                    )
                    if (night.onsetTs != null && night.wakeTs != null) {
                        val h24 = ClockPrefs.uses24Hour(context)
                        Text("${clockText(night.onsetTs, h24)} – ${clockText(night.wakeTs, h24)}", style = style(ink.textTertiary, 12), maxLines = 1)
                    }
                }
                Spacer(GlanceModifier.width(10.dp))
                ring()
            }
        }
    }

    private companion object {
        val SMALL = DpSize(120.dp, 120.dp)
        val WIDE = DpSize(240.dp, 120.dp)
    }
}

class StepsGlanceWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = runCatching { AuraWidgetData.steps(app(context)) }.getOrNull()
        provideContent { Content(live(first) { AuraWidgetData.steps(app(context)) }) }
    }

    @Composable
    private fun Content(steps: WidgetSteps?) {
        val context = LocalContext.current
        val dark = WidgetTheme.isDark(context)
        val whole = NumberFormat.getIntegerInstance()
        WidgetCard {
            if (steps == null || steps.days.all { it.value == null }) {
                NoData(context.getString(FitR.string.aura_widget_no_steps), WidgetColors.soft(dark))
                return@WidgetCard
            }
            val today = steps.today
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(GlanceModifier.defaultWeight()) {
                    // The widget can be older than midnight; its last bar's own date decides whether it says today.
                    val name = context.getString(FitR.string.aura_f_steps)
                    val isToday = today.day == logicalDayNow()
                    Text(
                        listOfNotNull(name, if (isToday) null else shortDay(today.day), if (today.estimated) context.getString(FitR.string.aura_widget_estimate) else null).joinToString(" · "),
                        style = style(WidgetColors.tokens(dark).metricCyan, 13, bold = true), maxLines = 1,
                    )
                    Text(today.value?.let(whole::format) ?: "–", style = style(WidgetColors.text(dark), 32, thin = true), maxLines = 1)
                }
                steps.average?.let {
                    Text(context.getString(FitR.string.aura_widget_average, whole.format(it)), style = style(WidgetColors.soft(dark), 12), maxLines = 1)
                }
            }
            Spacer(GlanceModifier.height(8.dp))
            val width = LocalSize.current.width - 32.dp
            // What the padding, the two lines above and the day letters below need, at the reader's own text size.
            val texts = 78f * context.resources.configuration.fontScale
            val height = (LocalSize.current.height - 44.dp - texts.dp).coerceIn(24.dp, 120.dp)
            val blue = WidgetColors.tokens(dark).metricCyan
            Image(
                ImageProvider(AuraWidgetArt.bars(steps.days.map { it.value }, blue.copy(alpha = 0.38f), blue, WidgetColors.tokens(dark).hairlineStrong, px(context, width), px(context, height))),
                contentDescription = null, modifier = GlanceModifier.fillMaxWidth().height(height), contentScale = ContentScale.FillBounds,
            )
            Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
                steps.days.forEach { d ->
                    val said = "${shortDay(d.day)}: ${d.value?.let(whole::format) ?: "–"}"
                    Text(
                        d.day.dayOfWeek.getDisplayName(DayStyle.NARROW, Locale.getDefault()),
                        style = TextStyle(ColorProvider(if (d === today) WidgetColors.text(dark) else WidgetColors.soft(dark)), 11.sp, textAlign = TextAlign.Center),
                        modifier = GlanceModifier.defaultWeight().semantics { contentDescription = said },
                    )
                }
            }
        }
    }
}

class VitalsGlanceWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = runCatching { AuraWidgetData.vitals(app(context)) }.getOrNull()
        provideContent { Content(live(first) { AuraWidgetData.vitals(app(context)) }) }
    }

    @Composable
    private fun Content(vitals: WidgetVitals?) {
        val context = LocalContext.current
        val dark = WidgetTheme.isDark(context)
        val tokens = WidgetColors.tokens(dark)
        WidgetCard {
            if (vitals == null) {
                NoData(context.getString(FitR.string.aura_widget_no_vitals), WidgetColors.soft(dark))
                return@WidgetCard
            }
            val inside = vitals.rows.size - vitals.outside
            Text(
                if (vitals.day == logicalDayNow()) context.getString(FitR.string.aura_last_night) else shortDay(vitals.day),
                style = style(if (vitals.outside == 0) tokens.statusPositive else tokens.statusWarning, 13, bold = true), maxLines = 1,
            )
            Text(
                if (vitals.outside == 0) context.getString(FitR.string.aura_widget_all_in) else context.getString(FitR.string.aura_widget_in_out, inside, vitals.outside),
                style = style(tokens.textPrimary, 18, thin = true), maxLines = 1,
            )
            Spacer(GlanceModifier.height(8.dp))
            vitals.rows.chunked(2).forEach { pair ->
                Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    pair.forEach { v ->
                        val said = context.getString(if (v.inRange) FitR.string.aura_widget_said_in else FitR.string.aura_widget_said_out, v.label, v.value)
                        Row(GlanceModifier.defaultWeight().semantics { contentDescription = said }, verticalAlignment = Alignment.CenterVertically) {
                            Box(GlanceModifier.size(7.dp).cornerRadius(4.dp).background(if (v.inRange) tokens.statusPositive else tokens.statusWarning)) {}
                            Spacer(GlanceModifier.width(7.dp))
                            Column {
                                Text(v.value, style = style(tokens.textPrimary, 14, bold = true), maxLines = 1)
                                Text(v.label, style = style(tokens.textTertiary, 11), maxLines = 1)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(GlanceModifier.defaultWeight())
                }
            }
        }
    }
}

private fun px(context: Context, size: Dp): Int = (size.value * context.resources.displayMetrics.density).roundToInt().coerceIn(2, 1200)

/** Manifest entry points. */
class SleepWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SleepGlanceWidget()
}

class StepsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StepsGlanceWidget()
}

class VitalsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = VitalsGlanceWidget()
}
