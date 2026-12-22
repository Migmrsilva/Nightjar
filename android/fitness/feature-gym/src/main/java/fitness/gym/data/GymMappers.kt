package fitness.gym.data

import fitness.gym.library.Equipment
import fitness.gym.library.Exercise
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle
import fitness.gym.logic.StoredExercise
import fitness.gym.model.LoggedSet
import fitness.gym.model.Routine
import fitness.gym.model.RoutineItem
import fitness.gym.model.Session
import fitness.gym.model.SessionExercise
import java.time.LocalDate

/* Conversions between Room rows and the pure models. */

internal fun ExerciseEntity.toExercise(): Exercise = Exercise(
    id = id,
    name = name,
    equipment = Equipment.fromKey(equipment),
    primaryMuscles = splitList(primaryMuscles).mapNotNull(Muscle::fromKey),
    secondaryMuscles = splitList(secondaryMuscles).mapNotNull(Muscle::fromKey),
    category = category,
    level = level,
    instructions = instructions.split('\n').filter { it.isNotBlank() },
    movementPattern = MovementPattern.fromName(movementPattern),
    isCompound = isCompound,
    incrementKg = incrementKg,
    isCustom = isCustom,
)

internal fun ExerciseEntity.toStored(): StoredExercise = StoredExercise(toExercise(), userEdited)

internal fun StoredExercise.toEntity(): ExerciseEntity = ExerciseEntity(
    id = exercise.id,
    name = exercise.name,
    equipment = exercise.equipment.key,
    primaryMuscles = exercise.primaryMuscles.joinToString(",") { it.key },
    secondaryMuscles = exercise.secondaryMuscles.joinToString(",") { it.key },
    category = exercise.category,
    level = exercise.level,
    // Steps never contain a newline in the dataset; a custom one typed with newlines splits into steps.
    instructions = exercise.instructions.joinToString("\n"),
    movementPattern = exercise.movementPattern?.name,
    isCompound = exercise.isCompound,
    incrementKg = exercise.incrementKg,
    isCustom = exercise.isCustom,
    userEdited = userEdited,
)

private fun splitList(value: String): List<String> = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }

/** Stand-in for a row whose exercise is missing from the library, so a session still renders. */
internal fun unknownExercise(id: String): Exercise = Exercise(
    id = id, name = id, equipment = Equipment.OTHER, primaryMuscles = emptyList(),
    secondaryMuscles = emptyList(), category = null, level = null, instructions = emptyList(),
    movementPattern = null, isCompound = false, incrementKg = 2.5, isCustom = true,
)

internal fun SessionEntity.toSession(): Session = Session(
    id = id, routineId = routineId, name = name, day = LocalDate.parse(day), startedAt = startedAt,
    endedAt = endedAt, notes = notes, source = source, effort = effort,
)

internal fun RoutineEntity.toRoutine(): Routine = Routine(id, name, notes, position)

internal fun RoutineExerciseEntity.toItem(exercise: Exercise): RoutineItem =
    RoutineItem(id, position, exercise, targetSets, repMin, repMax, restSeconds, workSeconds)

internal fun LoggedSetEntity.toLoggedSet(): LoggedSet =
    LoggedSet(id, position, weightKg, reps, rir, isWarmup, completedAt, speedKmh, inclinePct)

internal fun HistorySetRow.toLoggedSet(): LoggedSet =
    LoggedSet(setId, setPosition, weightKg, reps, rir, isWarmup, completedAt, speedKmh, inclinePct)

/** Folds the flat join rows of one session into exercise slots with their sets, in order. */
internal fun List<SessionSetRow>.toSessionExercises(exercises: Map<String, Exercise>): List<SessionExercise> =
    groupBy { it.seId }.values.map { rows ->
        val first = rows.first()
        SessionExercise(
            id = first.seId,
            position = first.sePosition,
            exercise = exercises[first.exerciseId] ?: unknownExercise(first.exerciseId),
            notes = first.seNotes,
            restSeconds = first.restSeconds,
            repMin = first.repMin,
            repMax = first.repMax,
            workSeconds = first.workSeconds,
            sets = rows.mapNotNull { r ->
                val setId = r.setId ?: return@mapNotNull null
                LoggedSet(setId, r.setPosition ?: 0, r.weightKg, r.reps, r.rir, r.isWarmup ?: false, r.completedAt, r.speedKmh, r.inclinePct)
            },
        )
    }.sortedWith(compareBy({ it.position }, { it.id }))
