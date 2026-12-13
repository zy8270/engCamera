package com.engcamera.camera

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.engcamera.i18n.I18n

/** 只让气泡本身响应复制。与标注页编辑水印提示使用相同的圆角、底色和尖角。 */
@Composable
internal fun BoxScope.BarcodeBubble(content: String?, onCopy: (String) -> Unit) {
    AnimatedContent(
        targetState = content,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp),
        contentAlignment = Alignment.BottomCenter,
        transitionSpec = {
            ContentTransform(fadeIn(tween(180)), fadeOut(tween(220)), sizeTransform = null)
        },
        label = "barcodeBubble",
    ) { value ->
        if (value != null) {
            val background = Color(0xE6141416)
            Column(
                modifier = Modifier.widthIn(max = 300.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = I18n.t("二维码：{c}").replace("{c}", value),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(background)
                        .clickable(
                            enabled = value == content,
                            onClickLabel = I18n.t("复制二维码内容"),
                        ) { onCopy(value) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
                Canvas(Modifier.size(14.dp, 7.dp)) {
                    drawPath(
                        Path().apply {
                            moveTo(0f, 0f)
                            lineTo(size.width, 0f)
                            lineTo(center.x, size.height)
                            close()
                        },
                        background,
                    )
                }
            }
        }
    }
}
