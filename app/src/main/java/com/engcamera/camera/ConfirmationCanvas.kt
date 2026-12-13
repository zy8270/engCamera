package com.engcamera.camera

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** 在扣除外边距的可用区域内等比放到最大，一边贴满，另一边取整到像素。 */
internal fun confirmationCanvasSize(width: Int, height: Int, photoAspect: Float): IntSize {
    if (width == 0 || height == 0) return IntSize.Zero
    return if (width > height * photoAspect) {
        IntSize((height * photoAspect).roundToInt().coerceIn(1, width), height)
    } else {
        IntSize(width, (width / photoAspect).roundToInt().coerceIn(1, height))
    }
}

/** 框和内容只做一次比例适配，空余空间留在框外。 */
internal fun Modifier.fitConfirmationPhoto(photoAspect: Float) = layout { measurable, constraints ->
    val w = constraints.maxWidth
    val h = constraints.maxHeight
    val size = confirmationCanvasSize(w, h, photoAspect)
    val frame = measurable.measure(Constraints.fixed(size.width, size.height))
    layout(w, h) {
        frame.place((w - size.width) / 2, (h - size.height) / 2)
    }
}
