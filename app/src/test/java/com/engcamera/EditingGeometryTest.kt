package com.engcamera

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.engcamera.camera.lensBounds
import com.engcamera.ui.caretScrollTarget
import org.junit.Assert.*
import org.junit.Test

class EditingGeometryTest {
    @Test fun followsCaretInBothDirections() {
        assertEquals(472, caretScrollTarget(500, 500, 200, 28))
        assertEquals(528, caretScrollTarget(500, 700, 200, 28))
        assertEquals(500, caretScrollTarget(500, 600, 200, 28))
        assertEquals(0, caretScrollTarget(500, 0, 200, 28))
        assertEquals(8, caretScrollTarget(10, 10, 8, 28))
    }

    @Test fun lensAlwaysAboveTouchEvenOutsidePhoto() {
        for (size in listOf(Size(360f, 480f), Size(480f, 180f), Size(90f, 320f))) {
            for (x in listOf(0f, size.width / 2, size.width)) {
                for (y in 0..size.height.toInt()) {
                    val point = Offset(x, y.toFloat())
                    val lens = requireNotNull(lensBounds(size, point, 1f, 80f))
                    assertEquals(lens.width, lens.height, 0.001f)
                    assertTrue(lens.left >= 0 && lens.right <= size.width)
                    assertTrue(lens.top >= -74f)
                    assertTrue(lens.bottom <= point.y - 24f)
                    if (y == 0) assertTrue(lens.bottom < 0f)
                }
            }
        }
    }

    @Test fun fullSizeLensFitsAboveShortLandscapePhoto() {
        val lens = requireNotNull(lensBounds(Size(960f, 180f), Offset(480f, 0f), 2f, 320f))
        assertEquals(216f, lens.width, 0.001f)
        assertEquals(-76f, lens.bottom, 0.001f)
    }
}
