package com.engcamera.camera

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Test

class JpegStripsTest {
    private fun jpeg(w: Int, h: Int, rgb: Int): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val line = IntArray(w) { rgb }
        for (y in 0 until h) image.setRGB(0, y, w, 1, line, 0, w)
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpeg", it) }.toByteArray()
    }

    @Test fun nv21PadsOddEdgesAndKeepsFullRangeColors() {
        val data = toNv21(3, 1) { pair, stride, y, rows ->
            assertEquals(4, stride)
            assertEquals(0, y)
            assertEquals(1, rows)
            pair[0] = 0xff0000
            pair[1] = 0xff0000
            pair[2] = 0x0000ff
        }
        assertEquals(listOf(76, 76, 29, 29, 76, 76, 29, 29, 255, 85, 107, 255),
            data.map { it.toInt() and 255 })
        val bw = toNv21(2, 2) { pixels, _, _, _ ->
            pixels[1] = 0xffffff
            pixels[2] = 0xffffff
        }
        assertEquals(listOf(0, 255, 255, 0, 128, 128), bw.map { it.toInt() and 255 })
    }

    @Test fun oddEdgesAndRestartWrapRoundTrip() {
        val bytes = ByteArrayOutputStream()
        val writer = JpegStrips(bytes, 103, 321, 32)
        repeat(11) { i ->
            writer.append(jpeg(104, if (i == 10) 2 else 32, if (i % 2 == 0) 0xff0000 else 0x00ff00))
        }
        val photo = ImageIO.read(bytes.toByteArray().inputStream())
        assertEquals(103, photo.width)
        assertEquals(321, photo.height)
        for (y in 0 until photo.height) {
            val rgb = photo.getRGB(102, y)
            val red = (rgb shr 16) and 255
            val green = (rgb shr 8) and 255
            assertEquals("row $y", y / 32 % 2 == 0, red > green)
        }
    }

    @Test fun mate40SizeRoundTrip() {
        val bytes = ByteArrayOutputStream()
        val writer = JpegStrips(bytes, 7008, 5256, 416)
        val stripe = jpeg(7008, 416, 0x234567)
        repeat(12) { writer.append(stripe.copyOf()) }
        writer.append(jpeg(7008, 264, 0xffffff))
        val reader = ImageIO.getImageReadersByFormatName("jpeg").next()
        try {
            ImageIO.createImageInputStream(bytes.toByteArray().inputStream()).use {
                reader.input = it
                assertEquals(7008, reader.getWidth(0))
                assertEquals(5256, reader.getHeight(0))
                val params = reader.defaultReadParam
                params.setSourceSubsampling(8, 8, 0, 0)
                val image = reader.read(0, params)
                assertTrue((image.getRGB(875, 623) and 255) in 95..110)
                assertEquals(255, image.getRGB(875, 656) and 255)
            }
        } finally {
            reader.dispose()
        }
    }

    @Test fun rejectsChangedQuantizationTableAndWrongSize() {
        val writer = JpegStrips(ByteArrayOutputStream(), 80, 64, 32)
        writer.append(jpeg(80, 32, 0))
        val changed = jpeg(80, 32, 0)
        val dqt = (1 until changed.size).first { changed[it - 1] == (-1).toByte() && changed[it] == 0xdb.toByte() }
        changed[dqt + 4]++
        assertThrows(IllegalArgumentException::class.java) { writer.append(changed) }
        assertThrows(IllegalArgumentException::class.java) { writer.append(jpeg(96, 32, 0)) }
    }
}
