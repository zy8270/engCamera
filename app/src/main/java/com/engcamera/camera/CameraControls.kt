package com.engcamera.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

/** 标记留在按钮原有的下边距中，图标随重力旋转时，标记仍固定在正下方。 */
internal fun Modifier.modeMarker(selected: Boolean, tint: Color): Modifier =
    if (!selected) this else drawWithContent {
        drawContent()
        val half = 6.dp.toPx()
        val y = center.y + 15.dp.toPx()
        drawLine(
            color = tint,
            start = Offset(center.x - half, y),
            end = Offset(center.x + half, y),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }

/** 只改描边，不改变快门原来的 78dp 框和按压范围。 */
internal fun Modifier.shutterRing(hollow: Boolean, tint: Color): Modifier =
    border(if (hollow) 3.5.dp else 5.dp, tint, CircleShape)

/** 58dp 内圈给倒计时进度环留出间隔。长画幅中心透出下方的实时预览。 */
@Composable
internal fun ShutterDisc(hollow: Boolean, tint: Color) {
    val disc = Modifier.size(58.dp)
    Box(
        if (hollow) disc.border(1.5.dp, tint, CircleShape)
        else disc.background(tint, CircleShape),
    )
}
