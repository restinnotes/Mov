package moe.ouom.neriplayer.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.data.platform.netease.NeteaseAccessTag
import moe.ouom.neriplayer.ui.theme.MovShapes

private val VipBadgeBg = Color(0x26D93B3B)
private val VipBadgeBorder = Color(0x8CD93B3B)
private val VipBadgeTextDark = Color(0xFFE04B4B)
private val VipBadgeTextLight = Color(0xFFB3261E)

private val PaidBadgeBg = Color(0x26D48A1E)
private val PaidBadgeBorder = Color(0x8CD48A1E)
private val PaidBadgeTextDark = Color(0xFFD99024)
private val PaidBadgeTextLight = Color(0xFF9A5B00)

@Composable
internal fun NeteaseVipBadge(
    tag: NeteaseAccessTag,
    modifier: Modifier = Modifier,
    accessibilityLabel: String = stringResource(tag.labelRes)
) {
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bg = if (tag == NeteaseAccessTag.VIP) VipBadgeBg else PaidBadgeBg
    val border = if (tag == NeteaseAccessTag.VIP) VipBadgeBorder else PaidBadgeBorder
    val fg = when {
        tag == NeteaseAccessTag.VIP && isDarkSurface -> VipBadgeTextDark
        tag == NeteaseAccessTag.VIP -> VipBadgeTextLight
        isDarkSurface -> PaidBadgeTextDark
        else -> PaidBadgeTextLight
    }
    val label = stringResource(tag.badgeRes)
    Surface(
        modifier = modifier.semantics { contentDescription = accessibilityLabel },
        shape = MovShapes.Badge,
        color = bg,
        border = BorderStroke(0.75.dp, border)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}
