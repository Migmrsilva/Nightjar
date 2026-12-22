package fitness.gym.logic

import fitness.gym.library.Equipment
import fitness.gym.library.Exercise
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle

/** How the week is split. The spec's defaults by days: 3 full body, 4 upper/lower, 5 to 6 push/pull/legs. */
enum class Split {
    /** One leg day and upper-body days, with an optional extra upper day (docs/DECISIONS.md, D-027). */
    ONE_LEG_DAY,
    FULL_BODY,
    UPPER_LOWER,
    PUSH_PULL_LEGS;

    companion object {
        fun defaultFor(days: Int): Split = when {
            days <= 3 -> FULL_BODY
            days == 4 -> UPPER_LOWER
            else -> PUSH_PULL_LEGS
        }
    }
}

/** Machines for the VO2 max intervals, each with the library exercises that stand for it, best first. */
enum class CardioMachine(val exerciseIds: List<String>) {
    TREADMILL(listOf("Running_Treadmill", "Jogging_Treadmill", "Walking_Treadmill")),
    BIKE(listOf("Bicycling_Stationary")),
    ROWER(listOf("Rowing_Stationary")),
}

data class ProgramInputs(
    val split: Split,
    /** Core training days a week. One-leg-day programs always have 3. */
    val days: Int,
    /** One-leg-day programs: a 4th, optional upper day. */
    val optionalDay: Boolean,
    /** The longest a session may take, warm-up and intervals included. */
    val sessionMinutes: Int,
    /**
     * VO2 max intervals at the end of every day without a leg focus; null for none. Picking a machine says the
     * gym has one, so [owned] does not filter it.
     */
    val cardio: CardioMachine?,
    val cardioLevel: IntervalLevel = IntervalLadder.first,
    /** Equipment the gym has (D-018); bodyweight and "other" are always available. */
    val owned: Set<Equipment>,
)

/** Which day of a program a routine is. The screen names them. */
enum class DayKind(val legFocus: Boolean = false) {
    LEGS(legFocus = true), UPPER_A, UPPER_B, UPPER_C,
    FULL_A, FULL_B, FULL_C,
    LOWER_A(legFocus = true), LOWER_B(legFocus = true),
    PUSH_A, PULL_A, LEGS_A(legFocus = true), PUSH_B, PULL_B, LEGS_B(legFocus = true),
}

data class PlannedItem(
    val exercise: Exercise,
    val sets: Int,
    val repMin: Int,
    val repMax: Int,
    /** Null: the default rest for the exercise's kind. For intervals, the easy part. */
    val restSeconds: Int? = null,
    /** Set for the VO2 max intervals: each "set" is one hard interval this long. */
    val workSeconds: Int? = null,
)

data class PlannedDay(val kind: DayKind, val optional: Boolean, val items: List<PlannedItem>) {
    val estimatedMinutes: Int get() = ProgramBuilder.estimateMinutes(items)
}

data class ProgramPlan(val days: List<PlannedDay>) {
    /** Working sets a week per main muscle, core days only (an optional day adds to it). */
    fun weeklySets(includeOptional: Boolean = false): Map<Muscle, Int> =
        days.filter { includeOptional || !it.optional }
            .flatMap { it.items }
            .filter { it.workSeconds == null }
            .flatMap { item -> item.exercise.primaryMuscles.map { it to item.sets } }
            .groupingBy { it.first }.fold(0) { acc, p -> acc + p.second }
}

/**
 * The rules-based program builder (spec, "Program builder (rules)"). Pure Kotlin, unit tested.
 *
 * Each day is a list of slots. Compound lifts come first (6 to 10 reps), then accessories (8 to 15). Each
 * slot names the exercises that suit it, best first; the first one the gym's equipment allows is used,
 * preferring one not already used elsewhere in the program. Weekly volume starts at the low end of the
 * spec's 10 to 20 hard sets per major muscle. When a day would run over the session length, accessory sets
 * are trimmed, then accessories dropped.
 */
object ProgramBuilder {
    /** Minutes one working set takes with its rest: 2:00 rest after compounds, 1:30 after accessories. */
    private const val COMPOUND_SET_MINUTES = 3.0
    private const val ACCESSORY_SET_MINUTES = 2.25
    private const val WARM_UP_MINUTES = 5.0
    /** A walk before the intervals. */
    const val CARDIO_WARM_UP_MINUTES = 3
    private const val MIN_SETS = 2
    /** free-exercise-db categories a slot may fall back to: no stretches, plyometrics or cardio. */
    private val LIFTING_CATEGORIES = setOf("strength", "powerlifting")

    enum class Slot(
        val candidates: List<String>,
        val compound: Boolean,
        val pattern: MovementPattern? = null,
        val muscle: Muscle? = null,
    ) {
        SQUAT(listOf("Barbell_Squat", "Hack_Squat", "Smith_Machine_Squat", "Leg_Press", "Goblet_Squat", "Dumbbell_Squat"), true, MovementPattern.SQUAT),
        LEG_PRESS(listOf("Leg_Press", "Hack_Squat", "Split_Squat_with_Dumbbells", "Dumbbell_Lunges"), true, MovementPattern.SQUAT, Muscle.QUADRICEPS),
        HINGE(listOf("Romanian_Deadlift", "Stiff-Legged_Dumbbell_Deadlift", "Smith_Machine_Stiff-Legged_Deadlift"), true, MovementPattern.HINGE),
        LUNGE(listOf("Dumbbell_Lunges", "Split_Squat_with_Dumbbells", "Barbell_Lunge"), true, MovementPattern.LUNGE),
        HIP_THRUST(listOf("Barbell_Hip_Thrust"), true, muscle = Muscle.GLUTES),
        LEG_CURL(listOf("Lying_Leg_Curls", "Seated_Leg_Curl", "Standing_Leg_Curl", "Ball_Leg_Curl"), false, muscle = Muscle.HAMSTRINGS),
        LEG_EXTENSION(listOf("Leg_Extensions", "Single-Leg_Leg_Extension"), false, muscle = Muscle.QUADRICEPS),
        CALF(listOf("Standing_Calf_Raises", "Seated_Calf_Raise", "Smith_Machine_Calf_Raise", "Standing_Dumbbell_Calf_Raise"), false, muscle = Muscle.CALVES),
        BENCH(listOf("Barbell_Bench_Press_-_Medium_Grip", "Dumbbell_Bench_Press", "Machine_Bench_Press", "Leverage_Chest_Press"), true, MovementPattern.HORIZONTAL_PUSH, Muscle.CHEST),
        DB_PRESS(listOf("Dumbbell_Bench_Press", "Machine_Bench_Press", "Leverage_Chest_Press", "Barbell_Bench_Press_-_Medium_Grip"), true, MovementPattern.HORIZONTAL_PUSH, Muscle.CHEST),
        INCLINE(listOf("Incline_Dumbbell_Press", "Barbell_Incline_Bench_Press_-_Medium_Grip", "Leverage_Incline_Chest_Press"), true, MovementPattern.HORIZONTAL_PUSH, Muscle.CHEST),
        CHEST_FLY(listOf("Butterfly", "Cable_Crossover", "Dumbbell_Flyes"), false, muscle = Muscle.CHEST),
        OVERHEAD(listOf("Seated_Dumbbell_Press", "Standing_Military_Press", "Machine_Shoulder_Military_Press", "Dumbbell_Shoulder_Press"), true, MovementPattern.VERTICAL_PUSH),
        PULLDOWN(listOf("Wide-Grip_Lat_Pulldown", "Pullups", "Close-Grip_Front_Lat_Pulldown", "Chin-Up"), true, MovementPattern.VERTICAL_PULL),
        PULLDOWN_B(listOf("Close-Grip_Front_Lat_Pulldown", "Chin-Up", "Pullups", "Wide-Grip_Lat_Pulldown"), true, MovementPattern.VERTICAL_PULL),
        ROW(listOf("Seated_Cable_Rows", "Leverage_Iso_Row", "Bent_Over_Barbell_Row", "Bent_Over_Two-Dumbbell_Row"), true, MovementPattern.HORIZONTAL_PULL),
        ROW_B(listOf("Bent_Over_Barbell_Row", "T-Bar_Row_with_Handle", "One-Arm_Dumbbell_Row", "Seated_Cable_Rows"), true, MovementPattern.HORIZONTAL_PULL),
        ONE_ARM_ROW(listOf("One-Arm_Dumbbell_Row", "Seated_Cable_Rows", "Leverage_Iso_Row"), true, MovementPattern.HORIZONTAL_PULL),
        LATERAL(listOf("Side_Lateral_Raise", "Cable_Seated_Lateral_Raise", "Lateral_Raise_-_With_Bands"), false, muscle = Muscle.SHOULDERS),
        REAR_DELT(listOf("Face_Pull", "Reverse_Machine_Flyes", "Reverse_Flyes"), false, muscle = Muscle.SHOULDERS),
        BICEPS(listOf("Dumbbell_Bicep_Curl", "Barbell_Curl", "EZ-Bar_Curl", "Machine_Bicep_Curl"), false, muscle = Muscle.BICEPS),
        HAMMER(listOf("Hammer_Curls", "Cable_Hammer_Curls_-_Rope_Attachment", "Dumbbell_Bicep_Curl"), false, muscle = Muscle.BICEPS),
        TRICEPS(listOf("Triceps_Pushdown_-_Rope_Attachment", "Triceps_Pushdown", "Dips_-_Triceps_Version"), false, muscle = Muscle.TRICEPS),
        TRICEPS_OVERHEAD(listOf("Cable_Rope_Overhead_Triceps_Extension", "Standing_Overhead_Barbell_Triceps_Extension", "Triceps_Pushdown"), false, muscle = Muscle.TRICEPS),
        CORE(listOf("Cable_Crunch", "Plank", "Flat_Bench_Lying_Leg_Raise", "Crunches"), false, muscle = Muscle.ABDOMINALS),
    }

    private data class Part(val slot: Slot, val sets: Int)

    private fun p(slot: Slot, sets: Int) = Part(slot, sets)

    private val templates: Map<DayKind, List<Part>> = mapOf(
        DayKind.LEGS to listOf(p(Slot.SQUAT, 4), p(Slot.HINGE, 3), p(Slot.LEG_PRESS, 3), p(Slot.LEG_CURL, 3), p(Slot.LEG_EXTENSION, 2), p(Slot.CALF, 3), p(Slot.CORE, 3)),
        DayKind.UPPER_A to listOf(p(Slot.BENCH, 3), p(Slot.PULLDOWN, 3), p(Slot.INCLINE, 3), p(Slot.ROW, 3), p(Slot.LATERAL, 3), p(Slot.TRICEPS, 2)),
        DayKind.UPPER_B to listOf(p(Slot.OVERHEAD, 3), p(Slot.ROW_B, 3), p(Slot.DB_PRESS, 3), p(Slot.PULLDOWN_B, 3), p(Slot.REAR_DELT, 2), p(Slot.BICEPS, 2)),
        DayKind.UPPER_C to listOf(p(Slot.INCLINE, 3), p(Slot.ONE_ARM_ROW, 3), p(Slot.LATERAL, 3), p(Slot.CHEST_FLY, 2), p(Slot.HAMMER, 2), p(Slot.TRICEPS_OVERHEAD, 2), p(Slot.CORE, 2)),
        DayKind.FULL_A to listOf(p(Slot.SQUAT, 3), p(Slot.BENCH, 3), p(Slot.ROW, 3), p(Slot.LEG_CURL, 2), p(Slot.LATERAL, 2), p(Slot.BICEPS, 2), p(Slot.CORE, 2)),
        DayKind.FULL_B to listOf(p(Slot.HINGE, 3), p(Slot.OVERHEAD, 3), p(Slot.PULLDOWN, 3), p(Slot.LEG_PRESS, 2), p(Slot.CHEST_FLY, 2), p(Slot.TRICEPS, 2), p(Slot.CALF, 2)),
        DayKind.FULL_C to listOf(p(Slot.LUNGE, 3), p(Slot.INCLINE, 3), p(Slot.ROW_B, 3), p(Slot.LEG_EXTENSION, 2), p(Slot.REAR_DELT, 2), p(Slot.HAMMER, 2), p(Slot.CORE, 2)),
        DayKind.LOWER_A to listOf(p(Slot.SQUAT, 3), p(Slot.HINGE, 3), p(Slot.LEG_PRESS, 2), p(Slot.LEG_CURL, 2), p(Slot.CALF, 3), p(Slot.CORE, 2)),
        DayKind.LOWER_B to listOf(p(Slot.HINGE, 3), p(Slot.LUNGE, 3), p(Slot.HIP_THRUST, 2), p(Slot.LEG_EXTENSION, 2), p(Slot.LEG_CURL, 2), p(Slot.CALF, 3)),
        DayKind.PUSH_A to listOf(p(Slot.BENCH, 3), p(Slot.OVERHEAD, 3), p(Slot.INCLINE, 2), p(Slot.LATERAL, 3), p(Slot.TRICEPS, 3)),
        DayKind.PULL_A to listOf(p(Slot.PULLDOWN, 3), p(Slot.ROW, 3), p(Slot.ONE_ARM_ROW, 2), p(Slot.REAR_DELT, 3), p(Slot.BICEPS, 3)),
        DayKind.LEGS_A to listOf(p(Slot.SQUAT, 3), p(Slot.HINGE, 3), p(Slot.LEG_PRESS, 2), p(Slot.LEG_CURL, 2), p(Slot.CALF, 3)),
        DayKind.PUSH_B to listOf(p(Slot.INCLINE, 3), p(Slot.DB_PRESS, 3), p(Slot.LATERAL, 3), p(Slot.CHEST_FLY, 2), p(Slot.TRICEPS_OVERHEAD, 3)),
        DayKind.PULL_B to listOf(p(Slot.ROW_B, 3), p(Slot.PULLDOWN_B, 3), p(Slot.REAR_DELT, 2), p(Slot.HAMMER, 3), p(Slot.BICEPS, 2)),
        DayKind.LEGS_B to listOf(p(Slot.HINGE, 3), p(Slot.LUNGE, 3), p(Slot.LEG_EXTENSION, 2), p(Slot.LEG_CURL, 2), p(Slot.CALF, 3), p(Slot.CORE, 2)),
    )

    /** The days of a program, in the order they are meant to be done. */
    fun days(inputs: ProgramInputs): List<Pair<DayKind, Boolean>> = when (inputs.split) {
        Split.ONE_LEG_DAY -> listOf(DayKind.LEGS to false, DayKind.UPPER_A to false, DayKind.UPPER_B to false) +
            if (inputs.optionalDay) listOf(DayKind.UPPER_C to true) else emptyList()
        Split.FULL_BODY -> listOf(DayKind.FULL_A, DayKind.FULL_B, DayKind.FULL_C).take(inputs.days.coerceIn(2, 3)).map { it to false }
        Split.UPPER_LOWER -> listOf(DayKind.UPPER_A, DayKind.LOWER_A, DayKind.UPPER_B, DayKind.LOWER_B).map { it to false }
        Split.PUSH_PULL_LEGS -> listOf(DayKind.PUSH_A, DayKind.PULL_A, DayKind.LEGS_A, DayKind.PUSH_B, DayKind.PULL_B, DayKind.LEGS_B)
            .take(inputs.days.coerceIn(5, 6)).map { it to false }
    }

    fun build(inputs: ProgramInputs, library: List<Exercise>): ProgramPlan {
        val byId = library.associateBy { it.id }
        val used = mutableSetOf<String>()
        val cardio = inputs.cardio?.let { machine -> machine.exerciseIds.firstNotNullOfOrNull { byId[it] } }
        val days = days(inputs).map { (kind, optional) ->
            val dayUsed = mutableSetOf<String>()
            var lifts = templates.getValue(kind).mapNotNull { part ->
                val exercise = pick(part.slot, library, byId, inputs.owned, used, dayUsed) ?: return@mapNotNull null
                dayUsed += exercise.id
                used += exercise.id
                val range = if (part.slot.compound) RepRange.COMPOUND else RepRange.ACCESSORY
                PlannedItem(exercise, part.sets, range.min, range.max)
            }
            val intervals = if (cardio != null && !kind.legFocus) {
                val level = inputs.cardioLevel
                PlannedItem(cardio, level.intervals, 1, 1, restSeconds = level.easySeconds, workSeconds = level.workSeconds)
            } else null
            lifts = fit(lifts, inputs.sessionMinutes - (intervals?.let { cardioMinutes(it) } ?: 0))
            PlannedDay(kind, optional, lifts + listOfNotNull(intervals))
        }
        return ProgramPlan(days)
    }

    /** The first suitable exercise the equipment allows, preferring one not used yet in the program. */
    private fun pick(slot: Slot, library: List<Exercise>, byId: Map<String, Exercise>, owned: Set<Equipment>, used: Set<String>, dayUsed: Set<String>): Exercise? {
        val named = slot.candidates.mapNotNull { byId[it] }.filter { it.isAvailableWith(owned) && it.id !in dayUsed }
        named.firstOrNull { it.id !in used }?.let { return it }
        named.firstOrNull()?.let { return it }
        // Nothing named fits: any available exercise of the slot's pattern and muscle, of the same kind.
        return library.firstOrNull { e ->
            e.isAvailableWith(owned) && e.id !in dayUsed && e.id !in used && e.isCompound == slot.compound &&
                (slot.pattern == null || e.movementPattern == slot.pattern) &&
                (slot.muscle == null || slot.muscle in e.primaryMuscles) &&
                (e.category == null || e.category in LIFTING_CATEGORIES)
        }
    }

    /** Trims accessory sets, then accessories, then compound sets, then later compound lifts, until the lifting fits [minutes]. */
    internal fun fit(items: List<PlannedItem>, minutes: Int): List<PlannedItem> {
        val list = items.toMutableList()
        fun over() = estimateMinutes(list) > minutes
        while (over()) {
            val trim = list.indexOfLast { !it.exercise.isCompound && it.sets > MIN_SETS }
            if (trim >= 0) { list[trim] = list[trim].copy(sets = list[trim].sets - 1); continue }
            val drop = list.indexOfLast { !it.exercise.isCompound }
            if (drop >= 0 && list.size > 1) { list.removeAt(drop); continue }
            val compound = list.indexOfLast { it.sets > MIN_SETS }
            if (compound >= 0) { list[compound] = list[compound].copy(sets = list[compound].sets - 1); continue }
            if (list.size > 1) { list.removeAt(list.lastIndex); continue }
            break
        }
        return list
    }

    /** Warm-up, every working set with its rest, and any intervals with their walk-in. */
    fun estimateMinutes(items: List<PlannedItem>): Int {
        val lifting = items.filter { it.workSeconds == null }
        val sets = lifting.sumOf { it.sets * if (it.exercise.isCompound) COMPOUND_SET_MINUTES else ACCESSORY_SET_MINUTES }
        val cardio = items.filter { it.workSeconds != null }.sumOf { cardioMinutes(it) }
        return Math.round(WARM_UP_MINUTES + sets).toInt() + cardio
    }

    private fun cardioMinutes(item: PlannedItem): Int =
        CARDIO_WARM_UP_MINUTES + (item.sets * ((item.workSeconds ?: 0) + (item.restSeconds ?: 0)) + 59) / 60
}
