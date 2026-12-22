package fitness.gym.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import fitness.gym.model.Session

/*
 * Room tables of fitness_gym.db (docs/DECISIONS.md, D-016). Times are epoch milliseconds; `day` is the
 * local calendar date (yyyy-MM-dd) a session started on, stored so a later time-zone change cannot move
 * a workout to another day. Weights are kilograms.
 */

/** A library exercise: bundled (free-exercise-db) or custom. Lists are stored as text, see GymMappers. */
@Entity(tableName = "exercise")
data class ExerciseEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** `Equipment.key`. */
    val equipment: String,
    /** `Muscle.key` values joined with commas. */
    val primaryMuscles: String,
    val secondaryMuscles: String,
    val category: String?,
    val level: String?,
    /** Steps joined with newlines. */
    val instructions: String,
    /** `MovementPattern.name`, or null. */
    val movementPattern: String?,
    val isCompound: Boolean,
    val incrementKg: Double,
    val isCustom: Boolean,
    /** The user changed pattern, compound or increment; a library re-import keeps those values. */
    val userEdited: Boolean,
)

@Entity(tableName = "routine")
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val notes: String = "",
    val position: Int,
    val createdAt: Long,
)

@Entity(
    tableName = "routine_exercise",
    foreignKeys = [
        ForeignKey(entity = RoutineEntity::class, parentColumns = ["id"], childColumns = ["routineId"],
            onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("routineId")],
)
data class RoutineExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineId: Long,
    val position: Int,
    val exerciseId: String,
    val targetSets: Int,
    val repMin: Int,
    val repMax: Int,
    /** Rest after each set; null means the default for compound or accessory work. For intervals, the easy part. */
    val restSeconds: Int?,
    /** Set for an interval item (cardio): length of each hard interval. targetSets is then the interval count (v2). */
    val workSeconds: Int? = null,
)

@Entity(
    tableName = "session",
    indices = [Index("day"), Index("startedAt"), Index(value = ["source", "externalId"], unique = true)],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val routineId: Long?,
    val name: String,
    val day: String,
    val startedAt: Long,
    /** Null while the workout is in progress. At most one session is in progress. */
    val endedAt: Long?,
    val notes: String = "",
    /** `Session.SOURCE_APP` for workouts logged here; kept for a future import or restore (D-023). */
    val source: String = Session.SOURCE_APP,
    /** The importer's own id for the workout, so a second import skips it. Null for app sessions. */
    val externalId: String? = null,
    /** How hard the whole session felt, 1 to 10, given after finishing; null when not rated (D-049). */
    val effort: Int? = null,
)

@Entity(
    tableName = "session_exercise",
    foreignKeys = [
        ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("sessionId"), Index("exerciseId")],
)
data class SessionExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val position: Int,
    val exerciseId: String,
    val notes: String = "",
    val restSeconds: Int? = null,
    /** The routine's rep range when started from one; Phase 2 progression reads it. */
    val repMin: Int? = null,
    val repMax: Int? = null,
    /** Copied from the routine: set for intervals, each set being one hard interval (v2). */
    val workSeconds: Int? = null,
)

@Entity(
    tableName = "logged_set",
    foreignKeys = [
        ForeignKey(entity = SessionExerciseEntity::class, parentColumns = ["id"],
            childColumns = ["sessionExerciseId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("sessionExerciseId")],
)
data class LoggedSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionExerciseId: Long,
    val position: Int,
    val weightKg: Double? = null,
    val reps: Int? = null,
    /** Reps in reserve: 0, 1, 2, or 3 meaning "3 or more". Null when not recorded. */
    val rir: Int? = null,
    val isWarmup: Boolean = false,
    /** When the set was ticked done. Unticked sets are dropped when the workout is finished. */
    val completedAt: Long? = null,
    /** Intervals on a treadmill: speed and incline of the hard part (v2). Null for lifting sets. */
    val speedKmh: Double? = null,
    val inclinePct: Double? = null,
)

/** One row per equipment type the user ticked (`Equipment.key`). */
@Entity(tableName = "equipment_owned")
data class EquipmentOwnedEntity(@PrimaryKey val equipment: String)

/** Small key-value settings (rest defaults, bar and plates, library version). */
@Entity(tableName = "gym_setting")
data class GymSettingEntity(@PrimaryKey val key: String, @ColumnInfo(name = "value") val value: String)

/*
 * Body tracking (version 3, D-040). `day` is the local date the entry is for; lengths are centimetres.
 */

/** One weigh-in per day: entering a weight again the same day replaces it. */
@Entity(tableName = "body_weight")
data class BodyWeightEntity(@PrimaryKey val day: String, val kg: Double, val loggedAt: Long)

/** One measurement of each kind per day (`MeasurementKind.key`), in centimetres. */
@Entity(tableName = "body_measurement", primaryKeys = ["day", "kind"])
data class BodyMeasurementEntity(val day: String, val kind: String, val cm: Double, val loggedAt: Long)

/** A progress photo. The picture is the file [fileName] in the app's private photo folder, never elsewhere. */
@Entity(tableName = "progress_photo", indices = [Index("day")])
data class ProgressPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: String,
    val takenAt: Long,
    val fileName: String,
)

