package com.noop.fork

import android.util.Log
import com.noop.NoopApplication
import com.noop.analytics.FitnessAgeEngine
import com.noop.analytics.UserProfile
import com.noop.analytics.VitalityEngine
import com.noop.data.DailyMetric
import com.noop.data.MetricSeriesRow
import com.noop.data.WhoopRepository
import com.noop.data.WorkoutRow
import com.noop.ingest.ActivityFileImporter
import com.noop.ingest.LiftingImporter
import com.noop.ui.ProfileStore
import com.noop.ui.WorkoutEditing
import com.noop.ui.aura.SessionKind
import com.noop.ui.aura.TrainingLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * FORK: body age and fitness age over six months, with training as an input (docs/DECISIONS.md, D-062;
 * docs/FORK_CHANGES.md, FC-014).
 *
 * NOOP's weekly ages read the last seven days and no workouts, so one quiet week adds years. An age is a slow
 * quantity, so here the same engines read [WINDOW_DAYS] whole days. Today is left out: its steps and Effort are still counting up.
 *
 * Training adds two terms to NOOP's body-age model, in the model's own unit (log hazard) and under its own overlap
 * correction. Each runs in a straight line between two published points and then stays flat, and its zero is half
 * of the published dose, so no training ages as much as the full dose rejuvenates:
 *  - cardio: 150 min a week of moderate-to-vigorous activity, relative risk 0.69 (Garcia et al. 2023, BJSM);
 *  - strength: 30 to 60 min a week, 10 to 20 % lower risk (Momma et al. 2022, BJSM); 15 % is used here. That review
 *    calls the effect of larger amounts unclear, so more than 30 min neither adds nor takes away.
 *
 * Fitness age asks how often the wearer exercises. NOOP takes every day with an Effort of 30 or more as exercise,
 * which on imported WHOOP strain is nearly every day, so here a day counts only
 * when it also holds a session. A wearer with no known session keeps NOOP's rule.
 *
 * Pure but for [weekly] and [load], which read the database.
 */
object LongAges {
    const val WINDOW_DAYS = 182

    /** Nights with a resting heart rate before the long window is used; until then NOOP's weekly number stands. */
    const val MIN_NIGHTS = 28
    private const val BACKFILL_WEEKS = 26

    /** The shorter window shown beside the long one, to tell where it is heading. */
    const val RECENT_DAYS = 28

    const val CARDIO = "cardio"
    const val STRENGTH = "strength"

    const val CARDIO_DOSE_MIN = 150.0
    const val STRENGTH_DOSE_MIN = 30.0
    private val CARDIO_LN = -ln(0.69)
    private val STRENGTH_LN = -ln(0.85)

    /** NOOP's own cut-off for a day that counts as active (IntelligenceEngine.fitnessAgeRows). */
    private const val ACTIVE_EFFORT = 30.0

    /** Shorter sessions are a walk to the shop, not exercise. */
    private const val MIN_SESSION_S = 600.0

    /** A week of training on average. [cardioMin] is what counted; [cardioTotalMin] is the clock time. */
    data class Training(val cardioMin: Double, val cardioTotalMin: Double, val strengthMin: Double)

    /** Everything the two ages rest on. [from] is the first day with data and [to] the last whole day read. */
    data class Window(
        val from: LocalDate,
        val to: LocalDate,
        val nights: Int,
        val inputs: VitalityEngine.Inputs,
        /** Null when no workout is known at all: then training is unmeasured, not zero. */
        val training: Training?,
        /** Days a week that count as exercise for fitness age, and their mean Effort. */
        val activeDaysPerWeek: Int,
        val activeEffort: Double,
    )

    /** NOOP's own terms, then the training ones. */
    fun contributions(w: Window): List<VitalityEngine.Contribution> =
        VitalityEngine.contributions(w.inputs) + trainingContributions(w.training)

    fun trainingContributions(t: Training?): List<VitalityEngine.Contribution> = if (t == null) emptyList() else listOf(
        VitalityEngine.Contribution(CARDIO, "Cardio", CARDIO_LN * (0.5 - (t.cardioMin / CARDIO_DOSE_MIN).coerceIn(0.0, 1.0))),
        VitalityEngine.Contribution(STRENGTH, "Strength training", STRENGTH_LN * (0.5 - (t.strengthMin / STRENGTH_DOSE_MIN).coerceIn(0.0, 1.0))),
    )

    /** Years per unit of log hazard: the engine's overlap correction (0.75) over its ageing rate (ln 2 per 8 years). */
    const val YEARS_PER_LN_HAZARD = 0.75 * 8.0 / 0.6931471805599453

    /** What the full dose of each is worth in years, always negative. */
    val BEST_CARDIO_YEARS = -0.5 * CARDIO_LN * YEARS_PER_LN_HAZARD
    val BEST_STRENGTH_YEARS = -0.5 * STRENGTH_LN * YEARS_PER_LN_HAZARD

    fun bodyAge(w: Window): Double? {
        val terms = contributions(w)
        if (VitalityEngine.contributions(w.inputs).size < VitalityEngine.minFactors) return null
        return (w.inputs.chronoAge + terms.sumOf { it.lnHazard } * YEARS_PER_LN_HAZARD)
            .coerceIn(VitalityEngine.minBodyAge, VitalityEngine.maxBodyAge)
    }

    /** NOOP's 0 to 100 score for the same number: 50 at the wearer's own age, 2.5 a year. */
    fun vitality(bodyAge: Double, chronoAge: Double): Double = (50.0 + (chronoAge - bodyAge) * 2.5).coerceIn(0.0, 100.0)

    fun fitnessAge(w: Window, sex: String): Double? {
        val rhr = w.inputs.restingHR ?: return null
        return FitnessAgeEngine.fitnessAge(
            w.inputs.chronoAge, sex, rhr,
            FitnessAgeEngine.physicalActivityIndexFromStrain(w.activeDaysPerWeek, w.activeEffort),
        )
    }

    /** The [length] days ending on [to]; null under [minNights] nights. [age] is the wearer's age on [to]. */
    fun window(
        days: List<DailyMetric>,
        workouts: List<WorkoutRow>,
        to: LocalDate,
        age: Double,
        maxHr: Double,
        zone: ZoneId,
        length: Int = WINDOW_DAYS,
        minNights: Int = MIN_NIGHTS,
    ): Window? {
        val from = to.minusDays(length - 1L)
        val fromKey = from.toString()
        val toKey = to.toString()
        val mine = days.filter { it.day in fromKey..toKey }
        val rhr = mine.mapNotNull { it.restingHr?.toDouble() }
        if (rhr.size < minNights) return null
        val nights = mine.mapNotNull { it.totalSleepMin }.map { it / 60.0 }.filter { it > 0 }
        val measured = mine.filter { it.strain != null }
        val trainedOn = workouts.filter { TrainingLog.seconds(it) >= MIN_SESSION_S }.mapTo(HashSet()) { TrainingLog.dayOf(it, zone).toString() }
        val active = measured.filter { it.strain!! >= ACTIVE_EFFORT && (trainedOn.isEmpty() || it.day in trainedOn) }.map { it.strain!! }
        return Window(
            from = LocalDate.parse(mine.minOf { it.day }),
            to = to,
            nights = rhr.size,
            inputs = VitalityEngine.Inputs(
                chronoAge = age,
                restingHR = median(rhr),
                sleepHours = nights.takeIf { it.isNotEmpty() }?.average(),
                sleepConsistency = VitalityEngine.sleepConsistency(nights),
                rmssd = median(mine.mapNotNull { it.avgHrv }),
                rmssdNorm = VitalityEngine.rmssdNorm(age),
                steps = mine.mapNotNull { it.steps?.toDouble() }.takeIf { it.isNotEmpty() }?.average(),
            ),
            training = training(workouts, from, to, maxHr, zone),
            activeDaysPerWeek = if (measured.isEmpty()) 0 else (active.size * 7.0 / measured.size).roundToInt(),
            activeEffort = active.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
        )
    }

    /**
     * Minutes a week from [from] to [to]. Lifting counts by its length. Everything else counts by what the heart
     * did: minutes at 60 to 80 % of the maximum once, above that twice, below it not at all. A window that starts
     * before the first known workout is averaged over the days since that workout, at least four weeks.
     */
    fun training(workouts: List<WorkoutRow>, from: LocalDate, to: LocalDate, maxHr: Double, zone: ZoneId): Training? {
        val first = workouts.minOfOrNull { TrainingLog.dayOf(it, zone) }?.takeIf { !it.isAfter(to) } ?: return null
        val start = if (first.isAfter(from)) first else from
        val weeks = (ChronoUnit.DAYS.between(start, to) + 1).coerceAtLeast(28) / 7.0
        val mine = workouts.filter { TrainingLog.dayOf(it, zone) in from..to }
        var cardio = 0.0
        var clock = 0.0
        var strength = 0.0
        mine.forEach { row ->
            val minutes = TrainingLog.seconds(row) / 60.0
            when (TrainingLog.kind(row.sport)) {
                SessionKind.WEIGHTS -> strength += minutes
                SessionKind.MIND -> Unit
                SessionKind.CARDIO -> {
                    clock += minutes
                    cardio += minutes * intensity(row, maxHr)
                }
            }
        }
        return Training(cardio / weeks, clock / weeks, strength / weeks)
    }

    /** How much of a session's clock time counts, 0 to 2: from its zones, else from its average heart rate. */
    fun intensity(row: WorkoutRow, maxHr: Double): Double {
        val zones = row.zonesJSON?.let { zoneShares(it) }
        if (zones != null) return (zones[1] + zones[2] + 2 * (zones[3] + zones[4])) / zones.sum()
        val share = (row.avgHr ?: return 0.0) / maxHr
        return if (share >= 0.8) 2.0 else if (share >= 0.6) 1.0 else 0.0
    }

    private fun zoneShares(json: String): List<Double>? = runCatching {
        val o = JSONObject(json)
        (1..5).map { o.optDouble("zone$it", 0.0).coerceAtLeast(0.0) }
    }.getOrNull()?.takeIf { it.sum() > 0 }

    /** The newest week's rows and up to [BACKFILL_WEEKS] earlier ones, so the chart is one method all along. */
    fun rows(days: List<DailyMetric>, workouts: List<WorkoutRow>, profile: UserProfile, deviceId: String, today: LocalDate, maxHr: Double, zone: ZoneId): List<MetricSeriesRow> {
        val newest = saturdayOnOrBefore(today)
        return (0L..BACKFILL_WEEKS.toLong()).flatMap { back ->
            val key = newest.minusWeeks(back)
            val to = minOf(key.plusDays(6), today.minusDays(1))
            val age = profile.age - back * 7 / 365.25
            val w = window(days, workouts, to, age, maxHr, zone) ?: return@flatMap emptyList()
            buildList {
                bodyAge(w)?.let {
                    add(MetricSeriesRow(deviceId, key.toString(), "body_age", it))
                    add(MetricSeriesRow(deviceId, key.toString(), "vitality", vitality(it, age)))
                }
                fitnessAge(w, profile.sex)?.let { add(MetricSeriesRow(deviceId, key.toString(), "fitness_age", it)) }
            }
        }
    }

    /** NOOP keys its weekly numbers to the week's Saturday. */
    fun saturdayOnOrBefore(day: LocalDate): LocalDate = day.minusDays(((day.dayOfWeek.value + 1) % 7).toLong())

    /** Every known session once, as the Workouts screen lists them. */
    suspend fun workouts(repo: WhoopRepository, deviceId: String, now: Long): List<WorkoutRow> {
        val all = repo.workoutsUnion(deviceId, 0L, now) + repo.workouts("apple-health", 0L, now) +
            repo.workouts("health-connect", 0L, now) + repo.detectedWorkoutsUnion(deviceId, 0L, now) +
            repo.workouts(ActivityFileImporter.SOURCE_ID, 0L, now) + repo.workouts(LiftingImporter.SOURCE_ID, 0L, now)
        return WorkoutEditing.dedupCrossSource(WorkoutEditing.filterDismissed(all, repo.dismissedDetectedUnion(deviceId)))
    }

    /**
     * The long ages to store instead of the seven-day ones, or nothing while the long ages are off, so NOOP's
     * own tests see NOOP's numbers. A failed read leaves NOOP's too.
     */
    suspend fun weekly(repo: WhoopRepository, profile: UserProfile, deviceId: String, today: String): List<MetricSeriesRow> {
        if (!enabled) return emptyList()
        return try {
            rows(
                repo.daysMerged(deviceId), workouts(repo, deviceId, System.currentTimeMillis() / 1000),
                profile, "$deviceId-noop", LocalDate.parse(today), maxHr(profile.age), ZoneId.systemDefault(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("LongAges", "Ages not refreshed; keeping the weekly ones", e)
            emptyList()
        }
    }

    /** [weekly], written. Outside a scoring pass there is no seven-day value to replace. */
    suspend fun store(repo: WhoopRepository, profile: UserProfile, deviceId: String, today: String) {
        val rows = weekly(repo, profile, deviceId, today)
        try {
            if (rows.isNotEmpty()) repo.upsertMetricSeries(rows)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("LongAges", "Ages not stored; the next scoring pass tries again", e)
        }
    }

    /** [stored] with every value that [long] also has taken from [long], so a seven-day age is never written first. */
    fun over(stored: List<MetricSeriesRow>, long: List<MetricSeriesRow>): List<MetricSeriesRow> {
        if (long.isEmpty()) return stored
        val byKey = long.associateBy { it.day to it.key }
        return stored.map { byKey[it.day to it.key] ?: it }
    }

    /** What the pages explain the stored number with: the six months, and the last four weeks beside them. */
    data class Reading(val long: Window, val recent: Window?)

    suspend fun load(repo: WhoopRepository, deviceId: String, age: Double, today: LocalDate, zone: ZoneId): Reading? {
        if (!enabled) return null
        val days = repo.daysMerged(deviceId)
        val sessions = workouts(repo, deviceId, System.currentTimeMillis() / 1000)
        val to = today.minusDays(1)
        val maxHr = maxHr(age)
        val long = window(days, sessions, to, age, maxHr, zone) ?: return null
        return Reading(long, window(days, sessions, to, age, maxHr, zone, length = RECENT_DAYS, minNights = RECENT_DAYS / 2))
    }

    /** Off until [install], so NOOP's own tests see NOOP's ages. */
    @Volatile
    var enabled = false
        private set

    /** The wearer's maximum heart rate from the profile. */
    @Volatile
    private var profileMaxHr: (() -> Int)? = null

    /** Turn the long ages on, and store them once: a pass is skipped while no new strap data arrives (FC-014). */
    fun install(app: NoopApplication) {
        val profile = ProfileStore.from(app)
        profileMaxHr = { profile.hrMax }
        enabled = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            store(app.repository, profile.toUserProfile(), app.activeDeviceId, LocalDate.now().toString())
        }
    }

    /** That, or the age-predicted one NOOP uses when nothing is set (Tanaka 2001). */
    private fun maxHr(age: Double): Double = profileMaxHr?.invoke()?.toDouble() ?: (208.0 - 0.7 * age)

    private fun median(xs: List<Double>): Double? {
        if (xs.isEmpty()) return null
        val s = xs.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }
}
