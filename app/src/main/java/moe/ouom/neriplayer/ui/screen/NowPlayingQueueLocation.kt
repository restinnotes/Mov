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

internal const val BILI_QUEUE_WINDOW_THRESHOLD = 6
internal const val BILI_QUEUE_WINDOW_BEFORE = 1
internal const val BILI_QUEUE_WINDOW_AFTER = 2
private const val BILI_QUEUE_HEADER_ANCHOR_MAX_DISTANCE = 3

internal sealed interface NowPlayingQueueDisplayRow {
    data class Header(val row: BiliQueueRow.GroupHeader) : NowPlayingQueueDisplayRow
    data class Song(val row: BiliQueueRow.Song) : NowPlayingQueueDisplayRow
}

/**
 * 构建播放队列的可视行：
 * - 非活跃多 P 分组沿用折叠状态；
 * - 活跃多 P 分组超过 [windowThreshold]（默认 6 P）且非多选模式时，
 *   只展示当前播放分 P 附近的相邻窗口（前 1 + 当前 + 后 2，共 4 行），
 *   完整分 P 直接由抬头自带的「全部分 P」弹窗承载，不另加多余底部提示行。
 */
internal fun buildWindowedNowPlayingQueueRows(
    rows: List<BiliQueueRow>,
    collapsedGroups: Set<String>,
    activeQueueIndex: Int,
    selectionMode: Boolean = false,
    windowThreshold: Int = BILI_QUEUE_WINDOW_THRESHOLD
): List<NowPlayingQueueDisplayRow> {
    if (rows.isEmpty()) return emptyList()
    val result = ArrayList<NowPlayingQueueDisplayRow>(rows.size)
    var i = 0
    while (i < rows.size) {
        when (val row = rows[i]) {
            is BiliQueueRow.Song -> {
                result += NowPlayingQueueDisplayRow.Song(row)
                i += 1
            }
            is BiliQueueRow.GroupHeader -> {
                val groupKey = row.groupKey
                val groupSongs = ArrayList<BiliQueueRow.Song>(row.count)
                var j = i + 1
                while (j < rows.size) {
                    val next = rows[j]
                    if (next is BiliQueueRow.Song && next.groupKey == groupKey) {
                        groupSongs += next
                        j += 1
                    } else {
                        break
                    }
                }
                result += NowPlayingQueueDisplayRow.Header(row)
                if (groupKey !in collapsedGroups) {
                    val shouldWindow = !selectionMode &&
                        groupSongs.size > windowThreshold &&
                        row.containsQueueIndex(activeQueueIndex)
                    if (shouldWindow) {
                        val activeOffset = groupSongs
                            .indexOfFirst { it.queueIndex == activeQueueIndex }
                            .coerceAtLeast(0)
                        val windowSize = (BILI_QUEUE_WINDOW_BEFORE + 1 + BILI_QUEUE_WINDOW_AFTER)
                            .coerceAtMost(groupSongs.size)
                        val rawStart = activeOffset - BILI_QUEUE_WINDOW_BEFORE
                        val winStart = rawStart.coerceIn(0, (groupSongs.size - windowSize).coerceAtLeast(0))
                        val winEndExclusive = (winStart + windowSize).coerceAtMost(groupSongs.size)
                        for (idx in winStart until winEndExclusive) {
                            result += NowPlayingQueueDisplayRow.Song(groupSongs[idx])
                        }
                    } else {
                        groupSongs.forEach { songRow ->
                            result += NowPlayingQueueDisplayRow.Song(songRow)
                        }
                    }
                }
                i = j
            }
        }
    }
    return result
}

/**
 * 定位当前曲目在可视列表中的滚动目标索引：
 * 若当前曲目属于展开的分组且分组抬头就在上方 3 行以内（窗口模式下恒成立），
 * 直接把滚动锚点落到分组抬头，让抬头和当前分 P 一起进入首屏视野。
 */
internal fun resolveWindowedQueueScrollTarget(
    displayRows: List<NowPlayingQueueDisplayRow>,
    currentQueueIndex: Int
): Int? {
    val songDisplayIndex = displayRows.indexOfFirst {
        it is NowPlayingQueueDisplayRow.Song && it.row.queueIndex == currentQueueIndex
    }
    if (songDisplayIndex < 0) return null
    val songRow = (displayRows[songDisplayIndex] as NowPlayingQueueDisplayRow.Song).row
    val groupKey = songRow.groupKey ?: return songDisplayIndex
    val headerDisplayIndex = displayRows.indexOfFirst {
        it is NowPlayingQueueDisplayRow.Header && it.row.groupKey == groupKey
    }
    if (
        headerDisplayIndex in 0 until songDisplayIndex &&
        (songDisplayIndex - headerDisplayIndex) <= BILI_QUEUE_HEADER_ANCHOR_MAX_DISTANCE
    ) {
        return headerDisplayIndex
    }
    return songDisplayIndex
}

internal fun resolveWindowedNowPlayingQueueLocation(
    rows: List<BiliQueueRow>,
    collapsedGroups: Set<String>,
    currentQueueIndex: Int,
    selectionMode: Boolean = false
): NowPlayingQueueLocation? {
    val target = rows.firstOrNull {
        it is BiliQueueRow.Song && it.queueIndex == currentQueueIndex
    } as? BiliQueueRow.Song ?: return null
    val groupToExpand = target.groupKey?.takeIf { it in collapsedGroups }
    val nextCollapsed = if (groupToExpand == null) collapsedGroups else collapsedGroups - groupToExpand
    val displayRows = buildWindowedNowPlayingQueueRows(
        rows = rows,
        collapsedGroups = nextCollapsed,
        activeQueueIndex = currentQueueIndex,
        selectionMode = selectionMode
    )
    val scrollIndex = resolveWindowedQueueScrollTarget(displayRows, currentQueueIndex) ?: return null
    return NowPlayingQueueLocation(scrollIndex, groupToExpand)
}
