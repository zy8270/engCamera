package com.engcamera.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

private const val OPEN_MS = 200
private const val CLOSE_MS = 160

/** 从标题下方展开，快速再次点击时由同一个过渡反向，不先跳到端点。 */
@Composable
internal fun Disclosure(expanded: Boolean, content: @Composable () -> Unit) {
    // 保留零高度槽位，避免父列 spacedBy 在首帧或末帧突然增减一段间距。
    Box {
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(OPEN_MS), expandFrom = Alignment.Top) + fadeIn(tween(140)),
            exit = shrinkVertically(tween(CLOSE_MS), shrinkTowards = Alignment.Top) + fadeOut(tween(110)),
        ) {
            content()
        }
    }
}

/** 始终绘制向下箭头，旋转值只在绘制层读取。 */
@Composable
internal fun Modifier.disclosureArrow(expanded: Boolean): Modifier {
    val degrees by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(if (expanded) OPEN_MS else CLOSE_MS),
        label = "disclosureArrow",
    )
    return graphicsLayer { rotationZ = degrees }
}
