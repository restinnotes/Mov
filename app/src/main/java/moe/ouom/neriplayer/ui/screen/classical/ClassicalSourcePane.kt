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
    embedded: Boolean = true,
    loadChapters: suspend (SongItem) -> BiliPartChapters = ::loadPlayingChapters
) {
    val source = remember(song) { song?.movRecordingSource() }
    val sourcePartKey = remember(song) { song?.stableKey() }
    val chapters = rememberPlayingChapters(
        song = song?.takeIf { source == MovRecordingSource.BILIBILI && !offlineMode },
        active = isActivePage,
        load = loadChapters
    )
    ClassicalCommentsScreen(
        viewModel = viewModel,
        expectedBvid = song?.biliBvidOrNull(),
        sourcePartKey = sourcePartKey,
        sourcePartCid = song?.biliPlaybackCidOrNull(),
        unsupportedComments = source == MovRecordingSource.NETEASE,
        chapters = chapters,
        seekEnabled = seekEnabled,
        onSeekTo = onSeekTo,
        onBack = onReturnToPlayer,
        embedded = embedded,
        isActivePage = isActivePage
    )
}
