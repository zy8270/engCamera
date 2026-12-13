package com.engcamera.scan

import com.engcamera.qrprotocol.QrProtocol
import java.nio.ByteBuffer

/** 只读取可见取景范围的亮度平面；处理行尾填充、非连续像素和最后一行无填充的情况。 */
internal class LumaSampler {
    var width = 0
        private set
    var height = 0
        private set
    var pixels = ByteArray(0)
        private set

    fun copy(
        plane: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        left: Int,
        top: Int,
        cropWidth: Int,
        cropHeight: Int,
    ): Boolean {
        if (rowStride < 1 || pixelStride < 1 || left < 0 || top < 0 ||
            cropWidth < 32 || cropHeight < 32
        ) return false
        val xLast = (left.toLong() + cropWidth - 1) * pixelStride
        if (xLast >= rowStride) return false
        val yLast = (top.toLong() + cropHeight - 1) * rowStride
        if (yLast + xLast >= plane.remaining()) return false
        val max = maxOf(cropWidth, cropHeight)
        val limit = minOf(max, QrProtocol.MAX_SIDE)
        val w = (cropWidth.toLong() * limit / max).toInt() and -2
        val h = (cropHeight.toLong() * limit / max).toInt() and -2
        if (!QrProtocol.accepts(w, h, 0)) return false
        if (pixels.size != w * h) pixels = ByteArray(w * h)
        width = w
        height = h
        val src = plane.duplicate()
        val start = src.position() + top * rowStride + left * pixelStride
        for (y in 0 until h) {
            val row = start + (y.toLong() * cropHeight / h).toInt() * rowStride
            if (pixelStride == 1 && w == cropWidth) {
                src.position(row)
                src.get(pixels, y * w, w)
            } else {
                for (x in 0 until w) {
                    val col = (x.toLong() * cropWidth / w).toInt() * pixelStride
                    pixels[y * w + x] = src[row + col]
                }
            }
        }
        return true
    }
}

/** 单次绑定内只有两帧连续相同才上报。相同内容的后续提示仍由相机页控制冷却。 */
internal class StableBarcode {
    private var previous: String? = null

    fun accept(value: String?): String? {
        val text = value?.takeIf { it.isNotEmpty() && it.length <= QrProtocol.MAX_TEXT }
        val repeat = text != null && text == previous
        previous = text
        return if (repeat) text else null
    }
}
