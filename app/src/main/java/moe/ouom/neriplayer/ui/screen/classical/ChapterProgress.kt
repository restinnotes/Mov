package moe.ouom.neriplayer.ui.screen.classical

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.api.bili.BiliChapter
import moe.ouom.neriplayer.core.api.bili.BiliPartChapters
import moe.ouom.neriplayer.core.classical.formatClassicalDuration
import moe.ouom.neriplayer.ui.component.classical.biliChapterItems
import moe.ouom.neriplayer.ui.haptic.HapticFeedbackEffect
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.screen.nowPlayingAccentOnPrimary
import moe.ouom.neriplayer.ui.screen.nowPlayingAccentPrimary
import kotlin.math.abs

// The Bilibili parser returns unique starts in ascending order.
internal fun List<BiliChapter>.chapterAt(positionMs: Long): BiliChapter? {
    val index = binarySearchBy(positionMs) { it.startMs }
    return getOrNull(if (index >= 0) index else -index - 2)
}

internal fun chapterTickFractions(
    chapters: List<BiliChapter>,
    durationMs: Long,
    minGap: Float
): List<Float> = buildList {
    if (durationMs <= 0) return@buildList
    for (chapter in chapters) {
        val fraction = chapter.startMs.toFloat() / durationMs
        if (fraction <= 0.005f || fraction >= 0.995f) continue
        if (isEmpty() || fraction - last() >= minGap) add(fraction)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChapterProgress(
    positionMs: Long,
    durationMs: Long,
    part: BiliPartChapters?,
    seekEnabled: Boolean,
    onSeekTo: (Long) -> Unit,
    onChapterSelected: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val validPart = remember(part, durationMs) {
        part?.copy(chapters = part.chapters.takeWhile { it.startMs < durationMs })
            ?.takeIf { it.chapters.isNotEmpty() }
    }
    val chapters = validPart?.chapters.orEmpty()
    val enabled = seekEnabled && durationMs > 0
    var dragging by remember(enabled) { mutableStateOf<Float?>(null) }
    var showChapters by remember(validPart?.cid, enabled) { mutableStateOf(false) }
    val fraction = dragging ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val currentMs = dragging?.let { (it * durationMs).toLong() } ?: positionMs
    val current = chapters.chapterAt(currentMs)
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val accentPrimary = nowPlayingAccentPrimary()
    val accentOnPrimary = nowPlayingAccentOnPrimary()
    val colors = SliderDefaults.colors(
        thumbColor = accentPrimary,
        activeTrackColor = accentPrimary,
        inactiveTrackColor = scheme.surfaceVariant
    )
    val interactions = remember { MutableInteractionSource() }
    val timeStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontFeatureSettings = "tnum")

    Column(modifier = modifier) {
        Slider(
            value = fraction,
            enabled = enabled,
            onValueChange = { next ->
                val before = dragging?.let { (it * durationMs).toLong() } ?: positionMs
                if (chapters.isNotEmpty() && chapters.chapterAt(before) != chapters.chapterAt((next * durationMs).toLong())) {
                    context.performHapticFeedback(HapticFeedbackEffect.Tick)
                }
                dragging = next
            },
            onValueChangeFinished = {
                dragging?.let { onSeekTo((it * durationMs).toLong()) }
                dragging = null
            },
            interactionSource = interactions,
            thumb = { SliderDefaults.Thumb(interactions, colors = colors, enabled = enabled) },
            track = { state ->
                // Use the actual slider track bounds, which already exclude the thumb insets.
                SliderDefaults.Track(
                    sliderState = state,
                    enabled = enabled,
                    colors = colors,
                    modifier = if (chapters.isEmpty()) Modifier else Modifier.drawWithCache {
                        val ticks = chapterTickFractions(chapters, durationMs, 6.dp.toPx() / size.width)
                        val halfHeight = maxOf(size.height / 2 + 2.dp.toPx(), 5.dp.toPx())
                        onDrawWithContent {
                            drawContent()
                            for (tick in ticks) {
                                val x = tick * size.width
                                if (abs(tick - state.value) * size.width < 4.dp.toPx()) continue
                                drawLine(
                                    color = if (tick < state.value && enabled) accentOnPrimary else accentPrimary,
                                    start = Offset(x, center.y - halfHeight),
                                    end = Offset(x, center.y + halfHeight),
                                    strokeWidth = 1.5.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }
                )
            },
            modifier = Modifier.fillMaxWidth().height(28.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(formatClassicalDuration(currentMs), style = timeStyle, color = scheme.onSurfaceVariant)
            if (validPart != null) {
                val title = stringResource(R.string.classical_chapters)
                Text(
                    text = current?.label ?: title,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (enabled) accentPrimary else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                        .clickable(enabled = enabled, role = Role.Button, onClickLabel = title) { showChapters = true }
                )
            }
            Text(remember(durationMs) { formatClassicalDuration(durationMs) }, style = timeStyle, color = scheme.onSurfaceVariant)
        }
    }

    if (showChapters && validPart != null) {
        ModalBottomSheet(
            onDismissRequest = { showChapters = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            val list = rememberLazyListState(initialFirstVisibleItemIndex = chapters.indexOf(current).coerceAtLeast(0))
            LazyColumn(state = list, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
                biliChapterItems(validPart, enabled, onSeek = {
                    showChapters = false
                    onChapterSelected(it)
                }, current = current)
            }
        }
    }
}
