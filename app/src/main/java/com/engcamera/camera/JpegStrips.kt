package com.engcamera.camera

import java.io.OutputStream

/**
 * Each independently encoded strip starts with zero DC predictors. A JPEG restart
 * interval resets them at exactly the same MCU boundary in the combined scan.
 * Only join baseline, single-scan JPEGs with identical coding tables.
 */
internal class JpegStrips(
    private val out: OutputStream,
    private val width: Int,
    private val height: Int,
    private val rows: Int,
) {
    private var header: ByteArray? = null
    private var index = 0

    fun append(jpeg: ByteArray) {
        require(width in 1..65535 && height in 1..65535 && rows > 0)
        val remaining = height - index * rows
        require(remaining > 0)
        fun u(i: Int) = jpeg[i].toInt() and 255
        fun word(i: Int) = u(i) * 256 + u(i + 1)
        require(word(0) == 0xffd8 && word(jpeg.size - 2) == 0xffd9)
        var pos = 2
        var interval = 0
        val scan: Int
        while (true) {
            val marker = word(pos)
            val len = word(pos + 2)
            require(len >= 2 && pos + 2 + len <= jpeg.size)
            when (marker) {
                0xffc0 -> {
                    require(interval == 0 && u(pos + 4) == 8 && u(pos + 9) == 3 && len == 17)
                    val sampling = (0..2).map { u(pos + 11 + it * 3) }
                    val mw = 8 * sampling.maxOf { it shr 4 }
                    val mh = 8 * sampling.maxOf { it and 15 }
                    require(mw > 0 && mh > 0 && rows % mh == 0)
                    val w = word(pos + 7)
                    val h = word(pos + 5)
                    // NV21 needs even dimensions. At most one replicated edge pixel is cropped.
                    require(w - width in 0..1 && h - minOf(rows, remaining) in 0..1)
                    interval = ((width + mw - 1) / mw) * (rows / mh)
                    require(interval in 1..65535)
                    jpeg[pos + 5] = (height shr 8).toByte()
                    jpeg[pos + 6] = height.toByte()
                    jpeg[pos + 7] = (width shr 8).toByte()
                    jpeg[pos + 8] = width.toByte()
                }
                0xffda -> {
                    require(interval > 0 && u(pos + 4) == 3 && len == 12)
                    scan = pos + 2 + len
                    break
                }
                0xffdb, 0xffc4, in 0xffe0..0xffef, 0xfffe -> Unit
                else -> error("Unsupported JPEG marker: $marker")
            }
            pos += 2 + len
        }
        val current = jpeg.copyOf(scan)
        if (index == 0) {
            header = current
            out.write(jpeg, 0, pos)
            out.write(byteArrayOf(-1, -35, 0, 4, (interval shr 8).toByte(), interval.toByte()))
            out.write(jpeg, pos, scan - pos)
        } else {
            require(current.contentEquals(header)) { "JPEG encoder changed coding tables" }
            out.write(255)
            out.write(0xd0 + ((index - 1) and 7))
        }
        out.write(jpeg, scan, jpeg.size - scan - 2)
        if (remaining <= rows) {
            out.write(255)
            out.write(0xd9)
        }
        index++
    }
}
