package moe.ouom.neriplayer.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit

/**
 * Older Mov installs already marked the old startup wizard complete. Claim the same flag exactly
 * once, before showing the optional Home help entry. No version-based reset or second preference.
 */
internal suspend fun DataStore<Preferences>.claimMovGuideInvitation(): Boolean {
    var claimed = false
    edit { prefs ->
        if (prefs[SettingsKeys.STARTUP_ONBOARDING_COMPLETED] != true) {
            prefs[SettingsKeys.STARTUP_ONBOARDING_COMPLETED] = true
            claimed = true
        }
    }
    return claimed
}
