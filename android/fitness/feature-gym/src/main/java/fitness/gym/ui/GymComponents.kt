package fitness.gym.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fitness.gym.R
import fitness.gym.library.Equipment
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle
import fitness.gym.logic.CardioMachine
import fitness.gym.logic.DayKind
import fitness.gym.logic.RestDefaults
import fitness.gym.logic.Split
import fitness.ui.Stepper
import fitness.ui.ToggleRow

/*
 * Gym-only pieces; the generic frame, cards and dialogs live in :core-ui (fitness.ui, D-031). Colours and type come only from MaterialTheme, which NOOP's theme
 * fills from its palette, and spacing from FitnessSpacing (docs/DECISIONS.md, D-009 and D-016).
 */

private const val REST_STEP_SECONDS = 15

/**
 * Rest for one exercise: the default for its kind (null), or its own time in 15-second steps.
 * [defaultSeconds] is what the default currently is, used as the starting point when switching it off.
 */
@Composable
internal fun RestEditor(restSeconds: Int?, defaultSeconds: Int, onChange: (Int?) -> Unit) {
    Column {
        ToggleRow(
            text = stringResource(R.string.gym_rest_use_default),
            checked = restSeconds == null,
            onChange = { useDefault -> onChange(if (useDefault) null else defaultSeconds) },
        ) { Switch(checked = restSeconds == null, onCheckedChange = null) }
        Stepper(
            label = stringResource(R.string.gym_rest),
            value = restText(restSeconds ?: defaultSeconds),
            onMinus = { onChange(RestDefaults.clamp((restSeconds ?: defaultSeconds) - REST_STEP_SECONDS)) },
            onPlus = { onChange(RestDefaults.clamp((restSeconds ?: defaultSeconds) + REST_STEP_SECONDS)) },
            minusEnabled = (restSeconds ?: defaultSeconds) > RestDefaults.MIN_SECONDS,
            plusEnabled = (restSeconds ?: defaultSeconds) < RestDefaults.MAX_SECONDS,
        )
    }
}

// ---------------------------------------------------------------- names of library values

@StringRes
internal fun Equipment.labelRes(): Int = when (this) {
    Equipment.BARBELL -> R.string.gym_eq_barbell
    Equipment.DUMBBELL -> R.string.gym_eq_dumbbell
    Equipment.EZ_BAR -> R.string.gym_eq_ez_bar
    Equipment.KETTLEBELL -> R.string.gym_eq_kettlebell
    Equipment.CABLE -> R.string.gym_eq_cable
    Equipment.MACHINE -> R.string.gym_eq_machine
    Equipment.BANDS -> R.string.gym_eq_bands
    Equipment.MEDICINE_BALL -> R.string.gym_eq_medicine_ball
    Equipment.EXERCISE_BALL -> R.string.gym_eq_exercise_ball
    Equipment.FOAM_ROLL -> R.string.gym_eq_foam_roll
    Equipment.BODY_ONLY -> R.string.gym_eq_body_only
    Equipment.OTHER -> R.string.gym_eq_other
}

@StringRes
fun Muscle.labelRes(): Int = when (this) {
    Muscle.CHEST -> R.string.gym_m_chest
    Muscle.SHOULDERS -> R.string.gym_m_shoulders
    Muscle.TRICEPS -> R.string.gym_m_triceps
    Muscle.BICEPS -> R.string.gym_m_biceps
    Muscle.FOREARMS -> R.string.gym_m_forearms
    Muscle.LATS -> R.string.gym_m_lats
    Muscle.MIDDLE_BACK -> R.string.gym_m_middle_back
    Muscle.TRAPS -> R.string.gym_m_traps
    Muscle.LOWER_BACK -> R.string.gym_m_lower_back
    Muscle.ABDOMINALS -> R.string.gym_m_abdominals
    Muscle.NECK -> R.string.gym_m_neck
    Muscle.QUADRICEPS -> R.string.gym_m_quadriceps
    Muscle.HAMSTRINGS -> R.string.gym_m_hamstrings
    Muscle.GLUTES -> R.string.gym_m_glutes
    Muscle.CALVES -> R.string.gym_m_calves
    Muscle.ADDUCTORS -> R.string.gym_m_adductors
    Muscle.ABDUCTORS -> R.string.gym_m_abductors
}

@StringRes
internal fun MovementPattern.labelRes(): Int = when (this) {
    MovementPattern.SQUAT -> R.string.gym_p_squat
    MovementPattern.HINGE -> R.string.gym_p_hinge
    MovementPattern.LUNGE -> R.string.gym_p_lunge
    MovementPattern.HORIZONTAL_PUSH -> R.string.gym_p_horizontal_push
    MovementPattern.VERTICAL_PUSH -> R.string.gym_p_vertical_push
    MovementPattern.HORIZONTAL_PULL -> R.string.gym_p_horizontal_pull
    MovementPattern.VERTICAL_PULL -> R.string.gym_p_vertical_pull
    MovementPattern.CARRY -> R.string.gym_p_carry
    MovementPattern.ISOLATION -> R.string.gym_p_isolation
    MovementPattern.CORE -> R.string.gym_p_core
}

@Composable
internal fun Equipment.label(): String = stringResource(labelRes())

@Composable
internal fun Muscle.label(): String = stringResource(labelRes())

@Composable
internal fun MovementPattern.label(): String = stringResource(labelRes())

@StringRes
internal fun DayKind.labelRes(): Int = when (this) {
    DayKind.LEGS -> R.string.gym_day_legs
    DayKind.UPPER_A -> R.string.gym_day_upper_a
    DayKind.UPPER_B -> R.string.gym_day_upper_b
    DayKind.UPPER_C -> R.string.gym_day_upper_c
    DayKind.FULL_A -> R.string.gym_day_full_a
    DayKind.FULL_B -> R.string.gym_day_full_b
    DayKind.FULL_C -> R.string.gym_day_full_c
    DayKind.LOWER_A -> R.string.gym_day_lower_a
    DayKind.LOWER_B -> R.string.gym_day_lower_b
    DayKind.PUSH_A -> R.string.gym_day_push_a
    DayKind.PULL_A -> R.string.gym_day_pull_a
    DayKind.LEGS_A -> R.string.gym_day_legs_a
    DayKind.PUSH_B -> R.string.gym_day_push_b
    DayKind.PULL_B -> R.string.gym_day_pull_b
    DayKind.LEGS_B -> R.string.gym_day_legs_b
}

@StringRes
internal fun Split.labelRes(): Int = when (this) {
    Split.ONE_LEG_DAY -> R.string.gym_split_one_leg
    Split.FULL_BODY -> R.string.gym_split_full
    Split.UPPER_LOWER -> R.string.gym_split_upper_lower
    Split.PUSH_PULL_LEGS -> R.string.gym_split_ppl
}

@StringRes
internal fun CardioMachine.labelRes(): Int = when (this) {
    CardioMachine.TREADMILL -> R.string.gym_cardio_treadmill
    CardioMachine.BIKE -> R.string.gym_cardio_bike
    CardioMachine.ROWER -> R.string.gym_cardio_rower
}