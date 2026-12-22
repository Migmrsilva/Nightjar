package fitness.gym.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fitness.gym.R
import fitness.gym.library.Exercise
import fitness.gym.logic.BodySample
import fitness.gym.logic.BodyTrends
import fitness.gym.logic.LiftSeries
import fitness.gym.logic.Measurement
import fitness.gym.logic.MeasurementKind
import fitness.gym.logic.NumberInput
import fitness.gym.logic.ProgressPhoto
import fitness.gym.logic.StrengthTrends
import fitness.gym.logic.TrainingDay
import fitness.gym.logic.WeighIn
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NoticeCard
import fitness.ui.Secondary
import fitness.ui.SectionTitle
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The chart range, chosen once for every chart on the screen. */
internal enum class BodyRange(val days: Long?, val label: Int) {
    MONTH(30, R.string.gym_body_range_month),
    QUARTER(91, R.string.gym_body_range_quarter),
    YEAR(365, R.string.gym_body_range_year),
    ALL(null, R.string.gym_body_range_all),
}

/**
 * Body tracking (spec; D-040 to D-042): today's weigh-in with the 7-day average, the weekly waist and the
 * optional measurements, monthly progress photos, then the trends: weight, waist and each main lift's estimated
 * 1RM. With sample data on (the strap debug screen) the screen shows made-up data and takes no entries.
 */
@Composable
internal fun BodyScreen(bottomInset: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val gym = LocalGym.current
    val body = gym.repository.body
    val sample by GymGraph.sampleBody.collectAsState()
    val today = remember { body.today() }

    val storedWeighIns by body.weighIns.collectAsState(initial = emptyList())
    val storedMeasurements by body.measurements.collectAsState(initial = emptyList())
    val photos by body.photos.collectAsState(initial = emptyList())
    val exercises by gym.repository.exercisesById.collectAsState(initial = emptyMap())
    val storedTraining by produceState(emptyList<TrainingDay>()) { value = gym.repository.trainingDays(EARLIEST) }

    val weighIns = if (sample) remember(today) { BodySample.weighIns(today) } else storedWeighIns
    val measurements = if (sample) remember(today) { BodySample.measurements(today) } else storedMeasurements
    val training = if (sample) remember(today) { BodySample.trainingDays(today) } else storedTraining

    var range by rememberSaveable { mutableStateOf(BodyRange.QUARTER) }
    val earliest = (weighIns.map { it.date } + measurements.map { it.date } + training.map { it.date }).minOrNull()
    val from = range.days?.let { today.minusDays(it - 1) } ?: earliest?.takeIf { it.isBefore(today) } ?: today.minusDays(29)

    var editingWeighIn by remember { mutableStateOf<WeighIn?>(null) }
    var enteringKind by remember { mutableStateOf<MeasurementKind?>(null) }
    var viewing by remember { mutableStateOf<ProgressPhoto?>(null) }
    var deletingPhoto by remember { mutableStateOf<ProgressPhoto?>(null) }
    var photoProblem by remember { mutableStateOf<Int?>(null) }

    // A shot the camera never finished leaves a file no photo names; clear those out.
    LaunchedEffect(Unit) { PhotoFiles.cleanUp(context, body.photoFileNames()) }
    val photoActions = rememberPhotoActions(
        onSaved = { name, takenAt -> gym.write { if (takenAt != null) body.addPhoto(name, takenAt) else body.addPhoto(name) } },
        onCameraRefused = { photoProblem = R.string.gym_body_camera_refused },
        onNoCamera = { photoProblem = R.string.gym_body_no_camera },
    )

    FitnessScreen(title = stringResource(R.string.gym_body), bottomInset = bottomInset, onBack = onBack) {
        if (sample) {
            item(key = "sample") {
                NoticeCard(
                    title = stringResource(R.string.gym_body_sample_title),
                    text = stringResource(R.string.gym_body_sample_text),
                    action = { TextButton(onClick = { GymGraph.sampleBody.value = false }) { Text(stringResource(R.string.gym_body_sample_off)) } },
                )
            }
        }
        item(key = "weight") {
            WeightCard(today, weighIns, entries = !sample) { kg -> gym.write { body.setWeight(today, kg) } }
        }
        item(key = "waist") {
            WaistCard(today, measurements, entries = !sample) { cm -> gym.write { body.setMeasurement(today, MeasurementKind.WAIST, cm) } }
        }
        item(key = "other") {
            OtherMeasurementsCard(measurements, entries = !sample) { enteringKind = it }
        }
        if (!sample) {
            item(key = "photos") {
                PhotosCard(today, photos, photoActions, photoProblem) { viewing = it }
            }
        }

        item(key = "trends") { SectionTitle(stringResource(R.string.gym_body_trends)) }
        item(key = "range") { RangeChips(range) { range = it } }
        item(key = "weightChart") { WeightChartCard(weighIns, from, today) }
        val waist = measurements.filter { it.kind == MeasurementKind.WAIST && !it.date.isBefore(from) }
        if (waist.size >= 2) item(key = "waistChart") { WaistChartCard(waist, from, today) }

        item(key = "strength") {
            SectionTitle(stringResource(R.string.gym_body_strength))
            Secondary(stringResource(R.string.gym_body_strength_intro))
        }
        val lifts = StrengthTrends.series(training, from)
        if (lifts.isEmpty()) {
            item(key = "strengthEmpty") { FitnessCard { Secondary(stringResource(R.string.gym_body_strength_empty)) } }
        }
        lifts.forEach { lift -> item(key = "lift-${lift.exerciseId}") { LiftCard(lift, exercises[lift.exerciseId], from, today) } }

        item(key = "weighIns") { SectionTitle(stringResource(R.string.gym_body_weighins)) }
        item(key = "weighInList") {
            WeighInList(weighIns.filter { !it.date.isBefore(from) }.reversed().take(MAX_LISTED)) { if (!sample) editingWeighIn = it }
        }
    }

    editingWeighIn?.let { w ->
        NumberEntryDialog(
            title = stringResource(R.string.gym_body_weight) + " · " + dateText(w.date),
            label = stringResource(R.string.gym_body_weight_kg),
            initial = w.kg,
            range = BodyTrends.WEIGHT_RANGE_KG,
            invalidText = stringResource(R.string.gym_body_weight_invalid),
            onSave = { kg -> gym.write { body.setWeight(w.date, kg) }; editingWeighIn = null },
            onDelete = { gym.write { body.deleteWeight(w.date) }; editingWeighIn = null },
            onDismiss = { editingWeighIn = null },
        )
    }
    enteringKind?.let { kind ->
        val todays = measurements.firstOrNull { it.kind == kind && it.date == today }
        NumberEntryDialog(
            title = stringResource(R.string.gym_body_entry_title, stringResource(kind.label())),
            label = stringResource(R.string.gym_body_length_today),
            initial = todays?.cm,
            range = BodyTrends.LENGTH_RANGE_CM,
            invalidText = stringResource(R.string.gym_body_length_invalid),
            onSave = { cm -> gym.write { body.setMeasurement(today, kind, cm) }; enteringKind = null },
            onDelete = todays?.let { { gym.write { body.deleteMeasurement(today, kind) }; enteringKind = null } },
            onDismiss = { enteringKind = null },
        )
    }
    viewing?.let { photo ->
        PhotoViewer(photo, onDelete = { deletingPhoto = photo }, onDismiss = { viewing = null })
    }
    deletingPhoto?.let { photo ->
        ConfirmDialog(
            text = stringResource(R.string.gym_body_photo_delete_confirm),
            confirmLabel = stringResource(R.string.gym_delete),
            onConfirm = {
                deletingPhoto = null
                viewing = null
                gym.write { body.deletePhoto(photo.id)?.let { PhotoFiles.file(context, it).delete() } }
            },
            onDismiss = { deletingPhoto = null },
        )
    }
}

@Composable
private fun WeightCard(today: LocalDate, weighIns: List<WeighIn>, entries: Boolean, onSave: (Double) -> Unit) {
    val locale = currentLocale()
    FitnessCard {
        Text(stringResource(R.string.gym_body_weight), style = MaterialTheme.typography.titleSmall)
        val average = BodyTrends.average7(weighIns, today)
        if (average == null) {
            Secondary(stringResource(R.string.gym_body_weight_intro))
        } else {
            Text(stringResource(R.string.gym_body_kg, oneDecimal(average.kg, locale)), style = MaterialTheme.typography.headlineSmall)
            Secondary(quantity(R.plurals.gym_body_average_from, average.weighIns, average.weighIns))
            val change = BodyTrends.change(weighIns, today)
            Secondary(
                if (change == null) {
                    stringResource(R.string.gym_body_change_waiting)
                } else {
                    stringResource(R.string.gym_body_change, signed(change.kg, locale), signedPercent(change.fraction, locale))
                },
            )
        }
        if (entries) {
            EntryRow(
                label = stringResource(R.string.gym_body_weight_today),
                saved = weighIns.firstOrNull { it.date == today }?.kg,
                range = BodyTrends.WEIGHT_RANGE_KG,
                invalidText = stringResource(R.string.gym_body_weight_invalid),
                onSave = onSave,
            )
        }
    }
}

@Composable
private fun WaistCard(today: LocalDate, measurements: List<Measurement>, entries: Boolean, onSave: (Double) -> Unit) {
    val locale = currentLocale()
    val waist = measurements.filter { it.kind == MeasurementKind.WAIST }
    val last = waist.maxByOrNull { it.date }
    FitnessCard {
        Text(stringResource(R.string.gym_body_waist), style = MaterialTheme.typography.titleSmall)
        if (last == null) {
            Secondary(stringResource(R.string.gym_body_waist_intro))
        } else {
            Text(stringResource(R.string.gym_body_cm, oneDecimal(last.cm, locale)), style = MaterialTheme.typography.headlineSmall)
            val due = BodyTrends.waistDue(measurements, today)
            Secondary(
                stringResource(R.string.gym_body_measured_on, dateText(last.date)) + " · " +
                    if (due.isAfter(today)) stringResource(R.string.gym_body_due_on, dateText(due)) else stringResource(R.string.gym_body_due_now),
            )
        }
        if (entries) {
            EntryRow(
                label = stringResource(R.string.gym_body_length_today),
                saved = waist.firstOrNull { it.date == today }?.cm,
                range = BodyTrends.LENGTH_RANGE_CM,
                invalidText = stringResource(R.string.gym_body_length_invalid),
                onSave = onSave,
            )
        }
    }
}

@Composable
private fun OtherMeasurementsCard(measurements: List<Measurement>, entries: Boolean, onEnter: (MeasurementKind) -> Unit) {
    val locale = currentLocale()
    val latest = BodyTrends.latest(measurements)
    FitnessCard {
        Text(stringResource(R.string.gym_body_other), style = MaterialTheme.typography.titleSmall)
        if (entries) Secondary(stringResource(R.string.gym_body_other_hint))
        MeasurementKind.entries.filter { !it.weekly }.forEach { kind ->
            val last = latest[kind]
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .then(if (entries) Modifier.clickable { onEnter(kind) } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(kind.label()), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Secondary(if (last == null) "–" else stringResource(R.string.gym_body_value_on, oneDecimal(last.cm, locale), dateText(last.date)))
            }
        }
    }
}

@Composable
private fun PhotosCard(
    today: LocalDate,
    photos: List<ProgressPhoto>,
    actions: PhotoActions,
    problem: Int?,
    onOpen: (ProgressPhoto) -> Unit,
) {
    FitnessCard {
        Text(stringResource(R.string.gym_body_photos), style = MaterialTheme.typography.titleSmall)
        val due = BodyTrends.photoDue(photos, today)
        Secondary(
            when {
                photos.isEmpty() -> stringResource(R.string.gym_body_photos_intro)
                due.isAfter(today) -> stringResource(R.string.gym_body_photo_next, dateText(due))
                else -> stringResource(R.string.gym_body_photo_due)
            },
        )
        if (photos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                items(photos.reversed(), key = { it.id }) { photo -> PhotoThumbnail(photo, 88.dp) { onOpen(photo) } }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = actions.takePhoto, modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
                Icon(Icons.Filled.PhotoCamera, contentDescription = null)
                Spacer(Modifier.width(FitnessSpacing.space8))
                Text(stringResource(R.string.gym_body_take_photo))
            }
            Spacer(Modifier.width(FitnessSpacing.space8))
            TextButton(onClick = actions.pickPhoto, modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
                Text(stringResource(R.string.gym_body_pick_photo))
            }
        }
        if (problem != null) Text(stringResource(problem), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        Secondary(stringResource(R.string.gym_body_photos_private))
    }
}

/** The one range filter, above every chart it scopes. */
@Composable
private fun RangeChips(range: BodyRange, onPick: (BodyRange) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
        BodyRange.entries.forEach { option ->
            FilterChip(selected = option == range, onClick = { onPick(option) }, label = { Text(stringResource(option.label)) })
        }
    }
}

@Composable
private fun WeightChartCard(weighIns: List<WeighIn>, from: LocalDate, today: LocalDate) {
    val locale = currentLocale()
    val inRange = weighIns.filter { !it.date.isBefore(from) && !it.date.isAfter(today) }
    FitnessCard {
        Text(stringResource(R.string.gym_body_weight), style = MaterialTheme.typography.titleSmall)
        if (inRange.size < 2) {
            Secondary(stringResource(R.string.gym_body_weight_chart_empty))
            return@FitnessCard
        }
        val averages = BodyTrends.averageSeries(weighIns, from, today)
        val byDate = inRange.associateBy { it.date }
        val full = stringResource(R.string.gym_body_weight_readout)
        val short = stringResource(R.string.gym_body_weight_readout_short)
        val dates = dateFormatter(locale)
        TrendChart(
            line = averages.map { ChartPoint(it.date, it.kg) },
            dots = inRange.map { ChartPoint(it.date, it.kg) },
            from = from,
            to = today,
            valueLabel = { NumberInput.formatWeight(it, locale) },
            readout = { day ->
                val avg = averages.firstOrNull { it.date == day }?.kg?.let { oneDecimal(it, locale) } ?: "–"
                val weighIn = byDate[day]
                if (weighIn == null) short.format(dates.format(day), avg) else full.format(dates.format(day), avg, oneDecimal(weighIn.kg, locale))
            },
            description = stringResource(
                R.string.gym_body_weight_description,
                oneDecimal(averages.first().kg, locale),
                oneDecimal(averages.last().kg, locale),
            ),
        )
        ChartLegend(stringResource(R.string.gym_body_weighin), stringResource(R.string.gym_body_average))
    }
}

@Composable
private fun WaistChartCard(waist: List<Measurement>, from: LocalDate, today: LocalDate) {
    val locale = currentLocale()
    val points = waist.sortedBy { it.date }.map { ChartPoint(it.date, it.cm) }
    val template = stringResource(R.string.gym_body_length_readout)
    val dates = dateFormatter(locale)
    FitnessCard {
        Text(stringResource(R.string.gym_body_waist), style = MaterialTheme.typography.titleSmall)
        TrendChart(
            line = points,
            from = from,
            to = today,
            valueLabel = { NumberInput.formatWeight(it, locale) },
            readout = { day -> template.format(dates.format(day), points.firstOrNull { it.date == day }?.value?.let { oneDecimal(it, locale) } ?: "–") },
            description = stringResource(R.string.gym_body_waist_description, oneDecimal(points.first().value, locale), oneDecimal(points.last().value, locale)),
        )
    }
}

@Composable
private fun LiftCard(lift: LiftSeries, exercise: Exercise?, from: LocalDate, today: LocalDate) {
    val locale = currentLocale()
    val name = exercise?.name ?: lift.exerciseId
    val points = lift.points.map { ChartPoint(it.first, it.second) }
    val template = stringResource(R.string.gym_body_lift_readout)
    val dates = dateFormatter(locale)
    FitnessCard {
        Text(name, style = MaterialTheme.typography.titleSmall)
        Secondary(
            stringResource(
                R.string.gym_body_lift_summary,
                oneDecimal(lift.latest, locale),
                oneDecimal(lift.best, locale),
                signed(lift.latest - lift.first, locale),
                dateText(lift.points.first().first),
            ),
        )
        TrendChart(
            line = points,
            from = from,
            to = today,
            valueLabel = { NumberInput.formatWeight(it, locale) },
            readout = { day -> template.format(dates.format(day), points.firstOrNull { it.date == day }?.value?.let { oneDecimal(it, locale) } ?: "–") },
            description = stringResource(R.string.gym_body_lift_description, name, oneDecimal(lift.first, locale), oneDecimal(lift.latest, locale)),
        )
    }
}

/** Every weigh-in in the range, newest first: the chart's numbers as a list, and where a wrong one is fixed. */
@Composable
private fun WeighInList(weighIns: List<WeighIn>, onOpen: (WeighIn) -> Unit) {
    val locale = currentLocale()
    FitnessCard {
        if (weighIns.isEmpty()) Secondary(stringResource(R.string.gym_body_weighins_empty))
        weighIns.forEach { w ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { onOpen(w) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(dateText(w.date), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.gym_body_kg, oneDecimal(w.kg, locale)), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** A number field and its save button. A typed value outside [range] shows [invalidText] and is not saved. */
@Composable
private fun EntryRow(label: String, saved: Double?, range: ClosedFloatingPointRange<Double>, invalidText: String, onSave: (Double) -> Unit) {
    val locale = currentLocale()
    val focus = LocalFocusManager.current
    var text by rememberSaveable(saved) { mutableStateOf(saved?.let { NumberInput.formatWeight(it, locale) }.orEmpty()) }
    var invalid by remember { mutableStateOf(false) }
    fun save() {
        val value = BodyTrends.parse(text, range)
        if (value == null) {
            invalid = true
        } else {
            invalid = false
            focus.clearFocus()
            onSave(value)
        }
    }
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space12)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; invalid = false },
            label = { Text(label) },
            singleLine = true,
            isError = invalid,
            supportingText = if (invalid) ({ Text(invalidText) }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.weight(1f),
        )
        Button(onClick = { save() }, enabled = text.isNotBlank(), modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
            Text(stringResource(if (saved == null) R.string.gym_save else R.string.gym_body_update))
        }
    }
}

/** Change or delete a past entry. [onDelete] null hides the delete button. */
@Composable
private fun NumberEntryDialog(
    title: String,
    label: String,
    initial: Double?,
    range: ClosedFloatingPointRange<Double>,
    invalidText: String,
    onSave: (Double) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val locale = currentLocale()
    var text by rememberSaveable { mutableStateOf(initial?.let { NumberInput.formatWeight(it, locale) }.orEmpty()) }
    val value = BodyTrends.parse(text, range)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                isError = text.isNotBlank() && value == null,
                supportingText = if (text.isNotBlank() && value == null) ({ Text(invalidText) }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { value?.let(onSave) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { value?.let(onSave) }, enabled = value != null) { Text(stringResource(R.string.gym_save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.gym_delete), color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.gym_cancel)) }
            }
        },
    )
}

private fun MeasurementKind.label(): Int = when (this) {
    MeasurementKind.WAIST -> R.string.gym_body_waist
    MeasurementKind.NECK -> R.string.gym_body_neck
    MeasurementKind.CHEST -> R.string.gym_body_chest
    MeasurementKind.HIPS -> R.string.gym_body_hips
    MeasurementKind.ARM -> R.string.gym_body_arm
    MeasurementKind.THIGH -> R.string.gym_body_thigh
}

/** 81.4, or 81,4 where the language uses a comma; always one decimal. */
internal fun oneDecimal(value: Double, locale: Locale): String =
    DecimalFormat("0.0", DecimalFormatSymbols.getInstance(locale)).format(value)

/** +0.4 or −0.4, one decimal. */
internal fun signed(value: Double, locale: Locale): String =
    (if (value >= 0.05) "+" else if (value <= -0.05) "−" else "±") + oneDecimal(kotlin.math.abs(value), locale)

/** +0.5 % or −0.5 %. */
internal fun signedPercent(fraction: Double, locale: Locale): String = signed(fraction * 100, locale) + " %"

private fun dateFormatter(locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)

/** Training is read from here on, so "All" reaches back to the first logged workout. */
private val EARLIEST: LocalDate = LocalDate.of(2000, 1, 1)

/** The weigh-in list shows at most this many, newest first. */
private const val MAX_LISTED = 60
