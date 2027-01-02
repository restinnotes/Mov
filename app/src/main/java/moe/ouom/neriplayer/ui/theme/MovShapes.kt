package moe.ouom.neriplayer.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Shared corner-radius tokens for Mov. Android surfaces so covers, badges, chips,
 * rows, cards, search inputs, and tab bars stay visually uniform across tabs and providers.
 */
object MovShapes {
    /** Micro overlays and inline tags: VIP/paid tags, cover source badge, duration pill, timestamp badge. */
    val Badge = RoundedCornerShape(4.dp)

    /** List-row thumbnails (40–58.dp square artwork and compact video thumbnails). */
    val RowArtwork = RoundedCornerShape(8.dp)

    /** Grid/shelf/detail artwork cards and larger preview covers (100.dp+). */
    val CardArtwork = RoundedCornerShape(12.dp)

    /** Clickable artwork+caption tiles: match CardArtwork on top, keep a small bottom radius so caption text is never clipped. */
    val ArtworkTile = RoundedCornerShape(
        topStart = 12.dp,
        topEnd = 12.dp,
        bottomStart = 4.dp,
        bottomEnd = 4.dp
    )

    /** Interactive list-row highlight/container shape. */
    val Row = RoundedCornerShape(12.dp)

    /** Section cards, empty states, notice panels, and handoff banners. */
    val Card = RoundedCornerShape(16.dp)

    /** Search input fields across Explore, Library, and Playlist detail screens. */
    val SearchField = RoundedCornerShape(16.dp)

    /** Top segmented source-tab container bars. */
    val TabContainer = RoundedCornerShape(20.dp)

    /** Filter chips, sub-type selectors, suggestion tags, and history pills. */
    val Pill = RoundedCornerShape(999.dp)
}
