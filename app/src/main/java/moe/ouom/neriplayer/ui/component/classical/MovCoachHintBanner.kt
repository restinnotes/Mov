package moe.ouom.neriplayer.ui.component.classical

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.core.demo.MovDemoStub

private const val MOV_COACH_HINTS_PREFS = "mov_coach_hints_v1"
internal const val MOV_PLAYER_GUIDE_PREFS = "mov_player_guide"
internal const val MOV_PARTS_GUIDE_PREFS = "mov_parts_guide"
internal const val MOV_PARTS_COVER_GUIDE_PREFS = "mov_parts_cover_guide"

/**
 * Resets all one-shot contextual hints and player gesture guides so users who
 * replay onboarding from Settings (or demo onboarding audits) see them again.
 */
internal fun resetAllMovCoachHints(context: Context) {
    val appCtx = context.applicationContext
    for (name in listOf(
        MOV_COACH_HINTS_PREFS,
        MOV_PLAYER_GUIDE_PREFS,
        MOV_PARTS_GUIDE_PREFS,
        MOV_PARTS_COVER_GUIDE_PREFS
    )) {
        appCtx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

/**
 * Lightweight, non-blocking one-shot contextual hint banner modeled after
 * [PlayerGestureGuide]. Appears once per [hintKey], stays suppressed in clean
 * demo stub builds (unless [MovDemoStub.showCoachHints] is enabled), and
 * dismisses on tap or after [durationMs].
 */
@Composable
internal fun MovCoachHintBanner(
    hintKey: String,
    text: String,
    active: Boolean = true,
    durationMs: Long = 5_500L,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current.applicationContext
    var visible by remember(hintKey) { mutableStateOf(false) }

    LaunchedEffect(hintKey, active) {
        if (!active || (MovDemoStub.enabled && !MovDemoStub.showCoachHints)) {
            visible = false
            return@LaunchedEffect
        }
        val prefs = withContext(Dispatchers.IO) {
            context.getSharedPreferences(MOV_COACH_HINTS_PREFS, Context.MODE_PRIVATE)
                .takeUnless { it.getBoolean(hintKey, false) }
        } ?: return@LaunchedEffect
        visible = true
        try {
            withFrameNanos { }
            prefs.edit().putBoolean(hintKey, true).apply()
            delay(durationMs)
        } finally {
            visible = false
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + expandVertically(tween(200)),
        exit = fadeOut(tween(180)) + shrinkVertically(tween(180)),
        modifier = modifier
    ) {
        val colors = MaterialTheme.colorScheme
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { visible = false },
            shape = RoundedCornerShape(12.dp),
            color = colors.inverseSurface,
            border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.25f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lightbulb,
                    contentDescription = null,
                    tint = colors.inversePrimary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inverseOnSurface,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = colors.inverseOnSurface.copy(alpha = 0.7f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
