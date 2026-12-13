package com.engcamera.scan

import com.engcamera.qrprotocol.QrProtocol
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeFrameTest {
    @Test
    fun cameraPaddingAndPositionAreNotForwarded() {
        val w = 64
        val h = 48
        val stride = 80
        val start = 7
        // CameraX 允许最后一行没有行末填充，而且起始 position 不一定是 0。
        val buffer = ByteBuffer.allocateDirect(start + (h - 1) * stride + w)
        val expected = ByteArray(w * h) { (it % 251).toByte() }
        for (y in 0 until h) {
            buffer.position(start + y * stride)
            buffer.put(expected, y * w, w)
        }
        buffer.position(start)
        val sampler = LumaSampler()
        assertTrue(sampler.copy(buffer, stride, 1, 0, 0, w, h))
        assertEquals(start, buffer.position())
        assertArrayEquals(expected, sampler.pixels)
        val first = sampler.pixels
        assertTrue(sampler.copy(buffer, stride, 1, 0, 0, w, h))
        assertSame(first, sampler.pixels)
    }

    @Test
    fun noncontiguousCroppedPlaneOnlySendsVisibleLuma() {
        val stride = 136
        val src = ByteBuffer.wrap(ByteArray(stride * 64) { (it % 239).toByte() })
        val sampler = LumaSampler()
        assertTrue(sampler.copy(src.asReadOnlyBuffer(), stride, 2, 4, 7, 48, 40))
        assertEquals(48, sampler.width)
        assertEquals(40, sampler.height)
        val expected = ByteArray(48 * 40) { src[(it / 48 + 7) * stride + (it % 48 + 4) * 2] }
        assertArrayEquals(expected, sampler.pixels)
    }

    @Test
    fun fullHdAndRotatedFramesFitTheBoundedNv21Buffer() {
        val sampler = LumaSampler()
        for ((w, h) in listOf(1920 to 1080, 1080 to 1920)) {
            val src = ByteBuffer.wrap(ByteArray(w * h) { (it % 251).toByte() })
            assertTrue(sampler.copy(src, w, 1, 0, 0, w, h))
            assertEquals(if (w > h) 1280 else 720, sampler.width)
            assertEquals(if (w > h) 720 else 1280, sampler.height)
            assertEquals(1280 * 720, sampler.pixels.size)
            assertEquals(src[(h / 2) * w + w / 2], sampler.pixels[sampler.pixels.size / 2 + sampler.width / 2])
        }
    }

    @Test
    fun oddSizesBecomeEvenAndCorruptBuffersAreRejected() {
        val sampler = LumaSampler()
        val src = ByteBuffer.allocate(65 * 49)
        assertTrue(sampler.copy(src, 65, 1, 0, 0, 65, 49))
        assertEquals(64, sampler.width)
        assertEquals(48, sampler.height)
        assertFalse(sampler.copy(src, 65, 1, 0, 0, 65, 50))
        assertFalse(sampler.copy(src, 65, 0, 0, 0, 64, 48))
        assertFalse(sampler.copy(src, 65, 1, -1, 0, 64, 48))
        assertFalse(sampler.copy(src, 65, 1, 2, 0, 64, 48))
        assertFalse(sampler.copy(src, 65, 1, 0, 0, Int.MAX_VALUE, 48))
    }

    @Test
    fun protocolAcceptsOnlyQuarterTurnsAndSafeFrameDimensions() {
        for (angle in listOf(0, 90, 180, 270)) assertTrue(QrProtocol.accepts(1280, 960, angle))
        for (angle in listOf(-90, 45, 360)) assertFalse(QrProtocol.accepts(1280, 960, angle))
        for (size in listOf(-1, 0, 1, 30, 35, 1282, Int.MAX_VALUE)) {
            assertFalse(QrProtocol.accepts(size, 64, 0))
            assertFalse(QrProtocol.accepts(64, size, 0))
        }
    }

    @Test
    fun stableFramesMustBeConsecutiveAndScopedToTheConnection() {
        val stable = StableBarcode()
        val value = "现场 A-5\n#2"
        assertNull(stable.accept(value))
        assertNull(stable.accept(null))
        assertNull(stable.accept(value))
        assertEquals(value, stable.accept(value))
        assertNull(stable.accept("B"))
        assertEquals("B", stable.accept("B"))
        assertNull(StableBarcode().accept("B"))
        val oversized = "x".repeat(QrProtocol.MAX_TEXT + 1)
        assertNull(stable.accept(oversized))
        assertNull(stable.accept(oversized))
        assertNull(stable.accept(""))
        assertNull(stable.accept(""))
    }
}
