package com.engcamera.data

import kotlin.math.roundToInt

/** 取景框按竖屏定义。旋转手机只改变成片方向，不改变裁切区域。 */
enum class FrameRatio(val portraitWidth: Int, val portraitHeight: Int) {
    STANDARD(3, 4),
    WIDE(9, 16),
    SQUARE(1, 1);

    val portraitAspect = portraitWidth.toFloat() / portraitHeight
    val label = "$portraitWidth:$portraitHeight"
    val landscapeLabel = "$portraitHeight:$portraitWidth"

    /** 估算居中裁切尺寸，保持输入方向，按视频编码器的最小对齐要求取偶数。 */
    fun croppedSize(width: Int, height: Int): Pair<Int, Int> {
        require(width >= 2 && height >= 2)
        val longSide = maxOf(width, height) / 2 * 2
        val shortSide = minOf(width, height) / 2 * 2
        val aspect = portraitWidth.toDouble() / portraitHeight
        val outLong = minOf(longSide, (shortSide / aspect / 2).roundToInt() * 2)
        val outShort = minOf(shortSide, (longSide * aspect / 2).roundToInt() * 2)
        return if (width > height) outLong to outShort else outShort to outLong
    }
}
