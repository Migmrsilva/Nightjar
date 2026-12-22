package com.noop.widget

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import com.noop.ui.AppearanceMode
import com.noop.ui.Palette
import com.noop.ui.PaletteTokens
import com.noop.ui.aura.AuraDarkTokens
import com.noop.ui.aura.AuraLightTokens

/**
 * Whether a widget should draw dark, resolved the way every widget in this package resolves it.
 *
 * This lived as four byte-identical copies, one per widget. It is extracted because a FIFTH reader
 * arrived that must not disagree with them: [RenderedGate] decides whether a push is worth sending, and
 * the appearance is an input the widgets read at composition rather than one the snapshot carries. A
 * gate that resolved the theme even slightly differently would decline a push the widgets needed, and
 * the widget would sit in the wrong colours until something unrelated moved.
 *
 * The in-app override wins; "system" falls back to the configuration's night mode. Defaults to dark on
 * any failure, matching what the four copies did.
 */
internal object WidgetTheme {

    fun isDark(context: Context): Boolean = runCatching {
        when (context.getSharedPreferences("noop_prefs", Context.MODE_PRIVATE)
            .getString("theme.appearance", AppearanceMode.DARK.storageValue)) { // FORK: the app's own default (FC-013).
            "light" -> false
            "dark" -> true
            else -> (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
    }.getOrDefault(true)
}

/**
 * FORK: every widget's colours, taken from the app's own palettes (docs/FORK_CHANGES.md, FC-013). Glance composes
 * outside the app theme, so nothing here reads Palette's live state; the two token sets are plain values.
 */
internal object WidgetColors {
    fun tokens(dark: Boolean): PaletteTokens = if (dark) AuraDarkTokens else AuraLightTokens

    fun surface(dark: Boolean): Color = tokens(dark).cardFillBottom
    fun text(dark: Boolean): Color = tokens(dark).textPrimary
    fun soft(dark: Boolean): Color = tokens(dark).textTertiary

    /** A Charge score on the ramp the app paints it with. */
    fun charge(pct: Int, dark: Boolean): Color = tokens(dark).run {
        Palette.sample(listOf(0f to recovery000, 0.30f to recovery030, 0.55f to recovery055, 0.78f to recovery078, 1f to recovery100), pct / 100f)
    }
}
