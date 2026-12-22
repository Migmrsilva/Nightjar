# Data bundled in `:feature-gym`

## free-exercise-db

- **File:** `src/main/assets/free-exercise-db/exercises.json` (880 exercises).
- **Source:** <https://github.com/yuhonas/free-exercise-db>, `dist/exercises.json` at commit
  `1932bd844ae839ec2d9bcdc95be43f49636ee0d4` (2026-12-06).
- **SHA-256:** `213242e1b38e1f4519e1b65824c8af1a188e19693477fdfced65e063c4fb1069` (checked by
  `FreeExerciseDbTest`).
- **License:** The Unlicense (public domain). No attribution is required; the project is credited here
  and on the About screen anyway.
- **Not bundled:** the exercise images. They are not public domain, so the repository and public builds
  carry text instructions only (docs/DECISIONS.md, D-017). A personal debug build can show them:
  run `tools/prepare_exercise_images.py OUT_DIR` (Python 3.9+ and Pillow), then add
  `fitness.gymAssets=OUT_DIR` to `android/local.properties`. Never commit OUT_DIR (D-024).

### Updating the snapshot

1. Download `dist/exercises.json` from a newer commit and replace the file.
2. Update the commit, date and SHA-256 above, the hash in `FreeExerciseDbTest`, and
   `FreeExerciseDb.VERSION`. A new version makes the app re-import the library on next launch, keeping
   custom exercises and the user's edits.
3. Run `ExerciseClassifierTest`: new exercises may need a keyword in `ExerciseClassifier`.
