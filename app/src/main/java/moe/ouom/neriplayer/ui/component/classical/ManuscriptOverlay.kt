package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliCidOrNull
import moe.ouom.neriplayer.core.classical.manuscript.*
import moe.ouom.neriplayer.data.model.SongItem

/** One small no-network read on identity/revision changes, not on playback progress. */
@Composable
internal fun manuscriptOverlay(
    bv: String?,
    signature: String? = null,
): Pair<Edition?, TitleLanguage> {
    if (bv == null) return null to TitleLanguage.EN
    val context = LocalContext.current.applicationContext
    val revision by manuscriptEditionRevision.collectAsState()
    return key(bv, signature) {
        val value by
            produceState<Pair<Edition?, TitleLanguage>>(
                null to TitleLanguage.EN,
                bv,
                signature,
                revision,
            ) {
                value =
                    withContext(Dispatchers.IO) {
                        val s = ManuscriptStorage(context)
                        s.applied(bv, signature) to s.language()
                    }
            }
        value
    }
}

@Composable
internal fun manuscriptPlayingTitle(song: SongItem?): String? {
    val bv = song?.biliBvidOrNull() ?: return null
    val cid = song.biliCidOrNull() ?: return null
    val (edition, lang) = manuscriptOverlay(bv)
    if (lang == TitleLanguage.ORIGINAL) return null
    return edition?.titleForCid(cid, lang)
}
