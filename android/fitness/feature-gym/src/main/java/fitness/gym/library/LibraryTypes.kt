package fitness.gym.library

/**
 * Equipment, as free-exercise-db names it. [key] is the dataset's own string and the value stored in the
 * database, so it never changes once shipped.
 *
 * [alwaysAvailable] equipment needs nothing the user has to tick: bodyweight work, and exercises whose
 * equipment the dataset leaves blank or calls "other" (docs/DECISIONS.md, D-018).
 */
enum class Equipment(val key: String, val alwaysAvailable: Boolean = false) {
    BARBELL("barbell"),
    DUMBBELL("dumbbell"),
    EZ_BAR("e-z curl bar"),
    KETTLEBELL("kettlebells"),
    CABLE("cable"),
    MACHINE("machine"),
    BANDS("bands"),
    MEDICINE_BALL("medicine ball"),
    EXERCISE_BALL("exercise ball"),
    FOAM_ROLL("foam roll"),
    BODY_ONLY("body only", alwaysAvailable = true),
    OTHER("other", alwaysAvailable = true);

    companion object {
        /** The dataset's string, or [OTHER] when it is blank or unknown. */
        fun fromKey(key: String?): Equipment = entries.firstOrNull { it.key == key?.trim()?.lowercase() } ?: OTHER

        /** Equipment the user can tick in their profile. */
        val tickable: List<Equipment> = entries.filterNot { it.alwaysAvailable }
    }
}

/** Muscles, as free-exercise-db names them. [key] is the stored value. */
enum class Muscle(val key: String, val lowerBody: Boolean = false) {
    CHEST("chest"),
    SHOULDERS("shoulders"),
    TRICEPS("triceps"),
    BICEPS("biceps"),
    FOREARMS("forearms"),
    LATS("lats"),
    MIDDLE_BACK("middle back"),
    TRAPS("traps"),
    LOWER_BACK("lower back"),
    ABDOMINALS("abdominals"),
    NECK("neck"),
    QUADRICEPS("quadriceps", lowerBody = true),
    HAMSTRINGS("hamstrings", lowerBody = true),
    GLUTES("glutes", lowerBody = true),
    CALVES("calves", lowerBody = true),
    ADDUCTORS("adductors", lowerBody = true),
    ABDUCTORS("abductors", lowerBody = true);

    companion object {
        fun fromKey(key: String?): Muscle? = entries.firstOrNull { it.key == key?.trim()?.lowercase() }
    }
}

/** The spec's movement patterns, used to fill program slots and balance push against pull. */
enum class MovementPattern(val compound: Boolean) {
    SQUAT(true),
    HINGE(true),
    LUNGE(true),
    HORIZONTAL_PUSH(true),
    VERTICAL_PUSH(true),
    HORIZONTAL_PULL(true),
    VERTICAL_PULL(true),
    CARRY(true),
    ISOLATION(false),
    CORE(false);

    companion object {
        fun fromName(name: String?): MovementPattern? = entries.firstOrNull { it.name == name }
    }
}

/** One exercise as the library holds it. Pure Kotlin, no Android or Room types. */
data class Exercise(
    val id: String,
    val name: String,
    val equipment: Equipment,
    val primaryMuscles: List<Muscle>,
    val secondaryMuscles: List<Muscle>,
    /** free-exercise-db category: strength, powerlifting, stretching, cardio and so on. */
    val category: String?,
    val level: String?,
    val instructions: List<String>,
    val movementPattern: MovementPattern?,
    val isCompound: Boolean,
    /** Weight added when progression moves this exercise up (Phase 2). Editable per exercise. */
    val incrementKg: Double,
    val isCustom: Boolean,
) {
    /** Loaded with a barbell, so the plate calculator applies. */
    val usesBarbell: Boolean get() = equipment == Equipment.BARBELL

    /** Usable with the equipment the user ticked (docs/DECISIONS.md, D-018). */
    fun isAvailableWith(owned: Set<Equipment>): Boolean = equipment.alwaysAvailable || equipment in owned
}
