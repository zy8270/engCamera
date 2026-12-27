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

    @Test fun squareStaysInsideFrameAndClearOfTouch() {
        for (size in listOf(Size(360f, 480f), Size(480f, 180f), Size(90f, 320f))) {
            for (x in listOf(0f, size.width / 2, size.width)) {
                for (y in 0..size.height.toInt()) {
                    val point = Offset(x, y.toFloat())
                    val lens = requireNotNull(lensBounds(size, point, 1f))
                    assertEquals(lens.width, lens.height, 0.001f)
                    assertTrue(lens.left >= 0 && lens.right <= size.width)
                    assertTrue(lens.top >= 0 && lens.bottom <= size.height)
                    assertTrue(lens.top > point.y || lens.bottom < point.y)
                    if (y == 0) assertTrue(lens.top > point.y)
                    if (point.y >= size.height / 2) assertTrue(lens.bottom < point.y)
                }
            }
        }
    }
}
