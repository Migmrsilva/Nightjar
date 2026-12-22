package fitness.gym.ui

import android.content.Context
import android.util.Log
import fitness.gym.data.GymDatabase
import fitness.gym.data.GymRepository
import fitness.gym.library.FreeExerciseDb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The gym screens' handle on the database. Reads are the repository's flows; every write goes through
 * [write], which runs on an app-lifetime scope, one at a time and in the order the taps happened.
 *
 * App-lifetime, so leaving a screen (or the user backing out mid-typing) never cancels a write that a
 * set depends on. One at a time, so two quick edits to the same set land in the order they were made
 * (docs/DECISIONS.md, D-019).
 */
class GymActions internal constructor(val repository: GymRepository, scope: CoroutineScope) {
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (task in queue) {
                try {
                    task()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Gym write failed", e)
                }
            }
        }
    }

    /** Queues a write. */
    fun write(block: suspend GymRepository.() -> Unit) {
        queue.trySend { repository.block() }
    }

    /** Queues a write and hands its result to [then] on the main thread (to navigate to a new row, say). */
    fun <T> writeThen(block: suspend GymRepository.() -> T, then: (T) -> Unit) {
        queue.trySend {
            val result = repository.block()
            withContext(Dispatchers.Main) { then(result) }
        }
    }

    private companion object {
        const val TAG = "FitnessGym"
    }
}

/** Process-wide gym objects: one database, one write queue, one library import. */
object GymGraph {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val importStarted = AtomicBoolean(false)
    private val libraryReadyState = MutableStateFlow(false)

    @Volatile
    private var actions: GymActions? = null

    /** True once the bundled exercise library is in the database (imported now or on an earlier run). */
    val libraryReady: StateFlow<Boolean> = libraryReadyState.asStateFlow()

    /**
     * Shows made-up body data on the Body screen instead of the user's (D-042), switched on the strap debug
     * screen. Held in memory only, so it is off again after the app restarts, and nothing but the Body screen
     * reads it: the daily log and insights always see real entries.
     */
    val sampleBody = MutableStateFlow(false)

    private var database: GymDatabase? = null

    fun actions(context: Context): GymActions = actions ?: synchronized(this) {
        actions ?: GymDatabase.open(context.applicationContext).let { db ->
            database = db
            GymActions(GymRepository(db), scope).also { actions = it }
        }
    }

    fun repository(context: Context): GymRepository = actions(context).repository

    /** The open database, for the fitness backup's snapshot (D-057). */
    fun database(context: Context): GymDatabase = synchronized(this) {
        actions(context)
        checkNotNull(database)
    }

    /**
     * Runs [block] with the database closed and every other caller waiting, so a restore can replace the file
     * (D-057). The next caller opens the file afresh. Writes queued on the old handle fail and are logged; the
     * restore restarts the app straight after.
     */
    fun <T> whileClosed(block: () -> T): T = synchronized(this) {
        database?.close()
        database = null
        actions = null
        block()
    }

    /** The private folder progress photos live in (D-041), for the fitness backup (D-057). */
    fun photoDir(context: Context): File = PhotoFiles.dir(context)

    /**
     * Imports the bundled library if this install has not got the shipped snapshot yet (D-017). Runs once
     * per process; a failure is logged and the next call tries again.
     */
    fun ensureLibrary(context: Context) {
        if (!importStarted.compareAndSet(false, true)) return
        val app = context.applicationContext
        scope.launch {
            try {
                repository(app).importLibraryIfNeeded {
                    app.assets.open(FreeExerciseDb.ASSET).bufferedReader().use { it.readText() }
                }
                libraryReadyState.value = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("FitnessGym", "Exercise library import failed", e)
                importStarted.set(false)
            }
        }
    }
}
