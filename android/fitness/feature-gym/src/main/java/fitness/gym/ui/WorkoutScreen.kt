package fitness.gym.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fitness.daylog.LiveHeartRate
import fitness.daylog.RecoveryZone
import fitness.gym.R
import fitness.gym.data.GymSettings
import fitness.gym.logic.FinishPlan
import fitness.gym.logic.IntervalLadder
import fitness.gym.logic.NumberInput
import fitness.gym.logic.TrainingLoad
import fitness.gym.logic.PlateCalculator
import fitness.gym.logic.PreviousPerformance
import fitness.gym.logic.PreviousSet
import fitness.gym.logic.Progression
import fitness.gym.logic.ProgressionReason
import fitness.gym.logic.RepRange
import fitness.gym.logic.SessionPerformance
import fitness.gym.logic.SetLabels
import fitness.gym.logic.SetTarget
import fitness.gym.logic.StallDetector
import fitness.gym.logic.Suggestion
import fitness.gym.model.LoggedSet
import fitness.gym.model.SessionExercise
import fitness.ui.ConfirmDialog
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NoticeCard
import fitness.ui.Secondary
import fitness.ui.TextInputDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

private const val REST_ADJUST_SECONDS = 15
private val SetLabelWidth = 44.dp

/** What a slot's overflow menu opened. */
private enum class SlotDialog { REST, PLATES, NOTES, REMOVE }

/**
 * Logging a workout: every exercise with its sets, last time's numbers and today's suggested target beside each
 * set (one tap fills either in), RIR chips, the rest timer, guided intervals, and a banner saying how today's
 * recovery or a lighter week changed the plan. Every change is saved as it is made; the screen stays on.
 */
@Composable
internal fun WorkoutScreen(
    bottomInset: Dp,
    onBack: () -> Unit,
    onAddExercise: (sessionId: Long) -> Unit,
    onSwap: (sessionExerciseId: Long) -> Unit,
    onOpenExercise: (exerciseId: String) -> Unit,
    onFinished: (sessionId: Long) -> Unit,
    onDiscarded: () -> Unit,
) {
    val context = LocalContext.current
    val gym = LocalGym.current
    val repo = gym.repository
    val loaded by remember { repo.activeSession.map { Loaded(it) } }.collectAsState(initial = null)
    val settings by repo.settings.collectAsState(initial = GymSettings())
    var leaving by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf<FinishPlan?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val recovery by LocalTodayRecovery.current.today.collectAsState()

    // Spec: the screen stays on while logging.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // Live heart rate streams only while this screen shows (it costs strap battery).
    val liveHeartRate = LocalLiveHeartRate.current
    val activity = LocalWorkoutActivity.current
    DisposableEffect(liveHeartRate) {
        liveHeartRate?.acquire()
        onDispose { liveHeartRate?.release() }
    }

    // The rest timer's notification needs this on Android 13+. NOOP asks at start-up too; this covers a "no"
    // there, once per visit, and Android itself stops asking after a second refusal.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val detail = loaded?.value
    if (loaded != null && detail == null) {
        // No workout in progress (finished or discarded, maybe from another screen).
        if (!leaving) LaunchedEffect(Unit) { onBack() }
        return
    }
    val sessionId = detail?.session?.id
    // How the workout was adjusted when it started ("red", "lighter"); fixed for the whole session.
    val adjustment by produceState<String?>(initialValue = null, sessionId) {
        if (sessionId != null) repo.sessionAdjustment(sessionId).collect { value = it }
    }

    // The week's training load against the last four weeks (D-051), read once per visit.
    val loadRatio by produceState<Double?>(initialValue = null) { value = repo.loadRatio() }

    fun finish() {
        val id = sessionId ?: return
        leaving = true
        RestTimer.stop(context)
        gym.writeThen({
            finishSession(id).also { plan ->
                // Tell the strap app, so the workout counts as activity there too (D-039).
                val workout = if (plan != null && !plan.isEmpty) finishedWorkout(id) else null
                if (workout != null) reportActivity(activity) { add(workout) }
            }
        }) { plan ->
            if (plan == null || plan.isEmpty) leaving = false else onFinished(id)
        }
    }

    fun discard() {
        val id = sessionId ?: return
        leaving = true
        RestTimer.stop(context)
        gym.writeThen({ discardSession(id) }) { onDiscarded() }
    }

    FitnessScreen(
        title = detail?.session?.name.orEmpty(),
        bottomInset = bottomInset,
        onBack = onBack,
        sidePadding = FitnessSpacing.space16,
        actions = {
            if (liveHeartRate != null) HeartRateChip(liveHeartRate)
            Button(
                onClick = {
                    val plan = detail?.let(FinishPlan::of) ?: return@Button
                    if (plan.isEmpty || plan.droppedSets > 0) confirmFinish = plan else finish()
                },
                enabled = detail != null && !leaving,
            ) { Text(stringResource(R.string.gym_finish)) }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.gym_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gym_discard), color = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; confirmDiscard = true },
                    )
                }
            }
        },
        bottomBar = { RestBar() },
    ) {
        if (detail == null || sessionId == null) return@FitnessScreen
        item(key = "started") {
            Secondary(stringResource(R.string.gym_started_at, timeText(detail.session.startedAt)))
        }
        item(key = "banner") { TodayBanner(adjustment, recovery) }
        if (loadRatio != null && loadRatio!! > TrainingLoad.HIGH_RATIO) {
            item(key = "load") { NoticeCard(stringResource(R.string.gym_banner_load_high, ratioText(loadRatio!!))) }
        }
        items(detail.exercises, key = { it.id }) { slot ->
            if (slot.isInterval) {
                IntervalSlotCard(
                    slot = slot,
                    onSwap = { onSwap(slot.id) },
                    onOpenExercise = { onOpenExercise(slot.exercise.id) },
                )
            } else {
                SlotCard(
                    slot = slot,
                    sessionId = sessionId,
                    settings = settings,
                    adjustment = adjustment,
                    onSwap = { onSwap(slot.id) },
                    onOpenExercise = { onOpenExercise(slot.exercise.id) },
                )
            }
        }
        item(key = "add") {
            OutlinedButton(
                onClick = { onAddExercise(sessionId) },
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(FitnessSpacing.space8))
                Text(stringResource(R.string.gym_add_exercise))
            }
        }
        item(key = "notes") { SessionNotesField(sessionId, detail.session.notes) }
    }

    confirmFinish?.let { plan ->
        if (plan.isEmpty) {
            ConfirmDialog(
                text = stringResource(R.string.gym_finish_empty),
                confirmLabel = stringResource(R.string.gym_discard),
                onConfirm = { confirmFinish = null; discard() },
                onDismiss = { confirmFinish = null },
                dismissLabel = stringResource(R.string.gym_keep_logging),
            )
        } else {
            ConfirmDialog(
                text = quantity(R.plurals.gym_finish_confirm, plan.droppedSets, plan.droppedSets),
                confirmLabel = stringResource(R.string.gym_finish),
                onConfirm = { confirmFinish = null; finish() },
                onDismiss = { confirmFinish = null },
                dismissLabel = stringResource(R.string.gym_keep_logging),
                destructive = false,
            )
        }
    }
    if (confirmDiscard) {
        ConfirmDialog(
            text = stringResource(R.string.gym_discard_confirm),
            confirmLabel = stringResource(R.string.gym_discard),
            onConfirm = { confirmDiscard = false; discard() },
            onDismiss = { confirmDiscard = false },
            dismissLabel = stringResource(R.string.gym_keep_logging),
        )
    }
}

/**
 * One exercise in the workout: header with its menu and today's progression note, then each set with last
 * time's numbers and today's target (D-025).
 */
@Composable
private fun SlotCard(
    slot: SessionExercise,
    sessionId: Long,
    settings: GymSettings,
    adjustment: String?,
    onSwap: () -> Unit,
    onOpenExercise: () -> Unit,
) {
    val context = LocalContext.current
    val gym = LocalGym.current
    val focus = LocalFocusManager.current
    // Newest first: the last session is "last time"; four of them are enough to call a stall.
    val history by produceState(initialValue = emptyList<List<PreviousSet>>(), slot.exercise.id, sessionId) {
        value = gym.repository.recentPerformances(slot.exercise.id, sessionId, sessions = StallDetector.SESSIONS + 1)
    }
    val previous = history.firstOrNull().orEmpty()
    val workingSets = slot.sets.count { !it.isWarmup }
    val suggestion = remember(previous, workingSets, adjustment, slot.repMin, slot.repMax, slot.exercise) {
        Progression.next(
            previous = previous,
            range = RepRange.of(slot.repMin, slot.repMax, slot.exercise.isCompound),
            incrementKg = slot.exercise.incrementKg,
            sets = workingSets,
            holdWeights = adjustment == ADJUST_RED,
            lighterWeek = adjustment == ADJUST_LIGHTER,
        )
    }
    val stalled = remember(history) { StallDetector.isStalled(history.map { SessionPerformance.of(it) }) }
    var menuOpen by remember { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf<SlotDialog?>(null) }
    val restSeconds = settings.rest.secondsFor(slot.exercise.isCompound, slot.restSeconds)

    FitnessCard(padding = FitnessSpacing.space12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExerciseThumb(
                slot.exercise.id,
                Modifier.clickable(onClick = onOpenExercise).padding(end = FitnessSpacing.space12),
            )
            Column(
                Modifier.weight(1f).clickable(onClick = onOpenExercise),
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4),
            ) {
                Text(slot.exercise.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                val target = if (slot.repMin != null && slot.repMax != null) {
                    stringResource(R.string.gym_rep_range_value, slot.repMin, slot.repMax)
                } else {
                    null
                }
                val rest = if (slot.restSeconds != null) {
                    stringResource(R.string.gym_rest_custom, restText(restSeconds))
                } else {
                    stringResource(R.string.gym_rest_default_value, restText(restSeconds))
                }
                Secondary(listOfNotNull(target, rest).joinToString(" · "))
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(FitnessSpacing.touchTarget)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.gym_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.gym_swap)) }, onClick = { menuOpen = false; onSwap() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.gym_rest_time)) }, onClick = { menuOpen = false; dialog = SlotDialog.REST })
                    if (slot.exercise.usesBarbell) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.gym_plates)) }, onClick = { menuOpen = false; dialog = SlotDialog.PLATES })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.gym_notes)) }, onClick = { menuOpen = false; dialog = SlotDialog.NOTES })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gym_remove_exercise), color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuOpen = false
                            if (slot.sets.any { it.isDone }) dialog = SlotDialog.REMOVE else gym.write { removeSessionExercise(slot.id) }
                        },
                    )
                }
            }
        }
        if (slot.notes.isNotBlank()) Secondary(slot.notes)
        suggestion?.let { ProgressionNote(it, slot.exercise.incrementKg) }
        if (stalled) Secondary(stringResource(R.string.gym_stall), maxLines = 3)

        val labels = SetLabels.labels(slot.sets)
        slot.sets.forEachIndexed { index, set ->
            // Keyed by set id, so a set's typed text never moves to another row when one is deleted.
            key(set.id) {
                val working = SetLabels.workingIndex(slot.sets, index)
                val prev = PreviousPerformance.forWorkingSet(previous, working)
                val target = working?.let { suggestion?.targets?.getOrNull(it) }
                SetRow(
                    set = set,
                    label = labels[index],
                    previous = prev,
                    target = target,
                    onToggleDone = {
                        focus.clearFocus()
                        if (set.isDone) {
                            gym.write { setDone(set.id, false) }
                        } else {
                            // An untouched set ticked as-is does what the field hints show: today's target, or
                            // last time when there is none.
                            if (set.weightKg == null && set.reps == null) {
                                when {
                                    target != null -> gym.write { applyTarget(set.id, target) }
                                    prev != null -> gym.write { copyPrevious(set.id, prev) }
                                }
                            }
                            gym.write { setDone(set.id, true) }
                            RestTimer.start(context, restSeconds, slot.exercise.name)
                        }
                    },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            TextButton(onClick = { gym.write { addSet(slot.id) } }, modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(FitnessSpacing.space4))
                Text(stringResource(R.string.gym_add_set))
            }
            TextButton(onClick = { gym.write { addSet(slot.id, warmup = true) } }, modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
                Text(stringResource(R.string.gym_add_warmup))
            }
        }
    }

    when (dialog) {
        SlotDialog.REST -> RestTimeDialog(
            title = slot.exercise.name,
            restSeconds = slot.restSeconds,
            defaultSeconds = settings.rest.secondsFor(slot.exercise.isCompound, null),
            onSave = { rest -> dialog = null; gym.write { setExerciseRest(slot.id, rest) } },
            onDismiss = { dialog = null },
        )
        SlotDialog.PLATES -> PlateDialog(
            initialKg = slot.sets.lastOrNull { it.weightKg != null }?.weightKg,
            settings = settings,
            onDismiss = { dialog = null },
        )
        SlotDialog.NOTES -> TextInputDialog(
            title = stringResource(R.string.gym_notes),
            initial = slot.notes,
            label = slot.exercise.name,
            onConfirm = { notes -> dialog = null; gym.write { setExerciseNotes(slot.id, notes) } },
            onDismiss = { dialog = null },
            required = false,
            singleLine = false,
        )
        SlotDialog.REMOVE -> ConfirmDialog(
            text = slot.exercise.name,
            title = stringResource(R.string.gym_remove_exercise),
            confirmLabel = stringResource(R.string.gym_remove),
            onConfirm = { dialog = null; gym.write { removeSessionExercise(slot.id) } },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

/**
 * One set: label (tap for warm-up or delete), weight, reps and the tick on the first line; last time's
 * numbers and today's target (tap either to fill the set in) and, once ticked, the RIR chips on the second.
 * The empty fields show the target, or last time without one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetRow(set: LoggedSet, label: String, previous: PreviousSet?, target: SetTarget?, onToggleDone: () -> Unit) {
    val gym = LocalGym.current
    val focus = LocalFocusManager.current
    var menuOpen by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            Box(Modifier.width(SetLabelWidth)) {
                TextButton(onClick = { menuOpen = true }, modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
                    Text(
                        label,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (set.isWarmup) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (set.isWarmup) R.string.gym_make_working else R.string.gym_make_warmup)) },
                        onClick = { menuOpen = false; gym.write { setWarmup(set.id, !set.isWarmup) } },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gym_delete_set), color = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; gym.write { deleteSet(set.id) } },
                    )
                }
            }
            WeightField(
                kg = set.weightKg,
                hint = if (target != null) target.weightKg else previous?.weightKg,
                onChange = { kg -> gym.write { setWeight(set.id, kg) } },
                onNext = { focus.moveFocus(FocusDirection.Next) },
                modifier = Modifier.weight(1f),
            )
            RepsField(
                reps = set.reps,
                hint = target?.reps ?: previous?.reps,
                onChange = { reps -> gym.write { setReps(set.id, reps) } },
                onDone = { focus.clearFocus() },
                modifier = Modifier.weight(1f),
            )
            val doneLabel = stringResource(if (set.isDone) R.string.gym_mark_not_done else R.string.gym_mark_done)
            if (set.isDone) {
                FilledIconButton(onClick = onToggleDone, modifier = Modifier.size(FitnessSpacing.touchTarget).semantics { contentDescription = doneLabel }) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                }
            } else {
                OutlinedIconButton(onClick = onToggleDone, modifier = Modifier.size(FitnessSpacing.touchTarget).semantics { contentDescription = doneLabel }) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                }
            }
        }
        val showRir = set.isDone && !set.isWarmup
        val showTarget = target != null && !set.isDone
        if (previous != null || showRir || showTarget) {
            Row(
                Modifier.padding(start = SetLabelWidth + FitnessSpacing.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (previous != null) {
                    val text = setText(previous.weightKg, previous.reps)
                    val copyLabel = stringResource(R.string.gym_copy_previous, text)
                    TextButton(
                        onClick = { focus.clearFocus(); gym.write { copyPrevious(set.id, previous) } },
                        modifier = Modifier.semantics { contentDescription = copyLabel },
                    ) {
                        Text("${stringResource(R.string.gym_previous)}: $text", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (showTarget && target != null) {
                    val text = setText(target.weightKg, target.reps)
                    val fillLabel = stringResource(R.string.gym_fill_target, text)
                    TextButton(
                        onClick = { focus.clearFocus(); gym.write { applyTarget(set.id, target) } },
                        modifier = Modifier.semantics { contentDescription = fillLabel },
                    ) {
                        Text(
                            "${stringResource(R.string.gym_next)}: $text",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (showRir) RirChips(set.rir) { rir -> gym.write { setRir(set.id, rir) } }
            }
        }
    }
}

/** RIR 0, 1, 2, 3+; tapping the chosen one again clears it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RirChips(rir: Int?, onChange: (Int?) -> Unit) {
    val description = stringResource(R.string.gym_rir_label)
    Row(
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space4),
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        (0..3).forEach { value ->
            FilterChip(
                selected = rir == value,
                onClick = { onChange(if (rir == value) null else value) },
                label = { Text(if (value == 3) stringResource(R.string.gym_rir_3plus) else value.toString()) },
            )
        }
    }
}

/**
 * A number field whose text is the user's while they type: the saved value only replaces it when the field
 * is not focused, so a slower echo of an earlier keystroke never overwrites what is being typed.
 */
@Composable
private fun NumberField(
    savedText: String,
    matchesSaved: (String) -> Boolean,
    isValid: (String) -> Boolean,
    onText: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    onIme: () -> Unit,
    modifier: Modifier,
) {
    var text by remember { mutableStateOf(savedText) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(savedText, focused) {
        if (!focused && !matchesSaved(text)) text = savedText
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onText(it) },
        placeholder = {
            Text(placeholder, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        isError = text.isNotBlank() && !isValid(text),
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onNext = { onIme() }, onDone = { onIme() }),
        shape = RoundedCornerShape(FitnessSpacing.cornerSm),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
    )
}

@Composable
private fun WeightField(kg: Double?, hint: Double?, onChange: (Double?) -> Unit, onNext: () -> Unit, modifier: Modifier) {
    val locale = currentLocale()
    NumberField(
        savedText = kg?.let { NumberInput.formatWeight(it, locale) }.orEmpty(),
        matchesSaved = { NumberInput.parseWeightKg(it) == kg },
        isValid = { NumberInput.parseWeightKg(it) != null },
        onText = { t -> if (t.isBlank()) onChange(null) else NumberInput.parseWeightKg(t)?.let(onChange) },
        placeholder = hint?.let { NumberInput.formatWeight(it, locale) } ?: stringResource(R.string.gym_kg),
        keyboardType = KeyboardType.Decimal,
        imeAction = ImeAction.Next,
        onIme = onNext,
        modifier = modifier,
    )
}

@Composable
private fun RepsField(reps: Int?, hint: Int?, onChange: (Int?) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    NumberField(
        savedText = reps?.toString().orEmpty(),
        matchesSaved = { NumberInput.parseReps(it) == reps },
        isValid = { NumberInput.parseReps(it) != null },
        onText = { t -> if (t.isBlank()) onChange(null) else NumberInput.parseReps(t)?.let(onChange) },
        placeholder = hint?.toString() ?: stringResource(R.string.gym_reps),
        keyboardType = KeyboardType.Number,
        imeAction = ImeAction.Done,
        onIme = onDone,
        modifier = modifier,
    )
}

/** The workout's own notes, saved as typed. */
@Composable
private fun SessionNotesField(sessionId: Long, saved: String) {
    val gym = LocalGym.current
    var text by rememberSaveable(sessionId) { mutableStateOf(saved) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; gym.write { setSessionNotes(sessionId, it) } },
        label = { Text(stringResource(R.string.gym_session_notes)) },
        minLines = 2,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The running rest: time left, 15 s less or more, skip. Hidden when no rest is running. */
@Composable
private fun RestBar() {
    val context = LocalContext.current
    val running by RestTimer.running.collectAsState()
    val current = running ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(current) {
        while (true) {
            now = System.currentTimeMillis()
            if (current.countdown.isOver(now)) {
                // Moves on to the next interval part (or ends the rest) without waiting for a late alarm.
                RestTimer.onDue(context, current.countdown.endsAt, now)
                break
            }
            delay(200)
        }
    }
    if (current.countdown.isOver(now)) return
    val left = restText(current.countdown.secondsLeft(now))
    val title = when (current.phase) {
        RestTimer.Phase.REST -> stringResource(R.string.gym_rest_running, left)
        RestTimer.Phase.HARD -> stringResource(R.string.gym_interval_hard_running, left)
        RestTimer.Phase.EASY -> stringResource(R.string.gym_interval_easy_running, left)
    }
    val intervals = current.intervals

    Surface(
        shape = RoundedCornerShape(FitnessSpacing.cardRadius),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = FitnessSpacing.space16, vertical = FitnessSpacing.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (intervals != null && current.phase == RestTimer.Phase.HARD) {
                    Text(
                        stringResource(R.string.gym_notif_hard_body, intervals.number, intervals.total),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                // During intervals the heart rate is what matters, so it is shown large here too.
                val live = LocalLiveHeartRate.current
                if (intervals != null && live != null) {
                    val bpm by live.bpm.collectAsState()
                    Text(heartRateText(live, bpm), style = MaterialTheme.typography.titleSmall)
                }
            }
            TextButton(onClick = { RestTimer.adjust(context, -REST_ADJUST_SECONDS) }, modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
                Text(stringResource(R.string.gym_rest_minus))
            }
            TextButton(onClick = { RestTimer.adjust(context, REST_ADJUST_SECONDS) }, modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
                Text(stringResource(R.string.gym_rest_plus))
            }
            TextButton(onClick = { RestTimer.stop(context) }, modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget)) {
                Text(stringResource(if (intervals != null) R.string.gym_interval_stop else R.string.gym_rest_skip))
            }
        }
    }
}

@Composable
private fun RestTimeDialog(title: String, restSeconds: Int?, defaultSeconds: Int, onSave: (Int?) -> Unit, onDismiss: () -> Unit) {
    var rest by rememberSaveable { mutableStateOf(restSeconds) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Secondary(stringResource(R.string.gym_rest_dialog_body))
                RestEditor(restSeconds = rest, defaultSeconds = defaultSeconds, onChange = { rest = it })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(rest) }) { Text(stringResource(R.string.gym_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gym_cancel)) } },
    )
}

/** Which plates make a weight on the gym's bar, from the bar and plates set in Rest and plates. */
@Composable
private fun PlateDialog(initialKg: Double?, settings: GymSettings, onDismiss: () -> Unit) {
    val locale = currentLocale()
    var text by rememberSaveable { mutableStateOf(initialKg?.let { NumberInput.formatWeight(it, locale) }.orEmpty()) }
    val target = NumberInput.parseWeightKg(text)
    val load = target?.let { PlateCalculator.load(it, settings.barKg, settings.platesKg) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gym_plates)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space12)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.gym_plates_target)) },
                    suffix = { Text(stringResource(R.string.gym_kg)) },
                    singleLine = true,
                    isError = text.isNotBlank() && target == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    load == null -> Unit
                    load.belowBar -> Secondary(stringResource(R.string.gym_plates_below_bar, weightText(settings.barKg)))
                    else -> {
                        Text(
                            if (load.perSideKg.isEmpty()) {
                                stringResource(R.string.gym_plates_empty_bar)
                            } else {
                                stringResource(R.string.gym_plates_per_side, load.perSideKg.joinToString(" + ") { NumberInput.formatWeight(it, locale) })
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (!load.exact) Secondary(stringResource(R.string.gym_plates_short, weightText(load.totalKg)))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gym_done)) } },
    )
}

/** How today changes the plan (TodayBannerKind, spec "Recovery rules"). Nothing without strap data and no adjustment. */
@Composable
private fun TodayBanner(adjustment: String?, recovery: RecoveryToday) {
    val kind = TodayBannerKind.of(adjustment, recovery) ?: return
    val score = recovery.score?.let(::percentText).orEmpty()
    val text = when (kind) {
        TodayBannerKind.LIGHTER_WEEK -> stringResource(R.string.gym_banner_lighter)
        TodayBannerKind.RED_ADJUSTED -> stringResource(R.string.gym_banner_red, score)
        TodayBannerKind.RED_PLANNED -> stringResource(R.string.gym_banner_red_planned, score)
        TodayBannerKind.YELLOW -> stringResource(R.string.gym_banner_yellow, score)
        TodayBannerKind.GREEN -> stringResource(R.string.gym_banner_green, score)
    }
    NoticeCard(text)
}

/** A load ratio as "1.4", in the user's locale. */
@Composable
private fun ratioText(ratio: Double): String =
    String.format(LocalContext.current.resources.configuration.locales[0], "%.1f", ratio)

/** Why today's targets are what they are. */
@Composable
private fun ProgressionNote(suggestion: Suggestion, incrementKg: Double) {
    val text = when (suggestion.reason) {
        ProgressionReason.ADD_WEIGHT -> stringResource(R.string.gym_reason_add_weight, weightText(incrementKg))
        ProgressionReason.ADD_REPS -> stringResource(R.string.gym_reason_add_reps)
        ProgressionReason.LIGHTER_WEEK -> stringResource(R.string.gym_reason_lighter)
        ProgressionReason.RECOVERY_HOLD -> stringResource(R.string.gym_reason_hold)
    }
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
}

/**
 * VO2 max intervals (D-026): the level, a guided start, and one row per interval with treadmill speed and
 * incline. Ticking an interval by hand starts its easy part; the guide ticks each hard part as it ends.
 */
@Composable
private fun IntervalSlotCard(slot: SessionExercise, onSwap: () -> Unit, onOpenExercise: () -> Unit) {
    val context = LocalContext.current
    val gym = LocalGym.current
    val focus = LocalFocusManager.current
    val run by RestTimer.running.collectAsState()
    val guiding = run?.intervals?.ownerId == slot.id
    var menuOpen by remember { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val work = slot.workSeconds ?: 0
    val easy = slot.restSeconds ?: 0

    FitnessCard(padding = FitnessSpacing.space12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExerciseThumb(slot.exercise.id, Modifier.clickable(onClick = onOpenExercise).padding(end = FitnessSpacing.space12))
            Column(Modifier.weight(1f).clickable(onClick = onOpenExercise), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
                Text(slot.exercise.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Secondary(intervalProtocolText(slot.sets.size, work, easy))
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(FitnessSpacing.touchTarget)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.gym_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.gym_swap)) }, onClick = { menuOpen = false; onSwap() })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.gym_remove_exercise), color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuOpen = false
                            if (slot.sets.any { it.isDone }) removing = true else gym.write { removeSessionExercise(slot.id) }
                        },
                    )
                }
            }
        }
        Secondary(stringResource(R.string.gym_interval_hint), maxLines = 4)

        val open = slot.sets.filter { !it.isDone }
        if (guiding) {
            OutlinedButton(
                onClick = { RestTimer.stop(context) },
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) { Text(stringResource(R.string.gym_interval_stop)) }
        } else if (open.isNotEmpty() && work > 0) {
            Button(
                onClick = {
                    focus.clearFocus()
                    RestTimer.startIntervals(context, slot.id, open.map { it.id }, slot.sets.size, work, easy, slot.exercise.name)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) { Text(stringResource(R.string.gym_interval_start)) }
        }

        slot.sets.forEachIndexed { index, set ->
            key(set.id) {
                val above = slot.sets.getOrNull(index - 1)
                IntervalRow(
                    set = set,
                    number = index + 1,
                    speedHint = above?.speedKmh,
                    inclineHint = above?.inclinePct,
                    onToggleDone = {
                        focus.clearFocus()
                        if (set.isDone) {
                            gym.write { setDone(set.id, false) }
                        } else {
                            // An untouched interval ticked as-is ran at the speed and incline of the one before.
                            if (set.speedKmh == null && above?.speedKmh != null) gym.write { setSpeed(set.id, above.speedKmh) }
                            if (set.inclinePct == null && above?.inclinePct != null) gym.write { setIncline(set.id, above.inclinePct) }
                            gym.write { setDone(set.id, true) }
                            if (!guiding && easy > 0) RestTimer.start(context, easy, slot.exercise.name, phase = RestTimer.Phase.EASY)
                        }
                    },
                )
            }
        }
    }

    if (removing) {
        ConfirmDialog(
            text = slot.exercise.name,
            title = stringResource(R.string.gym_remove_exercise),
            confirmLabel = stringResource(R.string.gym_remove),
            onConfirm = { removing = false; gym.write { removeSessionExercise(slot.id) } },
            onDismiss = { removing = false },
        )
    }
}

/** "Level 1 of 7 · 10 × 0:30 hard, 1:30 easy", or the protocol alone when it is not on the ladder. */
@Composable
internal fun intervalProtocolText(intervals: Int, workSeconds: Int, easySeconds: Int): String {
    val level = IntervalLadder.levelOf(intervals, workSeconds, easySeconds)
    return if (level != null) {
        stringResource(R.string.gym_interval_level, level.number, IntervalLadder.levels.size, intervals, restText(workSeconds), restText(easySeconds))
    } else {
        stringResource(R.string.gym_interval_custom, intervals, restText(workSeconds), restText(easySeconds))
    }
}

/** One interval: number, speed, incline and the tick. Empty fields show the interval above. */
@Composable
private fun IntervalRow(set: LoggedSet, number: Int, speedHint: Double?, inclineHint: Double?, onToggleDone: () -> Unit) {
    val gym = LocalGym.current
    val focus = LocalFocusManager.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
        Text(
            number.toString(),
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(SetLabelWidth),
        )
        DecimalField(
            value = set.speedKmh,
            hint = speedHint,
            unit = stringResource(R.string.gym_kmh),
            onChange = { kmh -> gym.write { setSpeed(set.id, kmh) } },
            imeAction = ImeAction.Next,
            onIme = { focus.moveFocus(FocusDirection.Next) },
            modifier = Modifier.weight(1f),
        )
        DecimalField(
            value = set.inclinePct,
            hint = inclineHint,
            unit = stringResource(R.string.gym_incline),
            onChange = { pct -> gym.write { setIncline(set.id, pct) } },
            imeAction = ImeAction.Done,
            onIme = { focus.clearFocus() },
            modifier = Modifier.weight(1f),
        )
        val doneLabel = stringResource(if (set.isDone) R.string.gym_mark_not_done else R.string.gym_mark_done)
        if (set.isDone) {
            FilledIconButton(onClick = onToggleDone, modifier = Modifier.size(FitnessSpacing.touchTarget).semantics { contentDescription = doneLabel }) {
                Icon(Icons.Filled.Check, contentDescription = null)
            }
        } else {
            OutlinedIconButton(onClick = onToggleDone, modifier = Modifier.size(FitnessSpacing.touchTarget).semantics { contentDescription = doneLabel }) {
                Icon(Icons.Filled.Check, contentDescription = null)
            }
        }
    }
}

/** A decimal number (speed, incline) typed as the weight field is: comma or point. */
@Composable
private fun DecimalField(
    value: Double?,
    hint: Double?,
    unit: String,
    onChange: (Double?) -> Unit,
    imeAction: ImeAction,
    onIme: () -> Unit,
    modifier: Modifier,
) {
    val locale = currentLocale()
    NumberField(
        savedText = value?.let { NumberInput.formatWeight(it, locale) }.orEmpty(),
        matchesSaved = { NumberInput.parseWeightKg(it) == value || (it.isBlank() && value == null) },
        isValid = { NumberInput.parseWeightKg(it) != null },
        onText = { t -> if (t.isBlank()) onChange(null) else NumberInput.parseWeightKg(t)?.let(onChange) },
        placeholder = hint?.let { NumberInput.formatWeight(it, locale) } ?: unit,
        keyboardType = KeyboardType.Decimal,
        imeAction = imeAction,
        onIme = onIme,
        modifier = modifier,
    )
}


/** The strap's live heart rate and its zone, in the workout's top bar. */
@Composable
private fun HeartRateChip(live: LiveHeartRate) {
    val bpm by live.bpm.collectAsState()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(end = FitnessSpacing.space8).semantics(mergeDescendants = true) {},
    ) {
        Icon(
            Icons.Filled.Favorite,
            contentDescription = stringResource(R.string.gym_hr_label),
            tint = if (bpm == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(FitnessSpacing.space16),
        )
        Spacer(Modifier.width(FitnessSpacing.space4))
        Text(heartRateText(live, bpm), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** "152 bpm · Z4", or a dash while no strap is streaming. */
@Composable
private fun heartRateText(live: LiveHeartRate, bpm: Int?): String {
    if (bpm == null) return stringResource(R.string.gym_hr_none)
    val zone = live.zone(bpm)
    return if (zone > 0) stringResource(R.string.gym_hr_value_zone, bpm, zone) else stringResource(R.string.gym_hr_value, bpm)
}
