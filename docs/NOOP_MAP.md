# NOOP map (Android)

What the fitness fork needs to know about NOOP's Android app before touching it: modules, storage,
strap sync, where the scores come from, navigation and theming. Written in Phase 0 against upstream
`ryanbr/noop` at `2a1de760` (2026-10-26, `versionName` 12.1.0). Line numbers are as of that commit
and drift with every upstream merge; the symbol names are the stable reference.

Paths below are relative to `android/app/src/main/java/com/noop/` unless they start with `android/`.

## 1. Build

| Item | Value | Where |
|---|---|---|
| Modules | One: `:app` (`com.android.application`) | `android/settings.gradle.kts` |
| Toolchain | AGP 8.5.2, Kotlin 1.9.24, KSP 1.9.24-1.0.20, Gradle 8.7 (wrapper) | `android/build.gradle.kts`, `android/gradle/wrapper/` |
| SDK levels | compileSdk 35, targetSdk 34, minSdk 26 | `android/app/build.gradle.kts` |
| Java target | 17 (source, target, jvmTarget) | same |
| Compose | BOM 2024.06.00, compiler extension 1.5.14, Material 3 | same |
| Persistence | Room 2.6.1 | same |
| Background | WorkManager `work-runtime-ktx` 2.9.0 | same |
| Navigation | `navigation-compose` 2.7.7 | same |
| Flavors | `full` (`com.noop.whoop`) and `demo` (`.demo`, 120 days of synthetic data) | same |
| Debug id | `com.noop.whoop.debug` (debug suffix), signed with the committed `fork-debug.keystore` | same |
| Release | Unminified by design; refuses to build without `keystore.properties` unless `-PstagingRelease` | same |
| Supply chain | Checksum verification of every artifact (`verify-metadata` on), and every `:app` configuration locked | `android/gradle/verification-metadata.xml`, `android/app/gradle.lockfile` |

Build and test commands (JDK: Android Studio's bundled JBR):

```powershell
.\gradlew.bat assembleFullDebug
.\gradlew.bat :app:testFullDebugUnitTest
```

A clean `assembleFullDebug` of unchanged NOOP took 4 min 24 s on the dev machine and produced a
31.7 MB APK.

## 2. Packages in `com.noop`

| Package | Files | Holds |
|---|---|---|
| `ble` | 51 | `WhoopBleClient` (GATT, live HR, history offload), `WhoopConnectionService` (foreground service), `SourceCoordinator` (multi-device), `BackfillPolicy` |
| `protocol` | 36 | Frame decode, CRC, historical stream reassembly (Kotlin twin of the Swift `WhoopProtocol`) |
| `data` | 30 | Room DB (`WhoopDatabase`, `WhoopDao`, `Entities`), `WhoopRepository`, `DeviceRegistry`, backups, lift-log entities |
| `analytics` | 131 | All scoring: HRV, recovery, strain, sleep staging, baselines, readiness, insights engines |
| `ingest` | 23 | Importers (WHOOP CSV, Apple Health, Health Connect, Hevy/Liftosaur, nutrition CSV, activity files) and the Health Connect writer |
| `ui` | 162 | Every Compose screen, `AppRoot` (navigation), `AppViewModel`, `Theme` (design system), `MainActivity` |
| `ai` | 4 | Optional AI Coach: `AiCoach`, `AiProvider` (enum of OpenAI/Anthropic/Gemini/custom), `AiKeyStore` |
| `notif`, `alarm` | 12, 7 | Notifiers, smart alarm, wind-down |
| `widget` | 19 | Glance home-screen widgets |
| `push` | 16 | Default-off one-way push to a self-hosted endpoint |
| `oura`, `polar` | 19, 3 | Experimental non-WHOOP devices |
| `testcentre`, `location`, `update` | 18, 2, 2 | Diagnostics, route GPS, release check |
| root | 2 | `NoopApplication` (composition root), `CrashCapture` |

There is no `collect` package on Android; the Swift "Collect" layer is `ble/Backfiller.kt` plus
`data/StreamPersistence.kt`.

## 3. Storage

### Database

- Room database `WhoopDatabase` (`data/WhoopDatabase.kt`), file `noop_whoop.db`, schema version 42,
  singleton `WhoopDatabase.get(context)`. Migrations must stay in parity with the Swift GRDB schema
  (`SchemaOracleTest`), which is why the fork keeps its own `fitness.db` (spec, Architecture).
- Entities: raw streams (`HrSample`, `RrInterval`, `Spo2Sample`, `SkinTempSample`, `RespSample`,
  `GravitySample`, `StepSample`, ...), per-day caches (`DailyMetric`, `SleepSession`,
  `MetricSeriesRow`, `ScoreInputProvenanceRow`), user records (`JournalEntry`, `WorkoutRow`,
  `LabMarkerRow`, `CoachMessageRow`), the device registry (`PairedDeviceRow`, `DayOwnershipRow`),
  and the five lift-log tables (section 9).

### Daily metrics (`dailyMetric`, entity `DailyMetric`, `data/Entities.kt`)

Primary key `(deviceId, day)`. `day` is `yyyy-MM-dd`, the device's local calendar day. Sleep and
recovery belong to the day the night ENDS on; strain covers midnight to midnight.

| Column | Type | Unit / scale | Fork use |
|---|---|---|---|
| `recovery` | Double? | 0 to 100 ("Charge") | `DailyMetrics.recovery` as is |
| `avgHrv` | Double? | RMSSD, ms (whole-night mean; deep-sleep-only if the user turned that on) | `hrvRmssdMs` as is |
| `restingHr` | Int? | bpm | `restingHr` as is |
| `totalSleepMin` | Double? | minutes asleep, main night | `sleepDurationMin` as is |
| `efficiency` | Double? | **fraction 0 to 1** (one importer, `WearableExportImporter`, writes 0 to 100) | `sleepEfficiencyPct` = × 100 |
| `strain` | Double? | **0 to 100 "Effort"** (`StrainScorer.maxStrain = 100.0`; WHOOP's 0 to 21 maps linearly, `whoopMaxStrain = 21.0`) | `strain` = × 21 / 100 |
| `deepMin`, `remMin` | Double? | minutes | `deepSleepMin`, `remSleepMin` as is (negative dropped) |
| `respRateBpm` | Double? | breaths a minute, sleep mean | `respRateBpm` as is, dropped outside 4 to 40 |
| `skinTempDevC` | Double? | C from the strap's own baseline | `skinTempDevC` as is, dropped beyond +-5 |
| `spo2Pct` | Double? | percent, sleep mean | `spo2Pct` as is, dropped under 70 |
| `steps` | Int? | count | `steps` as is (negative dropped) |
| `lightMin`, `disturbances`, `skinTempC`, `avgSdnn` | | minutes, count, C, ms | not read yet |
| `activeKcalEst`, `exerciseCount` | | | not read yet |
| `sleepHrOnly` | Boolean? | night staged from HR alone; RHR and HRV left null on purpose | explains a null HRV |

Rows from strap scores written before NOOP 2.6.0 may still be on 0 to 21 until NOOP's one-time
Effort rescore (`IntelligenceEngine.runEffortRescoreIfNeeded`) has run. On a fresh install this does
not apply.

### Sources and merging

There is no source column. Sources are told apart by `deviceId`:

| `deviceId` | Written by |
|---|---|
| `my-whoop` (or the active strap id) | WHOOP CSV import, Health Connect daily rows |
| `<strapId>-noop`, e.g. `my-whoop-noop` | On-device scoring (`IntelligenceEngine`) |
| `apple-health`, `health-connect`, `activity-file` | Other imports |

`WhoopRepository.daysMerged(deviceId)` merges per day and per field: imported values win, on-device
scores fill gaps, and the active strap id wins over the legacy `my-whoop` within each bucket. This
is what the Today screen reads (as `recentDaysMergedFlow`), and what the fork's adapter reads.

Other reads: `dailyMetrics(deviceId, from, to)` (one source, not merged), `recentDaysMergedFlow`
(Flow, capped at 800 days per source), `resolvedSeries(key, ...)` (per-metric source resolution),
`sleepSessionsMerged(...)`. There is no merged read for a single date range; `daysMerged` loads the
full history (a few thousand rows at most).

### Sleep sessions (`sleepSession`, entity `SleepSession`)

Primary key `(deviceId, startTs)`, unix seconds. Has `efficiency` (fraction), `restingHr`, `avgHrv`,
`stagesJSON`, and `startTsAdjusted` for user edits. No asleep-minutes column: use
`DailyMetric.totalSleepMin`. A session belongs to the local day its `endTs` falls on.

### Active device

`NoopApplication.activeDeviceId` (first read blocks on a registry query; falls back to `my-whoop`).
Workers should call the suspend `deviceRegistry.activeDeviceId()` instead. `AppViewModel.deviceId`
uses the same value.

## 4. Where the scores are computed

All under `analytics/`. Per-day math is `AnalyticsEngine.analyzeDay(day, ...)`; the orchestrator is
`IntelligenceEngine.analyzeRecent(repo, profile, maxDays = 21, importedDeviceId, ...)`.

| Metric | Computed in | Notes |
|---|---|---|
| HRV (RMSSD, SDNN) | `HrvAnalyzer` | Task Force 1996, ectopic filtering |
| Recovery | `RecoveryScorer.recovery(hrv, rhr, resp, hrvBaseline, ...)` | Null until the HRV baseline exists (about 4 nights). An imported WHOOP recovery wins over the computed one. |
| Strain (Effort) | `StrainScorer.strain(hr, maxHR, restingHR, ...)` | 0 to 100. Today's live value is `StrainScorer.effectiveEffort(live, stored)`. |
| Sleep | `SleepStager.detectSleep`, `SleepStager.stageSession` / `SleepStagerV2` | Aggregated into `DailyMetric` by `analyzeDay` |
| Baselines, readiness | `Baselines`, `ReadinessEngine`, `HRVReadiness`, `TrainingLoadEngine` | |

Write path: `IntelligenceEngine` → `IntelligencePersistence.persistComputedWindow` →
`WhoopRepository.replaceComputedScoreWindow` → `@Transaction WhoopDao.replaceComputedScoreWindow`
(deletes the window, then upserts). Sleep sessions go through `upsertSleepSessions`.

## 5. Strap sync flow

1. Triggers (`ble/BackfillPolicy.kt`, `BackfillTrigger`): periodic 900 s timer, connect, app
   foreground, manual `syncNow()`, strap-initiated, auto-continue. All go through
   `WhoopBleClient.requestSync(trigger)` → `beginBackfill()`.
2. Each committed history chunk calls `onBackfillChunkCommitted` → `schedulePostBackfillAnalysis()`:
   a 1.5 s debounce (`POST_BACKFILL_ANALYZE_DELAY_MS`), then `IntelligenceEngine.analyzeRecent` on the
   BLE client's IO scope. Chunks landing mid-pass queue one rerun. Skipped when the analysis
   fingerprint is unchanged.
3. `exitBackfilling(reason)` calls the constructor's `successfulOffloadSink` when
   `shouldNotifySuccessfulOffload(reason, bankedRows)`: `HISTORY_COMPLETE`, or a timeout after rows
   were banked. Not on user abort or disconnect. It runs on the BLE thread, so a sink may only
   enqueue work. NOOP wires it to `SelfHostedPushScheduler` in `NoopApplication`.
4. **Scoring is usually still running when the sink fires.** Reliable "scores changed" signals:
   - Room flows `recentDaysMergedFlow` / `daysMergedFlow` re-emit after every scoring transaction
     (NOOP's own morning recap and strain alerts use this).
   - `LiveState.analyzingHistory` on `ble.state` goes true and then false around the post-offload
     pass (also false after a skipped or failed pass).
5. Backstop: `AppViewModel` runs `analyzeRecent` at launch and every 30 min while the UI is alive
   (`ANALYZE_INTERVAL_MS`; some comments still say 15 min), fingerprint-gated, and on every resume.
6. `WhoopConnectionService` only keeps the process alive with a foreground notification; it starts no
   syncs itself.

Consequence for the fork (spec, integration point 4): the daily insights job cannot run off the
offload sink alone, because scores are not final yet. Since Phase 4 a fork file observes
`recentDaysMergedFlow` (a public repository method, so no edit in NOOP's sync path) and runs the job 3
minutes after today's recovery is scored (D-037). The 07:00 run with hourly retries until noon (D-028)
stays as the fallback.

## 6. Background work and notifications

| Worker | Unique name | Schedule |
|---|---|---|
| `SelfHostedPushWorker` | `self-hosted-health-push` | one-time, after a successful offload |
| `StaleBatteryWorker` | `noop.staleBattery` | periodic 30 min |
| `StressWidgetRefreshWorker` | `noop.stressWidgetRefresh` | periodic 15 min, only with a widget placed |
| `BackupSyncWorker` | `noop_backup_sync_daily` | daily at a set time |
| `CoachBriefWorker` | `noop_coach_brief_daily` | daily at a set time |
| `DebugExportWorker` | `noop_debug_export_daily` | daily |

`CoachBriefScheduler.delayToNextOccurrenceMs(minuteOfDay)` computes a daily initial delay. WorkManager
uses its default initializer. A rest timer must not use WorkManager (15-minute floor, inexact). The fork adds
`FitnessInsightsWorker` (`fitness.insights.daily`, daily at about 07:00; FC-006).

Notification channels: `noop_strap_connection`, `noop_illness_watch`, `noop_inactivity`,
`noop_smart_alarm`, `noop_battery_alert`, `noop_scheduled_reports`, `noop_coach_brief`,
`noop_wind_down`. Notification ids run 4201 to 4214 and 4307 to 4311; id 4213 is used twice upstream.
The fork uses ids from 4500 up. `POST_NOTIFICATIONS`, `VIBRATE` and `USE_EXACT_ALARM` are declared.

## 7. Navigation

- `MainActivity` → `NoopTheme { NoopRoot() }` → one `AppViewModel` → `AppRoot(viewModel)`.
- `internal enum class Destination(route, @StringRes titleRes, icon)` in `ui/AppRoot.kt` lists every
  route. A single `NavHost` in `AppRoot` maps each route to a screen; start destination Today.
- Bottom bar: fixed lists `barLeadingTabs` (Today, Trends) and `barTrailingTabs` (Sleep, Coach), plus
  More. `BottomBarTabsTest` asserts the bar is exactly those four, so a new bar tab breaks an upstream
  test.
- More page: `drawerGroups` (Insights, Body, Data, App). Group `header` strings are persisted keys;
  never rename them. `MoreNavigationContractTest` pins the exact `MoreScreen` / `MoreRow` wiring text.
- Other doors: the quick-actions sheet behind Today's "+" (`quickActions`), and Settings sub-links.
- **Name collisions with the spec:** route `insights` and the label "Insights" already exist (NOOP's
  journal screen), as do `insights_hub`, `intelligence` and `workouts` ("Start workout"). The fork's
  destinations need distinct routes, and labels that do not read as duplicates (open for Phase 1).
- UI strings in `:app` go through `strings.xml` in 10 languages and an i18n CI gate
  (`Tools/i18n_audit.py`). Fork strings live in the fork modules' own resources.

## 8. Theming and design system

- `NoopTheme` (`ui/Theme.kt`) sets the active token set and builds a Material 3 scheme from it:
  primary = `Palette.accent`, background = `surfaceBase`, surface = `surfaceRaised`,
  onSurface = `textPrimary`, onSurfaceVariant = `textSecondary`, outline = `hairline`,
  error = `statusCritical`. Typography and shapes are bridged too.
- Tokens: `Palette` (colours, light/dark aware), `Metrics` (spacing, radii, sizes), `NoopType`
  (type scale), `Motion`. NOOP's rule: UI uses only these, no hardcoded colours or spacing.
- Components: `ScreenScaffold`, `LazyScreenScaffold`, `NoopCard`, `StatTile`, `InsightCard`,
  `SectionHeader`, `StatePill`, `SegmentedPillControl`, `StepperField` (`ui/Components.kt`),
  `NoopButton` (`ui/NoopButton.kt`). `StrandComponents.kt` and the settings rows are `internal`.
- **Fork constraint:** all of this lives in `:app`, which library modules cannot import. Fork screens
  draw with `MaterialTheme` (which `NoopTheme` maps onto `Palette`), and the app-side host wraps them
  in `ScreenScaffold`. `Metrics` spacing is not bridged (docs/DECISIONS.md, D-009).

## 9. Existing NOOP features that overlap the spec

| NOOP feature | What it does today | Overlaps |
|---|---|---|
| Lift-log tables (`data/LiftEntities.kt`): `liftExercise`, `liftProgram`, `liftProgramItem`, `liftSession`, `liftSet` | Schema only on Android: no DAO, no screens (deliberate; upstream invites an Android contributor). Swift/iOS ships the screens. `liftSession` pairs 1:1 with a `workout` row. Weights in kg, RPE 1 to 10 per set, warm-up flag. Field order is a schema contract. | Gym module, Phase 1 |
| `data/LiftMuscle.kt` | Closed 20-token muscle vocabulary, a stored-data contract | Exercise library |
| `analytics/LiftMetrics.kt` | Pure set metrics: volume load, session load (sRPE × duration), estimated 1RM, per-muscle counts | Progression, body tracking |
| `ingest/LiftingImporter.kt` | Hevy CSV and Liftosaur JSON into `WorkoutRow` (`sourceId = "lifting"`), shown in Workouts | Lyfta import |
| `ingest/NutritionCsvImporter.kt` | MyFitnessPal / Cronometer / NOOP CSV into `metricSeries` (`nutrition-csv`: `calories_in`, `protein_g`, `carbs_g`, `fat_g`, `weight`) | Food totals in insights |
| `ingest/HealthConnectWriter.kt` | Opt-in write of nightly metrics and **exercise sessions** to Health Connect | Phase 7 (risk of duplicate sessions). Since Phase 5 each finished gym workout is saved as a manual "Strength" workout through `AppViewModel.saveManualWorkout`, which also runs this opt-in writeback (D-039). |
| `ui/HealthConnectWeightSync.kt`, `ProfileStore.weightKg` | Reads Health Connect weight into the profile. No weight table. | Body tracking: the fork keeps its own daily weigh-ins in the gym database (D-040) and leaves the profile weight alone. |
| `ai/AiCoach.kt`, `ai/AiProvider.kt` | Bring-your-own-key coach (OpenAI, Anthropic, Gemini, custom/Ollama), daily brief. The fork adds Gemma on the phone, without a key (FC-015) | `:core-ai`, Phase 6. Same simple name `AiProvider`, different package. Not reused: it lives in `:app`, which a library module cannot depend on (D-007), and its key store (`AiKeyStore`, Jetpack Security) is separate, so a Claude key is entered once for the Coach and once for the fitness AI (D-045). Its custom-URL guard is the model for the fork's local-server guard. |
| `ui/InsightsScreen.kt`, `IntelligenceScreen.kt`, `analytics/DoseResponseEngine.kt`, `EffectRanker.kt`, `ActivityCostEngine.kt` | NOOP's own behaviour insights and correlations (not yet mapped in detail) | Insights module, Phase 4 |
| `analytics/HydrationStore.kt` | A per-day log in `metricSeries` with a change-counter flow | A template, if food ever writes into NOOP |

## 10. Composition root and dependency injection

No DI framework. `NoopApplication` holds process-wide lazies: `repository` (`WhoopRepository`),
`deviceRegistry`, `activeDeviceId`, `ble` (`WhoopBleClient`), `sourceCoordinator`. Screens and workers
reach them with `(context.applicationContext as NoopApplication)`. `AppViewModel` is created once in
`NoopRoot` and passed to every screen.

## 11. Where the fork plugs in

See `docs/FORK_CHANGES.md` for every edit to a NOOP file and every new file inside `:app`.
