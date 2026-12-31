package com.engcamera.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import com.engcamera.data.FrameRatio
import com.engcamera.ui.theme.LocalAppDarkTheme
import kotlin.math.roundToInt

/** 所有坐标均为相机页内的像素。旧版 3:4 的位置是按钮的固定参照。 */
internal data class CameraGeometry(
    val controlsTop: Int,
    val controlsBottom: Int,
    val frameLeft: Int,
    val frameTop: Int,
    val frameWidth: Int,
    val frameHeight: Int,
) {
    val bottomOverlap get() = (frameTop + frameHeight - controlsBottom).coerceAtLeast(0)
}

internal fun cameraGeometry(
    width: Int,
    height: Int,
    topHeight: Int,
    bottomHeight: Int,
    ratio: FrameRatio,
    live: Boolean,
): CameraGeometry {
    val room = (height - topHeight - bottomHeight).coerceAtLeast(0)
    val slot = minOf(room, (width / FrameRatio.STANDARD.portraitAspect).roundToInt())
    // 确认时照片已按实际方向转正。将两栏之间的整块区域交给标注页，
    // 不再先按竖拍比例收窄一次，横拍时也能使用完整宽度。
    if (!live) return CameraGeometry(topHeight, topHeight + slot, 0, topHeight, width, slot)
    // 短画幅在原槽内居中。超出原槽只向下伸展，触底后缩窄以保留完整画幅。
    val limit = height - topHeight
    val aspect = ratio.portraitAspect
    val h = minOf(limit, (width / aspect).roundToInt())
    val w = minOf(width, (h * aspect).roundToInt())
    val y = topHeight + (slot - h).coerceAtLeast(0) / 2
    return CameraGeometry(topHeight, topHeight + slot, (width - w) / 2, y, w, h)
}

/**
 * 顶栏、底栏和按钮始终继承应用主题。只有取景框与底部 UI 的交集需要衬底，
 * 直接按本次测量结果绘制，切换画幅时无需先重组操作栏。衬底不拦截水印触摸。
 */
@Composable
internal fun CameraViewportLayout(
    modifier: Modifier,
    ratio: FrameRatio,
    live: Boolean,
    onBottomBarPositioned: (Int) -> Unit,
    confirming: Boolean,
    topBar: @Composable () -> Unit,
    frame: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    hint: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val dark = LocalAppDarkTheme.current
    val tint = if (dark) Color.Black else MaterialTheme.colorScheme.surface
    val lightWide = !dark && ratio == FrameRatio.WIDE
    val backdrop = Brush.verticalGradient(
        listOf(
            tint.copy(alpha = if (dark) 0.44f else if (lightWide) 0.36f else 0.58f),
            tint.copy(alpha = if (dark) 0.64f else if (lightWide) 0.55f else 0.76f),
        ),
    )
    Layout(
        modifier = modifier,
        content = {
            // 确认页的照片单独裁剪，放大镜可以越过画框覆盖顶栏。
            Box(if (confirming) Modifier else Modifier.clipToBounds(), contentAlignment = Alignment.Center) { frame() }
            Box { controls() }
            Spacer(Modifier.background(backdrop))
            Box { topBar() }
            Box { hint() }
            Box { bottomBar() }
        },
    ) { children, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        fun bar(index: Int, available: Int) = children[index].measure(
            Constraints(minWidth = width, maxWidth = width, maxHeight = available),
        )
        val top = bar(3, height)
        val bottom = bar(5, height - top.height)
        val hintBar = bar(4, height - top.height - bottom.height)
        val g = cameraGeometry(width, height, top.height, hintBar.height + bottom.height, ratio, live)
        val preview = children[0].measure(Constraints.fixed(g.frameWidth, g.frameHeight))
        val floating = children[1].measure(Constraints.fixed(width, g.controlsBottom - g.controlsTop))
        val scrim = children[2].measure(Constraints.fixed(g.frameWidth, g.bottomOverlap))
        layout(width, height) {
            preview.place(g.frameLeft, g.frameTop)
            if (g.bottomOverlap > 0) scrim.place(g.frameLeft, g.controlsBottom)
            floating.place(0, g.controlsTop)
            top.place(0, 0, zIndex = if (confirming) -1f else 0f)
            hintBar.place(0, g.controlsBottom)
            val bottomY = g.controlsBottom + hintBar.height
            bottom.place(0, bottomY)
            onBottomBarPositioned(bottomY)
        }
    }
}
