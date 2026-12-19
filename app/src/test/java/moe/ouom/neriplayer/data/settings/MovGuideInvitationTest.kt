package moe.ouom.neriplayer.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MovGuideInvitationTest {
    @get:Rule val folder = TemporaryFolder()

    private suspend fun useStore(file: File, block: suspend (DataStore<Preferences>) -> Unit) {
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(job + Dispatchers.IO),
            produceFile = { file }
        )
        try { block(store) } finally { job.cancelAndJoin() }
    }

    @Test fun freshInstallIsOfferedOnceEvenIfTheAppClosesWithoutDismissing() = runBlocking {
        val file = File(folder.root, "fresh.preferences_pb")
        useStore(file) { store ->
            assertTrue(store.claimMovGuideInvitation())
            assertFalse(store.claimMovGuideInvitation())
        }
        useStore(file) { assertFalse(it.claimMovGuideInvitation()) }
    }

    @Test fun legacyCompletedFlagSuppressesTheOfferAndOtherSettingsAreUntouched() = runBlocking {
        val file = File(folder.root, "upgrade.preferences_pb")
        val untouched = stringPreferencesKey("another_setting")
        useStore(file) { store ->
            store.edit { it[SettingsKeys.STARTUP_ONBOARDING_COMPLETED] = true; it[untouched] = "keep" }
        }
        useStore(file) { store ->
            val before = store.data.first().asMap()
            assertFalse(store.claimMovGuideInvitation())
            assertEquals(before, store.data.first().asMap())
        }
    }

    @Test fun twoHomeInstancesCannotOfferTwiceWhenAnUnfinishedFlagIsPresent() = runBlocking {
        useStore(File(folder.root, "race.preferences_pb")) { store ->
            store.edit { it[SettingsKeys.STARTUP_ONBOARDING_COMPLETED] = false }
            val outcomes = coroutineScope {
                List(4) { async(Dispatchers.Default) { store.claimMovGuideInvitation() } }.awaitAll()
            }
            assertEquals(1, outcomes.count { it })
            assertEquals(true, store.data.first()[SettingsKeys.STARTUP_ONBOARDING_COMPLETED])
        }
    }
}
