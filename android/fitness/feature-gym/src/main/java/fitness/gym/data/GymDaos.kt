package fitness.gym.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM exercise ORDER BY name COLLATE NOCASE")
    fun exercisesFlow(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercise")
    suspend fun exercises(): List<ExerciseEntity>

    @Query("SELECT * FROM exercise WHERE id = :id")
    suspend fun exercise(id: String): ExerciseEntity?

    @Upsert
    suspend fun upsert(exercises: List<ExerciseEntity>)

    @Upsert
    suspend fun upsert(exercise: ExerciseEntity)

    @Query("SELECT * FROM equipment_owned")
    fun ownedEquipmentFlow(): Flow<List<EquipmentOwnedEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addOwned(row: EquipmentOwnedEntity)

    @Query("DELETE FROM equipment_owned WHERE equipment = :equipment")
    suspend fun removeOwned(equipment: String)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM gym_setting")
    fun allFlow(): Flow<List<GymSettingEntity>>

    @Query("DELETE FROM gym_setting WHERE `key` = :key")
    suspend fun remove(key: String)

    @Query("SELECT value FROM gym_setting WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(setting: GymSettingEntity)
}

/** A routine with how many exercises it holds, for the Train screen's list. */
data class RoutineListRow(
    val id: Long,
    val name: String,
    val notes: String,
    val position: Int,
    val exerciseCount: Int,
)

@Dao
interface RoutineDao {
    @Query(
        """SELECT r.id, r.name, r.notes, r.position,
                  (SELECT COUNT(*) FROM routine_exercise re WHERE re.routineId = r.id) AS exerciseCount
           FROM routine r ORDER BY r.position, r.id""",
    )
    fun routinesFlow(): Flow<List<RoutineListRow>>

    @Query("SELECT * FROM routine WHERE id = :id")
    fun routineFlow(id: Long): Flow<RoutineEntity?>

    @Query("SELECT * FROM routine WHERE id = :id")
    suspend fun routine(id: Long): RoutineEntity?

    @Query("SELECT * FROM routine_exercise WHERE routineId = :routineId ORDER BY position, id")
    fun itemsFlow(routineId: Long): Flow<List<RoutineExerciseEntity>>

    @Query("SELECT * FROM routine_exercise WHERE routineId = :routineId ORDER BY position, id")
    suspend fun items(routineId: Long): List<RoutineExerciseEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM routine")
    suspend fun maxRoutinePosition(): Int

    @Insert
    suspend fun insert(routine: RoutineEntity): Long

    @Query("UPDATE routine SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM routine WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insertItem(item: RoutineExerciseEntity): Long

    @Upsert
    suspend fun upsertItems(items: List<RoutineExerciseEntity>)

    @Query("DELETE FROM routine_exercise WHERE id = :id")
    suspend fun deleteItem(id: Long)
}

/** One set row of a session, with its exercise slot. Set columns are null for a slot with no sets. */
data class SessionSetRow(
    val seId: Long,
    val sePosition: Int,
    val exerciseId: String,
    val seNotes: String,
    val restSeconds: Int?,
    val repMin: Int?,
    val repMax: Int?,
    val workSeconds: Int?,
    val setId: Long?,
    val setPosition: Int?,
    val weightKg: Double?,
    val reps: Int?,
    val rir: Int?,
    val isWarmup: Boolean?,
    val completedAt: Long?,
    val speedKmh: Double?,
    val inclinePct: Double?,
)

/** One completed set with the session it belongs to, for history lists. */
data class HistorySetRow(
    val sessionId: Long,
    val seId: Long,
    val sePosition: Int,
    val exerciseId: String,
    val workSeconds: Int?,
    val setId: Long,
    val setPosition: Int,
    val weightKg: Double?,
    val reps: Int?,
    val rir: Int?,
    val isWarmup: Boolean,
    val completedAt: Long?,
    val speedKmh: Double?,
    val inclinePct: Double?,
)

/** One past interval block. */
data class IntervalHistoryRow(val workSeconds: Int, val easySeconds: Int?, val completed: Int)

/** One completed set with its session's day, for the daily log. */
data class DaySetRow(
    val day: String,
    val routineId: Long?,
    val exerciseId: String,
    val workSeconds: Int?,
    val weightKg: Double?,
    val reps: Int?,
    val rir: Int?,
    val isWarmup: Boolean,
    val sessionId: Long,
    val startedAt: Long,
    val endedAt: Long,
    val effort: Int?,
)

@Dao
interface SessionDao {
    @Query("SELECT * FROM session WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    fun activeSessionFlow(): Flow<SessionEntity?>

    @Query("SELECT * FROM session WHERE endedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun activeSession(): SessionEntity?

    @Query("SELECT * FROM session WHERE id = :id")
    fun sessionFlow(id: Long): Flow<SessionEntity?>

    @Query("SELECT * FROM session WHERE id = :id")
    suspend fun session(id: Long): SessionEntity?

    @Query(
        """SELECT se.id AS seId, se.position AS sePosition, se.exerciseId, se.notes AS seNotes,
                  se.restSeconds, se.repMin, se.repMax, se.workSeconds,
                  s.id AS setId, s.position AS setPosition, s.weightKg, s.reps, s.rir, s.isWarmup, s.completedAt,
                  s.speedKmh, s.inclinePct
           FROM session_exercise se LEFT JOIN logged_set s ON s.sessionExerciseId = se.id
           WHERE se.sessionId = :sessionId
           ORDER BY se.position, se.id, s.position, s.id""",
    )
    fun sessionRowsFlow(sessionId: Long): Flow<List<SessionSetRow>>

    @Query(
        """SELECT se.id AS seId, se.position AS sePosition, se.exerciseId, se.notes AS seNotes,
                  se.restSeconds, se.repMin, se.repMax, se.workSeconds,
                  s.id AS setId, s.position AS setPosition, s.weightKg, s.reps, s.rir, s.isWarmup, s.completedAt,
                  s.speedKmh, s.inclinePct
           FROM session_exercise se LEFT JOIN logged_set s ON s.sessionExerciseId = se.id
           WHERE se.sessionId = :sessionId
           ORDER BY se.position, se.id, s.position, s.id""",
    )
    suspend fun sessionRows(sessionId: Long): List<SessionSetRow>

    @Query("SELECT * FROM session WHERE endedAt IS NOT NULL ORDER BY startedAt DESC")
    fun finishedSessionsFlow(): Flow<List<SessionEntity>>

    /** Finished sessions of [source] that started at or after [since], oldest first (D-039). */
    @Query("SELECT * FROM session WHERE endedAt IS NOT NULL AND startedAt >= :since AND source = :source ORDER BY startedAt")
    suspend fun finishedSince(since: Long, source: String): List<SessionEntity>

    /** Every completed set of every finished session, for the history list's per-session totals. */
    @Query(
        """SELECT se.sessionId, se.id AS seId, se.position AS sePosition, se.exerciseId, se.workSeconds,
                  s.id AS setId, s.position AS setPosition, s.weightKg, s.reps, s.rir, s.isWarmup, s.completedAt,
                  s.speedKmh, s.inclinePct
           FROM logged_set s
           JOIN session_exercise se ON se.id = s.sessionExerciseId
           JOIN session ss ON ss.id = se.sessionId
           WHERE ss.endedAt IS NOT NULL AND s.completedAt IS NOT NULL
           ORDER BY ss.startedAt DESC, ss.id DESC, se.position, s.position""",
    )
    fun finishedSetsFlow(): Flow<List<HistorySetRow>>

    /** Completed sets of [exerciseId] in finished sessions, newest session first. */
    @Query(
        """SELECT se.sessionId, se.id AS seId, se.position AS sePosition, se.exerciseId, se.workSeconds,
                  s.id AS setId, s.position AS setPosition, s.weightKg, s.reps, s.rir, s.isWarmup, s.completedAt,
                  s.speedKmh, s.inclinePct
           FROM logged_set s
           JOIN session_exercise se ON se.id = s.sessionExerciseId
           JOIN session ss ON ss.id = se.sessionId
           WHERE se.exerciseId = :exerciseId AND ss.endedAt IS NOT NULL AND s.completedAt IS NOT NULL
           ORDER BY ss.startedAt DESC, ss.id DESC, se.position, s.position""",
    )
    fun exerciseHistoryFlow(exerciseId: String): Flow<List<HistorySetRow>>

    /**
     * The completed sets of [exerciseId] in its most recent finished session other than
     * [excludeSessionId]: the "last time" column of the logging screen. Warm-ups included; the caller
     * skips them.
     */
    @Query(
        """SELECT se.sessionId, se.id AS seId, se.position AS sePosition, se.exerciseId, se.workSeconds,
                  s.id AS setId, s.position AS setPosition, s.weightKg, s.reps, s.rir, s.isWarmup, s.completedAt,
                  s.speedKmh, s.inclinePct
           FROM logged_set s JOIN session_exercise se ON se.id = s.sessionExerciseId
           WHERE s.completedAt IS NOT NULL AND se.id = (
               SELECT se2.id FROM session_exercise se2 JOIN session ss ON ss.id = se2.sessionId
               WHERE se2.exerciseId = :exerciseId AND ss.endedAt IS NOT NULL AND ss.id != :excludeSessionId
                 AND EXISTS (SELECT 1 FROM logged_set s2 WHERE s2.sessionExerciseId = se2.id
                             AND s2.completedAt IS NOT NULL)
               ORDER BY ss.startedAt DESC, se2.position ASC LIMIT 1)
           ORDER BY s.position, s.id""",
    )
    suspend fun lastPerformance(exerciseId: String, excludeSessionId: Long): List<HistorySetRow>

    @Insert
    suspend fun insertSession(session: SessionEntity): Long

    @Query("UPDATE session SET endedAt = :endedAt WHERE id = :id")
    suspend fun setEndedAt(id: Long, endedAt: Long)

    @Query("UPDATE session SET notes = :notes WHERE id = :id")
    suspend fun setNotes(id: Long, notes: String)

    @Query("UPDATE session SET effort = :effort WHERE id = :id")
    suspend fun setEffort(id: Long, effort: Int?)

    @Query("UPDATE session SET name = :name WHERE id = :id")
    suspend fun setName(id: Long, name: String)

    @Query("DELETE FROM session WHERE id = :id")
    suspend fun deleteSession(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM session_exercise WHERE sessionId = :sessionId")
    suspend fun maxExercisePosition(sessionId: Long): Int

    @Insert
    suspend fun insertSessionExercise(row: SessionExerciseEntity): Long

    @Query("SELECT * FROM session_exercise WHERE id = :id")
    suspend fun sessionExercise(id: Long): SessionExerciseEntity?

    @Query("UPDATE session_exercise SET exerciseId = :exerciseId WHERE id = :id")
    suspend fun setSessionExerciseExercise(id: Long, exerciseId: String)

    @Query("UPDATE session_exercise SET notes = :notes WHERE id = :id")
    suspend fun setSessionExerciseNotes(id: Long, notes: String)

    @Query("UPDATE session_exercise SET restSeconds = :restSeconds WHERE id = :id")
    suspend fun setSessionExerciseRest(id: Long, restSeconds: Int?)

    @Query("UPDATE session_exercise SET position = :position WHERE id = :id")
    suspend fun setSessionExercisePosition(id: Long, position: Int)

    @Query("DELETE FROM session_exercise WHERE id = :id")
    suspend fun deleteSessionExercise(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM logged_set WHERE sessionExerciseId = :sessionExerciseId")
    suspend fun maxSetPosition(sessionExerciseId: Long): Int

    @Insert
    suspend fun insertSet(set: LoggedSetEntity): Long

    @Insert
    suspend fun insertSets(sets: List<LoggedSetEntity>)

    @Query("SELECT * FROM logged_set WHERE id = :id")
    suspend fun set(id: Long): LoggedSetEntity?

    @Upsert
    suspend fun upsertSet(set: LoggedSetEntity)

    @Query("DELETE FROM logged_set WHERE id = :id")
    suspend fun deleteSet(id: Long)

    @Query(
        """DELETE FROM logged_set WHERE completedAt IS NULL AND sessionExerciseId IN
           (SELECT id FROM session_exercise WHERE sessionId = :sessionId)""",
    )
    suspend fun deleteUncompletedSets(sessionId: Long)

    @Query(
        """DELETE FROM session_exercise WHERE sessionId = :sessionId AND NOT EXISTS
           (SELECT 1 FROM logged_set s WHERE s.sessionExerciseId = session_exercise.id)""",
    )
    suspend fun deleteEmptyExercises(sessionId: Long)

    /** [exerciseHistoryFlow] once, for progression and stall detection. */
    @Query(
        """SELECT se.sessionId, se.id AS seId, se.position AS sePosition, se.exerciseId, se.workSeconds,
                  s.id AS setId, s.position AS setPosition, s.weightKg, s.reps, s.rir, s.isWarmup, s.completedAt,
                  s.speedKmh, s.inclinePct
           FROM logged_set s
           JOIN session_exercise se ON se.id = s.sessionExerciseId
           JOIN session ss ON ss.id = se.sessionId
           WHERE se.exerciseId = :exerciseId AND ss.endedAt IS NOT NULL AND s.completedAt IS NOT NULL
             AND ss.id != :excludeSessionId
           ORDER BY ss.startedAt DESC, ss.id DESC, se.position, s.position""",
    )
    suspend fun exerciseHistory(exerciseId: String, excludeSessionId: Long): List<HistorySetRow>

    /** Past interval blocks of [exerciseId], newest first: protocol and how many intervals were completed. */
    @Query(
        """SELECT se.workSeconds AS workSeconds, se.restSeconds AS easySeconds,
                  (SELECT COUNT(*) FROM logged_set s WHERE s.sessionExerciseId = se.id AND s.completedAt IS NOT NULL) AS completed
           FROM session_exercise se JOIN session ss ON ss.id = se.sessionId
           WHERE se.exerciseId = :exerciseId AND se.workSeconds IS NOT NULL AND ss.endedAt IS NOT NULL
           ORDER BY ss.startedAt DESC, ss.id DESC, se.position LIMIT :limit""",
    )
    suspend fun intervalHistory(exerciseId: String, limit: Int): List<IntervalHistoryRow>

    /** Every completed set of finished sessions from [fromDay] (yyyy-MM-dd) on, with its day, for the daily log. */
    @Query(
        """SELECT ss.day AS day, ss.routineId AS routineId, se.exerciseId, se.workSeconds,
                  s.weightKg, s.reps, s.rir, s.isWarmup,
                  ss.id AS sessionId, ss.startedAt AS startedAt, ss.endedAt AS endedAt, ss.effort AS effort
           FROM logged_set s
           JOIN session_exercise se ON se.id = s.sessionExerciseId
           JOIN session ss ON ss.id = se.sessionId
           WHERE ss.endedAt IS NOT NULL AND s.completedAt IS NOT NULL AND ss.day >= :fromDay
           ORDER BY ss.day, ss.startedAt""",
    )
    suspend fun setsSince(fromDay: String): List<DaySetRow>

    @Query("SELECT COUNT(*) FROM session WHERE source = :source AND externalId = :externalId")
    suspend fun countByExternalId(source: String, externalId: String): Int
}

/** Weigh-ins, measurements and progress photos (D-040). */
@Dao
interface BodyDao {
    @Query("SELECT * FROM body_weight ORDER BY day")
    fun weightsFlow(): Flow<List<BodyWeightEntity>>

    @Query("SELECT * FROM body_weight WHERE day >= :from AND day <= :to ORDER BY day")
    suspend fun weights(from: String, to: String): List<BodyWeightEntity>

    @Upsert
    suspend fun upsertWeight(weight: BodyWeightEntity)

    @Query("DELETE FROM body_weight WHERE day = :day")
    suspend fun deleteWeight(day: String)

    @Query("SELECT * FROM body_measurement ORDER BY day, kind")
    fun measurementsFlow(): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurement WHERE day >= :from AND day <= :to ORDER BY day, kind")
    suspend fun measurements(from: String, to: String): List<BodyMeasurementEntity>

    @Upsert
    suspend fun upsertMeasurement(measurement: BodyMeasurementEntity)

    @Query("DELETE FROM body_measurement WHERE day = :day AND kind = :kind")
    suspend fun deleteMeasurement(day: String, kind: String)

    @Query("SELECT * FROM progress_photo ORDER BY takenAt")
    fun photosFlow(): Flow<List<ProgressPhotoEntity>>

    @Query("SELECT * FROM progress_photo WHERE id = :id")
    suspend fun photo(id: Long): ProgressPhotoEntity?

    @Query("SELECT fileName FROM progress_photo")
    suspend fun photoFileNames(): List<String>

    @Insert
    suspend fun insertPhoto(photo: ProgressPhotoEntity): Long

    @Query("DELETE FROM progress_photo WHERE id = :id")
    suspend fun deletePhoto(id: Long)
}

