package com.noop.fork

import com.noop.data.WhoopRepository
import com.noop.data.WorkoutRow
import com.noop.ui.AppViewModel
import com.noop.ui.WorkoutEditing
import fitness.daylog.FinishedWorkout
import fitness.daylog.WorkoutActivityLog
import fitness.daylog.WorkoutOverlap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * FORK: finished gym workouts become the strap app's own workouts (docs/FORK_CHANGES.md, FC-009; D-039).
 *
 * Each one is saved as a manual "Strength" workout under the active strap through
 * [AppViewModel.saveManualWorkout], the path the strap app's own "add workout" form takes: it scores the
 * workout from the strap's heart rate straight away, refreshes the Workouts screen and, only when the user
 * turned that on in the strap app, writes it to Health Connect. The strap app's analysis pass scores it again
 * once later heart rate syncs. The workout then shows in Today's latest workouts and in Workouts, with its
 * strain and calories.
 *
 * A workout the strap app already has over most of the same time (a live workout started on the strap screen,
 * say) is left alone, so the session is not counted twice.
 */
internal class NoopWorkoutActivity(private val viewModel: AppViewModel) : WorkoutActivityLog {

    override suspend fun add(workout: FinishedWorkout) {
        val row = rowFor(viewModel.deviceId, workout) ?: return
        val nearby = withContext(Dispatchers.IO) { workoutsAround(viewModel.repo, viewModel.deviceId, row) }
        if (WorkoutOverlap.covered(row.startTs, row.endTs, nearby.map { it.startTs to it.endTs })) return
        viewModel.saveManualWorkout(row)
    }

    override suspend fun remove(workout: FinishedWorkout) {
        val row = rowFor(viewModel.deviceId, workout, nowSeconds = Long.MAX_VALUE) ?: return
        val stored = withContext(Dispatchers.IO) {
            viewModel.repo.workoutsUnion(viewModel.deviceId, row.startTs, row.startTs)
        }.firstOrNull { isCopyOf(it, row) } ?: return
        viewModel.deleteWorkout(stored)
    }

    companion object {
        /** The strap app's catalogue name for strength training (Health Connect's STRENGTH_TRAINING). */
        const val SPORT = "Strength"

        /**
         * The strap app's manual workout for [workout], built by its own validator: null for a span it would
         * not accept (under a minute, over a day, or ending after [nowSeconds]). The gym workout's name goes in
         * the notes.
         */
        fun rowFor(
            deviceId: String,
            workout: FinishedWorkout,
            nowSeconds: Long = System.currentTimeMillis() / 1000L,
        ): WorkoutRow? = WorkoutEditing.buildManualRowFromSpan(
            deviceId = deviceId,
            startSeconds = workout.startMs / 1000L,
            endSeconds = workout.endMs / 1000L,
            sport = SPORT,
            avgHr = null,
            energyKcal = null,
            nowSeconds = nowSeconds,
        )?.copy(notes = workout.name.trim().takeIf { it.isNotEmpty() })

        /** The copy [add] made: a manual workout of the same sport starting the same second. */
        fun isCopyOf(stored: WorkoutRow, row: WorkoutRow): Boolean =
            stored.source == "manual" && stored.startTs == row.startTs && stored.sport == row.sport

        /**
         * The strap app's workouts that could overlap [row], from every source Today's workout list reads: the
         * strap's (under the active id and the legacy one), Apple Health and Health Connect imports.
         */
        suspend fun workoutsAround(repo: WhoopRepository, deviceId: String, row: WorkoutRow): List<WorkoutRow> {
            val from = row.startTs - WorkoutEditing.MAX_MANUAL_SPAN_SECONDS
            val to = row.endTs
            return repo.workoutsUnion(deviceId, from, to) +
                repo.workouts("apple-health", from, to) +
                repo.workouts("health-connect", from, to)
        }
    }
}
