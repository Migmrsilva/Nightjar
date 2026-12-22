package fitness.gym.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The gym module's own database, `fitness_gym.db`, separate from the strap app's (docs/DECISIONS.md, D-016).
 * Every schema change needs a migration and a test against the exported schema in
 * android/fitness/feature-gym/schemas/: version 1 is on a phone (D-023).
 *
 * Version 2 adds interval cardio (docs/DECISIONS.md, D-026): the length of each hard interval on routine and
 * session items, and speed and incline on logged sets. Only new nullable columns, so no row changes.
 *
 * Version 3 adds body tracking (D-040): weigh-ins, measurements and progress photos. Only new tables.
 *
 * Version 4 adds the session's effort rating (D-049). Only a new nullable column.
 */
@Database(
    entities = [
        ExerciseEntity::class,
        RoutineEntity::class,
        RoutineExerciseEntity::class,
        SessionEntity::class,
        SessionExerciseEntity::class,
        LoggedSetEntity::class,
        EquipmentOwnedEntity::class,
        GymSettingEntity::class,
        BodyWeightEntity::class,
        BodyMeasurementEntity::class,
        ProgressPhotoEntity::class,
    ],
    version = GymDatabase.VERSION,
    exportSchema = true,
)
abstract class GymDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun settingsDao(): SettingsDao
    abstract fun routineDao(): RoutineDao
    abstract fun sessionDao(): SessionDao
    abstract fun bodyDao(): BodyDao

    companion object {
        const val FILE_NAME = "fitness_gym.db"

        /** The schema version; a backup from a newer one is refused (D-057). */
        const val VERSION = 4

        fun open(context: Context): GymDatabase =
            Room.databaseBuilder(context.applicationContext, GymDatabase::class.java, FILE_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE routine_exercise ADD COLUMN workSeconds INTEGER")
                db.execSQL("ALTER TABLE session_exercise ADD COLUMN workSeconds INTEGER")
                db.execSQL("ALTER TABLE logged_set ADD COLUMN speedKmh REAL")
                db.execSQL("ALTER TABLE logged_set ADD COLUMN inclinePct REAL")
            }
        }

        /** The SQL is Room's own, copied from schemas/fitness.gym.data.GymDatabase/3.json. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `body_weight` (`day` TEXT NOT NULL, `kg` REAL NOT NULL, `loggedAt` INTEGER NOT NULL, PRIMARY KEY(`day`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `body_measurement` (`day` TEXT NOT NULL, `kind` TEXT NOT NULL, `cm` REAL NOT NULL, `loggedAt` INTEGER NOT NULL, PRIMARY KEY(`day`, `kind`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `progress_photo` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `day` TEXT NOT NULL, `takenAt` INTEGER NOT NULL, `fileName` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_progress_photo_day` ON `progress_photo` (`day`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE session ADD COLUMN effort INTEGER")
            }
        }
    }
}
