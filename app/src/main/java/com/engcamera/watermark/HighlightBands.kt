package com.engcamera.watermark

import kotlin.math.roundToInt

/** 相邻同色行只绘制一次。异色交界共用一个整像素边界，避免抗锯齿透出正文底色。 */
internal inline fun drawHighlightBands(
    count: Int,
    bottom: Int,
    colorAt: (Int) -> Long?,
    rowTop: (Int) -> Float,
    draw: (Long, Int, Int) -> Unit,
) {
    var previous: Long? = null
    var start = 0
    for (index in 0 until count) {
        val color = colorAt(index)
        val top = rowTop(index)
        if (color == previous) continue
        val edge = top.roundToInt().coerceIn(start, bottom)
        previous?.let { draw(it, start, edge) }
        previous = color
        start = edge
    }
    previous?.let { draw(it, start, bottom) }
}
