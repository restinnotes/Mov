package moe.ouom.neriplayer.data.settings

const val MAX_NOW_PLAYING_QUICK_ACTIONS = 7
private const val EMPTY_ACTIONS_SENTINEL = "__EMPTY__"

/**
 * 手机端古典播放页可自选外露的快捷按钮池。
 *
 * - 用户最多选择 [MAX_NOW_PLAYING_QUICK_ACTIONS] (7) 个放在播放页主界面；
 * - 未被选中的按钮自动收纳在右上角「更多 (⋮)」菜单的顶部快捷格中，不遗漏也不重复；
 * - 槽位严格遵循「保底栏、永对称、零孤儿行」原则：
 *   - 0 个：全隐藏，曲名 100% 满宽，底部纯 3 键居中；
 *   - 1 个：曲名右 1 键，底部纯 3 键居中；
 *   - 2 个：底栏左下 + 右下对称，曲名 100% 满宽；
 *   - 3 个（默认）：原版经典布局（曲名右 1 键 + 左下 + 右下）；
 *   - 4 个：曲名右并排 2 键 + 左下 + 右下（不开孤零零的 1 键中腰行）；
 *   - 5–7 个：左下 + 右下保持原位，其余 3–5 键展开成饱满中腰栏，曲名释放 100% 满宽。
 */
enum class NowPlayingQuickAction(val storageId: String) {
    FAVORITE("favorite"),
    SOUND("sound"),
    NORMALIZE("normalize"),
    DOWNLOAD("download"),
    SLEEP_TIMER("sleep_timer"),
    PLAYBACK_MODE("playback_mode"),
    SHARE("share"),
    OPEN_SOURCE("open_source"),
    QUALITY("quality"),
    PLAYLIST("playlist");

    companion object {
        val DEFAULT_ACTIONS: List<NowPlayingQuickAction> = listOf(
            FAVORITE,
            PLAYBACK_MODE,
            SLEEP_TIMER
        )

        val MINIMAL_ACTIONS: List<NowPlayingQuickAction> = emptyList()

        val HEART_ONLY_ACTIONS: List<NowPlayingQuickAction> = listOf(FAVORITE)

        fun fromStorageId(raw: String): NowPlayingQuickAction? {
            val normalized = raw.trim().lowercase()
            return entries.firstOrNull { it.storageId == normalized }
        }
    }
}

enum class NowPlayingQuickBarLayout {
    NONE,
    ORIGINAL_SLOTS,
    ORIGINAL_PLUS_EXTRA_ROW
}

enum class NowPlayingQuickActionSlotKind {
    TITLE_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MIDDLE_ROW
}

data class NowPlayingQuickActionSlots(
    val titleRight: List<NowPlayingQuickAction> = emptyList(),
    val bottomLeft: NowPlayingQuickAction? = null,
    val bottomRight: NowPlayingQuickAction? = null,
    val extraRow: List<NowPlayingQuickAction> = emptyList()
) {
    val hasBottomControls: Boolean
        get() = bottomLeft != null || bottomRight != null
}

fun resolveNowPlayingQuickBarLayout(visibleCount: Int): NowPlayingQuickBarLayout {
    return when {
        visibleCount <= 0 -> NowPlayingQuickBarLayout.NONE
        visibleCount <= 4 -> NowPlayingQuickBarLayout.ORIGINAL_SLOTS
        else -> NowPlayingQuickBarLayout.ORIGINAL_PLUS_EXTRA_ROW
    }
}

fun resolveNowPlayingQuickActionSlotKind(
    index: Int,
    totalCount: Int
): NowPlayingQuickActionSlotKind {
    val count = totalCount.coerceAtMost(MAX_NOW_PLAYING_QUICK_ACTIONS)
    return when {
        count <= 1 -> NowPlayingQuickActionSlotKind.TITLE_RIGHT
        count == 2 -> if (index == 0) {
            NowPlayingQuickActionSlotKind.BOTTOM_LEFT
        } else {
            NowPlayingQuickActionSlotKind.BOTTOM_RIGHT
        }
        count <= 4 -> when (index) {
            1 -> NowPlayingQuickActionSlotKind.BOTTOM_LEFT
            2 -> NowPlayingQuickActionSlotKind.BOTTOM_RIGHT
            else -> NowPlayingQuickActionSlotKind.TITLE_RIGHT
        }
        else -> when (index) {
            1 -> NowPlayingQuickActionSlotKind.BOTTOM_LEFT
            2 -> NowPlayingQuickActionSlotKind.BOTTOM_RIGHT
            else -> NowPlayingQuickActionSlotKind.MIDDLE_ROW
        }
    }
}

fun resolveNowPlayingQuickActionSlots(
    visible: List<NowPlayingQuickAction>
): NowPlayingQuickActionSlots {
    val capped = visible.distinct().take(MAX_NOW_PLAYING_QUICK_ACTIONS)
    return when (capped.size) {
        0 -> NowPlayingQuickActionSlots()
        1 -> NowPlayingQuickActionSlots(titleRight = listOf(capped[0]))
        2 -> NowPlayingQuickActionSlots(
            bottomLeft = capped[0],
            bottomRight = capped[1]
        )
        3 -> NowPlayingQuickActionSlots(
            titleRight = listOf(capped[0]),
            bottomLeft = capped[1],
            bottomRight = capped[2]
        )
        4 -> NowPlayingQuickActionSlots(
            titleRight = listOf(capped[0], capped[3]),
            bottomLeft = capped[1],
            bottomRight = capped[2]
        )
        else -> NowPlayingQuickActionSlots(
            bottomLeft = capped[1],
            bottomRight = capped[2],
            extraRow = listOf(capped[0]) + capped.drop(3)
        )
    }
}

fun parseNowPlayingQuickActions(raw: String?): List<NowPlayingQuickAction> {
    if (raw == null) return NowPlayingQuickAction.DEFAULT_ACTIONS
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return NowPlayingQuickAction.DEFAULT_ACTIONS
    if (trimmed == EMPTY_ACTIONS_SENTINEL) return emptyList()
    val parsed = trimmed
        .split(',')
        .mapNotNull { NowPlayingQuickAction.fromStorageId(it) }
        .distinct()
        .take(MAX_NOW_PLAYING_QUICK_ACTIONS)
    return parsed
}

fun serializeNowPlayingQuickActions(actions: List<NowPlayingQuickAction>): String {
    val sanitized = actions.distinct().take(MAX_NOW_PLAYING_QUICK_ACTIONS)
    if (sanitized.isEmpty()) return EMPTY_ACTIONS_SENTINEL
    return sanitized.joinToString(",") { it.storageId }
}

/**
 * 计算按当前曲目过滤后实际显示在播放页的快捷按钮列表。
 */
fun resolveVisibleNowPlayingQuickActions(
    configured: List<NowPlayingQuickAction>,
    canOpenSource: Boolean,
    canSwitchQuality: Boolean
): List<NowPlayingQuickAction> {
    return configured
        .distinct()
        .filter { action ->
            when (action) {
                NowPlayingQuickAction.OPEN_SOURCE -> canOpenSource
                NowPlayingQuickAction.QUALITY -> canSwitchQuality
                else -> true
            }
        }
        .take(MAX_NOW_PLAYING_QUICK_ACTIONS)
}

/**
 * 计算自动收纳进右上角「更多 (⋮)」菜单的剩余快捷按钮。
 */
fun resolveOverflowNowPlayingQuickActions(
    visibleOnPlayer: List<NowPlayingQuickAction>
): Set<NowPlayingQuickAction> {
    val shown = visibleOnPlayer.toSet()
    return NowPlayingQuickAction.entries.filterTo(LinkedHashSet()) { it !in shown }
}
