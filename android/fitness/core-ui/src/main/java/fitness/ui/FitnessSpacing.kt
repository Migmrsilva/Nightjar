package fitness.ui

import androidx.compose.ui.unit.dp

/**
 * Spacing and size tokens for the fitness screens.
 *
 * The values mirror NOOP's `Metrics` (android/app/.../ui/Theme.kt), which library modules cannot import,
 * so fitness screens sit on the same rhythm as NOOP's own (docs/DECISIONS.md, D-016). Colours and type
 * come from `MaterialTheme`, which NOOP's theme fills from its palette (D-009). Check these after each
 * upstream merge, like the version list in app-aligned-versions.gradle.kts.
 */
object FitnessSpacing {
    val space4 = 4.dp
    val space8 = 8.dp
    val space12 = 12.dp
    val space16 = 16.dp
    val space24 = 24.dp

    /** NOOP `Metrics.cardPadding`. */
    val cardPadding = 16.dp

    /** NOOP `Metrics.gap`: between cards. */
    val gap = 12.dp

    /** NOOP `Metrics.sectionGap`: between sections. */
    val sectionGap = 28.dp

    /** The side padding NOOP's `ScreenScaffold` uses. */
    val screenSide = 18.dp

    /** NOOP `Metrics.cardRadius`. */
    val cardRadius = 24.dp

    /** NOOP `Metrics.cornerSm`. */
    val cornerSm = 12.dp

    /**
     * Minimum height for anything tapped mid-set. Material's floor is 48 dp; the logging screen is used
     * with sweaty hands between sets, so its controls go larger (spec: "large touch targets").
     */
    val touchTarget = 56.dp
}
