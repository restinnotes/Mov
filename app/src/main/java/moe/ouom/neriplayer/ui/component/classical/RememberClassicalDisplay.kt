package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.core.classical.catalog.ClassicalCatalog
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayFields
import moe.ouom.neriplayer.core.classical.catalog.ClassicalDisplayNormalizer
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

/** Repair legacy Bili row titles from local evidence without fetching or rewriting playlists. */
@Composable
internal fun rememberSingleBiliTitle(song: SongItem): String? {
    if (!ClassicalCatalog.enabled || !song.customName.isNullOrBlank()) return null
    val bvid = song.biliBvidOrNull() ?: return null
    val cid = song.biliPlaybackCidOrNull()
    val app = LocalContext.current.applicationContext
    val generation by ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    var title by remember(bvid, cid) { mutableStateOf<String?>(null) }
    LaunchedEffect(app, bvid, cid, generation) {
        title = ClassicalCatalog.cachedSingleBiliTitle(app, "bilibili:$bvid", cid)
    }
    return title
}

// Visible lazy-list rows can mount together. Limit local recognition without an app-wide worker.
private val classicalDisplayJobs = Semaphore(2)

/** Display immediately, then optionally refine with the on-device catalogue; never fetch a title. */
@Composable
internal fun rememberClassicalDisplay(song: SongItem): ClassicalDisplayFields {
    val app = LocalContext.current.applicationContext
    val evidenceGen by ClassicalCatalog.evidenceGenerationFlow.collectAsStateWithLifecycle()
    val stableKey = remember(song) { song.stableKey() }
    val initial = remember(song, evidenceGen) { ClassicalCatalog.displayFields(song) }
    // A reused row must not show the previous song's display fields, even for just one frame.
    var fields by remember(song, evidenceGen) { mutableStateOf(initial) }
    LaunchedEffect(stableKey, song, evidenceGen, app) {
        if (!ClassicalCatalog.enabled) return@LaunchedEffect
        val enriched = try {
            withContext(Dispatchers.Default) {
                ClassicalCatalog.cachedDisplayFields(song) ?: classicalDisplayJobs.withPermit {
                    if (ClassicalCatalog.listeningEvidenceGeneration() != evidenceGen) {
                        return@withPermit null
                    }
                    ClassicalCatalog.cachedDisplayFields(song) ?: run {
                        // recognize uses Dispatchers.IO internally for local SQLite and assets.
                        ClassicalCatalog.recognize(app, song, allowNetwork = false)
                        ClassicalCatalog.cachedDisplayFields(song)
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // A missing/unreadable catalogue should not take down a list row or hide its title.
            null
        }
        if (enriched != null && ClassicalCatalog.listeningEvidenceGeneration() == evidenceGen) {
            fields = enriched
        }
    }
    return fields
}

/** Non-track rows carry no reliable recording identity; do not manufacture a SongItem. */
@Composable
internal fun rememberClassicalTitleDisplay(
    rawTitle: String,
    parentTitle: String? = null,
): ClassicalDisplayFields =
    remember(rawTitle, parentTitle) {
        ClassicalDisplayNormalizer.normalize(rawTitle = rawTitle, parentTitle = parentTitle)
    }
