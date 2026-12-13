package com.engcamera.watermark

import com.engcamera.data.FieldType
import com.engcamera.data.ImagePositionMode
import com.engcamera.data.WatermarkField
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 与主水印共用，旋转屏幕不改变物理边距。 */
internal fun watermarkEdgeMargin(width: Int, height: Int): Int =
    (minOf(width, height) * 0.015f).toInt().coerceAtLeast(4)

/** 正立成片与取景器之间只发生四分之一圈的旋转。角落用精确的 0、1 表示。 */
internal fun rotateImageAnchor(x: Float, y: Float, degrees: Float): Pair<Float, Float> =
    when ((degrees / 90f).roundToInt().mod(4)) {
        1 -> 1f - y to x
        2 -> 1f - x to 1f - y
        3 -> y to 1f - x
        else -> x to y
    }

internal fun WatermarkField.rotateFramePosition(delta: Float): WatermarkField {
    if (type == FieldType.NAV_QR) {
        val (x, y) = rotateImageAnchor(navPosition % 3 / 2f, navPosition / 3 / 2f, delta)
        return copy(navPosition = (y * 2).roundToInt() * 3 + (x * 2).roundToInt())
    }
    if (imagePosition == ImagePositionMode.BLOCK) return this
    val (x, y) = rotateImageAnchor(imageX, imageY, delta)
    return copy(imageX = x, imageY = y)
}

/** 九宫格按旋转后可见外接框贴边，自由拖动则保留真实中心，避免拉杆操作时左上角跳动。 */
internal fun frameImagePlacement(
    field: WatermarkField,
    canvasW: Int,
    canvasH: Int,
    width: Float,
    height: Float,
    rotation: Float,
    roll: Float,
): ImageWatermark.Placement {
    val (x, y) = rotateImageAnchor(field.imageX, field.imageY, roll)
    if (field.imagePosition == ImagePositionMode.FRAME_FREE) {
        return ImageWatermark.Placement(x * canvasW, y * canvasH, width, height, rotation)
    }
    val rad = Math.toRadians(rotation.toDouble())
    val c = abs(cos(rad)).toFloat()
    val s = abs(sin(rad)).toFloat()
    val bboxW = c * width + s * height
    val bboxH = s * width + c * height
    val margin = watermarkEdgeMargin(canvasW, canvasH).coerceAtMost((minOf(canvasW, canvasH) - 1) / 2)
    // 只对超过安全区域的大图等比缩小，不改存储的比例。换画幅后按原比例重新计算。
    val fit = minOf(1f, (canvasW - 2 * margin) / bboxW, (canvasH - 2 * margin) / bboxH)
    val halfW = bboxW * fit / 2f
    val halfH = bboxH * fit / 2f
    fun center(anchor: Float, side: Int, half: Float): Float =
        side / 2f + (anchor - 0.5f) * (side - 2 * (margin + half)).coerceAtLeast(0f)
    return ImageWatermark.Placement(
        center(x, canvasW, halfW), center(y, canvasH, halfH), width * fit, height * fit, rotation,
    )
}
