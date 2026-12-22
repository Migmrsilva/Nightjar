package fitness.gym.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import fitness.daylog.RecoveryRules
import fitness.daylog.RecoveryZone
import fitness.gym.R
import fitness.gym.data.ProgramWeek
import fitness.gym.logic.BodyTrends
import fitness.ui.FitnessCard
import fitness.ui.FitnessScreen
import fitness.ui.FitnessSpacing
import fitness.ui.NavRow
import fitness.ui.NoticeCard
import fitness.ui.Secondary
import fitness.ui.SectionTitle
import fitness.ui.TextInputDialog
import java.time.LocalDate

/**
 * The Train tab's first screen: resume or start a workout, today's recovery, the program's week with the next
 * workout, routines, and the way to everything else.
 */
@Composable
internal fun TrainHomeScreen(
    bottomInset: Dp,
    onOpenWorkout: () -> Unit,
    onOpenRoutine: (Long) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenEquipment: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProgramBuilder: () -> Unit,
    onOpenBody: () -> Unit,
    overview: (@Composable () -> Unit)? = null,
) {
    val gym = LocalGym.current
    val repo = gym.repository
    val todayRecovery = LocalTodayRecovery.current
    val active by repo.activeSession.collectAsState(initial = null)
    val routines by repo.routines.collectAsState(initial = emptyList())
    val settings by repo.settings.collectAsState(initial = null)
    val program by repo.programWeek.collectAsState(initial = null)
    val recovery by todayRecovery.today.collectAsState()
    val ignoredOn by repo.recoveryBannerDismissedOn.collectAsState(initial = null)
    val weighIns by repo.body.weighIns.collectAsState(initial = emptyList())
    var naming by rememberSaveable { mutableStateOf(false) }
    val start = rememberWorkoutStarter(onStarted = onOpenWorkout)

    // Strap data may have synced since the last visit.
    LaunchedEffect(Unit) { todayRecovery.refresh() }

    FitnessScreen(title = stringResource(R.string.gym_train_title), bottomInset = bottomInset, onBack = null) {
        active?.let { detail ->
            item(key = "resume") {
                FitnessCard(onClick = onOpenWorkout) {
                    Text(stringResource(R.string.gym_resume_title), style = MaterialTheme.typography.titleSmall)
                    Secondary(stringResource(R.string.gym_resume_body, detail.session.name, timeText(detail.session.startedAt)))
                    Button(onClick = onOpenWorkout, modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget)) {
                        Text(stringResource(R.string.gym_resume))
                    }
                }
            }
        }
        if (overview != null) item(key = "overview") { overview() }
        if (settings?.equipmentConfigured == false) {
            item(key = "setup") {
                FitnessCard(onClick = onOpenEquipment) {
                    Text(stringResource(R.string.gym_setup_title), style = MaterialTheme.typography.titleSmall)
                    Secondary(stringResource(R.string.gym_setup_body))
                    FilledTonalButton(onClick = onOpenEquipment) { Text(stringResource(R.string.gym_setup_action)) }
                }
            }
        }

        val score = recovery.score
        if (recovery.zone == RecoveryZone.RED && score != null && active == null) {
            item(key = "recovery") {
                if (ignoredOn == recovery.date) {
                    Secondary(stringResource(R.string.gym_recovery_ignored))
                } else {
                    NoticeCard(
                        title = stringResource(R.string.gym_recovery_title, percentText(score), RecoveryZone.RED.label()),
                        text = stringResource(R.string.gym_recovery_red_home),
                    ) {
                        TextButton(onClick = { gym.write { dismissRecoveryBannerToday() } }) {
                            Text(stringResource(R.string.gym_recovery_ignore))
                        }
                    }
                }
            }
        }
        val week = program
        if (week != null && !week.lighterWeek && recovery.redStreak >= RecoveryRules.RED_DAYS_FOR_LIGHTER_WEEK) {
            item(key = "lighter") {
                NoticeCard(
                    title = stringResource(R.string.gym_program_lighter_suggest_title),
                    text = stringResource(R.string.gym_program_lighter_suggest_body),
                ) {
                    FilledTonalButton(onClick = { gym.write { startLighterWeek() } }) {
                        Text(stringResource(R.string.gym_program_lighter_start))
                    }
                }
            }
        }

        if (week != null) {
            item(key = "program") { ProgramCard(week, canStart = active == null, onStart = { start(it) }, onOpenRoutine = onOpenRoutine) }
        } else {
            item(key = "build") {
                FitnessCard(onClick = onOpenProgramBuilder) {
                    Text(stringResource(R.string.gym_program_build_title), style = MaterialTheme.typography.titleSmall)
                    Secondary(stringResource(R.string.gym_program_build_body))
                    FilledTonalButton(onClick = onOpenProgramBuilder) { Text(stringResource(R.string.gym_program_build)) }
                }
            }
        }

        if (active == null) {
            item(key = "start") {
                OutlinedButton(
                    onClick = { start(null) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(FitnessSpacing.space8))
                    Text(stringResource(R.string.gym_start_empty))
                }
            }
        }

        item(key = "routines") {
            SectionTitle(stringResource(R.string.gym_routines)) {
                TextButton(onClick = { naming = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(FitnessSpacing.space4))
                    Text(stringResource(R.string.gym_new_routine))
                }
            }
        }
        if (routines.isEmpty()) {
            item(key = "no-routines") { Secondary(stringResource(R.string.gym_no_routines)) }
        }
        items(routines, key = { "routine-${it.routine.id}" }) { summary ->
            FitnessCard(onClick = { onOpenRoutine(summary.routine.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.space4)) {
                        Text(summary.routine.name, style = MaterialTheme.typography.bodyLarge)
                        Secondary(quantity(R.plurals.gym_routine_exercises, summary.exerciseCount, summary.exerciseCount))
                    }
                    if (active == null && summary.exerciseCount > 0) {
                        FilledTonalButton(
                            onClick = { start(summary.routine.id) },
                            modifier = Modifier.heightIn(min = FitnessSpacing.touchTarget),
                        ) { Text(stringResource(R.string.gym_start)) }
                    }
                }
            }
        }

        item(key = "more") { SectionTitle(stringResource(R.string.gym_more_section)) }
        if (week != null) {
            item(key = "rebuild") { NavRow(stringResource(R.string.gym_program_rebuild), onClick = onOpenProgramBuilder) }
        }
        item(key = "library") { NavRow(stringResource(R.string.gym_library), onClick = onOpenLibrary) }
        item(key = "history") { NavRow(stringResource(R.string.gym_history), onClick = onOpenHistory) }
        item(key = "body") {
            val average = BodyTrends.average7(weighIns, LocalDate.now())
            NavRow(
                title = stringResource(R.string.gym_body),
                subtitle = average?.let { stringResource(R.string.gym_body_home_average, oneDecimal(it.kg, currentLocale())) }
                    ?: stringResource(R.string.gym_body_home_subtitle),
                onClick = onOpenBody,
            )
        }
        item(key = "equipment") { NavRow(stringResource(R.string.gym_equipment), onClick = onOpenEquipment) }
        item(key = "settings") { NavRow(stringResource(R.string.gym_settings), onClick = onOpenSettings) }
    }

    if (naming) {
        TextInputDialog(
            title = stringResource(R.string.gym_new_routine),
            initial = "",
            label = stringResource(R.string.gym_routine_name),
            onConfirm = { name ->
                naming = false
                gym.writeThen({ createRoutine(name) }) { id -> onOpenRoutine(id) }
            },
            onDismiss = { naming = false },
        )
    }
}

/** The program's week: block week, lighter week, each day with a tick once done, and the next workout. */
@Composable
private fun ProgramCard(week: ProgramWeek, canStart: Boolean, onStart: (Long) -> Unit, onOpenRoutine: (Long) -> Unit) {
    FitnessCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.gym_program_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Secondary(stringResource(R.string.gym_program_week, week.blockWeek, week.state.blockWeeks))
        }
        if (week.lighterWeek) {
            Text(stringResource(R.string.gym_program_lighter), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        week.days.forEach { day ->
            val name = day.summary.routine.name
            val label = when {
                day.doneThisWeek -> stringResource(R.string.gym_program_done_tag, name)
                day.optional -> stringResource(R.string.gym_program_optional_tag, name)
                else -> name
            }
            TextButton(onClick = { onOpenRoutine(day.summary.routine.id) }) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (day.doneThisWeek) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        val next = week.next
        if (next == null) {
            Secondary(stringResource(R.string.gym_program_week_done))
        } else {
            val name = week.days.firstOrNull { it.summary.routine.id == next.routineId }?.summary?.routine?.name.orEmpty()
            val text = stringResource(if (next.optional) R.string.gym_program_optional_next else R.string.gym_program_next, name)
            if (canStart) {
                Button(onClick = { onStart(next.routineId) }, modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touchTarget)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(FitnessSpacing.space8))
                    Text(text)
                }
            } else {
                Secondary(text)
            }
        }
    }
}
