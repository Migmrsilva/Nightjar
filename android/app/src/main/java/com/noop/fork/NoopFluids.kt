package com.noop.fork

import android.content.Context
import com.noop.analytics.HydrationGoal
import com.noop.analytics.HydrationStore
import com.noop.data.WhoopRepository
import com.noop.ui.AppViewModel
import com.noop.ui.ProfileStore
import fitness.daylog.FluidDay
import fitness.daylog.FluidLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * FORK: the strap app's hydration log for the Meals tab (docs/FORK_CHANGES.md, FC-012; D-060).
 *
 * Reads and writes go through NOOP's own [HydrationStore], the store behind its Hydration screen and Today card,
 * so a glass logged on Meals is the same glass there. The day total is [HydrationStore.total] (hand-logged plus
 * any Health Connect import) and the goal is [HydrationGoal.dailyGoalMl] from the profile's sex and today's
 * effort, resolved as NOOP's Hydration screen resolves them. It re-reads whenever NOOP's store says a drink was
 * logged, edited or imported ([HydrationStore.mutationSeq]) and whenever today's effort changes.
 */
internal class NoopFluids(
    private val repo: WhoopRepository,
    private val sex: () -> String,
    effort: Flow<Double?>,
) : FluidLog {

    override val today: Flow<FluidDay> =
        combine(effort.distinctUntilChanged(), HydrationStore.mutationSeq) { strain, _ -> strain }
            .map { strain ->
                FluidDay(
                    drunkMl = HydrationStore.total(repo).roundToInt(),
                    goalMl = HydrationGoal.dailyGoalMl(sex(), strain),
                )
            }
            .flowOn(Dispatchers.IO)

    override suspend fun add(ml: Int) {
        withContext(Dispatchers.IO) { HydrationStore.log(repo, ml) }
    }

    override suspend fun remove(ml: Int) {
        withContext(Dispatchers.IO) { HydrationStore.remove(repo, ml) }
    }

    companion object {
        /** The log for the running app: AppViewModel's repository and today's row, the sex from [ProfileStore]. */
        fun of(viewModel: AppViewModel, context: Context): NoopFluids {
            val appContext = context.applicationContext
            return NoopFluids(
                repo = viewModel.repo,
                sex = { ProfileStore.from(appContext).sex },
                effort = viewModel.today.map { it?.strain },
            )
        }
    }
}
