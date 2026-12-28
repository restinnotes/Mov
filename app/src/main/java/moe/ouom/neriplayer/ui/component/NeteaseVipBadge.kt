package moe.ouom.neriplayer.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.ouom.neriplayer.data.platform.netease.NeteaseAccessTag

private val VipBadgeBg = Color(0x26D93B3B)
private val VipBadgeBorder = Color(0x8CD93B3B)
private val VipBadgeText = Color(0xFFE04B4B)

private val PaidBadgeBg = Color(0x26D48A1E)
private val PaidBadgeBorder = Color(0x8CD48A1E)
private val PaidBadgeText = Color(0xFFD99024)

@Composable
internal fun NeteaseVipBadge(
    tag: NeteaseAccessTag,
    modifier: Modifier = Modifier,
    accessibilityLabel: String = stringResource(tag.labelRes)
) {
    val bg = if (tag == NeteaseAccessTag.VIP) VipBadgeBg else PaidBadgeBg
    val border = if (tag == NeteaseAccessTag.VIP) VipBadgeBorder else PaidBadgeBorder
    val fg = if (tag == NeteaseAccessTag.VIP) VipBadgeText else PaidBadgeText
    val label = stringResource(tag.badgeRes)
    Surface(
        modifier = modifier.semantics { contentDescription = accessibilityLabel },
        shape = RoundedCornerShape(4.dp),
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
