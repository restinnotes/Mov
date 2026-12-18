package moe.ouom.neriplayer.ui.component.classical

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.*
import moe.ouom.neriplayer.core.classical.formatClassicalDuration
import moe.ouom.neriplayer.core.classical.queue.sharedBiliVideoInfoCache
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

// Only called when the listener opens the sheet; no playback-position observer or background polling.
private suspend fun loadPlayingChapters(song: SongItem): BiliPartChapters {
    val client = PlayerManager.biliClient
    val aid = song.audioId?.toLongOrNull()?.takeIf { it > 0 }
    val cid = song.biliCidOrNull()
    val bvid = song.biliBvidOrNull()
    val cached = bvid?.let(sharedBiliVideoInfoCache::get)
    if (cid != null && aid != null) {
        return client.getPartChapters(aid, cid, cached?.pages?.firstOrNull { it.cid == cid }?.page)
    }
    // Whole-video search items may have no CID; use playback's exact selection rule.
    val info = cached ?: bvid?.let { client.getVideoBasicInfoByBvid(it) }
    if (info != null) {
        val part = selectBiliPlaybackPage(info.pages, song.name, cid) ?: error("Unknown Bilibili part")
        return client.getPartChapters(info.aid, part.cid, part.page)
    }
    val resolved = resolveBiliSong(song, client) ?: error("Unknown Bilibili video")
    return client.getPartChapters(resolved.avid, resolved.cid, resolved.pageInfo?.page)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliChapterSheet(
    song: SongItem,
    seekEnabled: Boolean,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
    load: suspend (SongItem) -> BiliPartChapters = ::loadPlayingChapters
) {
    val key = song.stableKey()
    var timeline by remember(key) { mutableStateOf<BiliPartChapters?>(null) }
    var failed by remember(key) { mutableStateOf(false) }
    var attempt by remember(key) { mutableIntStateOf(0) }
    val context = LocalContext.current
    LaunchedEffect(key, attempt) {
        failed = false
        try {
            timeline = load(song)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.classical_chapters), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            val (edition,lang) = manuscriptOverlay(song.biliBvidOrNull())
            val (part, localOnly) = moe.ouom.neriplayer.core.classical.manuscript.manuscriptTimeline(
                timeline, failed, song.biliCidOrNull(), song.audioId?.toLongOrNull(), edition, lang)
            if(localOnly) Text(stringResource(R.string.manuscript_local_chapters),modifier=Modifier.padding(horizontal=20.dp),
                style=MaterialTheme.typography.labelMedium)
            when {
                (failed && !localOnly) || (timeline != null && part == null) -> {
                    Text(stringResource(R.string.classical_chapters_failed), modifier = Modifier.padding(horizontal = 20.dp))
                    TextButton(onClick = { attempt++ }, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text(stringResource(R.string.classical_parts_retry))
                    }
                }
                part == null -> CircularProgressIndicator(modifier = Modifier.padding(20.dp))
                part.chapters.isEmpty() -> Text(stringResource(R.string.classical_chapters_empty),
                    modifier = Modifier.padding(20.dp))
                else -> LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                    items(part.chapters, key = { it.startSeconds }) { chapter ->
                        val url = part.shareUrl(chapter)
                        ListItem(
                            headlineContent = { Text(chapter.label) },
                            leadingContent = { Text(formatClassicalDuration(chapter.startMs)) },
                            trailingContent = {
                                if (url != null) IconButton(onClick = {
                                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                        .putExtra(Intent.EXTRA_TEXT, "${chapter.label}\n$url")
                                    context.startActivity(Intent.createChooser(send, null))
                                }) { Icon(Icons.Outlined.Share, stringResource(R.string.classical_chapter_share, chapter.label)) }
                            },
                            modifier = Modifier.clickable(enabled = seekEnabled) { onSeek(chapter.startMs) }
                        )
                    }
                }
            }
        }
    }
}
