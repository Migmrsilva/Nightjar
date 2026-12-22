package fitness.gym.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import fitness.gym.R
import fitness.gym.logic.NumberInput
import fitness.gym.logic.RestCountdown
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The gym's write queue and repository, provided by [TrainRoute]. */
internal val LocalGym = staticCompositionLocalOf<GymActions> { error("No GymActions: gym screens run inside TrainRoute") }

/** A loaded flow value, so "not loaded yet" and "loaded, and it is null" (a deleted row) differ. */
internal data class Loaded<T>(val value: T)

@Composable
@ReadOnlyComposable
internal fun currentLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()

@Composable
internal fun weightText(kg: Double): String = NumberInput.formatWeight(kg, currentLocale())

/** "80 kg × 8", "80 kg", "8 reps", or "–" when the set has neither. */
@Composable
internal fun setText(weightKg: Double?, reps: Int?): String = when {
    weightKg != null && reps != null -> stringResource(R.string.gym_weight_reps, weightText(weightKg), reps)
    weightKg != null -> stringResource(R.string.gym_weight_only, weightText(weightKg))
    reps != null -> stringResource(R.string.gym_reps_only, reps)
    else -> "–"
}

@Composable
internal fun quantity(id: Int, count: Int, vararg args: Any): String =
    LocalContext.current.resources.getQuantityString(id, count, *args)

internal fun restText(seconds: Int): String = RestCountdown.format(seconds)

@Composable
internal fun timeText(epochMs: Long): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(currentLocale())
        .format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

@Composable
internal fun dateText(day: LocalDate): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(currentLocale()).format(day)
