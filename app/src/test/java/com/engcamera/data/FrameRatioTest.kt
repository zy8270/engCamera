package com.engcamera.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FrameRatioTest {
    @Test
    fun labelsAndPreviewUseTheSamePortraitFraction() {
        for ((ratio, label) in listOf(
            FrameRatio.STANDARD to "3:4",
            FrameRatio.WIDE to "9:16",
            FrameRatio.SQUARE to "1:1",
        )) {
            val (w, h) = label.split(":").map { it.toInt() }
            assertEquals(label, ratio.label)
            assertEquals("$h:$w", ratio.landscapeLabel)
            assertEquals(w.toFloat() / h, ratio.portraitAspect, 0f)
        }
    }

    @Test
    fun photoCropKeepsTheLargestFittingArea() {
        assertEquals(4000 to 3000, FrameRatio.STANDARD.croppedSize(4000, 3000))
        assertEquals(4000 to 2250, FrameRatio.WIDE.croppedSize(4000, 3000))
        assertEquals(2250 to 4000, FrameRatio.WIDE.croppedSize(3000, 4000))
        assertEquals(3000 to 3000, FrameRatio.SQUARE.croppedSize(3000, 4000))
    }

    @Test
    fun videoCropIncludesLegacySdAndNativeWidescreen() {
        assertEquals(640 to 480, FrameRatio.STANDARD.croppedSize(720, 480))
        assertEquals(1440 to 1080, FrameRatio.STANDARD.croppedSize(1920, 1080))
        assertEquals(1920 to 1080, FrameRatio.WIDE.croppedSize(1920, 1080))
        assertEquals(1080 to 1080, FrameRatio.SQUARE.croppedSize(1920, 1080))
    }

    @Test
    fun nonStandardSizesStayInsideTheSourceAndRotateSymmetrically() {
        for (ratio in FrameRatio.entries) {
            for ((w, h) in listOf(4624 to 3472, 1920 to 1088, 721 to 481, 640 to 613)) {
                val (x, y) = ratio.croppedSize(w, h)
                assertTrue(x in 2..w && y in 2..h)
                assertEquals(0, x % 2)
                assertEquals(0, y % 2)
                assertTrue(abs(y - x * ratio.portraitAspect) <= 1f)
                assertEquals(y to x, ratio.croppedSize(h, w))
            }
        }
    }
}
