package moe.ouom.neriplayer.ui.screen.classical

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.core.demo.MovDemoStub
import moe.ouom.neriplayer.ui.component.classical.MOV_PARTS_COVER_GUIDE_PREFS
import moe.ouom.neriplayer.ui.component.classical.MOV_PLAYER_GUIDE_PREFS

internal class PlayerGestureGuide {
    var visible by mutableStateOf(false)
        private set

    fun dismiss() {
        visible = false
    }

    suspend fun showOnce(context: Context, hasParts: Boolean) {
        if (MovDemoStub.enabled && !MovDemoStub.showCoachHints) return
        val prefs = withContext(Dispatchers.IO) {
            context.getSharedPreferences(MOV_PLAYER_GUIDE_PREFS, Context.MODE_PRIVATE)
                .takeUnless { it.getBoolean("shown", false) }
        } ?: return
        visible = true
        try {
            // 只在播放页实际绘制后记录，避免预加载消耗首次引导。
            withFrameNanos { }
            prefs.edit().putBoolean("shown", true).apply()
            if (hasParts) {
                context.getSharedPreferences(MOV_PARTS_COVER_GUIDE_PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean("shown", true).apply()
            }
            delay(5_500)
        } finally {
            dismiss()
        }
    }
}

@Composable
internal fun rememberPlayerGestureGuide(active: Boolean, hasParts: Boolean = false): PlayerGestureGuide {
    val guide = remember { PlayerGestureGuide() }
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, hasParts, lifecycle) {
        if (active) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            guide.showOnce(context, hasParts)
        }
    }
    return guide
}

internal class CoverPartsGuide {
    var visible by mutableStateOf(false)
        private set

    fun dismiss() {
        visible = false
    }

    suspend fun showOnce(context: Context) {
        if (MovDemoStub.enabled && !MovDemoStub.showCoachHints) return
        val prefs = withContext(Dispatchers.IO) {
            context.getSharedPreferences(MOV_PARTS_COVER_GUIDE_PREFS, Context.MODE_PRIVATE)
                .takeUnless { it.getBoolean("shown", false) }
        } ?: return
        visible = true
        try {
            withFrameNanos { }
            prefs.edit().putBoolean("shown", true).apply()
            delay(4_500)
        } finally {
            dismiss()
        }
    }
}

@Composable
internal fun rememberCoverPartsGuide(active: Boolean): CoverPartsGuide {
    val guide = remember { CoverPartsGuide() }
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, lifecycle) {
        if (active) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            guide.showOnce(context)
        } else {
            guide.dismiss()
        }
    }
    return guide
}

// 按下时只观察，不消费事件，也不在手势中途移除父级输入节点。
internal fun Modifier.dismissGuideOnTouch(
    guide: PlayerGestureGuide,
    partsGuide: CoverPartsGuide? = null
): Modifier {
    val visible = guide.visible || (partsGuide?.visible == true)
    return pointerInput(guide, partsGuide, visible) {
        if (visible) awaitPointerEventScope {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            guide.dismiss()
            partsGuide?.dismiss()
        }
    }
}

@Composable
internal fun PlayerSwipeHints(
    visible: Boolean,
    hasParts: Boolean = false,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible, modifier, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) {
        val motion = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            motion.animateTo(1f, tween(450))
            motion.animateTo(0f, tween(350))
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.56f)).padding(12.dp)
        ) {
            Row(
                Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (left in listOf(true, false)) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            if (left) Icons.AutoMirrored.Outlined.ArrowBack else Icons.AutoMirrored.Outlined.ArrowForward,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp).graphicsLayer {
                                translationX = motion.value * (if (left) -10.dp else 10.dp).toPx()
                            }
                        )
                        Text(
                            stringResource(if (left) R.string.player_guide_queue else R.string.player_guide_comments),
                            modifier = Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            color = Color.White
                        )
                    }
                }
            }
            if (hasParts) {
                Text(
                    text = stringResource(R.string.mov_gesture_long_press_cover_short),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
internal fun CoverLongPressPartsHint(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible, modifier, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) {
        Box(
            Modifier.fillMaxSize().padding(bottom = 14.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Text(
                text = stringResource(R.string.mov_gesture_long_press_cover_full),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}

@Composable
internal fun PlayerMoreMenuHint(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(160))
    ) {
        val background = MaterialTheme.colorScheme.inverseSurface
        Text(
            text = stringResource(R.string.player_guide_more),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.inverseOnSurface,
            modifier = Modifier
                .drawBehind {
                    val tipX = (size.width - 22.dp.toPx()).coerceIn(16.dp.toPx(), size.width - 12.dp.toPx())
                    drawPath(Path().apply {
                        moveTo(tipX - 6.dp.toPx(), 1f)
                        lineTo(tipX, -6.dp.toPx())
                        lineTo(tipX + 6.dp.toPx(), 1f)
                        close()
                    }, background)
                }
                .background(background, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
internal fun PlayerSongInfoRow(
    showHint: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    Box(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)
        // 与右侧 48dp 的爱心触摸区域对齐，不改变歌名和按钮的布局。
        AnimatedVisibility(
            showHint,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 52.dp),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160))
        ) {
            val background = MaterialTheme.colorScheme.inverseSurface
            Text(
                stringResource(R.string.player_guide_playlist),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.drawBehind {
                    drawPath(Path().apply {
                        moveTo(size.width - 1f, center.y - 6.dp.toPx())
                        lineTo(size.width + 6.dp.toPx(), center.y)
                        lineTo(size.width - 1f, center.y + 6.dp.toPx())
                        close()
                    }, background)
                }.background(background, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}
