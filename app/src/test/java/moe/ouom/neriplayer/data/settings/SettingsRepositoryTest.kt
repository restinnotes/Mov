package moe.ouom.neriplayer.data.settings

import android.content.Context
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.mockito.Mockito.mockStatic
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File

class SettingsRepositoryTest {
    @Test
    fun playbackFadeSettingsDefaultToEnabledWhenUnset() {
        val filesDir = File.createTempFile("neriplayer-settings-fade", "").apply {
            delete()
            mkdirs()
            deleteOnExit()
        }
        val context = mock(Context::class.java)
        `when`(context.filesDir).thenReturn(filesDir)
        `when`(context.applicationContext).thenReturn(context)
        val repository = SettingsRepository(context)

        runBlocking {
            assertTrue(repository.playbackFadeInFlow.first())
            assertTrue(repository.playbackCrossfadeNextFlow.first())
        }
    }

    @Test
    fun enablingDynamicIslandLyricsTurnsOnBluetoothLyricsAndTranslation() {
        val filesDir = File.createTempFile("neriplayer-settings", "").apply {
            delete()
            mkdirs()
            deleteOnExit()
        }
        val context = mock(Context::class.java)
        `when`(context.filesDir).thenReturn(filesDir)
        `when`(context.applicationContext).thenReturn(context)
        // The production Context delegate is process-wide. Isolate mutations from tests
        // of defaults, and use atomic replacement on Windows where File.renameTo fails.
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val store = PreferenceDataStoreFactory.create(
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) {
                File(filesDir, "settings.preferences_pb").toOkioPath()
            },
            scope = scope
        )
        try {
            mockStatic(Class.forName("moe.ouom.neriplayer.data.settings.SettingsStoreKt")).use {
                `when`(context.dataStore).thenReturn(store)
                val repository = SettingsRepository(context)
                runBlocking {
                    repository.setExternalBluetoothLyricsEnabled(false)
                    repository.setExternalBluetoothTranslationEnabled(false)
                    repository.setDynamicIslandLyricsEnabled(true)

                    assertTrue(repository.externalBluetoothLyricsEnabledFlow.first())
                    assertTrue(repository.externalBluetoothTranslationEnabledFlow.first())
                    assertTrue(repository.dynamicIslandLyricsEnabledFlow.first())
                }
            }
        } finally {
            scope.cancel()
        }
    }
}
