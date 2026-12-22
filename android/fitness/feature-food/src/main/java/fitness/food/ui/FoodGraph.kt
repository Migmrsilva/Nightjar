package fitness.food.ui

import android.content.Context
import android.util.Log
import fitness.food.data.FoodDatabase
import fitness.food.data.FoodRepository
import fitness.food.usda.UsdaFoods
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The food screens' handle on the database. Reads are the repository's flows; every write goes through
 * [write], on an app-lifetime scope, one at a time and in the order the taps happened, as the gym does
 * (docs/DECISIONS.md, D-019).
 */
class FoodActions internal constructor(val repository: FoodRepository, scope: CoroutineScope) {
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (task in queue) {
                try {
                    task()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Food write failed", e)
                }
            }
        }
    }

    /** Queues a write. */
    fun write(block: suspend FoodRepository.() -> Unit) {
        queue.trySend { repository.block() }
    }

    /** Queues a write and hands its result to [then] on the main thread (to open a new row, say). */
    fun <T> writeThen(block: suspend FoodRepository.() -> T, then: (T) -> Unit) {
        queue.trySend {
            val result = repository.block()
            withContext(Dispatchers.Main) { then(result) }
        }
    }

    private companion object {
        const val TAG = "FitnessFood"
    }
}

/** Process-wide food objects: one database and one write queue. */
object FoodGraph {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var actions: FoodActions? = null

    private var database: FoodDatabase? = null

    fun actions(context: Context): FoodActions = actions ?: synchronized(this) {
        actions ?: FoodDatabase.open(context.applicationContext).let { db ->
            database = db
            FoodActions(FoodRepository(db), scope).also { actions = it }
        }
    }

    fun repository(context: Context): FoodRepository = actions(context).repository

    /** The open database, for the fitness backup's snapshot (D-057). */
    fun database(context: Context): FoodDatabase = synchronized(this) {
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

    private val everydayStarted = AtomicBoolean(false)

    /**
     * Imports the bundled everyday foods (USDA, D-036) in the background the first time the Meals tab opens,
     * and again after an app update that ships a new list. Search shows them as soon as the import commits.
     */
    fun ensureEverydayFoods(context: Context) {
        if (!everydayStarted.compareAndSet(false, true)) return
        val app = context.applicationContext
        scope.launch {
            try {
                repository(app).importEverydayFoodsIfNeeded {
                    app.assets.open(UsdaFoods.ASSET).bufferedReader().use { it.readText() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("FitnessFood", "Everyday food import failed", e)
                everydayStarted.set(false)
            }
        }
    }
}
