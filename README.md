<h1 align="center">Nightjar</h1>

<p align="center"><b>Your WHOOP strap, your data, on your Android phone. No account and no subscription to this app.</b><br>An enhanced version of NOOP for Android.</p>

<p align="center">
  <img src="docs/assets/nightjar/today.png" alt="Today: scores, sleep and training" width="180">
  <img src="docs/assets/nightjar/sleep.png" alt="Sleep: last night's score and stages" width="180">
  <img src="docs/assets/nightjar/train.png" alt="Train: routines and the training week" width="180">
  <img src="docs/assets/nightjar/bodyage.png" alt="Body age with its factors" width="180">
  <img src="docs/assets/nightjar/insights.png" alt="Fitness insights: today against your normal" width="180">
</p>
<p align="center"><sub>Screenshots show made-up demo data.</sub></p>

Nightjar is a personal, non-commercial version of **[NOOP](https://github.com/ryanbr/noop)**, the local-first companion app
for WHOOP straps, with a new look and with training, food and an on-device coach added. It is for Android only.

NOOP does the hard part: the Bluetooth connection, the decoding and the scoring. **The original project lives at
[github.com/ryanbr/noop](https://github.com/ryanbr/noop)**; its README is kept here as
[`README_NOOP.md`](README_NOOP.md). If you want the original app, or an iPhone or Mac version, go there.

The look and several features were inspired by Aura, an iPhone app that is also built on NOOP. Nightjar is not Aura, and it
is not made or endorsed by the people behind Aura, NOOP or WHOOP. It contains no Aura code, artwork or text.

The name comes from a bird that rests by day and is awake at night, which is when a strap gathers most of its readings.
Help texts and terms inside the app still say NOOP, because NOOP does that part of the work.

## What it adds to NOOP

- **A new look** on every screen, dark and light, with five styles for the scores on Today.
- **Train:** routines, a program builder, set logging with a rest timer, suggested weights, guided intervals with
  live heart rate, body measurements and progress photos. Finished workouts count in NOOP's own activity.
- **Meals:** a food log with 4,379 everyday foods, a barcode scanner, recipes, targets, a weekly plan with a shopping
  list, and fluids.
- **Body age and fitness age over six months** instead of seven days, with your training as an input.
- **Insights:** what goes together with your recovery, HRV and sleep, with ranges and a record of how often each
  warning was right.
- **A Coach without a paid key:** Gemma can run on the phone itself through a small helper app. It is simpler than the
  cloud models and can be wrong. A cloud model with your own key, or your own server, also works.
- **Timeline, goals and streaks, supplements, a training map, and widgets** for sleep, steps and vitals.

## What to expect

- **This is a hobby project.** It has been used with one phone and one strap. Expect rough edges.
- **WHOOP 4.0 is NOOP's supported path.** On a WHOOP 5.0 or MG, live heart rate works, but sleep, HRV and recovery from
  the strap alone are still experimental. See [NOOP's notes on the 5.0 and MG](README_NOOP.md#whoop-50--mg-analysis-limits).
- **You can bring your history:** NOOP imports the data export you can request from WHOOP.
- **Scores are estimates.** They are not WHOOP's own numbers and will differ from them. Body age is a rough guide.
- **Not a medical device.** Do not use it to diagnose or treat anything. See [`DISCLAIMER.md`](DISCLAIMER.md) and
  [`TERMS.md`](TERMS.md).
- **New screens are in English only.** NOOP's own screens keep their translations.

## Install

There is no ready-made app file here yet, so you build it yourself. You need Android 8 or newer on the phone,
[JDK 17](https://adoptium.net/) or newer, and the Android SDK (it comes with
[Android Studio](https://developer.android.com/studio)).

```bash
git clone --depth 1 https://github.com/Migmrsilva/Nightjar.git
cd Nightjar/android
./gradlew assembleFullDebug
```

The app is then at `android/app/build/outputs/apk/full/debug/app-full-debug.apk`. Copy it to the phone and open it, or
run `adb install` on it.

- To look around without a strap, build `assembleDemoDebug` instead. It is filled with made-up data.
- This build installs next to NOOP and does not replace it. A strap talks to one app at a time, so disconnect it in the
  WHOOP app or NOOP first.
- The daily update check is still NOOP's and tells you about **NOOP's** releases, not this version's. You can turn it off
  in Settings.

**Gemma for the Coach (optional).** The helper is a separate app and needs Android 10 and JDK 21. Its first screen
downloads the model, which is a large file.

```bash
cd android/fitness/ai-helper
./gradlew assembleDebug
```

## Privacy

Your data stays in a database on the phone. There is no server behind this app and no tracking. It goes online only for:

- what NOOP itself does, listed in [NOOP's network inventory](docs/PRIVACY_SECURITY.md#11-network-paths-canonical-inventory);
- the barcode scanner, which asks [Open Food Facts](https://world.openfoodfacts.org/) about the code you scanned;
- an AI provider, only after you choose one. With Gemma nothing you ask leaves the phone; only the model is downloaded once.

## Problems and ideas

Please open an issue **in this repository** for anything about this version, and not at NOOP: its maintainers did not
make these changes. Never post a strap log or a backup without looking through it first, because it holds health data.

## How it is built

Kotlin, Jetpack Compose and Room. The added features live in `android/fitness/` and in a few new folders inside the app;
edits to NOOP's own files are kept small and marked `// FORK:`.

- [`docs/FORK_CHANGES.md`](docs/FORK_CHANGES.md): every NOOP file that was changed, and why.
- [`docs/DECISIONS.md`](docs/DECISIONS.md): the choices behind the features, with sources for the formulas.
- [`docs/NOOP_MAP.md`](docs/NOOP_MAP.md): where things are in NOOP's Android app.

## Licence and credits

[PolyForm Noncommercial 1.0.0](LICENSE), the same as NOOP: free to use, change and share for anything that is not
commercial. Required Notice: Copyright 2026 NoopApp.

- **[NOOP](https://github.com/ryanbr/noop)** and everyone credited in [`ATTRIBUTION.md`](ATTRIBUTION.md) and
  [`NOTICE`](NOTICE).
- **Exercises:** [free-exercise-db](https://github.com/yuhonas/free-exercise-db), public domain, text only.
- **Foods:** USDA FoodData Central, public domain, and Open Food Facts under the ODbL.
- **Fonts:** Outfit and Instrument Sans, SIL Open Font License.

"WHOOP" is a trademark of WHOOP, Inc. and is used here only to say which hardware the app works with.
