package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.*
import moe.ouom.neriplayer.core.classical.formatClassicalDuration
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.core.classical.queue.sharedBiliVideoInfoCache
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

internal suspend fun loadPlayingChapters(song: SongItem): BiliPartChapters {
    val client = PlayerManager.biliClient
    val aid = song.audioId?.toLongOrNull()?.takeIf { it > 0 }
    val cid = song.biliPlaybackCidOrNull()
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

/** The portrait pager owns one request for both pages. Cache successful empty responses too. */
@Composable
internal fun rememberPlayingChapters(
    song: SongItem?,
    active: Boolean,
    offlineMode: Boolean,
    load: suspend (SongItem) -> BiliPartChapters = ::loadPlayingChapters
): BiliPartChapters? {
    if (offlineMode || song == null || song.movRecordingSource() != MovRecordingSource.BILIBILI) return null
    val key = song.stableKey()
    // A resolved search result can acquire its playback CID without changing its queue key.
    val cid = song.biliPlaybackCidOrNull()
    var part by remember(key, cid) { mutableStateOf<BiliPartChapters?>(null) }
    LaunchedEffect(key, cid, active) {
        if (active && part == null) {
            try {
                val loaded = load(song)
                ensureActive()
                part = loaded
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No verified chapters: leave the introduction and comments usable.
            }
        }
    }
    return part
}

/** Part of the existing source list, not a second scrolling list or an empty navigation action. */
internal fun LazyListScope.biliChapterItems(
    part: BiliPartChapters?,
    seekEnabled: Boolean,
    onSeek: (Long) -> Unit,
    current: BiliChapter? = null
) {
    if (part == null || part.chapters.isEmpty()) return
    item(key = "chapter-heading") {
        Text(
            stringResource(R.string.classical_chapters),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
    items(part.chapters, key = { "chapter:${part.cid}:${it.startSeconds}" }) { chapter ->
        val isCurrent = chapter == current
        ListItem(
            headlineContent = {
                Text(chapter.label, color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Unspecified)
            },
            leadingContent = {
                val link = if (seekEnabled) sourceTimestampLinkStyle(MaterialTheme.colorScheme.background) else null
                Text(
                    text = formatClassicalDuration(chapter.startMs),
                    color = link?.color ?: Color.Unspecified,
                    fontWeight = link?.fontWeight,
                    textDecoration = link?.textDecoration
                )
            },
            modifier = Modifier.fillMaxWidth()
                .then(if (current != null) Modifier.semantics { selected = isCurrent } else Modifier)
                .clickable(enabled = seekEnabled, role = Role.Button) {
                    onSeek(chapter.startMs)
                }
        )
    }
}
