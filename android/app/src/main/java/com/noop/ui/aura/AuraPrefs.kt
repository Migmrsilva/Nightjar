package com.noop.ui.aura

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.noop.ui.NoopPrefs

/** FORK: how Today draws the three scores (docs/FORK_CHANGES.md, FC-013). */
enum class HeroStyle(val raw: String, @StringRes val label: Int) {
    ORB("orb", fitness.ui.R.string.aura_style_orb),
    GLOW("glow", fitness.ui.R.string.aura_style_glow),
    RINGS("rings", fitness.ui.R.string.aura_style_rings),
    DIALS("dials", fitness.ui.R.string.aura_style_dials),

    /** The upstream header and hero card, with their own settings. */
    CLASSIC("classic", fitness.ui.R.string.aura_style_classic),
}

/** FORK: the look's own settings, readable from composition and kept in NOOP's preferences. */
object AuraPrefs {
    private const val KEY_HERO = "noop.fork.aura.heroStyle"

    private const val KEY_SESSIONS = "noop.fork.aura.weeklySessions"

    /** Sessions a week that keep the training streak going. */
    const val DEFAULT_SESSIONS = 3

    var heroStyle by mutableStateOf(HeroStyle.ORB)
        private set

    var weeklySessions by mutableStateOf(DEFAULT_SESSIONS)
        private set

    fun load(context: Context) {
        val raw = NoopPrefs.of(context).getString(KEY_HERO, null)
        heroStyle = HeroStyle.entries.firstOrNull { it.raw == raw } ?: HeroStyle.ORB
        weeklySessions = NoopPrefs.of(context).getInt(KEY_SESSIONS, DEFAULT_SESSIONS).coerceIn(1, 7)
    }

    fun setWeeklySessions(context: Context, value: Int) {
        weeklySessions = value.coerceIn(1, 7)
        NoopPrefs.of(context).edit().putInt(KEY_SESSIONS, weeklySessions).apply()
    }

    fun setHeroStyle(context: Context, style: HeroStyle) {
        heroStyle = style
        NoopPrefs.of(context).edit().putString(KEY_HERO, style.raw).apply()
    }
}
