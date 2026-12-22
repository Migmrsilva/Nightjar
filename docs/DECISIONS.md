# Fitness fork: decisions log

Every non-obvious choice in the fitness fork, and every place NOOP's code contradicts the build
spec. Newest entries at the bottom of each phase. The spec is a build plan that is not in this
repository; the entries say what it asked for where that matters.

Numbers can skip: D-058 (scores fitted to one wearer's own WHOOP history) is personal and not part of the
public version.

## Phase 0

### D-001 Upstream is `ryanbr/noop`, not `NoopApp/noop` (spec conflict)

- **Found:** `github.com/NoopApp/noop` returns 404. The `NoopApp` account still exists with 0 public
  repos. NOOP's own README calls `github.com/ryanbr/noop` "the canonical home" after the project was
  deplatformed, and asks mirrors to point people back there.
- **Decision:** the `upstream` remote is `https://github.com/ryanbr/noop.git`. Its default branch is
  `main`, not `master`, so the two-weekly merge is `git merge upstream/main`.
- **Baseline:** upstream `main` at `2a1de760` (2026-10-26), latest tag `v12.0.0`, Android
  `versionName` 12.1.0 (`versionCode` 558).

### D-002 Local layout and branch

- The fork's work happens on a branch of its own, `fitness`. The public repository carries that work as one
  commit on top of NOOP's history.

### D-003 NOOP's Android store is Room, not raw SQLite (spec wording)

- The spec says "NOOP's SQLite". On Android, NOOP persists through Room (`WhoopDatabase`). The macOS
  and iOS apps use GRDB over SQLite. The spec's intent (keep fitness data in a separate database so
  upstream schema changes cannot break it) is unchanged: new features get their own Room database,
  `fitness.db`.

### D-004 Build toolchain

- Gradle runs on Android Studio's bundled JBR 21.
  NOOP pins `sourceCompatibility`/`jvmTarget` to 17, which JDK 21 compiles for, so no separate JDK 17
  install is needed.
- Builds use `ANDROID_HOME` from the environment rather than a `local.properties` file.

### D-005 Every new external dependency touches two NOOP security files

- NOOP enforces checksum verification (`android/gradle/verification-metadata.xml`, `verify-metadata`
  on) and locks every configuration of `:app` (`android/app/gradle.lockfile`).
- New modules may reuse any artifact `:app` already resolves at the same version with no change
  (D-008 shows how).
- The `com.android.library` and Kotlin plugins need no new checksums: both ship inside the AGP and
  Kotlin Gradle plugin jars NOOP already loads, so modules apply them without a version.
- Any NEW external artifact (for example a barcode scanner in Phase 3, LiteRT-LM in Phase 6) needs
  both files regenerated (`--write-verification-metadata sha256`, `--write-locks`). That weakens
  nothing if the diff is reviewed, but it edits a supply-chain control outside the spec's integration
  points: each one is reviewed on its own first and logged in `FORK_CHANGES.md`.

### D-006 WHOOP 5.0 data is partial in NOOP today (risk, no code change)

- NOOP's README and changelog state that WHOOP 4.0 is the supported path. On a 5.0/MG, live heart
  rate works, while sleep detection is experimental, sleep stages are approximate, and overnight HRV
  is incomplete unless enough R-R intervals are captured.
- Consequence for this fork: on a phone with a WHOOP 5.0, `RecoverySource` may return null
  or partial metrics on many days. Every rule that reads it already has a "no strap data" branch
  (plan as written), so nothing blocks. Insights that need recovery or HRV may stay hidden for longer.
- Importing the WHOOP data export backfills recovery, HRV, sleep and strain
  for every past day, and NOOP prefers imported values over its own per day.

### D-007 The NOOP read sits in `:app`, not in `:bridge-noop` (spec conflict)

- **Found:** NOOP is a single application module. Gradle does not let a library module depend on an
  application module, so `:bridge-noop` cannot see `WhoopRepository`. The spec wants the adapter to
  read "through its own repository classes where Phase 0 finds them, raw SQL only as a fallback",
  and also wants "all new code in new Gradle modules". Both cannot hold.
- **Options weighed:**
  - Raw SQL from `:bridge-noop` against `noop_whoop.db`: keeps all code in fork modules, but breaks
    silently at runtime when upstream changes the schema, and bypasses NOOP's source merging (imported
    vs computed rows, section 3 of `NOOP_MAP.md`), so it could show different numbers from Today.
  - One small file in `:app` calling `WhoopRepository.daysMerged`: typed, so an upstream API change
    breaks the build loudly; reads the same merged rows Today shows.
- **Decision:** the second. `RecoverySource` and `DailyMetrics` live in `:core-daylog`; the adapter
  (`NoopRecoverySource`), the unit conversion (`NoopMetricsMapper`) and `FakeRecoverySource` live in
  `:bridge-noop`, pure Kotlin and unit tested; the only code touching NOOP types is
  `com.noop.fork.NoopRecoveryReader` in `:app`, which copies six fields into a `NoopDayRow`. Logged as
  FC-004. Any later app-side glue also goes in package `com.noop.fork`, a new-files-only package that
  upstream never touches, so merges cannot conflict there.
- **Units at the boundary:** NOOP stores strain as 0 to 100 "Effort" and sleep efficiency as a 0 to 1
  fraction. `NoopMetricsMapper` converts to the spec's 0 to 21 strain and 0 to 100 percent.
- **Day key:** `RecoverySource.dailyMetrics(date)` uses the calendar date. NOOP keys sleep and
  recovery to the day the night ends, so today's call returns last night. NOOP's Today screen rolls
  its "logical day" over at 04:00; the fork does not, so between midnight and 04:00 "today" may have
  no row yet.

### D-008 Fitness Compose modules pin `:app`'s AndroidX versions

- **Found:** an Android library module that pulls Compose resolves older AndroidX versions than `:app`
  (activity 1.7.0, core 1.12.0, lifecycle 2.6.1 and 15 more). NOOP's verification metadata has no
  checksums for those, so the build fails. `:app` avoids them only because it declares newer versions
  directly.
- **Rejected:** regenerating `verification-metadata.xml`, which is a security control, and turning
  verification off or lenient.
- **Decision:** `android/fitness/app-aligned-versions.gradle.kts`, applied by every fitness Compose
  module, declares `:app`'s own direct AndroidX pins and constrains three transitive versions to the
  values in `:app`'s lockfile. The modules then resolve exactly what `:app` already resolves, verifies
  and locks. Nothing new reaches the APK, and neither security file changes.
- **Upkeep:** after each upstream merge, compare those versions with `android/app/build.gradle.kts`.
  A verification failure naming an older AndroidX version means the list fell behind.
- **Phase 1 addition:** `navigation-compose` 2.7.7 in `:feature-gym` asks for older Compose runtime and
  collection-ktx metadata. `:app` never fetches those because its lockfile pins the newer versions
  before resolution starts, so three more constraints copy those pins from `android/app/gradle.lockfile`.
  The cause was found from the plain dependency tree, without relaxing verification.

### D-009 Fitness screens use MaterialTheme inside NOOP's ScreenScaffold

- NOOP's design-system rule is "only `Palette` / `Metrics` / `NoopType`", but those objects live in
  `:app`, which fitness modules cannot import.
- `NoopTheme` maps `Palette` onto `MaterialTheme.colorScheme` (and typography, shapes). Fitness
  composables therefore draw only with `MaterialTheme` colours and type, and the app-side host
  (`com.noop.fork.FitnessRoutes`) wraps each in NOOP's own `ScreenScaffold`.
- Gap: `Metrics` spacing is not bridged. The Phase 0 debug screen hardcodes two spacings. Open for
  Phase 1: either pass a small spacing object in from the app host, or mirror the few values the gym
  screens need in a fork UI-tokens file. (Closed by D-016. Screens with long lists draw their own frame
  instead of `ScreenScaffold`: D-019.)

### D-010 Module layout and package names

- Modules live in `android/fitness/<module>/`, mapped in `settings.gradle.kts`, so fork code is one
  folder away from NOOP's tree.
- Packages use a neutral `fitness.*` root (`fitness.daylog`, `fitness.bridge`, `fitness.gym`,
  `fitness.food`, `fitness.insights`, `fitness.ai`), independent of the app name and package id
  that are still open questions. All six modules are Android libraries so Room and Compose are
  available where needed; rules, progression and statistics classes stay free of Android types.

### D-011 Phase 0 debug screen placement

- "Fitness: strap data" is a destination in NOOP's More page, "App" group, next to Test Centre. It
  shows today's and yesterday's `DailyMetrics` read through `RecoverySource`, with a "Read again"
  button.
- The Train, Food and Insights destinations are not added yet: they arrive with their phases. NOOP
  already uses route `insights` and the label "Insights" (its journal), plus "Workouts", so the fork's
  routes will be `fitness_train`, `fitness_food` and `fitness_insights`. Labels are open for Phase 1.
- New bar tabs would break NOOP's `BottomBarTabsTest`, which pins the bar to Today, Trends, Sleep,
  Coach. The fork's destinations therefore start in the More page. Promoting Train to the bar later
  means editing that test too, which needs its own decision.

### D-012 Line endings: NOOP's tests assume LF (local environment)

- **Found:** Git for Windows checks files out with CRLF (`core.autocrlf=true` system-wide) and NOOP has
  no `.gitattributes`. Of NOOP's 6,752 JVM unit tests, 8 fail on Windows: source-text audits
  that search for code anchors (`GlowRingFlatArcTest`), the committed Room schema comparison
  (`WhoopDatabaseUpgradeTest.currentGeneratedSchemaIsCommitted`: `\n` expected, `\r` found), and
  file-lock behaviour that differs on Windows (`StrapLogArchiveTest`, the upgrade test's temp zip).
  The same 8 fail on an untouched upstream checkout, so the fork did not cause them.
- **Decision:** the fork repo sets `core.autocrlf=false` locally and checks out with LF, matching
  NOOP's Linux CI. That fixed the 3 `GlowRingFlatArcTest` failures.
- **Local baseline (Windows, after LF):** 6,752 tests, 6,747 pass, 6 skipped, 5 fail. All 5 are
  Windows file semantics, not code: `WhoopDatabaseUpgradeTest` (2: a temp zip cannot be deleted while
  open) and `StrapLogArchiveTest` (3: simulates locked storage with permissions Windows ignores).
  A phase may not add to this list. The authoritative run is NOOP's Linux CI, if the fork ever runs it.
- After a wholesale file change (like this re-checkout), NOOP's Room schema snapshot task can report a
  missing `roomSchemaOracle` directory; rebuild with `--no-build-cache --rerun-tasks`, as NOOP's
  `AGENTS.md` says.

### D-013 Notification ids

- NOOP uses ids 4201 to 4214 and 4307 to 4311 (and 4213 twice). Fitness notifications use 4500 and up,
  and channels prefixed `fitness_`.

### D-014 NOOP already has a lift-log schema (open, decide before Phase 1)

- NOOP's Room DB already contains `liftExercise`, `liftProgram`, `liftProgramItem`, `liftSession` and
  `liftSet` (schema only on Android, screens on iOS), plus `LiftMetrics` (volume, sRPE load, e1RM) and
  a Hevy/Liftosaur importer. Upstream says it wants an Android contributor to build those screens.
- The spec puts gym data in the fork's own `fitness.db`. That stays the default: it keeps the fork
  independent of NOOP's parity-locked schema.
- Cost of the default: gym sessions will not appear in NOOP's Workouts, its `.noopbak` backups, or its
  iOS twin, and if upstream ships an Android lift log later there are two. A possible bridge (writing a
  `WorkoutRow` for each finished session so NOOP's strain and Workouts see it) is a Phase 1 decision.

### D-015 How Phase 0's "debug screen shows today's recovery" was checked without the strap

- **Blocked:** the strap is not paired yet, and NOOP opens with a terms gate
  in which the user personally attests to owning the strap and accepting the risk. Those statements are the user's
  to make, so the gate was not ticked on the user's behalf, even on an emulator.
- **Done instead:** `NoopRecoveryReaderTest` (Robolectric, `:app`) builds NOOP's real Room database in
  memory, seeds it with NOOP's own `DemoSeeder` (120 days ending today, under `my-whoop`), and reads
  through the same `NoopRecoveryReader.readDay` the app wires into `RecoverySource`. It checks today's
  values against the stored row with the unit conversions applied, every demo day for the spec ranges,
  a phone-scored night (`my-whoop-noop`, efficiency stored as a 0 to 1 fraction), that imported rows
  win over the phone's own score as on Today, and that a missing day is null.
- **Found while doing it:** efficiency is stored on two scales. The demo and the WHOOP export importer
  write a percentage (72 to 98), on-device scoring writes a fraction. `NoopMetricsMapper` already
  accepts both (at most 1.5 means a fraction), and the test now pins both against the real schema.
- **Still open for the Phase 0 review:** the strap sync and the screen itself on a phone. Both need
  the strap's owner: pairing, and accepting NOOP's terms gate.

## Phase 1

### D-016 One Room database per feature module, and a shared `:core-ui` module (spec wording)

- **Found:** the spec puts new features in one Room database, `fitness.db`. A Room database class has
  to see every entity it holds, so one database for gym, food and the daily log would have to live in a
  module that depends on all three, which the spec's module layout does not have.
- **Decision:** each feature module owns its own database file: `fitness_gym.db` now, `fitness_food.db`
  in Phase 3, and the daily log's in Phase 4. All are separate from NOOP's `noop_whoop.db`, which is
  the spec's point. Nothing needs a join across them: the daily insights job reads each module through
  its own API and writes the DayLog rows.
- **Cost:** a backup or export (Phase 7) has to copy several files.
- Each database exports its schema to `android/fitness/<module>/schemas/`, committed, so every future
  migration can be tested against the exact schema already on a phone.
- **`:core-ui`** is a seventh module for UI pieces the gym and food screens share. It holds
  `FitnessSpacing`, which mirrors the values of NOOP's `Metrics` (closing the gap D-009 left open), and
  the label for the Fitness group on the More page. Adding it extended FC-001 by one name.

### D-017 Exercise library: free-exercise-db snapshot, text only, derived fields by rule

- The library is free-exercise-db, as the spec says: a pinned snapshot (commit, date and SHA-256 in
  `android/fitness/feature-gym/DATA_SOURCES.md`), 880 exercises, public domain. It was downloaded from
  the project's GitHub repository and checked before use: one 1 MB JSON file, no code.
- **No images.** Their rights are disputed upstream (the spec's own note), and leaving them out also
  keeps the APK small. Instructions are text. Revisit before the public release if the issue is settled.
  (Personal builds can now show them from outside the repository: D-024.)
- **Derived fields.** The dataset has no movement pattern, so `ExerciseClassifier` derives it: name
  keywords per lift family first (order matters, documented in the class), then the dataset's own
  isolation/compound flag and primary muscle. Reviewed by hand over all 880 entries. Every lifting
  exercise gets a pattern except "Battling Ropes"; stretching, cardio and plyometrics get none, so they
  never fill a lifting slot. The user can change the pattern of any exercise.
- `isCompound` follows the dataset, except that anything classed isolation or core is never compound
  (the dataset calls drag curls compound). Increments are the spec's 5 kg for lower body (squat, hinge
  or lunge pattern, or a lower-body primary muscle) and 2.5 kg for everything else.
- **Updates.** `FreeExerciseDb.VERSION` names the snapshot. When it changes, the app re-imports on next
  launch: new exercises are added and dataset text is refreshed, while custom exercises and any
  exercise the user edited keep the user's values.

### D-018 Equipment profile: what counts as available

- The profile offers the dataset's ten equipment types (barbell, dumbbell, EZ bar, kettlebells, cable,
  machine, bands, medicine ball, exercise ball, foam roll).
- Bodyweight exercises are always available. So are the 199 exercises whose equipment the dataset
  leaves blank or calls "other" (farmer's walk, dips, sled work), because the app cannot tell what they
  need. The library's "My equipment" filter is on by default and can be switched off to see everything.
- The dataset has no entries for benches, racks or pull-up bars, so the profile cannot ask about them.
- Opening the profile once counts as setting it up, whatever is ticked: Train stops showing its
  "Set up your gym" card. Until then the library shows everything, since there is nothing to filter by.

### D-019 Gym screens draw their own frame, and every gym write goes through one queue

- **Found:** NOOP's `ScreenScaffold` is a scrolling Column, which cannot hold a lazy list, and the
  library has 880 rows. Its lazy twin, `LazyScreenScaffold`, does not add the floating bottom bar's
  height, so its last rows would sit under the bar.
- **Decision (amends D-009 for list screens):** `:feature-gym` draws its own `GymScreen`: a fixed header
  (back, title in the style NOOP uses for screen titles, actions) over a lazy list with
  `ScreenScaffold`'s 28 dp sides. The app-side host passes `BottomBarStyleStore.barHeightForContent()`,
  the same value `ScreenScaffold` adds, as the bottom inset. The logging screen uses 16 dp sides so two
  56 dp number fields fit beside each set. Short screens (the debug screen) still use `ScreenScaffold`.
- The Train tab has its own inner navigation, so NOOP's graph gets one route and back works inside it.
- **Writes:** every write goes to a queue on an app-lifetime scope and runs one at a time, in tap order.
  A screen-scoped coroutine would be cancelled when the user leaves the screen mid-write, and parallel
  writes could land out of order (typing "8" then "80" could save 8).
- **Number fields:** while a weight or reps field is focused, its text is the user's. The saved value
  replaces it only when the field is not focused, so a late echo of an earlier keystroke never
  overwrites what is being typed.

### D-020 Logging screen and rest timer

- **Rest timer:** an in-app bar (−15 s, +15 s, skip), a countdown notification (channel
  `fitness_rest_timer`, low importance, id 4500) and an alarm at the end that posts "Rest over"
  (channel `fitness_rest_over`, high importance, id 4501). The alarm is exact when Android allows it,
  which NOOP's manifest already arranges (`SCHEDULE_EXACT_ALARM`, `USE_EXACT_ALARM`); otherwise it is
  as close as Android's idle rules allow. The gym module adds no permission, only a receiver that is
  not exported. If NOOP ever dropped those permissions, the alarm would become inexact and the in-app
  countdown would stay exact.
- The timer lives in memory. If Android kills the app mid-rest, the alarm still fires; the in-app bar
  is gone. Acceptable for a rest of at most ten minutes.
- Every tick starts the timer, warm-ups included, as the spec says; skip is one tap.
- **Ticking an untouched set copies last time's numbers first.** The empty fields show last time's
  weight and reps as greyed hints, so ticking without typing does what the screen shows, and a repeated
  set takes one tap instead of three. Typing anything into the set turns this off for that set.
- "Last time" is the same working set (by number) of the last finished workout that included the
  exercise, from any source, so Lyfta imports count. Warm-ups are never compared.
- NOOP asks for notification permission at start-up. If it was refused, the logging screen asks again
  on Android 13+ (Android itself stops showing the prompt after a second refusal).
- Finishing removes unticked sets and exercises left empty, after a confirm that says how many. With
  nothing ticked, the screen offers to discard the workout instead of saving an empty one.
- The plate calculator uses the bar and plates set under "Rest and plates" and is offered for barbell
  exercises only.

### D-021 Train sits in a Fitness group on the More page, not on the bottom bar (for now; superseded by D-033)

- The spec puts Train, Food and Insights in the app navigation. NOOP's bottom bar is pinned by
  `BottomBarTabsTest` to Today, Trends, Sleep and Coach (matching NOOP's iOS app). Adding Train there
  means editing that NOOP test as well as the bar, so it is left as a question for the Phase 1 review.
- Until then Train is the first item of a new "Fitness" group at the top of the More page, open by
  default. A user who already changed which More groups are open sees it collapsed, once. The group's
  stored key is "Fitness", like NOOP's own keys; its label comes from `:core-ui`. NOOP's iOS More list
  is unaffected, as the fork changes only the Android app.
- Its icon is the dumbbell NOOP also uses for strap Workouts.

### D-022 Lyfta import: everything but the file parser is built; the parser waits for a real export

**Superseded by D-023:** the import was dropped and this groundwork removed.

- The spec says to build the Lyfta importer from a real export and not to guess its columns. No export
  is available yet (it stays outside the repository and is never committed).
  So the parts that do not depend on the file's columns are built and tested now, and the parser, the
  mapping screen and the "Import" entry point follow once the file is here.
- **Built:** `fitness.gym.importing`: the app's own model of an imported workout; `ExerciseNameMatcher`;
  `GymRepository.importWorkouts` (all or nothing, imported sets count as done, a workout already
  imported is skipped, so importing the same file twice adds nothing); remembered name choices in a new
  `exercise_alias` table.
- **Matching is deliberately cautious.** A wrong match would put sets into another exercise's history,
  so a name matches only when it points to exactly one library exercise: a choice the user made before,
  the same name, the same name ignoring spacing and hyphens, or the same words in any order with simple
  plurals folded. Anything else goes to the mapping screen, which offers the closest library names
  first (most words in common, fewest extra).
- **Schema:** `exercise_alias` joins version 1 of `fitness_gym.db` instead of starting version 2. The
  gym database has never been on a phone: Phase 0 builds did not contain it, and Phase 1 has not been
  installed yet. From the first build installed on a phone, every change needs a migration and a test.
- Tests use made-up workouts built in code. No real export is read by any test.

### D-023 No Lyfta import (spec deviation)

- The Lyfta import was dropped: history starts with the first workout logged in the app. This departs from the
  spec, which lists the import in Phase 1.
- The D-022 groundwork is removed: the `fitness.gym.importing` package, `importWorkouts`, the
  `exercise_alias` table and their tests. It goes now, before the gym database reaches a phone, so
  version 1 carries no unused table and nothing needs a migration to drop it.
- Kept: each session's `source` column (always `app` for now) and its `externalId` column with the
  unique index on the pair. They cost nothing and leave room for a later import or restore.
- Phase 1 is now done when a real session is logged start to finish offline.
- Version 1 of `fitness_gym.db` is fixed from the first build installed on a phone. Every schema
  change after that needs a migration and a test.

### D-024 Exercise pictures in personal builds only

- Exercise pictures were asked for, as Lyfta shows. The free-exercise-db photos can go into a build someone
  makes for personal, non-commercial use.
- **The photos are not public domain.** The dataset's author does not know where they came from, and
  the project it was forked from says they were collected from the web, that it does not own them, and
  advises against commercial use (free-exercise-db issues 2 and 13, wrkout/exercises.json issue 305).
  So they never enter the repository, a public build or a release.
- **How:** `android/fitness/feature-gym/tools/prepare_exercise_images.py` reads the photos from the
  dataset's tarball at the same commit as the bundled JSON and writes them, shrunk to 400 px on the
  long side as WebP, to a folder outside the repository (1,746 pictures, 16 MB). `fitness.gymAssets` in
  `android/local.properties`, which git ignores, names
  that folder, and `:feature-gym` adds it to its **debug** assets only. A release build never has
  pictures, even on a machine that has the setting. A build without them draws exactly the screens it
  drew before.
- **Where they show:** a 64 × 48 dp start-position thumbnail on library and picker rows, routine
  exercises and each exercise on the workout screen (a tap opens the exercise), and start and end side
  by side on the exercise page. At half a phone's width the 400 px pictures stay sharp; one picture at
  full width would look soft, so there is no single large picture. Custom exercises get a plain tile.
- Pictures are decoded at the size they are drawn and kept in a 16 MB memory cache. No new dependency.
- The public release (Phase 7) ships text instructions, as D-017 says, unless the rights are settled.

### D-025 Double progression: how the next session's targets are worked out

- `fitness.gym.logic.Progression` follows the spec: when every working set last time reached the top of
  the rep range with at least 1 rep in reserve, the next session adds the exercise's increment and drops
  to the bottom of the range; otherwise the weight stays and each set aims for one more rep, up to the top.
- **A set logged without reps in reserve counts as having them.** Most sets are logged without the RIR
  tap, and holding back a weight increase for a missing tap would stall progress for no reason. A set
  logged at 0 RIR does block the increase.
- Bodyweight sets progress by reps alone, past the top of the range; a mix of loaded and bodyweight sets
  never adds weight.
- More planned sets than last time repeat the last set's target. Fewer use the first ones.
- **Lighter week:** half the working sets, rounded up, at the same weights. It is the last week of each
  6-week block (spec: blocks of 5 to 6 weeks) or a week the user takes after 3 red recovery days in a
  row. Interval cardio keeps its full count.
- **Red recovery** (spec, "Recovery rules"): the same weights at the bottom of the range, one set fewer,
  never below one. Yellow and green progress normally; their reps-in-reserve rules are shown, not
  enforced. The zones and rules live in `core-daylog` (`RecoveryRules`) so the gym and insights modules
  read one definition.
- **Stall:** no session in the last 3 beat the one before them on top weight, or on total reps at the
  same weight. It suggests a variation swap or a lighter week; it changes nothing by itself.

### D-026 Interval cardio: schema version 2 and a VO2 max ladder

- Interval cardio is an ordinary routine or session item with `workSeconds` set: each "set" is one hard
  interval of that length and the item's rest is the easy part. Each logged interval may carry treadmill
  speed (`speedKmh`) and incline (`inclinePct`). These are new nullable columns, so version 2 of
  `fitness_gym.db` is a plain `ALTER TABLE` migration (`GymDatabase.MIGRATION_1_2`), pinned by
  `GymMigrationTest` against the exported version 1 schema. Version 1 is on a phone.
- Interval rows are left out of lifting totals: history's working sets and volume, and the daily log's.
- **Why a ladder, not the 4 x 4 from day one:** the Norwegian 4 x 4 (Helgerud 2007) raised VO2 max more
  than steady or threshold running, and reviews find hard parts of 2 minutes and longer work best. But a
  beginner often cannot hold a hard effort for more than about a minute. So `IntervalLadder` starts at
  10 x 30 s hard / 90 s easy (20 minutes) and lengthens the hard part level by level, up to 4 x 4 min
  with 3 min easy. Every level lasts at least 18 minutes, above the 15 minutes set as a minimum.
- **Moving up:** after 2 sessions in a row at a level with every interval completed. Never on a red
  recovery day. A protocol set by hand that is not on the ladder never moves. When it moves, the routine
  item moves with it, so the routine always shows the current level. Levels can also be set by hand.
- "Hard" is a fast incline walk or a run, at an effort the user can just hold for the interval; the
  app records speed and incline and does not prescribe a heart rate.

### D-027 Program builder: one leg day, three core days and an optional fourth

- The spec's builder picks a split by days a week (3 full body, 4 upper/lower, 5 to 6 push/pull/legs).
  Some people train 3 to 4 days with exactly one leg day, so a fourth split, **one leg day**, is added: Legs,
  Upper A and Upper B every week, and an optional Upper C. The other three splits are built as the spec
  says.
- Each day is a list of slots; each slot names suitable exercises, best first. The first one the gym's
  equipment allows is used, preferring one not used elsewhere in the program. Compound lifts come first
  at 6 to 10 reps, accessories after at 8 to 15. Starting volume sits at the low end of 10 to 20 hard
  sets per major muscle a week, so progression has room.
- VO2 max intervals close every day without a leg focus. The chosen cardio machine is the user's own
  statement that the gym has one, so equipment does not filter it.
- The session length covers everything: a 5 minute warm-up, about 3 minutes per compound set and 2:15
  per accessory set with rest, and the intervals with a 3 minute walk-in. When a day would run over,
  accessory sets are trimmed first, then accessories, then compound sets, then later compound lifts.
- The program is kept as settings rows (`program_routines`, `program_optional`, `program_start`,
  `program_block_weeks`, `program_lighter_until`), not a table: it only points at ordinary routines,
  which the user can edit like any other. "Next" is the first core routine not done since Monday, then
  the optional one.

### D-028 Insights come forward to Phase 2, built on an in-memory daily log

Amended by D-037: the daily job also runs right after the morning sync; 07:00 is the fallback.

- **Order (spec deviation):** the spec builds insights after food logging. They were wanted with the gym, so Phase
  2 builds everything that needs only strap and gym data. The food parts (protein flag,
  food correlations, weight trend) wait for Phase 3 and slot into the same engine.
- **DayLog is not stored.** The spec's DayLog table "rebuilds the last 7 days" on each run. Here every run
  rebuilds all 120 days it reads, in memory, from the strap app's days (through `RecoverySource`) and the
  gym database. A stored copy would be a second readout of facts two stores already hold, and could
  disagree with them after an edit. A table can come with food data if reads get slow; at 120 days the
  whole report takes milliseconds.
- **Strap fields:** `DailyMetrics` now also carries deep and REM sleep, breathing rate, skin-temperature
  deviation, SpO2 and steps. A breathing rate outside 4 to 40, skin temperature beyond +-5 C or SpO2 under
  70 % is dropped rather than clamped, since a clamped bad reading would look real.
- **Baselines:** today, the 7-day average with today, and the 30-day normal from the 30 days before today.
  Today stays out of its own normal. The screen shows a normal once it rests on 7 days.
- **Flags:** the spec's two that need no food data (three red days in a row; under 6 h of sleep two nights
  running), plus three body signs against the user's own normal: breathing rate up 1 breath a minute,
  resting HR up 5 bpm, and the 7-day HRV average at or under 85 % of normal. One low HRV night is normal
  noise, so HRV is judged on the week. Body signs wait for 14 days of normal. The wording names common
  causes and never a diagnosis.
- **Links:** Spearman, ties at their average rank, shown only at 28 paired days and |rho| >= 0.3 (spec),
  labelled as a link and not a cause. Four now: sleep against that day's lifting volume (lifting days
  only, the one the spec lists that needs no food); lifting volume against next-day recovery and against
  next-day HRV; and strain against next-day recovery. The volume links count rest days as zero, but only
  from the first logged workout, so months of imported strap history before gym logging are not read as
  rest. The strain link works from imported history alone, so it can show on day one.
- **Daily note:** `FitnessInsightsWorker` (in `:app`, which already has WorkManager) runs daily at about
  07:00. If last night has not synced it looks again hourly until noon. It posts at most one note a day
  and only when something is flagged, the first by priority: red streak, short sleep, breathing rate,
  resting HR, HRV. Watching NOOP's `recentDaysMergedFlow` for the morning's row (NOOP_MAP, section 5)
  would be closer to "after the morning sync" but needs an edit in NOOP's sync path; the hourly look is
  enough for a morning note.
- **Names:** NOOP already has `insights` and "Insights" (its journal), so the fork's screen is
  `fitness_insights`, "Fitness insights", in the Fitness group on the More page.

### D-029 Recovery and lighter weeks change a workout once, when it starts

- A lighter week or a red day used to be applied when the session was created and again in the weight
  suggestion. Now `Progression.plannedSets` decides the set count once, at start: a lighter week halves it
  (rounding up), a red day drops one set. A lighter week already takes off more than a red day, so they do
  not stack. Weights follow from `Progression.next`: a red day holds them at the last weight, a lighter
  week keeps them with reps inside the range.
- The adjustment is stored with the session (`session_adjust_<id>` in settings), so the workout's banner,
  its suggestions and its set count all read one stored fact rather than today's recovery, which could
  change mid-workout after a sync.
- The spec's one tap to ignore the recovery rule is "Train as planned today": it holds until midnight and
  only for workouts started after it.
- Ticking a set the user has not touched logs the suggested target, so a session that goes as planned is
  one tap per set.
- **Guided intervals:** one timer chain (hard, easy, hard, ...) on the same exact-alarm path as the rest
  timer (D-020). The chain's state travels in the alarm's extras, so it carries on if Android stops the
  app mid-session, and each hard interval that finishes ticks its own set.

## Phase 3

Food, plus two additions from testing Phase 2: live heart rate on the workout screen and Train and
Meals on the bottom bar.

### D-030 NEVO: an importer only, and it waits for a real NEVO file (spec conflict, open)

Still open after Phase 4. Everyday foods now come from USDA (D-036), so food search works without NEVO.

- **Found:** RIVM's conditions for NEVO online 2025/9.0 let the data be used unchanged, allow clearly
  marked additions, require the line "Based on data from NEVO online version 2025/9.0, RIVM, Bilthoven"
  wherever it is shown, forbid charging users for it, and do not allow passing the file on. So the app
  cannot ship NEVO; it can only read a file the user downloaded.
- **Decision:** no NEVO data in the repo or the APK. The importer is not written yet: downloading the file
  means accepting RIVM's conditions, which is the user's own step, and the parser is built from a real
  file rather than a guessed column layout (as for Lyfta, D-022).
- **Ready for it:** foods carry a `source` (`nevo`, `off`, `custom`, `recipe`) and a unique
  `(source, sourceId)`, so a re-import updates rather than duplicates. The required attribution line is in
  the strings and shows on the Meals screen once any NEVO food exists, and on each NEVO food's page.
- **Until then:** search covers the user's own foods, recipes and products cached from barcode scans. Phase
  3's "NEVO import" is therefore not done; the rest of the phase is.

### D-031 Food database: snapshots, soft deletes and one day boundary

- **Store:** `fitness_food.db`, the food module's own Room database (D-016). Values are per 100 g, or per
  100 ml for liquids, which are labelled so but counted the same way (1 ml as 1 g).
- **A log entry copies the food's values when it is logged.** Editing or deleting a food later never
  changes a past day, so a day's totals stay the ones that were true when it was eaten. Changing the
  amount of an entry keeps its copied values.
- **Deleting a food hides it** from search and suggestions; past entries and saved meals keep working.
  Excluded foods (spec) are kept apart from hidden ones: they stay searchable and loggable but are never
  suggested by "What fits".
- **Household units** belong to a food (name and grams). Barcode products get a "serving" unit when Open
  Food Facts gives a serving size; recipes get a "portion" unit. The amount screen offers the last amount
  first, then a serving or portion, then 100 g.
- **Recipes** are foods with ingredients: per-100 g values come from the ingredients over the cooked weight
  when one is entered, otherwise over the raw weight. Editing an ingredient recomputes the recipes that use
  it; days already logged keep their copies.
- **When food was eaten:** logged into today, it is now; into yesterday before 04:00, it is now (a late
  snack after midnight belongs to the evening before); otherwise the slot's usual time (breakfast 08:00,
  lunch 12:30, snacks 15:30, dinner 19:00). A day's last meal time is clock minutes after that day's
  midnight, over 1440 for a snack after midnight, so DST days come out right.
- **Targets (spec):** Mifflin-St Jeor times an activity factor (1.2 to 1.9) for maintenance; calories at
  maintenance plus an optional adjustment, rounded to 10 kcal; protein suggested at 2.0 g per kg, adjustable
  from 1.0 to 3.0 with 1.6 to 2.2 named as the usual range. The targets screen can start from NOOP's
  profile (FC-008), but only fields the user saved there, and nothing is stored until the user confirms.
- **What fits (spec):** candidates are saved meals and frequent foods (two or more uses in 60 days, at the
  amount last logged). Anything over the calories left, without protein, or containing an excluded food is
  dropped; the rest rank by how much of the remaining protein they fill, then by fewer calories. One tap
  logs a suggestion into the slot for the time of day.
- **Screens** use the shared `:core-ui` frame, cards and dialogs that the gym already used (D-016,
  D-019), so the two tabs look alike.

### D-032 Barcodes: a built-in reader and the camera permission

- **Choice (Phase 3):** no barcode library. The scanner uses Camera2, already in the platform, and a
  decoder written in the food module for EAN-13, EAN-8 and UPC-E, the codes on food. Typing the number
  always works as well, with the check digit verified.
- **Reader:** scan lines across the middle of the frame, then down it; each line is tried as sharp edges,
  smoothed, and at a global and a local threshold, forwards and backwards. A code is accepted when two
  frames in a short window agree. Unit tests render codes at known module widths: sharp from 1.7 px per
  module, light blur from 2.7 px, heavier blur from 4.5 px, all with noise. The preview zooms 2x so a
  pack held at a comfortable distance gives enough pixels per bar. Real-world reading on a phone
  is still to be checked.
- **Lookup:** the local cache first (a product scanned once is a food), then Open Food Facts API v2 over
  HTTPS with only the fields needed and a generic User-Agent, `NoopFitnessFork/1.0 (Android)`, which names
  no user. A 12-digit code is also tried as EAN-13 with a leading 0, and a UPC-E code as its UPC-A form.
  A product without usable values (missing, or over 900 kcal per 100 g, or macros over 105 g) opens the
  food form prefilled instead of being saved. Open Food Facts' ODbL attribution shows on the Meals screen,
  the scan screen, food settings, the prefilled form and each product's page.
- **Permission:** the food module's manifest adds `CAMERA` with the camera feature not required. Android
  asks the first time the scanner opens; refusing it leaves typing the number.

### D-033 Bottom bar: Today, Train, Meals, Sleep, More (supersedes D-021)

- **Choice (after testing Phase 2):** Train and Meals on the bar. NOOP's bar holds four tabs
  and More; the fork's four are Today, Train, Meals and Sleep. Trends and Coach move to the top of the More
  page's Insights group, and Fitness insights stays in the Fitness group.
- NOOP's `BottomBarTabsTest` pinned upstream's four tabs; it now pins the fork's, and two tests are added:
  Trends and Coach are still reachable from More, and NOOP's Coach switch hides only the Coach row, as it
  hid the tab (FC-005). NOOP's other bar tests pass unchanged.
- Links that open Coach or Trends from NOOP's Today screen still work; the More slot lights for them, as it
  does for any page reached through More.

### D-034 Live heart rate on the workout screen

- **Request (after testing Phase 2):** heart rate visible during a workout, for runs.
- `LiveHeartRate` in `:core-daylog` is the second door to strap data after `RecoverySource`; the app
  supplies `NoopLiveHeartRate` (FC-007). It shows NOOP's smoothed bpm and zone (NOOP's own zone model, so
  it matches NOOP's Live screen) in the workout's top bar, and again in the interval timer bar.
- Live heart rate costs strap battery, so it streams only while the workout screen is open, through
  NOOP's ref-counted `requestRealtimeHr` / `releaseRealtimeHr`. Calling the BLE client directly would stop
  the stream under another holder, such as NOOP's overnight HRV window.

### D-035 Food in the insights

- Each `DayLog` now carries that day's food totals (`FoodDay`, in `:core-daylog`). A day with nothing logged
  is unknown, never zero: it is left out of baselines, links and the protein flag.
- **Baselines:** calories and protein, in their own card. Today is still being eaten, so food reads from
  yesterday, the last full day: yesterday, the 7 days ending yesterday, and the normal from the 30 days
  before that.
- **Flag (spec):** protein under target on each of the three full days before today, all logged. An
  unlogged day breaks the run. The flag needs a target set. For the one daily note it comes after the
  strap's flags and body signs: a food habit can wait a day behind a sign from the body.
- **Links (spec):** protein against next-day recovery, calories against next-day recovery, and last meal
  time against the sleep efficiency of the night that follows (the next day's strap row). Same rules as
  D-028: 28 pairs and |rho| >= 0.3, labelled as a link.
- Body weight and its flag wait for body tracking (Phase 5).

## Phase 4

Insights after the morning sync, a way to test the recovery rules, and an audit that every rule and statistic
has a test. Most of the insights engine came in Phases 2 and 3 (D-028, D-035). There was also a request for a
simpler, roughly accurate way to log food than barcodes, so this phase adds everyday foods (D-036).

### D-036 Everyday foods from USDA, with hand portions (spec deviation)

- **Why:** a simpler way to log food than scanning was wanted, accurate enough to estimate calories and macros. Of
  three options (everyday foods, a quick estimate, an AI photo) everyday foods was chosen. The spec's main food
  list is NEVO, which each user has to download under RIVM's own terms (D-030). Nothing new goes over the network:
  the list ships inside the app.
- **Source:** USDA FoodData Central, SR Legacy (April 2018), public domain (CC0 1.0), US English names.
  USDA's values are kept unchanged: kcal, protein, carbohydrate and fat per 100 g, and USDA's household
  portions with their gram weights. FoodData Central asks to be cited, so "USDA FoodData Central" is shown
  on the Meals screen, a USDA food's amount screen and the food settings. Like NEVO and Open Food Facts
  foods, the values cannot be edited.
- **Size: 4,379 foods** (443 KB), not the "about 2,000" first estimated. The filter keeps SR Legacy's
  everyday categories and drops baby food, American Indian and Alaska Native foods, spices; brand-name
  items except fast food; raw cuts of meat and fish and their grade variants (the cooked entry is what gets
  eaten); salted and unenriched twins; and niche entries (variety meats, imported cuts, trim levels).
  `tools/make_usda_foods.py` rebuilds the file byte for byte from the published zip;
  `feature-food/DATA_SOURCES.md` records both hashes and a test checks the bundled one.
- **Liquids** (per 100 ml, 1 ml counted as 1 g, as for other liquids): drinks, plain milk and kefir, fruit
  and vegetable juices, and powders or concentrates once made up into a drink.
- **Hand portions**, added on import from each food's own USDA weights (common portion-guide sizes):
  - palm: 85 g of cooked meat or fish (USDA's 3 oz serving);
  - fist: 1 cup; cupped hand: half a cup;
  - thumb: 1 tablespoon of a fat, nut butter, hummus or sauce (a sixteenth of the cup when USDA gives no
    tablespoon);
  - small handful: 28 g of nuts, seeds, peanuts, trail mix or dried fruit (USDA's 1 oz serving).

  Each is offered only where it describes how the food is eaten: grains and beans only when the name says
  cooked, boiled, canned or prepared; no fist of a dry mix, powder, dehydrated, condensed or concentrated
  form; sauces, gravies and dips get a thumb and soups a fist; yogurt and cottage cheese by the cup, cheese
  not. The amount screen says hand sizes are a rough guide.
- **Starting amount:** a food never logged starts at one palm, a medium piece, a fist, a thumb or handful, a
  serving, a large piece, in that order, else 100 g. A food logged before starts at its last amount, as before.
- **Search:** names are normalized once per change to the food table, off the main thread. A whole first
  word ranks above a prefix ("egg" before "eggplant"); foods named as eaten (cooked, roasted, canned) rank
  above dry, uncooked or powdered forms unless the query names a form; a plural finds the singular ("eggs").
- **Updates:** the import runs once per list version, in the background the first time the Meals tab opens
  (0.8 s for the whole list in the JVM test). A new version refreshes values and USDA's portions but keeps
  what the user changed: hidden, excluded and units they added. Days already logged keep the values they
  were logged with (D-031).

### D-037 Insights run right after the morning sync (amends D-028)

- NOOP's offload sink fires before scoring is done (docs/NOOP_MAP.md, section 5). Instead, a fork file,
  `FitnessSyncWatcher`, collects `WhoopRepository.recentDaysMergedFlow(activeDeviceId)`, the flow NOOP's
  own connection notification reads, which re-emits after every scoring transaction.
- Once today's row has a recovery and today's note is not decided yet, it queues the insights worker 3
  minutes later as unique work `fitness.insights.aftersync` with REPLACE, so each further scoring write
  pushes the run back and it reads the night's final scores. It waits for recovery rather than sleep
  alone: recovery is the morning number and the last to be scored.
- It starts from `FitnessInsightsWorker.ensureScheduled`, which `NoopApplication.onCreate` already calls
  (FC-006), so NOOP's code needs no new edit. The Phase 2 note that this would need an edit in NOOP's sync
  path was wrong: the flow is a public method of NOOP's repository.
- The worker's once-a-day gate keeps it to one note. The 07:00 job with hourly retries until noon stays as
  the fallback for mornings when the app process is not running.
- It reads the active strap once when it starts; after a strap switch the 07:00 job covers the day until
  the next app start.

### D-038 A switch to test today's recovery

- So the recovery rules can be seen without waiting for a bad night. The strap debug screen (More, App,
  Fitness: strap data) offers Off, Red 20, Yellow 50 and Green 80.
- `TestRecoverySource` in `:core-daylog` wraps the strap source; `NoopRecoveryReader` (a fork file) builds
  it. It replaces only today's recovery. The value is stored with its date in its own preferences file,
  `fitness_test_recovery`, and is ignored once that date has passed, so it lapses at midnight; Off clears it.
- Everything that reads `RecoverySource` sees it: the workout banner, the red-day adjustment when a workout
  starts, the Train screen and the insights screen. The morning notification reads the unwrapped strap
  source, so a test value never sends a note.
- **Audit:** every flag and correlation kind already had a test. Five strap metrics (sleep efficiency,
  breathing rate, SpO2, skin temperature, strain) had no test of the field they read; one test now checks
  every metric's field, unit and direction. The banner's choice moved out of the Composable into
  `TodayBannerKind`, tested per zone and end to end: a red test recovery turns a green banner red.

## Phase 5

Body tracking: weight, waist and other measurements, progress photos and strength trends. There was also a request that gym
workouts count towards the strap app's activity (D-039).

### D-039 Finished gym workouts become the strap app's workouts

- **Why:** a workout logged in Train showed in Train only. The strap app's Today screen and Workouts list did
  not have it, so it did not count as activity there.
- **How:** when a workout is finished, the gym passes its start, end and name through a new door,
  `WorkoutActivityLog` in `:core-daylog`. The app side, `NoopWorkoutActivity` (FC-009), saves it as a manual
  workout, sport "Strength", under the active strap, through `AppViewModel.saveManualWorkout`: the same path
  as the strap app's own "add workout" form. That path scores the workout from the strap's heart rate at once
  (average and peak heart rate, calories, strain), refreshes the Workouts list, and writes to Health Connect
  only if the user turned that on in the strap app. The strap app's analysis pass rescores manual workouts
  from the last 14 days as more heart rate syncs, so a workout finished before the strap synced fills in later.
  The gym workout's name goes in the notes.
- **No double counting:** if the strap app already has a workout covering at least half the session's time
  (a live workout started on the strap screen, an accepted auto-detect suggestion, or an import from Health
  Connect or Apple Health), the gym workout is not added. The strap app's day strain already counts the heart
  rate either way; this only decides whether the session is listed as a workout.
- **Deleting** a workout in Train history removes the strap app's copy, found by its start second, sport
  "Strength" and source "manual". A copy the user edited in the strap app to a new start or sport is left.
- **Earlier workouts:** the first time the Train tab opens with this version, workouts finished in the last 14
  days (the strap app's rescoring window) are passed on too, so one logged before this phase
  counts. This runs once per install (gym setting `activity_backfill_done`), so a workout the user deleted in
  the strap app is never put back.
- **Phase 7 note:** the spec has the fork write workouts to Health Connect. If the strap app's own Health
  Connect export is on, these workouts already reach Health Connect through it, so Phase 7 must not write them
  a second time.

### D-040 Body tracking: what is stored and how the averages work

- **Where:** in the gym database, `fitness_gym.db`, as the spec's module table puts body tracking in
  `:feature-gym`. Version 3 adds three tables and nothing else: `body_weight` (one weigh-in per day; a second
  entry the same day replaces the first), `body_measurement` (one per kind per day) and `progress_photo` (the
  photo's file name and when it was taken; the file itself is described in D-041). The upgrades from version 1
  and from version 2 (both already on a phone) are both pinned by a test.
- **Units:** kilograms and centimetres, as the spec assumes. Entry fields take a comma or a point, weights 20 to
  400 kg, lengths 10 to 300 cm.
- **Measurements:** waist is the weekly one; neck, chest, hips, upper arm and thigh are optional, entered when
  the user likes. The waist shows as due a week after the last; a progress photo a month after the last.
- **7-day average:** the mean of the weigh-ins in the seven days ending on a date, today included. Days without
  a weigh-in are left out rather than counted as zero, so a missed morning does not move the average. One
  function, `BodyTrends.average7`, serves the Body screen, the daily log and the weight flag.
- **Two-week change:** the 7-day average today against the one 14 days earlier. It is shown, and compared for
  the flag, only when both weeks have at least 3 weigh-ins: a single weigh-in says more about water and salt than
  about weight.
- **Strength trend:** the best estimated 1RM per main lift per training day, from the daily log's existing
  numbers (Epley, sets of 10 reps or fewer, compound lifts, working sets only). A lift needs two sessions for a
  line.

### D-041 Progress photos stay in app-private storage

- **Where:** `files/progress_photos` inside the app's private storage. No other app can read it, and the
  strap app's manifest already turns off Android backup and leaves every file out of cloud backup and device
  transfer, so the photos are never uploaded. They are not in the strap app's `.noopbak` backup either. The
  database holds only each file's name and when it was taken; deleting a photo deletes its file. Files no row
  names (a shot the camera did not finish) are cleaned up after six hours.
- **Taking one:** the phone's camera app is asked for one picture (`ACTION_IMAGE_CAPTURE`) and writes it straight
  into the private folder through a file provider of the gym module's own (`ProgressPhotoProvider`, not
  exported; access is granted for that one file). The app already declares the camera permission for the
  barcode scanner (D-032), and Android then requires it for the camera app as well, so it is asked for when the
  user taps "Take photo", never before. If it is refused, a picture can still be picked from the gallery.
- **Picking one:** Android's photo picker, which needs no permission. The picture is copied into the private
  folder and dated by its EXIF date when it has one. The original stays where it was, in the user's gallery,
  which the app does not control.
- **Cadence:** a photo shows as due a month after the last one. No reminder notification: the insights already
  allow at most one note a day, and a photo can wait for the next visit to the Body screen.
- **No dependency added:** the camera, picker and file provider come from AndroidX libraries the app already
  has (activity, core), and EXIF orientation is read with Android's own `ExifInterface`.

### D-042 Body screen: one range for every chart, and sample data to see the trends

- **Where:** Train, then Body (a row under History that shows the 7-day average once there is one). Entries at
  the top (today's weight, today's waist, the optional measurements, photos), then the trends.
- **Charts,** drawn with Compose's Canvas, so no chart library is added: one range filter above all of them (1
  month, 3 months, 1 year, all); the weight chart shows each weigh-in as a small muted dot and the 7-day average
  as a 2 dp line in the theme's primary colour, with a legend; waist and each main lift's estimated 1RM are a
  single line each, named by the card title. Gridlines are hairlines with clean ticks. Touching a chart picks
  the nearest day with data and the line above the chart reads its values; the weigh-in list under the charts
  holds the same numbers and is where a wrong entry is changed or deleted. Colours come from the app theme, so
  the design-system rule holds.
- **Sample data:** the spec's "done" test is trends drawn from at least two weeks of data, which a new user
  cannot have. The strap debug screen (More, App, Fitness: strap data) gets a switch that fills the Body screen
  with eight weeks of made-up weight, waist and strength data (`BodySample`). It lives in memory only, so it is
  off again after the app restarts; it is never stored, the Body screen takes no entries while it is on, and
  the daily log and insights never read it.


### D-043 Weight in the daily log, its baselines and the weight flag

- **Daily log:** each day carries that day's weigh-in and the 7-day average up to it (`BodyDay`), read from the
  Body screen's entries. A day without a weigh-in has none; it is not filled in from the days around it.
- **Baselines:** weight is one more metric next to the strap's. Its week is the mean of the weigh-ins in the
  last 7 days and its normal the mean of the weigh-ins in the 30 days before today, like every other metric, so
  it shows in the insights "Body" table once there is a weigh-in. It is neither better higher nor lower.
- **Flag:** the spec's "7-day average weight changes more than 1% over 2 weeks while the goal is to hold
  weight". The change compares today's 7-day average with the one 14 days ago (`BodyTrends.change`), and only
  when both weeks have at least 3 weigh-ins, so two scattered entries cannot raise it. Exactly 1% is not
  flagged. It is the last flag in priority, so a red streak or short sleep still takes the day's notification.
- **"The goal is to hold weight":** the app has no separate weight goal. The goal lives in the food targets:
  the calorie adjustment is 0 when the targets are set to maintain, negative to lose and positive to gain. So
  holding weight means targets are set and the adjustment is 0. Without targets there is no goal, and the flag
  stays off. If a separate goal is wanted later, `FoodRepository.holdsWeight` is the one place to change.

### D-044 On-device AI runs in a separate helper app

- **Spec conflict, flagged:** the spec puts Gemma 4 E2B through LiteRT-LM inside the app. LiteRT-LM 0.20.1 ships
  Java 25 class files and Kotlin 2 metadata. NOOP's build (AGP 8.5.2, Kotlin 1.9.24) cannot dex or compile
  against it, and moving NOOP to AGP 9 and Kotlin 2 would touch NOOP files far outside the integration points.
  Following the code, the choice was a helper app: the fitness app never links LiteRT-LM.
- **The helper,** `android/fitness/ai-helper`, package `fitness.ai.helper`, is its own Gradle build with its own
  wrapper (Gradle 9.1.0, AGP 9.0.1, Kotlin 2.4.21) and its own `gradle/verification-metadata.xml`. It is not in
  NOOP's `settings.gradle.kts`, so NOOP's build, lockfile and verification metadata are unchanged. AGP 9 is
  told to use the named Kotlin plugin (`android.builtInKotlin=false`, `android.newDsl=false`); AGP 10 removes
  both switches, so the next AGP major needs a look. minSdk is 29, because the service needs
  `Message.sendingUid`; the fitness app says on-device AI needs Android 10 on older phones.
- **The model** is downloaded at first use, from the helper's own screen, never at install: one file pinned to
  a repository revision, through Android's download manager (unmetered networks only), into the helper's app-specific
  storage, and kept only when its SHA-256 matches the pinned hash. It is never in an APK or the repository.
  After that the helper needs no network: food photos and summaries work in airplane mode.
- **Trust both ways:** the app binds the helper's service (action `fitness.ai.helper.RUN`) only when the helper
  is signed with the app's key (`checkSignatures`), and the helper answers only callers signed with its own.
  The photo goes over as a content URI from the app's not-exported file provider, readable by the helper for
  that one request; the app then revokes the grant and deletes the file. Both sides check a protocol version.
- **What it does:** food names, the weekly review and, since D-063, the Coach. Program drafts are not offered
  on-device (D-046).

### D-045 Providers: a local server and Claude with the user's own key

- **Own API key means Claude only.** The spec rules out free-tier cloud APIs that may train on the data, which
  excludes Gemini's free tier; OpenAI is not added. Requests go to Anthropic's Messages API over raw HTTP with
  Android's `HttpURLConnection` and `org.json`, both built in, so no HTTP library or SDK is added. The model is
  `claude-opus-5-5` unless the user types another. Food photos ask for low effort. Refusal fallback is on for
  the models that support it: if Claude's safety check declines, Anthropic retries on the model it recommends,
  in the same request. A refusal is checked before the answer is read, and is shown as declined.
- **The key** is sealed with an AES-256-GCM key held in the Android Keystore and stored sealed in its own
  preferences file, `fitness_ai_secrets`. It is never logged and never shown back; a restored backup without
  the Keystore key cannot open it, and the user enters it again. Test checks it against a model lookup, which
  costs nothing.
- **Local server:** Ollama, LM Studio or anything OpenAI-compatible (`/v1/chat/completions`, `/v1/models`).
  Every address the host name resolves to must be on the user's own network: loopback, RFC 1918, link-local,
  100.64/10 (Tailscale) or IPv6 unique-local and link-local. Anything else is refused before a request is
  made, and redirects are not followed. This is the same boundary as NOOP's own custom AI provider, and NOOP's
  network security config already allows plain HTTP for it.
- **No other network:** nothing is sent until the user uses a task with a provider chosen for it.

### D-046 One provider per task, off by default; prompts, weekly review, program drafts, Copy for Claude

- **Choice:** AI (optional), under More, Fitness, and from the Meals settings, sets a provider per task (food
  photos, weekly summary, program drafts). Every task starts Off. A task's list only offers providers that can
  do it, and Claude is marked as sending the task's data to Anthropic. Each screen says which provider it will
  use and where the data goes before the user taps.
- **Prompts** are versioned text files in `android/fitness/core-ai/prompts`, shipped as Java resources. A
  changed prompt gets a new file name, so an answer can be traced to its exact words.
- **Weekly review,** last on the insights screen: `WeekDigest` writes the last seven days, the week's training,
  the 7-day averages against the normal, strength, links and today's flags as plain English text with plain
  decimals, since a model reads it. Only figures the insights screen already shows go in.
- **Program drafts,** last on the program builder: the builder's days and session length, the user's own
  equipment plus bodyweight, a goal and notes. The answer is text only; routines still come from the rules-based
  builder or the user. Gemma 4 E2B is too small to follow the builder's rules reliably, so the on-device
  provider is not offered for drafts.
- **Copy for Claude** copies the same prompt and data as one message to paste into the Claude app, so the
  answer there follows the same rules. No network; the clip is marked sensitive (Android 13+).
- Every AI answer is labelled as a suggestion to check.

### D-047 Food photos: names to confirm, an estimate only on request, the photo not kept

- **Where:** a Photo button on the add-food screen when adding to a meal slot (not for saved meals or recipes).
  The user takes a picture or picks one; the AI the user chose for food photos names what it sees.
- **Confirming:** each name is a card. Find food opens the normal search with the name filled in; picking a
  food and entering grams or a household unit logs an ordinary entry, and the card is ticked off. Names can be
  renamed, removed, or added when the AI missed one. Nothing is logged without the user picking a food and an
  amount.
- **Restaurant mode:** when there is no good match, Estimate opens the AI's rough grams, calories and macros
  for the user to check and change; it is logged with `isEstimate = true` and shows the existing estimate
  marker. An AI estimate is never logged on its own.
- **The photo is not kept:** it is shrunk to at most 1024 px as a JPEG in memory, without its EXIF data; the
  camera's file in the app's cache is deleted once read; nothing goes to the gallery or the database.

### D-048 Accuracy inputs: the journal, mood, heart rate and three years of history

- **Journal:** read the way the strap app's own insights read it: the imported WHOOP history (device id
  `my-whoop`) and the answers logged in the strap app (`noop-journal`), the latter winning for the same day and
  question, with each wording folded onto one behaviour by the strap app's `normJournalKey`, so a renamed or
  re-imported question stays one behaviour. Amounts (caffeine mg, alcohol units) are kept.
- **The day an answer describes:** the strap app files an answer under the wake day whose recovery it bears
  on, so it describes the day before. `DayLogs.build` moves each answer back one day, beside that day's food and
  training. A lag of one day then means the next morning for every cause alike.
- **Mood:** the strap app's "How you feel today" check-in, 1 to 5, stays on its own day. A value off that scale
  is dropped.
- **History:** each report reads about three years (1096 days) from every store, so the effects can use the
  whole journal backlog. The strap app's `daysMerged` reads every day in one query anyway. Everything else in
  the report still looks at the last 120 days, so nothing it shows today changes.
- **Heart rate:** the active strap's stored samples for a time span, and the max heart rate from the strap
  app's profile when it is set between 100 and 240, for the load of a gym session.
- **Where:** `NoopSelfReports` in `com.noop.fork`, since it uses the strap app's repository and journal helpers
  (D-007). The insights screen and the daily job create it, so `NoopApplication` is unchanged.

### D-049 Food day complete and session effort

- **Food day complete:** a Day complete tick at the end of each Meals day that has food on it, stored in the
  food database's new `food_day_complete` table (version 2, migration pinned by a test). Only ticked days count
  in the food insights: the food baselines, the protein flag, the links and the effects. A day with food but no
  tick is unknown, like a day with nothing logged, because a half-logged day would read as eating little.
  Earlier days can be ticked by going back on the Meals tab. The weekly review text says when a day's food was
  not ticked.
- **Session effort:** an optional 1 to 10 rating of the whole session (session RPE), on the finished workout's
  page, which opens right after Finish, so the user is asked at the end without a dialog in the way. Tapping the
  chosen number again takes it away. Stored as a nullable `effort` column on `session` (gym database version 4,
  migration pinned by a test). It feeds the training load.

### D-050 Flags against the personal normal

- **HRV:** read as ln RMSSD. The 7-night average, today included and at least 4 nights, is set against the band
  of the 60 days ending today: the mean plus and minus 0.5 SD (Plews, Altini). Below the band is flagged. This is
  the definition of NOOP's own opt-in HRVReadiness; an `:app` test runs both over five made-up histories, 141
  nights each, and they agree on every night with the same band edges. Two differences are by design: the fork
  leaves tagged nights out of the band, and it reads calendar days, so a missing night stays missing, where
  HRVReadiness reads the last 7 and 60 nights it has (30 when it has fewer than 60).
- **Resting HR and breathing rate:** today against the 60 days before today, flagged at the mean plus 2 SD or
  more. The SD is floored at 1.5 bpm and 0.25 breaths a minute, so a very steady user is not flagged for a rise
  of a beat or two inside the strap's own noise.
- **A normal needs 14 values** in its window before any body sign is flagged, as before.
- **Left out of the normal:** the night after a day the journal tags as sick or with alcohol, and a sick day's own
  night. A tag is a journal behaviour whose question has one of these whole words: sick, ill, illness, flu,
  fever, covid, unwell, infection; alcohol, alcoholic, beer, wine, hangover, hungover. "Drinks" and "cold" are
  left out on purpose (sugary drinks, a cold shower). A yes with an amount of 0 is a no.
- **Wording:** the flag texts say "60-day normal", because the body card's normal column is the 30-day mean;
  two different normals keep two different names.
- **Side by side:** the old rules (D-028) stay as `Flags.legacyBodySigns`, and the debug screen lists the last
  14 days where old and new disagree. The insights and the morning note use the new rules. The old rules and the
  comparison are removed after two weeks of looking at it.

### D-051 Training load and strength trends

- **Session load** is effort times minutes (session RPE, Foster). The effort is the user's rating (D-049); without
  one, 10 minus the session's average reps in reserve, kept to 1 to 10; without either, as for intervals only, 6.
  A session counts for at most 180 minutes, so one left open overnight does not count for hours. The week card
  says how many sessions were rated, since the load is only as good as the ratings.
- **Heart-rate load:** Banister's TRIMP from the strap's stored heart rate over each session, with 1.92 as the
  weighting (Banister's original) or 1.67 when the strap app's profile says female; resting heart rate from that
  morning, or the median of the last 120 days; max heart rate from the strap app's profile. A gap between
  readings counts for at most a minute, and readings must cover 60 % of the session. It is read for the last 7
  days only, the week the card shows it for, so opening the insights stays quick.
- **Hard sets** are working sets at 4 reps in reserve or fewer. A set without reps in reserve counts as hard, so
  not logging it loses nothing. The weekly sets per muscle now count hard sets.
- **Acute and chronic load:** exponentially weighted averages over 7 and 28 days, weight 2 / (N + 1) (Williams
  et al.), rest days counting as 0, and their ratio once 28 days of sessions exist. The workout banner shows it
  only above 1.3, the top of the range usually quoted; under it there is nothing to change before a session.
- **Spec conflict, flagged:** the spec puts the engines in `:feature-insights`. The load averages live in
  `:feature-gym` (`TrainingLoad`), pure Kotlin with tests, because the workout banner shows the ratio and the gym
  module cannot depend on the insights module. TRIMP and the trend slope live in `:feature-insights`.
- **Estimated 1RM** counts reps in reserve: Epley with reps plus reps in reserve as reps to failure, from sets of
  10 reps or fewer and at most 12 reps to failure.
- **Lift trend:** the Theil-Sen slope over the 120-day window, the median of the slopes between every two
  sessions, in kg a month, from 3 sessions. One odd session cannot swing it.

### D-052 The effects engine replaces the links

The seven Spearman links (D-028, D-035) are gone; `Effects` in `:feature-insights` replaces them, pure Kotlin
with no new dependency: the regression, the block bootstrap, the t distribution and the false-finding control
are written out.

- **Causes:** each journal behaviour with any answer (its latest wording is the name), mood, protein, calories,
  last meal time, session load, hard sets, the 7 against 28 day load ratio, day strain and sleep. Food counts
  only on days ticked complete (D-049). Gym causes are unknown before the first gym day and 0 on rest days after
  it. A cause's day is the day it describes; sleep on a date is the night ending that morning.
- **Outcomes:** recovery, ln RMSSD (shown as a percentage), resting heart rate, sleep efficiency and mood, each as
  its distance from its own mean over the 30 days before (at least 14 of them).
- **Lags 0, 1 and 2** are all tried and all count in the correction. Two pairs are not tried: a strap cause
  against a strap outcome on the same date (the same night, so partly the same measurement), and mood against
  mood (it would only find that a good day follows a good day). For a day's behaviour, a strap outcome at lag 0
  is the morning before it; a finding there says the behaviour follows the body, and the words say "that
  morning".
- **One regression per try** holds alcohol, sleep, session load and strain fixed, all read on the cause's day, so
  they are what came before or alongside, never what the cause led to. A control is dropped for a cause that is
  it or stands in for it (alcohol for an alcohol question, session load for the gym causes), when it is known
  on under 80 % of the days, and when it never varies. Days missing a kept control are left out. The fit is by
  Frisch-Waugh: cause and outcome are freed of the controls, then the slope is read.
- **Ranges and p:** a moving-block bootstrap of 7-day blocks over the days in order, 999 resamples with a seed
  fixed per try, so the same history always shows the same ranges. The 90 % range is the 5th to 95th percentile.
  The p reads the estimate against the bootstrap's spread with Student's t, one degree of freedom per separate
  block less one. Read against the normal instead, 60 synthetic noise histories put p under 0.001 in 0.26 % of
  tries and 15 of them showed a finding; with t, 0.13 % and 7, which is the 10 % false-finding level the spec
  sets. The bootstrap resamples the residuals after the controls, so it leaves out the uncertainty of the
  controls' own fit; with four controls and hundreds of days that is small.
- **What shows:** Benjamini-Hochberg at 10 % over every try, then the estimate must point the same way in the
  older and newer half of the days and its range must clear zero. Each cause and outcome shows its best lag.
  Minimum days: 10 with and 10 without for a question, 28 for an amount. Confidence from how far the range's
  nearer end sits from zero: at least half the estimate is high, a quarter medium, less low.
- **Wording:** always "linked with", in the outcome's own units, per sensible step (20 g protein, 250 kcal, an
  hour later last meal, 100 of session load, 5 hard sets, 0.1 of load ratio, a point of strain, an hour of sleep,
  a point of mood). A food effect resting mostly on days with an AI or restaurant estimate says so.
- **"Not enough evidence yet"** lists the causes tried with no pair shown, not every failing pair: with around
  30 causes and 5 outcomes a list of pairs runs to over a hundred lines. Causes short of the minimum days show
  under "Still collecting" with how far along they are.
- **The whole history:** the effects read every day the report loads, three years back (D-048), not the 120-day
  window. The daily notification job skips them, since it never shows them and they are the slowest part.
- **Tests** plant alcohol effects of 6, 10 and 15 recovery points and a protein effect per 20 g, and get each back
  near its size; pure noise finds nothing, and 10 noise histories find something at most once; a link that only
  strain explains is cleared by the strain control; an effect that flips between the halves is not shown.
- **Speed:** the engine works on arrays by day position, the bootstrap adds each 7-day block from running sums
  and draws with SplitMix64, and each journal key is split into words once. A three-year history with 25 journal
  questions (409 tries) takes about 0.2 s on a desktop JVM; the whole report with the scorekeeping (D-053) about
  0.4 s. It runs off the main thread while the screen says it is loading.

### D-053 Experiments and scorekeeping

- **Experiments:** five questions (last meal by 20:00, no caffeine after 14:00, no alcohol, in bed by 23:00, no
  screens in the last hour before bed), each suggesting an outcome the user can change to any of the five. 4 or 6
  weeks of 7-day blocks, starting the next day. Each two weeks hold one A (do it) and one B (the usual) in random
  order: balanced pairs rather than a free shuffle, so a slow drift over the weeks cannot line up with one arm.
  The user marks today and yesterday kept or not; unmarked days do not count. Strap outcomes are read the night
  after the day (that night's sleep efficiency, the next morning's recovery, HRV and resting heart rate), mood the
  same day.
- **Result:** the mean of kept A days less kept B days, with Welch's 90 % range from Student's t, once the planned
  weeks are over or the user ends it, and only with 5 kept days a side. The range reads the days as independent,
  which neighbouring days are not quite; the screen says so. A range across zero is called unclear. One
  experiment at a time, kept as one line of text in the insights' own preferences on the phone, outside NOOP's
  backup. Ending early keeps the days so far.
- **Flags' record:** each day of the last year is replayed with today's flag rules over the 120-day window as it
  stood that day, and checked against the next 1 to 2 mornings' recovery. Below normal is half an SD or more under
  the mean of the 30 days before, the smallest change that counts, as for HRV (D-050). The base rate is the same
  check over every replayed day. A kind with at least 20 flags and a rate no higher than the base rate is marked
  unreliable on its card and in the track record. The protein target and the hold-weight goal are today's: their
  history is not kept. An unreliable kind still sends the morning note; whether it should stop can be decided
  once records exist.
- **Next-day predictions:** the spec names them only here. The app's next-day statements are the effects at a lag
  of 1 or 2 on a yes or no question ("the next morning"), so those are what is scored, and out of sample: the
  effects engine runs again on the history up to 90 days ago, and each such finding is checked on the 90 days
  since, yes days against every answered day, for the outcome beyond normal on the predicted side within 1 to 2
  days. Amount causes have no yes days and are left out. A finding the newer days no longer show says so.

### D-054 The weekly review reads the effects

- **Prompt version 2:** `summarize_week.v2.txt` replaces version 1 for the AI review and for "Copy for Claude";
  version 1 stays shipped, so an earlier answer can still be traced to its words. It adds the effects found in
  the whole history with their figures and 90 % ranges (D-052) and each flag's track record (D-053), and rules:
  use the numbers exactly as written and compute none, say "linked with" and never "causes", give the range and
  say when confidence is low, treat an unreliable flag as no better than usual, and never present "not enough
  evidence yet" as a finding. At most 170 words, up from 150, for the one bullet on an effect.
- **The week's text** lists at most 8 effects, the surest first, then how many less sure ones there are: a long
  list would bury them and slow the model on the phone. Each flag today carries its record over the last year
  and, when it has one, the unreliable mark.
- **Limits:** the model's arithmetic cannot be enforced, only asked for; every figure it may use is already in
  the text. A running or finished experiment is not in the text yet: it lives in the insights' preferences, not in
  the report the text is built from.

### D-055 Done in the photo flow asks about foods not logged

- **What happened:** the photo flow logs a food only through Find food or Estimate. Done closed the screen and
  dropped every food not logged that way, without a word, so a meal read correctly from a photo was not logged.
- **Now:** Done with foods still open lists them and offers three choices: log the AI's estimates for those that
  have one, leave them out, or keep going. The spec's rule holds: an AI estimate is never logged on its own; this
  is the user accepting it, as in restaurant mode. The estimates are logged unchanged, as the Estimate dialog
  would log them untouched, stored with `isEstimate` and marked ≈. A food without an estimate is named, with Find
  food as the way to log it. The back arrow still leaves without asking: it is the way out of the flow.

### D-056 Partial days and one-sided questions in the insights

- **Strain and steps:** the spec's 7-day average includes today. For strain and steps, which count up through the
  day, that put a morning's partial figure into the week (a strain of 1.0 at 13:00 beside whole days near 10), so
  the week read low until midnight, on the screen and in the weekly review's text. Their 7 days are now the 7
  whole days before today; today's figure so far still shows in its own column, and the screen's note says so.
  Every other strap metric is settled by the morning and keeps the spec's week. This departs from the spec's
  wording, not its aim: a comparison with the user's own recent days.
- **One-sided questions:** a yes/no question needs 10 days each way. One answered the same way nearly every day
  (ate lunch, took a daily supplement) sat under "Still collecting" for good, which read as if waiting would help.
  A question answered on 60 days or more whose rarer answer is still under 10 is now listed apart: "answered the
  same way nearly every day", with the other answer's count. It is still tried, unchanged, once it has the days.
- **Plurals:** the training card's session counts use plural strings ("1 session").

### D-057 A backup file for the fitness data

- **The gap:** what the fitness modules keep was on the phone only: the food and gym databases, the progress
  photos, the running experiment and the AI choices. NOOP's `.noopbak` holds NOOP's own database (strap data,
  journal, mood, and the Strength workouts the gym copies there, D-039) and none of the fork's files. NOOP's
  `data_extraction_rules.xml` keeps every file out of Android backup and device transfer. The Phase 7 export
  went with the rest of Phase 7. So a lost or reset phone, or uninstalling the app, lost all of it.
- **What:** a new module, `feature-backup`, behind a "Fitness backup" row in the More page's Fitness group.
  "Back up now" saves one ZIP, `noop-fitness-<date>.zip`, wherever the user picks in Android's save dialog
  (Drive, Downloads). "Restore from a backup" reads one back. Nothing goes over the network: the file goes only
  where the user sends it, the same boundary as NOOP's own export. It is not added to `.noopbak`, whose format
  is a contract with the Apple app.
- **In the file:** `manifest.json` (format, time, app version, each database's schema version), both
  databases, `prefs.json` (`fitness_insights` and `fitness_ai`, values tagged with their types) and `photos/`.
  Left out: `fitness_ai_secrets` (the Claude key, which is bound to this phone's Keystore and would not decrypt
  elsewhere anyway), the on-device model (re-downloadable, and in the helper app), test-only preferences, and
  the exercise pictures (assets). The file is not encrypted, and the screen says so.
- **Saving:** NOOP's `DataBackup` method. Checkpoint the write-ahead log, copy each database while holding its
  write transaction, `quick_check` the copy, then read the written file back and compare its entry names
  (`ZipInputStream` checks each entry's CRC along the way). `VACUUM INTO` would need API 30; minSdk is 26.
- **Restoring:** the picked file is untrusted.
  - Only names the format writes are kept: no paths, and photo names must be plain names with a picture
    extension. Every entry is capped, and nothing is written outside a cache folder.
  - Each database is then checked: SQLite header, `quick_check`, `user_version` from 1 to the current version,
    the tables that make it this app's, and the columns the dialog counts.
  - The dialog shows what the backup holds next to what the phone holds now. It says that everything in Train
    and Meals is replaced, photos included, and that anything logged since the backup is lost.
  - On confirm, each graph closes its database and holds every other caller off (`whileClosed`). The current
    files are copied aside and the backup's go in. Each is then opened through Room, which migrates an older
    backup and refuses a schema it cannot use. On any failure the old files go back and nothing has changed.
  - Preferences are replaced through SharedPreferences. Photos are added; one with the same name is the same
    shot.
  - The app then restarts, as NOOP's restore does, so no screen keeps a closed database.
- **Photos taken after the backup:** their rows go with the old gym database, so the Body screen's orphan
  cleanup (D-041) deletes their files later. The confirm text says photos are replaced. Keeping them would mean
  merging two gym histories, which a restore does not try.
- **Cost:** two small hooks in each graph (`database`, `whileClosed`), `VERSION` constants on both databases,
  and `AiSettings.FILE` made public. The restart ends the strap connection the same way an update does; NOOP
  reconnects when it opens.
- **Not done:** a scheduled backup. Android's own backup stays off, as NOOP chose for its data. A scheduled one
  would need a folder grant (`OpenDocumentTree`), as NOOP's own automatic backup has; it can come later.

### D-059 Meal planning

- **What:** Phase 9 of the spec. A Monday to Sunday plan under Meals, with the log's four slots, for the current
  week and the next four; earlier weeks are read-only. Weeks start on Monday whatever the phone's locale, as the
  spec says.
- **Storage:** `fitness_food.db` version 3 adds three tables and changes none: `plan_item`, `plan_batch` and
  `shopping_tick`. The migration's SQL is Room's own from the exported schema, pinned by a test that builds a
  version 2 file with a row in every table. A fitness backup copies the database file, so it carries the plan,
  and a version 2 backup is migrated by Room when it is restored (tested).
- **A planned item** copies the food's name, brand and values per 100 g, as a log entry does, and its totals are
  worked out the same way, so a planned day and the same items logged add up to the same numbers (tested). A
  saved meal is planned food by food, as logging it does.
- **Eaten** writes a normal log entry from the planned item's food and values and links it. The item counts as
  eaten only while that entry exists: deleting the entry puts the item back as planned, so the plan can never
  claim more than the log holds. "Change amount" logs the amount typed and the item takes it, so the plan and the
  log agree. A plan never touches the bars or the insights until it is logged.
- **Copies** (a day forward, a week forward, "repeat last week") go only to today and later: a copy into a day
  already gone would only show up as uneaten. "Replace" takes off what is still only planned on the target days;
  what was eaten or skipped stays.
- **Shopping list:** what is still planned in the days picked (eaten and skipped items are bought or not
  needed), recipes through their ingredients scaled by the finished weight, recipes inside recipes followed up
  to six deep. A line's unit is the one the food was planned in, else its first unit that is not a hand portion
  or a recipe portion. A tick keeps the grams it was ticked at, so a plan that grows afterwards shows what is
  still to buy. The days picked are kept; once they have all passed, the list starts again from the next seven
  days without ticks, and picking days that do not overlap the old ones also starts afresh.
- **Batch cooking:** a batch needs the recipe's portion count, as the portion size is the recipe's finished
  weight over it. Cooking more portions than the recipe makes buys more. The shopping list buys the whole batch
  once, on the day it is cooked, and leaves its portions out. Portions without a slot stay on the batch, frozen;
  a skipped portion goes back to them. A copied portion stays a portion while the batch has some to give, then
  is planned as the recipe, which the list buys. Removing a batch takes its portions still only planned; eaten
  and skipped ones keep their values.
- **Screens:** a calendar button on the Meals screen opens the week: a strip of its seven days, each showing
  how much of the protein target its plan covers, then the day picked with the two target bars (protein first),
  "what fits" and the four slots. Foods are planned through the same add and amount screens as logging; for a
  plan slot the add screen also lists the recipes, as planning works from them. The shopping list and "Cook a
  recipe" are in the week's top bar and menu; copying a day (to any of the next 14 days) and clearing it are in
  the day's menu.
- **Today's screen** shows the plan for today and earlier days, so a meal planned yesterday can still be logged;
  a day ahead is planned in the week view. Planned items sit dimmed under the slot's logged ones with Eaten,
  Change amount and Skip, and a skipped one can be put back. When every planned item is logged or skipped, the
  day's tick row says so; the user still ticks it.
- **"What fits" on a planned day** asks which meal the pick goes in, as nothing tells it the time.
- **Copy and Share** on the shopping list send plain text of what is still to buy, only when tapped.

### D-060 Fluids on the Meals screen

- **What:** today's fluids against a goal on the Meals home screen, as a reminder to drink: what is still to
  drink, a bar, "x of y L", buttons that add 250 ml and 500 ml, and Undo for the last one. A tap on the card
  opens NOOP's own Hydration screen, with the week, other amounts and clearing the day.
- **No second tracker (follows the code):** NOOP already has a hydration log, `HydrationStore`, with a goal,
  `HydrationGoal` (opt-in under Settings, Hydration tracking). A fitness table beside it would give two day
  totals that can disagree (AGENTS.md, "two readouts of one fact"). So the card reads and writes NOOP's store
  through a door, `FluidLog` in `:core-daylog`, which `NoopFluids` in `com.noop.fork` supplies: the day total is
  `HydrationStore.total` (logged by hand plus any Health Connect import), a tap goes through `HydrationStore.log`,
  and Undo through `HydrationStore.remove`, which only takes from what was logged by hand and never goes below
  0. A glass added on Meals is the same glass on NOOP's Hydration screen and Today card (tested against a real
  `WhoopDatabase`).
- **Goal:** NOOP's `HydrationGoal.dailyGoalMl` from the profile's sex and today's effort, resolved as NOOP's
  Hydration screen resolves it, so the two screens show one goal, plus up to 0.7 L on a hard day.
  For men NOOP's figure is 3.7 L. Flag: 3.7 L is the US National Academies' adequate intake of total water for men, which counts the
  water in food (about a fifth); EFSA puts drinks for men at about 2.0 L of 2.5 L total water. The fork keeps
  NOOP's figure so the screens agree; a different goal means changing NOOP's goal as well.
- **When it shows:** today only, since the goal needs the day's effort and the card is a reminder. It does not
  wait for NOOP's Hydration tracking switch: that switch hides NOOP's Today card and gates the Health Connect
  import, not the store. The data sits in NOOP's database (`metricSeries`, source `hydration`), so NOOP's own
  backup carries it and the fitness backup does not.
- **Not counted:** drinks logged as food in Meals (milk, juice, a shake). Counting them would need a third series
  in NOOP's store that NOOP's screens also read, or would count a drink twice when it is both logged and tapped.
  Left out until asked for.
- **Undo** is one step, the last drink added on this screen today, as on NOOP's screen. Taps go through the food
  write queue, so they finish even if the screen closes.

### D-061 A new look and the features that come with it

- **What:** a look and features in the spirit of Aura, an iPhone app built on NOOP, for this Android fork. Aura's
  source is not published: its repository holds a readme, a site and the app file. The look here is drawn from
  scratch after its public screenshots and feature list. No Aura code, logo, artwork or wording is used
  (AGENTS.md, clean-room).
- **The look:** one palette per theme in `AuraTokens`, served through NOOP's own `Palette`, so every existing screen
  follows without being edited. Titles and large figures are in Outfit, text in Instrument Sans, both under the SIL
  Open Font License and shipped with the app. Dark is the default. NOOP's other accents and presets still work.
- **Today:** five score styles (Orb, Glow, Rings, Dials, Classic). Classic keeps NOOP's header and gauges.
- **New pages and features:** Timeline and quick log, Goals and streaks, Body age with its range and factors, Your map,
  Supplements, sharing a day or a session as a picture, settings search, a companion on the Coach page, a session
  against the last five of its sport, a training week on Train, and Sleep, Steps and Vitals widgets.
- **Names:** Charge, Effort and Rest stay. Renaming them would leave NOOP's translations and help texts behind.
- **The bar:** Today, Train, Meals, Sleep, More, as before.
- **One reading, one resolver (AGENTS.md, "two readouts of one fact"):** what the check of every figure found.
  - Rest was worked out again on the widget, in the notification and in the weekly review, and could differ from an
    imported score on Today. All read `RestReading` now.
  - Sleep need and debt had two answers on the Sleep screen: the ring and tile used the imported need, the
    debt card a fixed one. The card follows the ring when such a need exists (`DebtReading`). NOOP's own ledger formula
    is unchanged and still shown without one.
  - The time awake was counted twice on the Sleep screen. Only the stage card states it now.
  - "Week in review" headed a card that averages whatever range is picked, up to a year. It now says the range.
  - After a cold start the score widgets could show dashes for Charge and Effort while the store already held them:
    Glance keeps a session open after drawing and does not read again. They now read while drawing.
  - A carried older night and last night could carry the same date. The label is the day the night ended on.
- **The streak is weekly:** sessions per week against a goal, so a rest day never breaks it.
- **Your map has no map under it:** fetching map tiles would tell a map service where the wearer trains.
- **Where the day log lives:** a preferences file, in the fitness backup. Water, tea, coffee and sessions go to
  the stores NOOP already has, and meals are read from the food log, so no total exists twice. The day log itself
  keeps only the moment, supplements and notes.
- **Left out:** a Bluetooth scale, Fitbit, Strava or Hevy accounts (each needs an API registration
  and an online service; their files can be imported), an energy score (NOOP has no such reading, and inventing one
  would not be a reading), and what only iPhones have.
- **English only:** the new texts sit in `strings_aura.xml`. `Tools/i18n_audit.py` also lists 16 number and unit
  formats, such as a value with "%" or "bpm", as untranslated text.

### D-062 Ages over six months with training, one usual range, and pictures before lists

- **Why:** the weekly fitness age swung by years and sat well away from the age WHOOP itself shows.
  Body age also had to count training, and the long lists of dated readings and the text-only Fitness insights had to
  become charts.
- **What was wrong with the fitness age:** the formula was right, the window was not. NOOP's weekly number read seven
  days, and one quiet week could add years. It also called every day with an Effort of 30 or more a day
  of exercise, which on imported WHOOP strain was nearly every day.
- **Now (`LongAges`, FC-014):** both ages read the last 182 whole days, as WHOOP Age does. A day of exercise needs a
  session of ten minutes or more besides the Effort. Body age gains two inputs: cardio, up to 150 minutes a week at a
  relative risk of 0.69 (Garcia et al. 2023, pubmed.ncbi.nlm.nih.gov/36854652), and strength, up to 30 minutes a week at
  15 % lower risk (Momma et al. 2022, pubmed.ncbi.nlm.nih.gov/35228201). Doing nothing ages as much as the full dose
  rejuvenates. More than those amounts changes nothing, because the reviews do not support more.
- **What it is not:** WHOOP does not publish its formula, so agreement with it is a check and not a proof. With fewer than
  28 nights NOOP's own weekly number stays. The page shows the last four weeks beside the six months.
- **Readings:** fourteen labels and figures were corrected. The most common fault was a reading from an earlier day shown
  as if it were today's; it carries its date now (`Carried`). One rule decides which sleep is the night
  (`mainNightStarts`).
- **One usual range:** a reading's page and the insights drew the middle 80 % of different windows, so they could
  disagree about one night. Both read `UsualRange` in `:core-daylog`: the 90 days before, at least ten readings. Where a
  flag has its own published rule (HRV, D-050), the flag, its picture and its tile all show the flag's own figures.
- **Known offset:** the strap's breathing rate in this app reads about two a minute below the imported WHOOP history,
  so "usual" is too high until about 90 days of its own nights exist. The insights text says so.
- **Pictures first:** a reading's page is a chart, seven days and a bar per week, with the list behind a button. Fitness
  insights shows a score ring, gauges, sparklines and bars; the sentences are one tap away and none was dropped.

### D-063 The Coach can use Gemma on the phone

- **What:** Gemma, in the helper app of D-044, is a fifth provider of the Coach. It needs no key, no account and no
  network, so the Coach works for people who do not want to pay for an API. This extends D-044's list of what the
  helper does. The helper's protocol did not change, so an older helper works with a newer app.
- **A different prompt (`GemmaCoach`):** the model has a small window and does arithmetic badly. It gets short lines with
  every comparison already made ("lower than usual", averages over 7 and 30 days, days since the last workout) and is told
  to copy numbers and never to calculate. The cloud providers' prompt and data table are unchanged.
- **Missing readings are left out,** not written as a dash or zero. The day's Effort is given as "so far" and never
  compared, as it is still counting. The breathing rate is not compared either (D-062, known offset).
- **Its own consent:** letting a model on the phone read the figures is not agreeing to send them to a company. Switching
  from Gemma to a cloud provider therefore starts with the data switch off.
- **Said on the screen:** answers are simpler and can be wrong, and the first one can take a minute.
- **Measured on an emulator without a phone's GPU:** the first answer took 12 to 25
  seconds and later ones 8 to 13. Every figure in the test answers matched the database. The first prompts gave wrong
  verdicts on right numbers (a normal reading called high), which is why the comparisons are made in
  code. The speed on a phone was not measured.
- **The window:** the runtime gives this model 4,096 tokens for the prompt and the answer together, and a digit costs
  about one token. `GemmaCoach` therefore caps the prompt at 5,200 characters and sends the last two turns only.
- **One change in the helper (`GemmaRunner`):** a GPU that loads the model can still fail on its first request. The helper
  now tries the next GPU and CPU pair then, instead of reporting an error each time.
- **Not done:** answers do not stream word by word, because the helper's protocol returns one text. Changing that means
  a new protocol version and a new helper on every phone.

### D-064 A name of its own: Nightjar

- **Why:** a debug build called itself "NOOP Staging", which is the name of NOOP's own test build. A version that looks
  and behaves differently should not carry it, least of all in public.
- **The name:** a nightjar is a bird that rests by day and is awake at night, when a strap gathers most of its readings.
  It is unlike NOOP, WHOOP and Aura, and a web search found no health app that uses it.
- **Where:** the home screen, the title and greetings of the first run, the About card, the shared picture, the trends report and the wordmark on Today,
  all from the one string `app_name`.
- **Where not:** help texts, terms, notifications and "computed by NOOP" still say NOOP. NOOP does that work, and those
  texts exist in nine languages. The application id is unchanged, so an installed app keeps its data.
