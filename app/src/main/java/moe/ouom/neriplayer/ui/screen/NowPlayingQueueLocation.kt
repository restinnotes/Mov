package moe.ouom.neriplayer.ui.screen

import moe.ouom.neriplayer.core.classical.queue.BiliQueueRow

internal data class NowPlayingQueueLocation(
    val displayIndex: Int,
    val groupToExpand: String?
)

internal fun visibleNowPlayingQueueRows(
    rows: List<BiliQueueRow>,
    collapsedGroups: Set<String>
): List<BiliQueueRow> = if (collapsedGroups.isEmpty()) rows else rows.filterNot { row ->
    row is BiliQueueRow.Song && row.groupKey != null && row.groupKey in collapsedGroups
}

/** Locate a real queue item, not a group header or a Bilibili part number. */
internal fun resolveNowPlayingQueueLocation(
    rows: List<BiliQueueRow>,
    collapsedGroups: Set<String>,
    currentQueueIndex: Int
): NowPlayingQueueLocation? {
    val target = rows.firstOrNull {
        it is BiliQueueRow.Song && it.queueIndex == currentQueueIndex
    } as? BiliQueueRow.Song ?: return null
    val groupToExpand = target.groupKey?.takeIf { it in collapsedGroups }
    val visibleRows = visibleNowPlayingQueueRows(
        rows,
        if (groupToExpand == null) collapsedGroups else collapsedGroups - groupToExpand
    )
    return NowPlayingQueueLocation(visibleRows.indexOfFirst { it === target }, groupToExpand)
}

/** Only a collapsed header substitutes for the hidden current row, never an expanded header. */
internal fun shouldMarkCollapsedQueueGroup(
    header: BiliQueueRow.GroupHeader,
    collapsedGroups: Set<String>,
    currentQueueIndex: Int
): Boolean = header.groupKey in collapsedGroups && header.containsQueueIndex(currentQueueIndex)
