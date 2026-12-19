package moe.ouom.neriplayer.ui.component.classical

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.*
import moe.ouom.neriplayer.core.classical.formatClassicalDuration
import moe.ouom.neriplayer.core.classical.queue.sharedBiliVideoInfoCache
import moe.ouom.neriplayer.core.player.PlayerManager
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey

internal suspend fun loadPlayingChapters(song: SongItem): BiliPartChapters {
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

/** Do not start requests from the pager's warm, off-screen copy. Cache even an empty
 * successful response for this part; a failed request can retry on the next visit. */
@Composable
internal fun rememberPlayingChapters(
    song: SongItem?,
    active: Boolean,
    load: suspend (SongItem) -> BiliPartChapters = ::loadPlayingChapters
): BiliPartChapters? {
    if (song == null) return null
    val key = song.stableKey() // Includes the CID for distinct parts of the same video.
    var part by remember(key) { mutableStateOf<BiliPartChapters?>(null) }
    LaunchedEffect(key, active) {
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
    onSeek: (Long) -> Unit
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
        val context = LocalContext.current
        val url = part.shareUrl(chapter)
        ListItem(
            headlineContent = { Text(chapter.label) },
            leadingContent = { Text(formatClassicalDuration(chapter.startMs)) },
            trailingContent = if (url == null) null else ({
                IconButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "${chapter.label}\n$url")
                    context.startActivity(Intent.createChooser(send, null))
                }) {
                    Icon(Icons.Outlined.Share, stringResource(R.string.classical_chapter_share, chapter.label))
                }
            }),
            modifier = Modifier.fillMaxWidth().clickable(enabled = seekEnabled, role = Role.Button) {
                onSeek(chapter.startMs)
            }
        )
    }
}
