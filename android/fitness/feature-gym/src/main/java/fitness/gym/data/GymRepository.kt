package fitness.gym.data

import androidx.room.withTransaction
import fitness.daylog.FinishedWorkout
import fitness.daylog.RecoveryZone
import fitness.gym.library.Equipment
import fitness.gym.library.Exercise
import fitness.gym.library.ExerciseClassifier
import fitness.gym.library.FreeExerciseDb
import fitness.gym.library.MovementPattern
import fitness.gym.library.Muscle
import fitness.gym.logic.DayKind
import fitness.gym.logic.FinishPlan
import fitness.gym.logic.IntervalLadder
import fitness.gym.logic.IntervalLevel
import fitness.gym.logic.LibraryMerge
import fitness.gym.logic.PlateCalculator
import fitness.gym.logic.PreviousPerformance
import fitness.gym.logic.PreviousSet
import fitness.gym.logic.ProgramPlan
import fitness.gym.logic.ProgramSchedule
import fitness.gym.logic.Progression
import fitness.gym.logic.SetTarget
import fitness.gym.logic.TrainingDay
import fitness.gym.logic.TrainingDays
import fitness.gym.logic.TrainingLoad
import fitness.gym.logic.RestDefaults
import fitness.gym.logic.SessionStats
import fitness.gym.logic.StoredExercise
import fitness.gym.model.ExerciseHistoryEntry
import fitness.gym.model.RoutineDetail
import fitness.gym.model.RoutineSummary
import fitness.gym.model.Session
import fitness.gym.model.SessionDetail
import fitness.gym.model.SessionSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Gym settings as one value. */
data class GymSettings(
    val rest: RestDefaults = RestDefaults(),
    val barKg: Double = PlateCalculator.DEFAULT_BAR_KG,
    val platesKg: List<Double> = PlateCalculator.DEFAULT_PLATES_KG,
    /** The user has been through the equipment profile once (the Train screen asks until then). */
    val equipmentConfigured: Boolean = false,
)

/** How a workout is adjusted when it starts (docs/DECISIONS.md, D-025). */
data class StartAdjust(
    /** Lighter week: half the working sets, same weights. */
    val lighterWeek: Boolean = false,
    /** Red recovery: one fewer working set per exercise. */
    val dropOneSet: Boolean = false,
    /** Red recovery: intervals stay at their level. */
    val redRecovery: Boolean = false,
) {
    /** What the workout screen's banner says about it; null when nothing changed. */
    val label: String? get() = when {
        lighterWeek -> "lighter"
        dropOneSet -> "red"
        else -> null
    }

    companion object {
        val NONE = StartAdjust()

        /**
         * Today's adjustment: a lighter week halves the sets; a red recovery day, unless the user chose to
         * train as planned today, drops a set and keeps intervals at their level. A lighter week already
         * takes off more than a red day would, so the two do not stack.
         */
        fun forToday(lighterWeek: Boolean, zone: RecoveryZone?, ignoreRecovery: Boolean): StartAdjust {
            val red = zone == RecoveryZone.RED && !ignoreRecovery
            return StartAdjust(lighterWeek = lighterWeek, dropOneSet = red && !lighterWeek, redRecovery = red)
        }
    }
}

/** The active program as stored. */
data class ProgramState(
    val routineIds: List<Long>,
    val optionalIds: Set<Long>,
    val start: LocalDate,
    val blockWeeks: Int,
    val lighterUntil: LocalDate?,
)

data class ProgramDay(val summary: RoutineSummary, val optional: Boolean, val doneThisWeek: Boolean)

data class ProgramWeek(
    val state: ProgramState,
    val days: List<ProgramDay>,
    /** Null when this week's program is complete. */
    val next: ProgramSchedule.Next?,
    val blockWeek: Int,
    val lighterWeek: Boolean,
)

/**
 * Everything the gym screens read and write. Each change goes straight to the database, so a workout in
 * progress survives the app being closed or killed.
 *
 * [now] and [zone] are injectable so tests control time; a session's `day` is the local date it started.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GymRepository(
    private val db: GymDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val library = db.libraryDao()
    private val settingsDao = db.settingsDao()
    private val routineDao = db.routineDao()
    private val sessionDao = db.sessionDao()

    /** Weigh-ins, measurements and progress photos (D-040). */
    val body = BodyRepository(db, now, zone)

    // ---------------------------------------------------------------- library

    val exercises: Flow<List<Exercise>> = library.exercisesFlow().map { rows -> rows.map { it.toExercise() } }

    val exercisesById: Flow<Map<String, Exercise>> = exercises.map { list -> list.associateBy { it.id } }

    /**
     * Imports the bundled library when it is missing or a newer snapshot shipped (docs/DECISIONS.md, D-017).
     * [readDataset] is only called when an import is needed. Returns true when it imported.
     */
    suspend fun importLibraryIfNeeded(readDataset: () -> String): Boolean {
        if (settingsDao.get(KEY_LIBRARY_VERSION) == FreeExerciseDb.VERSION) return false
        val incoming = FreeExerciseDb.parse(readDataset()).map(ExerciseClassifier::toExercise)
        db.withTransaction {
            val existing = library.exercises().associate { it.id to it.toStored() }
            library.upsert(LibraryMerge.rowsToWrite(existing, incoming).map { it.toEntity() })
            settingsDao.put(GymSettingEntity(KEY_LIBRARY_VERSION, FreeExerciseDb.VERSION))
        }
        return true
    }

    suspend fun exercise(id: String): Exercise? = library.exercise(id)?.toExercise()

    /** Adds a custom exercise and returns its id. Pattern and increment default by the library's rules. */
    suspend fun addCustomExercise(
        name: String,
        equipment: Equipment,
        primaryMuscle: Muscle?,
        movementPattern: MovementPattern?,
        isCompound: Boolean,
        incrementKg: Double? = null,
    ): String {
        val primary = listOfNotNull(primaryMuscle)
        val exercise = Exercise(
            id = LibraryMerge.CUSTOM_ID_PREFIX + UUID.randomUUID(),
            name = name.trim(),
            equipment = equipment,
            primaryMuscles = primary,
            secondaryMuscles = emptyList(),
            category = "strength",
            level = null,
            instructions = emptyList(),
            movementPattern = movementPattern,
            isCompound = isCompound,
            incrementKg = incrementKg ?: ExerciseClassifier.defaultIncrementKg(movementPattern, primary),
            isCustom = true,
        )
        library.upsert(StoredExercise(exercise, userEdited = true).toEntity())
        return exercise.id
    }

    /** Changes the fields progression uses. A later library re-import keeps them. */
    suspend fun updateTrainingFields(id: String, movementPattern: MovementPattern?, isCompound: Boolean, incrementKg: Double) {
        val row = library.exercise(id) ?: return
        library.upsert(
            row.copy(
                movementPattern = movementPattern?.name,
                isCompound = isCompound,
                incrementKg = incrementKg,
                userEdited = true,
            ),
        )
    }

    // ---------------------------------------------------------------- equipment and settings

    val ownedEquipment: Flow<Set<Equipment>> =
        library.ownedEquipmentFlow().map { rows -> rows.map { Equipment.fromKey(it.equipment) }.toSet() }

    suspend fun setOwned(equipment: Equipment, owned: Boolean) {
        if (equipment.alwaysAvailable) return
        if (owned) library.addOwned(EquipmentOwnedEntity(equipment.key)) else library.removeOwned(equipment.key)
    }

    val settings: Flow<GymSettings> = settingsDao.allFlow().map { rows ->
        val map = rows.associate { it.key to it.value }
        val defaults = GymSettings()
        GymSettings(
            rest = RestDefaults(
                compoundSeconds = map[KEY_REST_COMPOUND]?.toIntOrNull() ?: defaults.rest.compoundSeconds,
                accessorySeconds = map[KEY_REST_ACCESSORY]?.toIntOrNull() ?: defaults.rest.accessorySeconds,
            ),
            barKg = map[KEY_BAR_KG]?.toDoubleOrNull() ?: defaults.barKg,
            platesKg = map[KEY_PLATES_KG]?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() }
                ?.filter { it > 0 }?.takeIf { it.isNotEmpty() } ?: defaults.platesKg,
            equipmentConfigured = map[KEY_EQUIPMENT_CONFIGURED] == "true",
        )
    }

    suspend fun markEquipmentConfigured() = put(KEY_EQUIPMENT_CONFIGURED, "true")

    suspend fun setRestDefaults(rest: RestDefaults) {
        put(KEY_REST_COMPOUND, RestDefaults.clamp(rest.compoundSeconds).toString())
        put(KEY_REST_ACCESSORY, RestDefaults.clamp(rest.accessorySeconds).toString())
    }

    suspend fun setBar(kg: Double) = put(KEY_BAR_KG, kg.toString())

    suspend fun setPlates(platesKg: List<Double>) =
        put(KEY_PLATES_KG, platesKg.filter { it > 0 }.distinct().sortedDescending().joinToString(","))

    private suspend fun put(key: String, value: String) = settingsDao.put(GymSettingEntity(key, value))

    // ---------------------------------------------------------------- routines

    val routines: Flow<List<RoutineSummary>> = routineDao.routinesFlow().map { rows ->
        rows.map { RoutineSummary(fitness.gym.model.Routine(it.id, it.name, it.notes, it.position), it.exerciseCount) }
    }

    fun routine(id: Long): Flow<RoutineDetail?> =
        combine(routineDao.routineFlow(id), routineDao.itemsFlow(id), exercisesById) { routine, items, byId ->
            routine ?: return@combine null
            RoutineDetail(
                routine.toRoutine(),
                items.map { it.toItem(byId[it.exerciseId] ?: unknownExercise(it.exerciseId)) },
            )
        }

    suspend fun createRoutine(name: String): Long = routineDao.insert(
        RoutineEntity(name = name.trim(), position = routineDao.maxRoutinePosition() + 1, createdAt = now()),
    )

    suspend fun renameRoutine(id: Long, name: String) = routineDao.rename(id, name.trim())

    suspend fun deleteRoutine(id: Long) = routineDao.delete(id)

    /** Adds an exercise with the spec's defaults: 3 sets, 6 to 10 reps for compounds, 8 to 15 otherwise. */
    suspend fun addRoutineExercise(routineId: Long, exerciseId: String): Long {
        val exercise = exercise(exerciseId)
        val compound = exercise?.isCompound ?: false
        val position = (routineDao.items(routineId).maxOfOrNull { it.position } ?: -1) + 1
        return routineDao.insertItem(
            RoutineExerciseEntity(
                routineId = routineId,
                position = position,
                exerciseId = exerciseId,
                targetSets = DEFAULT_TARGET_SETS,
                repMin = if (compound) COMPOUND_REP_MIN else ACCESSORY_REP_MIN,
                repMax = if (compound) COMPOUND_REP_MAX else ACCESSORY_REP_MAX,
                restSeconds = null,
            ),
        )
    }

    suspend fun updateRoutineItem(itemId: Long, routineId: Long, targetSets: Int, repMin: Int, repMax: Int, restSeconds: Int?) {
        val item = routineDao.items(routineId).firstOrNull { it.id == itemId } ?: return
        val low = repMin.coerceIn(1, 100)
        routineDao.upsertItems(
            listOf(
                item.copy(
                    targetSets = targetSets.coerceIn(1, 20),
                    repMin = low,
                    repMax = repMax.coerceIn(low, 100),
                    restSeconds = restSeconds?.let(RestDefaults::clamp),
                ),
            ),
        )
    }

    suspend fun removeRoutineItem(itemId: Long) = routineDao.deleteItem(itemId)

    /** Moves an item up (-1) or down (+1) and renumbers positions 0..n-1. */
    suspend fun moveRoutineItem(routineId: Long, itemId: Long, delta: Int) = db.withTransaction {
        val items = routineDao.items(routineId).toMutableList()
        val from = items.indexOfFirst { it.id == itemId }
        val to = from + delta
        if (from < 0 || to !in items.indices) return@withTransaction
        items.add(to, items.removeAt(from))
        routineDao.upsertItems(items.mapIndexed { i, it -> it.copy(position = i) })
    }

    // ---------------------------------------------------------------- sessions

    /** The workout in progress, or null. */
    val activeSession: Flow<SessionDetail?> = sessionDao.activeSessionFlow().flatMapLatest { s ->
        if (s == null) flowOf(null) else sessionDetailFlow(s.id)
    }

    fun session(id: Long): Flow<SessionDetail?> = sessionDetailFlow(id)

    private fun sessionDetailFlow(id: Long): Flow<SessionDetail?> =
        combine(sessionDao.sessionFlow(id), sessionDao.sessionRowsFlow(id), exercisesById) { s, rows, byId ->
            s ?: return@combine null
            SessionDetail(s.toSession(), rows.toSessionExercises(byId))
        }

    /**
     * Starts a workout, empty or from a routine, and returns its id. Only one workout runs at a time: if one
     * is already in progress, that one's id is returned and nothing new starts.
     */
    suspend fun startSession(routineId: Long?, emptyName: String, adjust: StartAdjust = StartAdjust.NONE): Long = db.withTransaction {
        sessionDao.activeSession()?.let { return@withTransaction it.id }
        val startedAt = now()
        val routine = routineId?.let { routineDao.routine(it) }
        val sessionId = sessionDao.insertSession(
            SessionEntity(
                routineId = routine?.id,
                name = routine?.name ?: emptyName,
                day = Instant.ofEpochMilli(startedAt).atZone(zone()).toLocalDate().toString(),
                startedAt = startedAt,
                endedAt = null,
            ),
        )
        routine?.let { r ->
            routineDao.items(r.id).forEachIndexed { index, original ->
                val item = if (original.workSeconds != null) nextIntervalLevel(original, adjust.redRecovery) else original
                // Intervals keep their full count: the ladder already decides how hard they are.
                val sets = if (item.workSeconds != null) {
                    item.targetSets
                } else {
                    Progression.plannedSets(item.targetSets, adjust.lighterWeek, adjust.dropOneSet)
                }
                val seId = sessionDao.insertSessionExercise(
                    SessionExerciseEntity(
                        sessionId = sessionId, position = index, exerciseId = item.exerciseId,
                        restSeconds = item.restSeconds, repMin = item.repMin, repMax = item.repMax,
                        workSeconds = item.workSeconds,
                    ),
                )
                sessionDao.insertSets((0 until sets).map { LoggedSetEntity(sessionExerciseId = seId, position = it) })
            }
            adjust.label?.let { put(KEY_SESSION_ADJUST_PREFIX + sessionId, it) }
        }
        sessionId
    }

    /** Adds an exercise slot with [sets] empty sets and returns the slot's id. */
    suspend fun addSessionExercise(sessionId: Long, exerciseId: String, sets: Int = DEFAULT_TARGET_SETS): Long =
        db.withTransaction {
            val seId = sessionDao.insertSessionExercise(
                SessionExerciseEntity(
                    sessionId = sessionId,
                    position = sessionDao.maxExercisePosition(sessionId) + 1,
                    exerciseId = exerciseId,
                ),
            )
            sessionDao.insertSets((0 until sets).map { LoggedSetEntity(sessionExerciseId = seId, position = it) })
            seId
        }

    /** Swaps the exercise in a slot. Sets stay; their numbers now belong to the new exercise. */
    suspend fun swapSessionExercise(sessionExerciseId: Long, exerciseId: String) =
        sessionDao.setSessionExerciseExercise(sessionExerciseId, exerciseId)

    suspend fun removeSessionExercise(sessionExerciseId: Long) = sessionDao.deleteSessionExercise(sessionExerciseId)

    suspend fun setExerciseNotes(sessionExerciseId: Long, notes: String) =
        sessionDao.setSessionExerciseNotes(sessionExerciseId, notes)

    suspend fun setExerciseRest(sessionExerciseId: Long, restSeconds: Int?) =
        sessionDao.setSessionExerciseRest(sessionExerciseId, restSeconds?.let(RestDefaults::clamp))

    suspend fun setSessionNotes(sessionId: Long, notes: String) = sessionDao.setNotes(sessionId, notes)

    /** Rates how hard the whole session felt, 1 to 10, or takes the rating away with null (D-049). */
    suspend fun setSessionEffort(sessionId: Long, effort: Int?) {
        require(effort == null || effort in Session.EFFORT_RANGE) { "effort must be 1 to 10" }
        sessionDao.setEffort(sessionId, effort)
    }

    suspend fun addSet(sessionExerciseId: Long, warmup: Boolean = false): Long = sessionDao.insertSet(
        LoggedSetEntity(
            sessionExerciseId = sessionExerciseId,
            position = sessionDao.maxSetPosition(sessionExerciseId) + 1,
            isWarmup = warmup,
        ),
    )

    suspend fun deleteSet(setId: Long) = sessionDao.deleteSet(setId)

    suspend fun setWeight(setId: Long, weightKg: Double?) = editSet(setId) { it.copy(weightKg = weightKg) }

    suspend fun setReps(setId: Long, reps: Int?) = editSet(setId) { it.copy(reps = reps) }

    /** [rir] 0, 1, 2 or 3 (meaning 3 or more); null clears it. */
    suspend fun setRir(setId: Long, rir: Int?) = editSet(setId) { it.copy(rir = rir?.coerceIn(0, 3)) }

    suspend fun setWarmup(setId: Long, warmup: Boolean) = editSet(setId) { it.copy(isWarmup = warmup) }

    /** Ticks a set done (now) or un-ticks it. */
    suspend fun setDone(setId: Long, done: Boolean) =
        editSet(setId) { it.copy(completedAt = if (done) now() else null) }

    /** Ticks a set unless it is ticked already (the interval guide, which may run after a tap did it). */
    suspend fun completeIfOpen(setId: Long) = editSet(setId) { if (it.completedAt == null) it.copy(completedAt = now()) else it }

    /** Treadmill speed and incline of an interval's hard part. */
    suspend fun setSpeed(setId: Long, kmh: Double?) = editSet(setId) { it.copy(speedKmh = kmh) }

    suspend fun setIncline(setId: Long, pct: Double?) = editSet(setId) { it.copy(inclinePct = pct) }

    /** Fills a set with today's suggested weight and reps. */
    suspend fun applyTarget(setId: Long, target: SetTarget) =
        editSet(setId) { it.copy(weightKg = target.weightKg, reps = target.reps) }

    /** Copies last time's weight and reps into a set (the one-tap copy on the logging screen). */
    suspend fun copyPrevious(setId: Long, previous: PreviousSet) =
        editSet(setId) { it.copy(weightKg = previous.weightKg, reps = previous.reps) }

    private suspend fun editSet(setId: Long, change: (LoggedSetEntity) -> LoggedSetEntity) = db.withTransaction {
        sessionDao.set(setId)?.let { sessionDao.upsertSet(change(it)) }
    }

    /** What finishing [sessionId] now would keep and drop. Plain queries, so it is safe inside a transaction. */
    suspend fun finishPlan(sessionId: Long): FinishPlan? {
        sessionDao.session(sessionId) ?: return null
        return FinishPlan.of(sessionDao.sessionRows(sessionId).toSessionExercises(emptyMap()).map { it.sets })
    }

    /**
     * Finishes a workout: unticked sets and exercises left without sets are dropped, and the end time is
     * stamped. A workout with nothing ticked is not finished (the screen offers to discard it instead).
     */
    suspend fun finishSession(sessionId: Long): FinishPlan? = db.withTransaction {
        val plan = finishPlan(sessionId) ?: return@withTransaction null
        if (!plan.isEmpty) {
            sessionDao.deleteUncompletedSets(sessionId)
            sessionDao.deleteEmptyExercises(sessionId)
            sessionDao.setEndedAt(sessionId, now())
        }
        plan
    }

    /**
     * [sessionId] as the strap app is told about it (D-039): only a finished workout logged here, null for one
     * in progress, an imported one or a missing one.
     */
    suspend fun finishedWorkout(sessionId: Long): FinishedWorkout? = sessionDao.session(sessionId)?.toFinishedWorkout()

    /**
     * Workouts finished here in the last [ACTIVITY_BACKFILL_DAYS] days, once per install, so the ones logged
     * before the strap app was told about workouts count too (D-039). Empty on every later call, so a workout
     * the user deleted in the strap app is not put back.
     */
    suspend fun activityBackfill(): List<FinishedWorkout> = db.withTransaction {
        if (settingsDao.get(KEY_ACTIVITY_BACKFILL) != null) return@withTransaction emptyList()
        val since = now() - ACTIVITY_BACKFILL_DAYS * 86_400_000L
        val workouts = sessionDao.finishedSince(since, Session.SOURCE_APP).mapNotNull { it.toFinishedWorkout() }
        put(KEY_ACTIVITY_BACKFILL, now().toString())
        workouts
    }

    private fun SessionEntity.toFinishedWorkout(): FinishedWorkout? {
        val end = endedAt ?: return null
        if (source != Session.SOURCE_APP) return null
        return FinishedWorkout(startMs = startedAt, endMs = end, name = name)
    }

    suspend fun discardSession(sessionId: Long) = sessionDao.deleteSession(sessionId)

    suspend fun deleteSession(sessionId: Long) = sessionDao.deleteSession(sessionId)

    /** Last time's working sets of [exerciseId], for the logging screen's "previous" column. */
    suspend fun lastPerformance(exerciseId: String, excludeSessionId: Long): List<PreviousSet> =
        PreviousPerformance.fromLastSession(
            sessionDao.lastPerformance(exerciseId, excludeSessionId).map { it.toLoggedSet() },
        )

    // ---------------------------------------------------------------- history

    /** Finished workouts, newest first, with their totals. */
    val history: Flow<List<SessionSummary>> =
        combine(sessionDao.finishedSessionsFlow(), sessionDao.finishedSetsFlow(), exercisesById) { sessions, sets, byId ->
            val bySession = sets.groupBy { it.sessionId }
            sessions.map { s ->
                val rows = bySession[s.id].orEmpty()
                val stats = SessionStats.of(rows.filter { it.workSeconds == null }.map { it.toLoggedSet() })
                SessionSummary(
                    session = s.toSession(),
                    exerciseNames = rows.distinctBy { it.seId }.map { byId[it.exerciseId]?.name ?: it.exerciseId },
                    workingSets = stats.workingSets,
                    volumeKg = stats.volumeKg,
                )
            }
        }

    /** Every finished session that included [exerciseId], newest first, with that exercise's sets. */
    fun exerciseHistory(exerciseId: String): Flow<List<ExerciseHistoryEntry>> =
        combine(sessionDao.exerciseHistoryFlow(exerciseId), sessionDao.finishedSessionsFlow()) { rows, sessions ->
            val byId = sessions.associateBy { it.id }
            rows.groupBy { it.sessionId }.mapNotNull { (sessionId, sets) ->
                val s = byId[sessionId] ?: return@mapNotNull null
                ExerciseHistoryEntry(s.toSession(), sets.map { it.toLoggedSet() })
            }
        }

    /**
     * The working sets of [exerciseId] in its most recent finished sessions other than [excludeSessionId],
     * newest first, at most [sessions] of them: what progression and stall detection read.
     */
    suspend fun recentPerformances(exerciseId: String, excludeSessionId: Long, sessions: Int = 4): List<List<PreviousSet>> =
        sessionDao.exerciseHistory(exerciseId, excludeSessionId)
            .filter { it.workSeconds == null }
            .groupBy { it.sessionId }.values
            .take(sessions)
            .map { rows -> PreviousPerformance.fromLastSession(rows.map { it.toLoggedSet() }) }
            .filter { it.isNotEmpty() }

    /** The ladder level an interval item moves to, applied to the routine as well when it moves up. */
    private suspend fun nextIntervalLevel(item: RoutineExerciseEntity, redRecovery: Boolean): RoutineExerciseEntity {
        val work = item.workSeconds ?: return item
        val current = IntervalLadder.levelOf(item.targetSets, work, item.restSeconds) ?: return item
        val history = sessionDao.intervalHistory(item.exerciseId, IntervalLadder.SESSIONS_TO_ADVANCE)
            .map { IntervalLadder.Done(it.workSeconds, it.easySeconds, it.completed) }
        val next = IntervalLadder.next(current, history, redRecovery)
        if (next == current) return item
        val moved = item.withLevel(next)
        routineDao.upsertItems(listOf(moved))
        return moved
    }

    private fun RoutineExerciseEntity.withLevel(level: IntervalLevel) =
        copy(targetSets = level.intervals, workSeconds = level.workSeconds, restSeconds = level.easySeconds)

    // ---------------------------------------------------------------- intervals in routines

    /** Adds VO2 max intervals on [exerciseId] at [level] to a routine. */
    suspend fun addRoutineIntervals(routineId: Long, exerciseId: String, level: IntervalLevel = IntervalLadder.first): Long {
        val position = (routineDao.items(routineId).maxOfOrNull { it.position } ?: -1) + 1
        return routineDao.insertItem(
            RoutineExerciseEntity(
                routineId = routineId, position = position, exerciseId = exerciseId, targetSets = level.intervals,
                repMin = 1, repMax = 1, restSeconds = level.easySeconds, workSeconds = level.workSeconds,
            ),
        )
    }

    /** Sets an interval item to a ladder level. */
    suspend fun setRoutineIntervalLevel(itemId: Long, routineId: Long, level: IntervalLevel) {
        val item = routineDao.items(routineId).firstOrNull { it.id == itemId && it.workSeconds != null } ?: return
        routineDao.upsertItems(listOf(item.withLevel(level)))
    }

    // ---------------------------------------------------------------- program (Phase 2)

    /** The active program, from settings; null when none was built. */
    val program: Flow<ProgramState?> = settingsDao.allFlow().map { rows ->
        val map = rows.associate { it.key to it.value }
        val ids = map[KEY_PROGRAM_ROUTINES]?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty()
        if (ids.isEmpty()) return@map null
        ProgramState(
            routineIds = ids,
            optionalIds = map[KEY_PROGRAM_OPTIONAL]?.split(',')?.mapNotNull { it.trim().toLongOrNull() }.orEmpty().toSet(),
            start = map[KEY_PROGRAM_START]?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today(),
            blockWeeks = map[KEY_PROGRAM_BLOCK_WEEKS]?.toIntOrNull() ?: ProgramSchedule.DEFAULT_BLOCK_WEEKS,
            lighterUntil = map[KEY_PROGRAM_LIGHTER_UNTIL]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
    }

    /** The program with this week's progress, for the Train screen. Routines deleted since drop out. */
    val programWeek: Flow<ProgramWeek?> =
        combine(program, routines, sessionDao.finishedSessionsFlow()) { state, routineList, finished ->
            state ?: return@combine null
            val today = today()
            val existing = routineList.associateBy { it.routine.id }
            val ids = state.routineIds.filter { it in existing }
            if (ids.isEmpty()) return@combine null
            val monday = ProgramSchedule.weekStart(today).toString()
            val done = finished.filter { it.day >= monday }.mapNotNull { it.routineId }.toSet()
            ProgramWeek(
                state = state,
                days = ids.map { id -> ProgramDay(existing.getValue(id), optional = id in state.optionalIds, doneThisWeek = id in done) },
                next = ProgramSchedule.next(ids.filter { it !in state.optionalIds }, ids.filter { it in state.optionalIds }, done),
                blockWeek = ProgramSchedule.blockWeek(state.start, today, state.blockWeeks),
                lighterWeek = ProgramSchedule.isLighterWeek(state.start, today, state.blockWeeks, state.lighterUntil),
            )
        }

    /** Creates one routine per planned day and makes them the active program, starting this week. */
    suspend fun createProgram(plan: ProgramPlan, name: (DayKind) -> String): List<Long> = db.withTransaction {
        val ids = plan.days.map { day ->
            val routineId = routineDao.insert(
                RoutineEntity(name = name(day.kind), position = routineDao.maxRoutinePosition() + 1, createdAt = now()),
            )
            day.items.forEachIndexed { i, item ->
                routineDao.insertItem(
                    RoutineExerciseEntity(
                        routineId = routineId, position = i, exerciseId = item.exercise.id, targetSets = item.sets,
                        repMin = item.repMin, repMax = item.repMax, restSeconds = item.restSeconds, workSeconds = item.workSeconds,
                    ),
                )
            }
            routineId
        }
        put(KEY_PROGRAM_ROUTINES, ids.joinToString(","))
        put(KEY_PROGRAM_OPTIONAL, plan.days.zip(ids).filter { it.first.optional }.joinToString(",") { it.second.toString() })
        put(KEY_PROGRAM_START, today().toString())
        put(KEY_PROGRAM_BLOCK_WEEKS, ProgramSchedule.DEFAULT_BLOCK_WEEKS.toString())
        settingsDao.remove(KEY_PROGRAM_LIGHTER_UNTIL)
        ids
    }

    /** Takes a lighter week from today (after a run of red recovery days). */
    suspend fun startLighterWeek() = put(KEY_PROGRAM_LIGHTER_UNTIL, today().plusDays(6).toString())

    /** Stops following the program; its routines stay. */
    suspend fun endProgram() {
        settingsDao.remove(KEY_PROGRAM_ROUTINES)
        settingsDao.remove(KEY_PROGRAM_OPTIONAL)
    }

    /** How a session was adjusted when it started ("red", "lighter"), for its banner. */
    fun sessionAdjustment(sessionId: Long): Flow<String?> =
        settingsDao.allFlow().map { rows -> rows.firstOrNull { it.key == KEY_SESSION_ADJUST_PREFIX + sessionId }?.value }

    /** The day the recovery banner was dismissed on, so it stays away for the rest of that day. */
    val recoveryBannerDismissedOn: Flow<LocalDate?> = settingsDao.allFlow().map { rows ->
        rows.firstOrNull { it.key == KEY_RECOVERY_DISMISSED }?.value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }

    suspend fun dismissRecoveryBannerToday() = put(KEY_RECOVERY_DISMISSED, today().toString())

    // ---------------------------------------------------------------- daily log

    /** Training per day from [from] on, for the daily log and insights. */
    suspend fun trainingDays(from: LocalDate): List<TrainingDay> {
        val byId = library.exercises().associate { it.id to it.toExercise() }
        return TrainingDays.of(
            sessionDao.setsSince(from.toString()).map { r ->
                TrainingDays.SetRow(
                    LocalDate.parse(r.day), byId[r.exerciseId], r.workSeconds, r.weightKg, r.reps, r.rir, r.isWarmup,
                    r.sessionId, r.startedAt, r.endedAt, r.effort,
                )
            },
        )
    }

    /**
     * Today's acute to chronic training load ratio, for the workout banner (D-051); null before 28 days of
     * sessions. Reads [LOAD_HISTORY_DAYS], by when the averages have forgotten anything older.
     */
    suspend fun loadRatio(): Double? {
        val today = today()
        return TrainingLoad.ratio(trainingDays(today.minusDays(LOAD_HISTORY_DAYS)), today)
    }

    private fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()
    companion object {
        /** Days of sessions the load ratio reads. */
        const val LOAD_HISTORY_DAYS = 120L

        const val DEFAULT_TARGET_SETS = 3
        const val COMPOUND_REP_MIN = 6
        const val COMPOUND_REP_MAX = 10
        const val ACCESSORY_REP_MIN = 8
        const val ACCESSORY_REP_MAX = 15

        internal const val KEY_LIBRARY_VERSION = "library_version"
        internal const val KEY_EQUIPMENT_CONFIGURED = "equipment_configured"
        internal const val KEY_REST_COMPOUND = "rest_compound_s"
        internal const val KEY_REST_ACCESSORY = "rest_accessory_s"
        internal const val KEY_BAR_KG = "bar_kg"
        internal const val KEY_PLATES_KG = "plates_kg"
        internal const val KEY_PROGRAM_ROUTINES = "program_routines"
        internal const val KEY_PROGRAM_OPTIONAL = "program_optional"
        internal const val KEY_PROGRAM_START = "program_start"
        internal const val KEY_PROGRAM_BLOCK_WEEKS = "program_block_weeks"
        internal const val KEY_PROGRAM_LIGHTER_UNTIL = "program_lighter_until"
        internal const val KEY_SESSION_ADJUST_PREFIX = "session_adjust_"
        internal const val KEY_RECOVERY_DISMISSED = "recovery_banner_dismissed"
        internal const val KEY_ACTIVITY_BACKFILL = "activity_backfill_done"

        /** The strap app rescores workouts from the last 14 days from its heart rate, so look back as far. */
        const val ACTIVITY_BACKFILL_DAYS = 14L
    }
}
