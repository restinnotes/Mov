package moe.ouom.neriplayer.ui.screen.classical

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.classical.ClassicalBiliUploaderTarget
import moe.ouom.neriplayer.core.classical.MovRecordingSource
import moe.ouom.neriplayer.core.classical.verifiedBiliUploaderName
import moe.ouom.neriplayer.ui.component.classical.MovSourceMark
import moe.ouom.neriplayer.ui.viewmodel.source.ClassicalSourceViewModel

@Composable
internal fun ClassicalBiliUploaderByline(
    target: ClassicalBiliUploaderTarget?,
    sourceViewModel: ClassicalSourceViewModel,
    onOpenUploader: (() -> Unit)?,
    style: TextStyle
) {
    if (target == null) return
    // The source page already preloads the intro. Do not start another request or
    // recompose the byline when only comments change.
    val intro by remember(sourceViewModel) {
        sourceViewModel.uiState.map { state ->
            (state.intro as? ClassicalSourceViewModel.IntroState.Ready)?.intro
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    ClassicalBiliUploaderLabel(target.verifiedBiliUploaderName(intro), onOpenUploader, style)
}

@Composable
internal fun ClassicalBiliUploaderLabel(
    uploaderName: String?,
    onOpenUploader: (() -> Unit)?,
    style: TextStyle = MaterialTheme.typography.bodyMedium
) {
    if (uploaderName == null && onOpenUploader == null) return
    val contentTint = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = if (onOpenUploader == null) Modifier else Modifier.clickable(
            role = Role.Button,
            onClick = onOpenUploader
        )
    ) {
        MovSourceMark(
            source = MovRecordingSource.BILIBILI,
            size = 14.dp,
            tint = contentTint
        )
        Text(
            text = uploaderName ?: stringResource(R.string.classical_playback_open_uploader),
            style = style,
            color = contentTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
