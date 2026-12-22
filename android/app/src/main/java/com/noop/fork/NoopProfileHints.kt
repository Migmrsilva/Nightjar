package com.noop.fork

import android.content.Context
import com.noop.ui.ProfileStore
import fitness.daylog.ProfileHint
import fitness.daylog.ProfileHints

/**
 * FORK: the strap app's body stats, offered to the food module as a starting point for targets
 * (docs/FORK_CHANGES.md, FC-008).
 *
 * [ProfileStore] answers with defaults (75 kg, 178 cm, male) for values nobody entered, so sex, height and
 * weight are only passed on when its preferences file actually holds them. Age is always derived from a date
 * of birth there, so it is passed as is. The targets screen shows these as suggestions; nothing is saved
 * until the user confirms.
 */
internal class NoopProfileHints(context: Context) : ProfileHints {
    private val appContext = context.applicationContext

    override fun current(): ProfileHint {
        val prefs = appContext.getSharedPreferences(ProfileStore.PREFS, Context.MODE_PRIVATE)
        val profile = ProfileStore(prefs)
        // Key names as ProfileStore stores them; they are part of the .noopbak contract, so they do not move.
        return ProfileHint(
            sex = profile.sex.takeIf { prefs.contains("sex") },
            age = profile.age,
            heightCm = profile.heightCm.takeIf { prefs.contains("height_cm") },
            weightKg = profile.weightKg.takeIf { prefs.contains("weight_kg") },
        )
    }
}
