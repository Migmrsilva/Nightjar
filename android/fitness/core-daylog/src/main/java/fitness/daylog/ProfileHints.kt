package fitness.daylog

/**
 * Body stats the strap app already holds, offered as the starting point when food targets are set up. They are
 * only a suggestion: the user checks and confirms them on the targets screen, and the food module keeps its own
 * copy (spec: personal stats are entered at onboarding, never hardcoded).
 */
data class ProfileHint(
    /** "male", "female" or anything else the strap app stores; null when unknown. */
    val sex: String?,
    val age: Int?,
    val heightCm: Double?,
    val weightKg: Double?,
)

fun interface ProfileHints {
    fun current(): ProfileHint
}
