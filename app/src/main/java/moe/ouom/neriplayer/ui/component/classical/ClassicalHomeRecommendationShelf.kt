package moe.ouom.neriplayer.ui.component.classical

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.R

internal class HomeShelfRow(val title: String, val reason: String, val play: () -> Unit, val save: () -> Unit)
internal class HomeShelf(val rows: List<HomeShelfRow>, val refresh: () -> Unit, val canRefresh: Boolean)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClassicalHomeRecommendationShelf(shelf: HomeShelf) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.mov_recommendation_title), Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary)
            if (shelf.canRefresh) TextButton(onClick = shelf.refresh) {
                Text(stringResource(R.string.mov_recommendation_refresh))
            }
        }
        shelf.rows.forEach { row ->
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Column(Modifier.combinedClickable(onClick = row.play,
                    onLongClickLabel = stringResource(R.string.playlist_add_to), onLongClick = row.save)
                    .padding(horizontal = 14.dp, vertical = 9.dp)) {
                    Text(row.title,
                        style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(row.reason, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
