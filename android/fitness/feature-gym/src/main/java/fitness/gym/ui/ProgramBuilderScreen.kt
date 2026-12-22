package fitness.gym.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import fitness.gym.R
import fitness.gym.library.Muscle
import fitness.gym.logic.CardioMachine
import fitness.gym.logic.DayKind
import fitness.gym.logic.IntervalLadder
import fitness.gym.logic.PlannedDay
import fitness.gym.logic.ProgramBuilder
import fitness.gym.logic.ProgramInputs
import fitness.gym.logic.Split
import fitness.ui.ChoiceRow
import fitness.ui.ConfirmDialog
import fitness.ui.FactRow
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.Secondary
import fitness.ui.Stepper
import fitness.ui.ToggleRow

private const val MIN_MINUTES = 30
private const val MAX_MINUTES = 150
private const val MINUTES_STEP = 5

/**
 * The rules-based program builder (spec, "Program builder"; D-027): the week, the session length and the
 * VO2 max intervals in, a preview of every day and the weekly sets per muscle out, and one tap makes the
 * routines. Starts on one leg day, three core days and an optional fourth, 75 minutes, treadmill at level 1.
 * Last, an optional AI draft from the same days, time and equipment, shown as text only ([ProgramDraftCard]).
 */
@Composable
internal fun ProgramBuilderScreen(bottomInset: Dp, onBack: () -> Unit, onCreated: () -> Unit) {
    val gym = LocalGym.current
    val repo = gym.repository
    val library by repo.exercises.collectAsState(initial = emptyList())
    val owned by repo.ownedEquipment.collectAsState(initial = emptySet())
    val existing by repo.programWeek.collectAsState(initial = null)
    var split by rememberSaveable { mutableStateOf(Split.ONE_LEG_DAY) }
    var days by rememberSaveable { mutableIntStateOf(3) }
    var optionalDay by rememberSaveable { mutableStateOf(true) }
    var minutes by rememberSaveable { mutableIntStateOf(75) }
    var cardio by rememberSaveable { mutableStateOf<CardioMachine?>(CardioMachine.TREADMILL) }
    var level by rememberSaveable { mutableIntStateOf(1) }
    var creating by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }

    val dayRange = when (split) {
        Split.ONE_LEG_DAY -> 3..3
        Split.FULL_BODY -> 2..3
        Split.UPPER_LOWER -> 4..4
        Split.PUSH_PULL_LEGS -> 5..6
    }
    val inputs = ProgramInputs(
        split = split,
        days = days.coerceIn(dayRange),
        optionalDay = optionalDay,
        sessionMinutes = minutes,
        cardio = cardio,
        cardioLevel = IntervalLadder.byNumber(level),
        owned = owned,
    )
    val plan = remember(inputs, library) { if (library.isEmpty()) null else ProgramBuilder.build(inputs, library) }
    val names = DayKind.entries.associateWith { stringResource(it.labelRes()) }

    FitnessScreen(title = stringResource(R.string.gym_builder_title), bottomInset = bottomInset, onBack = onBack) {
        item(key = "split") {
            FitnessCard {
                Text(stringResource(R.string.gym_builder_split), style = MaterialTheme.typography.titleSmall)
                Split.entries.forEach { option ->
                    ChoiceRow(stringResource(option.labelRes()), option == split) {
                        split = option
                        days = days.coerceIn(
                            when (option) {
                                Split.ONE_LEG_DAY -> 3..3
                                Split.FULL_BODY -> 2..3
                                Split.UPPER_LOWER -> 4..4
                                Split.PUSH_PULL_LEGS -> 5..6
                            },
                        )
                    }
                }
                if (split == Split.ONE_LEG_DAY) {
                    ToggleRow(stringResource(R.string.gym_builder_optional), optionalDay, { optionalDay = it }) {
                        Switch(checked = optionalDay, onCheckedChange = null)
                    }
                } else if (dayRange.first != dayRange.last) {
                    val d = days.coerceIn(dayRange)
                    Stepper(
                        stringResource(R.string.gym_builder_days),
                        d.toString(),
                        { days = d - 1 },
                        { days = d + 1 },
                        d > dayRange.first,
                        d < dayRange.last,
                    )
                }
                Stepper(
                    stringResource(R.string.gym_builder_minutes),
                    stringResource(R.string.gym_minutes_value, minutes),
                    { minutes -= MINUTES_STEP },
                    { minutes += MINUTES_STEP },
                    minutes > MIN_MINUTES,
                    minutes < MAX_MINUTES,
                )
                Secondary(stringResource(R.string.gym_builder_equipment_note))
            }
        }
        item(key = "cardio") {
            FitnessCard {
                Text(stringResource(R.string.gym_builder_cardio), style = MaterialTheme.typography.titleSmall)
                ChoiceRow(stringResource(R.string.gym_cardio_none), cardio == null) { cardio = null }
                CardioMachine.entries.forEach { machine ->
                    ChoiceRow(stringResource(machine.labelRes()), machine == cardio) { cardio = machine }
                }
                if (cardio != null) {
                    Stepper(
                        stringResource(R.string.gym_builder_level),
                        stringResource(R.string.gym_builder_level_value, level, IntervalLadder.levels.size),
                        { level-- },
                        { level++ },
                        level > 1,
                        level < IntervalLadder.levels.size,
                    )
                    val l = IntervalLadder.byNumber(level)
                    Secondary(intervalProtocolText(l.intervals, l.workSeconds, l.easySeconds))
                    Secondary(stringResource(R.string.gym_builder_cardio_note))
                    Secondary(stringResource(R.string.gym_interval_hint), maxLines = 4)
                }
            }
        }
        if (plan == null) {
            item(key = "loading") { Secondary(stringResource(R.string.gym_loading_library)) }
            return@FitnessScreen
        }
        items(plan.days, key = { "day-${it.kind}" }) { day -> PlannedDayCard(day, names.getValue(day.kind)) }
        item(key = "weekly") { WeeklySetsCard(plan.weeklySets()) }
        if (existing != null) {
            item(key = "replace") { Secondary(stringResource(R.string.gym_builder_replace_note)) }
        }
        item(key = "create") {
            Button(
                onClick = {
                    creating = true
                    gym.writeThen({ createProgram(plan) { kind -> names.getValue(kind) } }) { onCreated() }
                },
                enabled = !creating && plan.days.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
            ) { Text(stringResource(R.string.gym_builder_create)) }
        }
        if (existing != null) {
            item(key = "end") {
                OutlinedButton(
                    onClick = { confirmEnd = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
                ) { Text(stringResource(R.string.gym_program_end)) }
            }
        }
        item(key = "ai") { ProgramDraftCard(plan.days.size, minutes, owned) }
    }

    if (confirmEnd) {
        ConfirmDialog(
            text = stringResource(R.string.gym_program_end_confirm),
            confirmLabel = stringResource(R.string.gym_program_end),
            onConfirm = { confirmEnd = false; gym.writeThen({ endProgram() }) { onBack() } },
            onDismiss = { confirmEnd = false },
        )
    }
}

/** One day of the preview: its exercises with sets and reps, the intervals, and how long it takes. */
@Composable
private fun PlannedDayCard(day: PlannedDay, name: String) {
    FitnessCard(padding = FitnessSpacing.space12) {
        Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
            Text(
                if (day.optional) stringResource(R.string.gym_program_optional_tag, name) else name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Secondary(stringResource(R.string.gym_builder_day_minutes, day.estimatedMinutes))
        }
        day.items.forEach { item ->
            val detail = if (item.workSeconds != null) {
                intervalProtocolText(item.sets, item.workSeconds, item.restSeconds ?: 0)
            } else {
                stringResource(R.string.gym_sets_reps, item.sets, item.repMin, item.repMax)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.space8)) {
                Text(item.exercise.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Secondary(detail)
            }
        }
    }
}

/** Hard sets a week per main muscle, core days only, in body order. */
@Composable
private fun WeeklySetsCard(sets: Map<Muscle, Int>) {
    FitnessCard(padding = FitnessSpacing.space12) {
        Text(stringResource(R.string.gym_builder_weekly), style = MaterialTheme.typography.titleSmall)
        Muscle.entries.filter { (sets[it] ?: 0) > 0 }.forEach { muscle ->
            FactRow(muscle.label(), sets.getValue(muscle).toString())
        }
        Secondary(stringResource(R.string.gym_builder_weekly_note))
    }
}
