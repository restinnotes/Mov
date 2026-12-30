package moe.ouom.neriplayer.ui.screen.classical

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters
import moe.ouom.neriplayer.core.api.bili.biliBvidOrNull
import moe.ouom.neriplayer.core.api.bili.biliPlaybackCidOrNull
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.movRecordingSource
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.stableKey
import moe.ouom.neriplayer.ui.component.classical.loadPlayingChapters
import moe.ouom.neriplayer.ui.component.classical.rememberPlayingChapters
import moe.ouom.neriplayer.ui.screen.source.ClassicalCommentsScreen
import moe.ouom.neriplayer.ui.viewmodel.source.ClassicalSourceViewModel

@Composable
internal fun ClassicalSourcePane(
    viewModel: ClassicalSourceViewModel,
    song: SongItem?,
    offlineMode: Boolean,
    seekEnabled: Boolean,
    onSeekTo: (Long) -> Unit,
    onReturnToPlayer: () -> Unit,
    isActivePage: Boolean = true,
    isNearPage: Boolean = isActivePage,
    embedded: Boolean = true,
    loadChapters: suspend (SongItem) -> BiliPartChapters = ::loadPlayingChapters,
    chapters: BiliPartChapters? = rememberPlayingChapters(song, isActivePage, offlineMode, loadChapters)
) {
    val source = remember(song) { song?.movRecordingSource() }
    val sourcePartKey = remember(song) { song?.stableKey() }
    val expectedBvid = remember(song) { song?.biliBvidOrNull() }
    val expectedSourceKey = remember(song, source, expectedBvid) {
        when {
            expectedBvid != null -> "bilibili:$expectedBvid"
            source == MovRecordingSource.NETEASE -> song?.id?.takeIf { it > 0L }?.let { "netease:$it" }
            source == MovRecordingSource.QQ -> song?.audioId?.trim()?.takeIf { it.isNotEmpty() }?.let { "qq:$it" }
            else -> null
        }
    }
    ClassicalCommentsScreen(
        viewModel = viewModel,
        expectedBvid = expectedBvid,
        sourcePartKey = sourcePartKey,
        sourcePartCid = song?.biliPlaybackCidOrNull(),
        unsupportedComments = false,
        chapters = chapters,
        seekEnabled = seekEnabled,
        onSeekTo = onSeekTo,
        onBack = onReturnToPlayer,
        embedded = embedded,
        isActivePage = isActivePage,
        isNearPage = isNearPage,
        expectedSourceKey = expectedSourceKey
    )
}
