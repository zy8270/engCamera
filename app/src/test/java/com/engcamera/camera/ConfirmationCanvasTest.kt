package com.engcamera.camera

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ConfirmationCanvasTest {
    @Test
    fun portraitWideUsesAllAvailableHeightAfterInsets() {
        // 360 × 480 槽四边留 10。旧版先缩成 270 × 480 再扣边，框仅宽 250。
        val canvas = confirmationCanvasSize(340, 460, 9f / 16)
        assertEquals(IntSize(259, 460), canvas)
    }

    @Test
    fun rotatedWideAndCompactWindowChooseTheLimitingSide() {
        assertEquals(IntSize(340, 191), confirmationCanvasSize(340, 460, 16f / 9))
        assertEquals(IntSize(800, 450), confirmationCanvasSize(1120, 450, 16f / 9))
    }

    @Test
    fun standardAndSquareKeepTheFullWidth() {
        assertEquals(IntSize(340, 453), confirmationCanvasSize(340, 460, 3f / 4))
        assertEquals(IntSize(340, 340), confirmationCanvasSize(340, 460, 1f))
    }

    @Test
    fun actualBitmapRatioIsPreservedToHalfAPixelEvenWithOddDimensions() {
        for (aspect in listOf(2251f / 4000, 4000f / 2251, 3f / 4, 1f, 4f / 3)) {
            for (w in 301..1390 step 13) {
                for (h in 245..1593 step 17) {
                    val canvas = confirmationCanvasSize(w, h, aspect)
                    assertTrue(canvas.width in 1..w && canvas.height in 1..h)
                    assertTrue(
                        (canvas.width == w && abs(canvas.height - w / aspect) <= 0.5f) ||
                            (canvas.height == h && abs(canvas.width - h * aspect) <= 0.5f),
                    )
                }
            }
        }
    }

    @Test
    fun collapsedLayoutDoesNotOverflow() {
        assertEquals(IntSize.Zero, confirmationCanvasSize(0, 480, 9f / 16))
        assertEquals(IntSize.Zero, confirmationCanvasSize(360, 0, 9f / 16))
    }
}
