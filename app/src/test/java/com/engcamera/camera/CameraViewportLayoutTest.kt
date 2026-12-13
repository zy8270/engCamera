package com.engcamera.camera

import com.engcamera.data.FrameRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CameraViewportLayoutTest {
    @Test
    fun fourByThreeKeepsTheOriginalBarCoordinates() {
        val g = cameraGeometry(1080, 2400, 222, 500, FrameRatio.STANDARD, live = true)
        assertEquals(CameraGeometry(222, 1662, 0, 222, 1080, 1440), g)
        assertEquals(0, g.bottomOverlap)
    }

    @Test
    fun wideExtendsUnderControlsAndSquareIsCenteredInTheSameSlot() {
        val wide = cameraGeometry(1080, 2400, 222, 500, FrameRatio.WIDE, live = true)
        val square = cameraGeometry(1080, 2400, 222, 500, FrameRatio.SQUARE, live = true)
        assertEquals(CameraGeometry(222, 1662, 0, 222, 1080, 1920), wide)
        assertEquals(480, wide.bottomOverlap)
        assertEquals(CameraGeometry(222, 1662, 0, 402, 1080, 1080), square)
        assertEquals(0, square.bottomOverlap)
    }

    @Test
    fun bottomBarAndLensStayFixedEvenWithTallNavigationAndLocationHint() {
        for ((w, h) in listOf(1080 to 1920, 720 to 1600, 1440 to 3120, 1081 to 2097, 1200 to 900)) {
            for (bottom in listOf(300, 470, 612)) {
                val top = 150
                val reference = cameraGeometry(w, h, top, bottom, FrameRatio.STANDARD, live = true)
                for (ratio in FrameRatio.entries) {
                    for (live in listOf(true, false)) {
                        val g = cameraGeometry(w, h, top, bottom, ratio, live)
                        assertEquals(reference.controlsTop, g.controlsTop)
                        assertEquals(reference.controlsBottom, g.controlsBottom)
                        assertTrue(g.controlsBottom + bottom <= h)
                        assertTrue(g.frameTop >= top && g.frameTop + g.frameHeight <= h)
                        assertTrue(g.frameLeft >= 0 && g.frameLeft + g.frameWidth <= w)
                        if (live) {
                            assertTrue(abs(g.frameWidth - g.frameHeight * ratio.portraitAspect) <= 1f)
                            assertTrue(g.frameWidth == w || g.frameHeight == h - top)
                            if (g.bottomOverlap > 0) assertEquals(top, g.frameTop)
                        } else {
                            assertEquals(w, g.frameWidth)
                            assertEquals(g.controlsTop, g.frameTop)
                            assertEquals(g.controlsBottom - g.controlsTop, g.frameHeight)
                            assertEquals(0, g.bottomOverlap)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun compactPreviewFitsScreenAndReviewNeverFallsUnderButtons() {
        val live = cameraGeometry(1080, 1800, 200, 460, FrameRatio.WIDE, live = true)
        val review = cameraGeometry(1080, 1800, 200, 460, FrameRatio.WIDE, live = false)
        assertEquals(200, live.frameTop)
        assertEquals(1600, live.frameHeight)
        assertEquals(900, live.frameWidth)
        assertEquals(90, live.frameLeft)
        assertEquals(460, live.bottomOverlap)
        assertEquals(1140, review.frameHeight)
        assertEquals(200, review.frameTop)
        assertEquals(0, review.bottomOverlap)
    }

    @Test
    fun reviewGivesLandscapeAndPortraitPhotosTheWholeSlotBeforeFitting() {
        for (ratio in FrameRatio.entries) {
            val review = cameraGeometry(360, 800, 76, 172, ratio, live = false)
            assertEquals(CameraGeometry(76, 556, 0, 76, 360, 480), review)
            val compact = cameraGeometry(360, 600, 76, 172, ratio, live = false)
            assertEquals(CameraGeometry(76, 428, 0, 76, 360, 352), compact)
        }
    }

    @Test
    fun tallerScreenExtendsOnlyDownwardEvenWhenExtraSpaceRemains() {
        val normal = cameraGeometry(360, 900, 76, 172, FrameRatio.STANDARD, live = true)
        val wide = cameraGeometry(360, 900, 76, 172, FrameRatio.WIDE, live = true)
        assertEquals(normal.frameTop, wide.frameTop)
        assertEquals(normal.controlsBottom, wide.controlsBottom)
        assertEquals(160, wide.bottomOverlap)
        assertEquals(716, wide.frameTop + wide.frameHeight)
    }

    @Test
    fun systemInsetsCannotPushAnyLiveRatioBehindTopBar() {
        for (top in listOf(64, 100, 169)) {
            for (ratio in FrameRatio.entries) {
                for (h in 450..950 step 7) {
                    val g = cameraGeometry(390, h, top, 193, ratio, live = true)
                    assertTrue(g.frameTop >= top)
                    assertTrue(g.frameTop + g.frameHeight <= h)
                    assertEquals((g.frameHeight - (g.controlsBottom - top)).coerceAtLeast(0), g.bottomOverlap)
                    if (g.bottomOverlap > 0) assertEquals(top, g.frameTop)
                }
            }
        }
    }
}
