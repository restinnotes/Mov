package moe.ouom.neriplayer.data.search

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import moe.ouom.neriplayer.core.logging.NPLogger

private const val TAG = "ClassicalSearchPreference"
private val DefaultModeKey = stringPreferencesKey("classical_default_search_mode_v1")
private val AggregateSourcesKey = stringSetPreferencesKey("classical_aggregate_sources_v1")

private val Context.classicalSearchDataStore by preferencesDataStore(
    name = "classical_search",
    corruptionHandler = ReplaceFileCorruptionHandler {
        NPLogger.e(TAG, "Classical search DataStore is corrupted", it)
        emptyPreferences()
    }
)

internal class ClassicalSearchPreference(context: Context) {
    private val appContext = context.applicationContext

    val settingsFlow: Flow<ClassicalSearchSettings> =
        appContext.classicalSearchDataStore.data.map { prefs ->
            ClassicalSearchSettings(
                mode = ClassicalDefaultSearchMode.fromStorage(prefs[DefaultModeKey])
                    ?: ClassicalDefaultSearchMode.BILIBILI,
                aggregateSources = decodeClassicalAggregateSources(prefs[AggregateSourcesKey])
            )
        }

    suspend fun setScope(settings: ClassicalSearchSettings, updateSources: Boolean) {
        appContext.classicalSearchDataStore.edit { prefs ->
            prefs[DefaultModeKey] = settings.mode.storageName()
            if (updateSources) {
                // A mode-only change must not freeze the default selection or overwrite a saved subset.
                if (settings.aggregateSources == defaultClassicalAggregateSources) prefs.remove(AggregateSourcesKey)
                else prefs[AggregateSourcesKey] = settings.aggregateSources.mapTo(mutableSetOf()) { it.name }
            }
        }
    }
}
