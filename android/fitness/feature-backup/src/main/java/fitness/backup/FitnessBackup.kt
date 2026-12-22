package fitness.backup

import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import androidx.room.RoomDatabase
import fitness.ai.store.AiSettings
import fitness.food.data.FoodDatabase
import fitness.food.ui.FoodGraph
import fitness.gym.data.GymDatabase
import fitness.gym.ui.GymGraph
import fitness.insights.ui.ExperimentStore
import fitness.ui.DayLogFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/** How much a backup, or the phone, holds: what the restore dialog sets side by side. */
data class BackupCounts(
    val foodEntries: Int,
    val foodLastDay: LocalDate?,
    val workouts: Int,
    val workoutLastDay: LocalDate?,
    val photos: Int,
)

/** A backup read and checked, waiting for the user to confirm the restore. */
class BackupPreview internal constructor(
    val createdAtMs: Long,
    val backup: BackupCounts,
    val now: BackupCounts,
    internal val staged: BackupArchive.Staged,
)

sealed interface ExportResult {
    data class Saved(val counts: BackupCounts) : ExportResult
    data class Failed(val reason: ExportFailure) : ExportResult
}

enum class ExportFailure { DAMAGED, WRITE_FAILED, CHECK_FAILED }

sealed interface StageResult {
    class Ready(val preview: BackupPreview) : StageResult
    data class Rejected(val reason: Rejection) : StageResult
}

/**
 * Everything the fitness modules keep on the phone, in one file the user saves where they choose, and back
 * (docs/DECISIONS.md, D-057). NOOP's own backup holds the strap data and none of this, and the app's Android
 * backup is switched off, so without this file a lost or reset phone loses the food log, the workouts and the
 * progress photos.
 *
 * The method is NOOP's own `DataBackup`: fold the write-ahead log in, copy each database while holding its write
 * transaction, check the copy with `quick_check`, ZIP it, read the written file back. A restore checks the file
 * the same way, replaces the databases with every other caller held off, opens each through Room so a schema
 * Room cannot use is caught while the old files are still at hand, and puts the old files back if anything fails.
 * The app then restarts, as NOOP's restore does, so no screen keeps a handle on a closed database.
 */
object FitnessBackup {
    private const val TAG = "FitnessBackup"
    private const val WORK_DIR = "fitness-backup"
    private const val RESTORE_DIR = "fitness-restore"
    private const val PREVIOUS_DIR = "fitness-restore-previous"
    private const val PREFS = "fitness_backup"
    private const val KEY_SAVED_AT = "saved_at"
    private val SIDECARS = listOf("-wal", "-shm", "-journal")

    /**
     * One database: where it lives, the tables that make it this app's, and its graph's handles. [requiredTables]
     * must be in every version a backup can come from: food 2 and gym 4 onwards, the versions this file began at.
     */
    internal class DatabasePart(
        val fileName: String,
        val version: Int,
        val requiredTables: Set<String>,
        val live: (Context) -> RoomDatabase,
        val whileClosed: (() -> Unit) -> Unit,
        val openFresh: (Context) -> RoomDatabase,
    )

    internal val databases = listOf(
        DatabasePart(
            FoodDatabase.FILE_NAME, FoodDatabase.VERSION, setOf("food", "log_entry", "food_setting"),
            live = FoodGraph::database, whileClosed = { FoodGraph.whileClosed(it) }, openFresh = FoodDatabase::open,
        ),
        DatabasePart(
            GymDatabase.FILE_NAME, GymDatabase.VERSION, setOf("exercise", "session", "logged_set", "progress_photo"),
            live = GymGraph::database, whileClosed = { GymGraph.whileClosed(it) }, openFresh = GymDatabase::open,
        ),
    )

    /** The running experiment, the AI choices and the app's day log with the supplement stack. The API key is in a separate file and never leaves. */
    internal val prefFiles = listOf(ExperimentStore.PREFS, AiSettings.FILE, DayLogFile.NAME)

    /** The name the save dialog suggests. */
    fun fileName(today: LocalDate = LocalDate.now()): String = "noop-fitness-$today.zip"

    /** When the last backup was saved on this phone, or null. */
    fun lastSavedAt(context: Context): Long? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_SAVED_AT, 0L).takeIf { it > 0 }

    /** Saves a backup to [uri], a file the user picked, and reads it back. */
    suspend fun export(context: Context, uri: Uri): ExportResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val resolver = app.contentResolver
        try {
            val result = exportTo(app, open = {
                // "wt" truncates a file being overwritten; a provider without it gets "w", fine for a new file.
                runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull() ?: resolver.openOutputStream(uri, "w")
            }, readBack = { resolver.openInputStream(uri) })
            if (result is ExportResult.Saved) {
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_SAVED_AT, System.currentTimeMillis()).apply()
            }
            result
        } catch (e: IOException) {
            Log.w(TAG, "Backup not written", e)
            ExportResult.Failed(ExportFailure.WRITE_FAILED)
        } catch (e: SQLException) {
            Log.w(TAG, "Fitness data could not be copied", e)
            ExportResult.Failed(ExportFailure.DAMAGED)
        } catch (e: SecurityException) {
            Log.w(TAG, "Backup not written", e)
            ExportResult.Failed(ExportFailure.WRITE_FAILED)
        }
    }

    internal fun exportTo(app: Context, open: () -> OutputStream?, readBack: () -> InputStream?): ExportResult {
        val work = File(app.cacheDir, WORK_DIR)
        work.deleteRecursively()
        work.mkdirs()
        try {
            val copies = databases.map { part -> part to snapshot(app, part, File(work, part.fileName)) }
            if (copies.any { (_, file) -> !quickCheckOk(file) }) return ExportResult.Failed(ExportFailure.DAMAGED)
            val photos = photoFiles(app)
            val manifest = BackupFormat.Manifest(
                format = BackupFormat.FORMAT,
                createdAtMs = System.currentTimeMillis(),
                appVersion = appVersion(app),
                databases = copies.associate { (part, file) -> part.fileName to userVersion(file) },
                photos = photos.size,
            )
            val prefs = prefFiles.associateWith { app.getSharedPreferences(it, Context.MODE_PRIVATE).all }
            val entries = copies.map { (part, file) -> part.fileName to file } +
                photos.map { BackupFormat.PHOTOS + it.name to it }
            val out = open() ?: return ExportResult.Failed(ExportFailure.WRITE_FAILED)
            out.use { BackupArchive.write(it, BackupFormat.encodeManifest(manifest), BackupFormat.encodePrefs(prefs), entries) }
            val expected = listOf(BackupFormat.MANIFEST, BackupFormat.PREFS) + entries.map { it.first }
            val written = try {
                readBack()?.use(BackupArchive::names)
            } catch (e: IOException) {
                Log.w(TAG, "Backup did not read back", e)
                null
            }
            if (written != expected) return ExportResult.Failed(ExportFailure.CHECK_FAILED)
            return ExportResult.Saved(counts(copies[0].second, copies[1].second))
        } finally {
            work.deleteRecursively()
        }
    }

    /** Reads and checks the backup at [uri]. Nothing on the phone changes until [restore]. */
    suspend fun stage(context: Context, uri: Uri): StageResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        try {
            val input = app.contentResolver.openInputStream(uri) ?: return@withContext StageResult.Rejected(Rejection.UNREADABLE)
            input.use { stageFrom(app, it) }
        } catch (e: IOException) {
            Log.w(TAG, "Backup could not be read", e)
            StageResult.Rejected(Rejection.UNREADABLE)
        } catch (e: SecurityException) {
            Log.w(TAG, "Backup could not be read", e)
            StageResult.Rejected(Rejection.UNREADABLE)
        }
    }

    internal fun stageFrom(app: Context, input: InputStream): StageResult {
        val dir = File(app.cacheDir, RESTORE_DIR)
        val read = BackupArchive.read(input, dir, databases.associate { it.fileName to it.version }, prefFiles.toSet())
        val staged = when (read) {
            is BackupArchive.Read.Rejected -> {
                dir.deleteRecursively()
                return StageResult.Rejected(read.reason)
            }
            is BackupArchive.Read.Ok -> read.staged
        }
        for (part in databases) {
            val problem = sqliteProblem(checkNotNull(staged.databases[part.fileName]), part)
            if (problem != null) {
                dir.deleteRecursively()
                return StageResult.Rejected(problem)
            }
        }
        val food = databases[0]
        val gym = databases[1]
        val backup = try {
            counts(checkNotNull(staged.databases[food.fileName]), checkNotNull(staged.databases[gym.fileName]))
        } catch (e: SQLException) {
            // The table names are right but not what is in them.
            Log.w(TAG, "Backup databases could not be counted", e)
            dir.deleteRecursively()
            return StageResult.Rejected(Rejection.NOT_A_BACKUP)
        }
        val now = liveCounts(app, food, gym)
        return StageResult.Ready(BackupPreview(staged.manifest.createdAtMs, backup, now, staged))
    }

    /** Throws away a backup read by [stage] and not restored. */
    fun discard(preview: BackupPreview) {
        preview.staged.dir.deleteRecursively()
    }

    /**
     * Replaces the fitness data with [preview]'s. True when it is in place: the caller then restarts the app with
     * [restartApp]. False when it could not be, with the data on the phone as it was.
     */
    suspend fun restore(context: Context, preview: BackupPreview): Boolean = withContext(Dispatchers.IO) {
        restoreNow(context.applicationContext, preview.staged)
    }

    internal fun restoreNow(app: Context, staged: BackupArchive.Staged): Boolean {
        if (staged.databases.values.any { !it.isFile }) return false
        var swapped = false
        closedAll(databases) { swapped = swapDatabases(app, staged) }
        if (!swapped) return false
        restorePrefs(app, staged.prefs)
        restorePhotos(app, staged.photos)
        staged.dir.deleteRecursively()
        return true
    }

    /** Relaunches the app, as NOOP does after its own restore, so every screen opens the restored files. */
    fun restartApp(context: Context) {
        val app = context.applicationContext
        app.packageManager.getLaunchIntentForPackage(app.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ?.let { app.startActivity(it) }
        Runtime.getRuntime().exit(0)
    }

    private fun snapshot(app: Context, part: DatabasePart, target: File): File {
        val db = part.live(app)
        db.query("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        val file = app.getDatabasePath(part.fileName)
        // With the write connection parked in a transaction no commit, and so no checkpoint, can change the
        // file mid-copy; anything committed since the checkpoint is in the log and simply not in this copy.
        db.runInTransaction { file.copyTo(target, overwrite = true) }
        return target
    }

    private fun closedAll(parts: List<DatabasePart>, block: () -> Unit) {
        if (parts.isEmpty()) block() else parts.first().whileClosed { closedAll(parts.drop(1), block) }
    }

    /** Called with every database closed and its graph locked. */
    private fun swapDatabases(app: Context, staged: BackupArchive.Staged): Boolean {
        val previous = File(app.filesDir, PREVIOUS_DIR)
        previous.deleteRecursively()
        previous.mkdirs()
        val files = { part: DatabasePart -> app.getDatabasePath(part.fileName).let { live -> listOf(live) + SIDECARS.map { File(live.path + it) } } }
        try {
            for (part in databases) files(part).filter { it.exists() }.forEach { it.copyTo(File(previous, it.name), overwrite = true) }
        } catch (e: IOException) {
            Log.w(TAG, "Could not keep the current data aside; nothing restored", e)
            previous.deleteRecursively()
            return false
        }
        try {
            for (part in databases) {
                files(part).forEach { it.delete() }
                val live = app.getDatabasePath(part.fileName)
                live.parentFile?.mkdirs()
                checkNotNull(staged.databases[part.fileName]).copyTo(live, overwrite = true)
            }
            // Room migrates an older backup here and refuses a schema it cannot use; either way it is now, with
            // the old files at hand, rather than on the next screen to open.
            for (part in databases) {
                val db = part.openFresh(app)
                try {
                    db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM ${part.requiredTables.first()}").use { it.moveToFirst() }
                } finally {
                    db.close()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Restored data did not open; putting the old data back", e)
            try {
                for (part in databases) {
                    files(part).forEach { it.delete() }
                    files(part).map { File(previous, it.name) }.filter { it.exists() }.forEach { kept ->
                        kept.copyTo(File(app.getDatabasePath(part.fileName).parentFile, kept.name), overwrite = true)
                    }
                }
            } catch (e2: IOException) {
                // The old files stay in PREVIOUS_DIR, not deleted, for a later look.
                Log.e(TAG, "Putting the old data back failed; it is kept in $PREVIOUS_DIR", e2)
                return false
            }
            previous.deleteRecursively()
            return false
        }
        previous.deleteRecursively()
        return true
    }

    private fun restorePrefs(app: Context, files: Map<String, Map<String, Any>>) {
        files.forEach { (file, values) ->
            val editor = app.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear()
            values.forEach { (key, value) ->
                @Suppress("UNCHECKED_CAST")
                when (value) {
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Set<*> -> editor.putStringSet(key, value as Set<String>)
                }
            }
            editor.commit()
        }
    }

    /** Adds the backup's photos; one already here under the same name is the same shot and is left alone. */
    private fun restorePhotos(app: Context, photos: List<File>) {
        val dir = GymGraph.photoDir(app)
        photos.forEach { photo ->
            val target = File(dir, photo.name)
            if (!target.exists()) {
                try {
                    photo.copyTo(target)
                } catch (e: IOException) {
                    Log.w(TAG, "Progress photo ${photo.name} not restored", e)
                }
            }
        }
    }

    private fun photoFiles(app: Context): List<File> =
        GymGraph.photoDir(app).listFiles().orEmpty().filter { it.isFile && BackupFormat.isPhotoName(it.name) }.sortedBy { it.name }

    /** Null when [file] is a sound copy of [part]'s database at its version or older, else why not. */
    private fun sqliteProblem(file: File, part: DatabasePart): Rejection? {
        if (!hasSqliteHeader(file)) return Rejection.NOT_A_BACKUP
        return try {
            readOnly(file) { db ->
                when {
                    !quickCheckOk(db) -> Rejection.DAMAGED
                    db.version < 1 -> Rejection.NOT_A_BACKUP
                    db.version > part.version -> Rejection.NEWER
                    !tables(db).containsAll(part.requiredTables) -> Rejection.NOT_A_BACKUP
                    else -> null
                }
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Backup database ${part.fileName} did not open", e)
            Rejection.DAMAGED
        }
    }

    private fun hasSqliteHeader(file: File): Boolean {
        val magic = "SQLite format 3\u0000".toByteArray()
        val head = ByteArray(magic.size)
        val n = file.inputStream().use { it.read(head) }
        return n == magic.size && head.contentEquals(magic)
    }

    private fun quickCheckOk(file: File): Boolean = try {
        readOnly(file, ::quickCheckOk)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Integrity check could not run on ${file.name}", e)
        false
    }

    private fun quickCheckOk(db: SQLiteDatabase): Boolean =
        db.rawQuery("PRAGMA quick_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" && !c.moveToNext() }

    private fun tables(db: SQLiteDatabase): Set<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }

    private fun userVersion(file: File): Int = readOnly(file) { it.version }

    private fun <T> readOnly(file: File, block: (SQLiteDatabase) -> T): T {
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    private fun counts(food: File, gym: File): BackupCounts =
        readOnly(food) { f ->
            readOnly(gym) { g ->
                counts({ sql -> f.rawQuery(sql, null).use(::firstString) }, { sql -> g.rawQuery(sql, null).use(::firstString) })
            }
        }

    private fun liveCounts(app: Context, food: DatabasePart, gym: DatabasePart): BackupCounts {
        val f = food.live(app)
        val g = gym.live(app)
        return counts({ sql -> f.query(sql, null).use(::firstString) }, { sql -> g.query(sql, null).use(::firstString) })
    }

    /** Photos are the gym's rows, not files: a file no row names is not shown and is cleaned up (D-041). */
    private fun counts(food: (String) -> String?, gym: (String) -> String?) = BackupCounts(
        foodEntries = food("SELECT COUNT(*) FROM log_entry")?.toIntOrNull() ?: 0,
        foodLastDay = food("SELECT MAX(day) FROM log_entry")?.let(::day),
        workouts = gym("SELECT COUNT(*) FROM session WHERE endedAt IS NOT NULL")?.toIntOrNull() ?: 0,
        workoutLastDay = gym("SELECT MAX(day) FROM session WHERE endedAt IS NOT NULL")?.let(::day),
        photos = gym("SELECT COUNT(*) FROM progress_photo")?.toIntOrNull() ?: 0,
    )

    private fun firstString(c: android.database.Cursor): String? = if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null

    private fun day(text: String): LocalDate? = runCatching { LocalDate.parse(text) }.getOrNull()

    @Suppress("DEPRECATION")
    private fun appVersion(app: Context): String =
        runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()
}
