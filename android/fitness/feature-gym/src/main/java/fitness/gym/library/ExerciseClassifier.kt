package fitness.gym.library

/**
 * Adds the fields the spec asks for and free-exercise-db lacks: movement pattern, compound or not, and the
 * default weight increment. Pure Kotlin, unit tested over the whole bundled file.
 *
 * Movement pattern rules, in order (the first that applies wins):
 * 1. Stretching, cardio and plyometrics get no pattern: they never fill a lifting slot.
 * 2. Name keywords, family by family in [KEYWORDS] order. Order matters: "clean and jerk" is a hinge,
 *    "sled row" a row, "drag curl" a curl. An isolation keyword on an abdominals exercise means core.
 * 3. Calves, forearms or neck as the primary muscle: isolation. This comes after the carry keywords
 *    (a farmer's walk lists forearms) but before the squat ones ("calf press on the leg press machine").
 * 4. The dataset marks it isolation: core for abdominals, otherwise isolation.
 * 5. Abdominals as the primary muscle: core.
 * 6. A compound the names did not place: by primary muscle and push or pull.
 * 7. Nothing fits: no pattern. The user can set one per exercise.
 *
 * Increments follow the spec: 5 kg for lower body, 2.5 kg for upper body. Lower body means a squat,
 * hinge or lunge pattern, or a lower-body primary muscle.
 */
object ExerciseClassifier {

    const val UPPER_BODY_INCREMENT_KG = 2.5
    const val LOWER_BODY_INCREMENT_KG = 5.0

    data class Classification(
        val movementPattern: MovementPattern?,
        val isCompound: Boolean,
        val incrementKg: Double,
    )

    fun classify(raw: RawExercise): Classification {
        val pattern = movementPattern(raw)
        val primary = raw.primaryMuscles.mapNotNull(Muscle::fromKey)
        val isCompound = when (raw.mechanic?.lowercase()) {
            "compound" -> pattern != MovementPattern.ISOLATION && pattern != MovementPattern.CORE
            "isolation" -> false
            else -> pattern?.compound ?: false
        }
        return Classification(
            movementPattern = pattern,
            isCompound = isCompound,
            incrementKg = defaultIncrementKg(pattern, primary),
        )
    }

    /** The spec's default increment. Also used for custom exercises. */
    fun defaultIncrementKg(pattern: MovementPattern?, primaryMuscles: List<Muscle>): Double {
        val lowerBody = pattern in LOWER_BODY_PATTERNS || primaryMuscles.any { it.lowerBody }
        return if (lowerBody) LOWER_BODY_INCREMENT_KG else UPPER_BODY_INCREMENT_KG
    }

    fun toExercise(raw: RawExercise): Exercise {
        val c = classify(raw)
        return Exercise(
            id = raw.id,
            name = raw.name,
            equipment = Equipment.fromKey(raw.equipment),
            primaryMuscles = raw.primaryMuscles.mapNotNull(Muscle::fromKey),
            secondaryMuscles = raw.secondaryMuscles.mapNotNull(Muscle::fromKey),
            category = raw.category,
            level = raw.level,
            instructions = raw.instructions,
            movementPattern = c.movementPattern,
            isCompound = c.isCompound,
            incrementKg = c.incrementKg,
            isCustom = false,
        )
    }

    private val LOWER_BODY_PATTERNS = setOf(MovementPattern.SQUAT, MovementPattern.HINGE, MovementPattern.LUNGE)

    private val NOT_LIFTING = setOf("stretching", "cardio", "plyometrics")

    private val ALWAYS_ISOLATION = setOf(Muscle.CALVES, Muscle.FOREARMS, Muscle.NECK)

    /** A keyword family. [pattern] null means "no pattern" (conditioning drills named like lifts). */
    private class Family(val pattern: MovementPattern?, val phrases: List<Regex>)

    private fun family(pattern: MovementPattern?, vararg phrases: String) = Family(
        pattern,
        phrases.map { Regex("(^|[^a-z])" + Regex.escape(it) + "($|[^a-z])") },
    )

    /** Checked in this order; see the class comment. */
    private val KEYWORDS: List<Family> = listOf(
        family(null, "battling ropes"),
        family(MovementPattern.CORE, "get-up", "getup", "flutter"),
        family(MovementPattern.LUNGE, "lunge", "lunges", "split squat", "split squats", "step-up", "step-ups",
            "step up", "step ups", "stepup", "bulgarian"),
        family(MovementPattern.HINGE, "deadlift", "deadlifts", "romanian", "rdl", "good morning", "good mornings",
            "hip thrust", "hip thrusts", "glute bridge", "butt lift", "glute ham", "swing", "swings", "rack pull",
            "rack pulls", "pull through", "pull-through", "hyperextension", "hyperextensions", "back extension",
            "clean", "cleans", "snatch", "snatches", "stiff-legged", "stiff legged", "stiff-leg", "stiff leg",
            "tire flip", "load"),
        family(MovementPattern.ISOLATION, "curl", "curls", "raise", "raises", "fly", "flys", "flye", "flyes",
            "crossover", "cross over", "pullover", "rotation", "kickback", "kickbacks", "extension", "extensions",
            "hip flexion",
            "monster walk"),
        family(MovementPattern.VERTICAL_PULL, "pull-up", "pull-ups", "pullup", "pullups", "pull up", "pull ups",
            "chins", "grip chin", "chin-up", "chin-ups", "chinup", "chinups", "pulldown", "pulldowns", "pull-down",
            "pull-downs", "lat pull", "upright", "muscle up", "high pull"),
        family(MovementPattern.HORIZONTAL_PULL, "row", "rows", "rowing", "face pull", "face pulls"),
        family(MovementPattern.CARRY, "carry", "carries", "farmer", "farmers", "yoke", "suitcase", "walk",
            "sled", "backward drag", "conan's wheel"),
        family(MovementPattern.VERTICAL_PUSH, "overhead press", "military press", "shoulder press", "push press",
            "jerk", "arnold press", "handstand", "pike push-up", "pike push-ups", "behind the neck press",
            "seated barbell press", "standing barbell press", "standing dumbbell press", "seated dumbbell press"),
        family(MovementPattern.HORIZONTAL_PUSH, "bench press", "push-up", "push-ups", "pushup", "pushups",
            "push up", "push ups", "dip", "dips", "chest press", "floor press", "board press", "close-grip press"),
        family(MovementPattern.SQUAT, "squat", "squats", "leg press"),
    )

    /** Families before this index may outrank a small-muscle isolation; those after may not (rule 3). */
    private val SMALL_MUSCLE_CHECK_BEFORE = KEYWORDS.indexOfFirst { it.pattern == MovementPattern.VERTICAL_PUSH }

    private fun movementPattern(raw: RawExercise): MovementPattern? {
        if (raw.category?.lowercase() in NOT_LIFTING) return null

        val primary = raw.primaryMuscles.firstNotNullOfOrNull(Muscle::fromKey)
        // "Front squat (clean grip)" names a grip, not the clean.
        val name = raw.name.lowercase().replace("clean grip", "")

        KEYWORDS.forEachIndexed { index, family ->
            if (index == SMALL_MUSCLE_CHECK_BEFORE && primary in ALWAYS_ISOLATION) return MovementPattern.ISOLATION
            if (family.phrases.any { it.containsMatchIn(name) }) {
                return if (family.pattern == MovementPattern.ISOLATION && primary == Muscle.ABDOMINALS) {
                    MovementPattern.CORE
                } else {
                    family.pattern
                }
            }
        }

        val mechanic = raw.mechanic?.lowercase()
        if (mechanic == "isolation") {
            return if (primary == Muscle.ABDOMINALS) MovementPattern.CORE else MovementPattern.ISOLATION
        }
        if (primary == Muscle.ABDOMINALS) return MovementPattern.CORE
        if (mechanic != "compound") return null

        val pulls = raw.force?.lowercase() == "pull"
        return when (primary) {
            Muscle.QUADRICEPS -> MovementPattern.SQUAT
            Muscle.HAMSTRINGS, Muscle.GLUTES, Muscle.LOWER_BACK -> MovementPattern.HINGE
            Muscle.CHEST -> MovementPattern.HORIZONTAL_PUSH
            Muscle.SHOULDERS -> if (pulls) MovementPattern.HORIZONTAL_PULL else MovementPattern.VERTICAL_PUSH
            Muscle.TRICEPS -> if (pulls) null else MovementPattern.HORIZONTAL_PUSH
            Muscle.LATS -> MovementPattern.VERTICAL_PULL
            Muscle.MIDDLE_BACK -> MovementPattern.HORIZONTAL_PULL
            Muscle.TRAPS -> if (pulls) MovementPattern.VERTICAL_PULL else MovementPattern.ISOLATION
            Muscle.BICEPS, Muscle.ADDUCTORS, Muscle.ABDUCTORS -> MovementPattern.ISOLATION
            else -> null
        }
    }
}
