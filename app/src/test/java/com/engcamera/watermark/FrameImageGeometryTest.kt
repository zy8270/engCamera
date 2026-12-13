package com.engcamera.watermark

import com.engcamera.data.FieldType
import com.engcamera.data.ImagePositionMode
import com.engcamera.data.WatermarkField
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class FrameImageGeometryTest {
    private val image = WatermarkField(
        "picture", FieldType.IMAGE, "图片水印", "", imageX = 1f, imageY = 0f,
        imageSize = 0.3f, imagePosition = ImagePositionMode.FRAME_GRID,
    )
    private val text = ImageWatermark.BlockBox(243f, 1600f, 450f, 250f, 0f)
    private fun equal(expected: Float, actual: Float) = assertEquals(expected, actual, 0.001f)

    @Test fun topRightIgnoresTextAndWebBlockSizeAndUsesTheMainWatermarkInset() {
        for (b in listOf(text, text.copy(centerX = 744f, width = 788f, height = 820f), null)) {
            val p = ImageWatermark.placementForAspect(image, 2f, b, 1080, 1920)
            equal(16f, 1080 - p.cx - p.w / 2)
            equal(16f, p.cy - p.h / 2)
            equal(324f, p.w)
            assertTrue(ImageWatermark.aboveBlock(5, image))
        }
        assertEquals(4, watermarkEdgeMargin(160, 240))
        assertEquals(16, watermarkEdgeMargin(1920, 1080))
    }

    @Test fun allNineGridAnchorsUseRotatedImageOutlineEvenOnOversizedPortraitPictures() {
        for (width in listOf(360, 640, 1081)) for (height in listOf(360, 853, 1920)) {
            val m = watermarkEdgeMargin(width, height)
            for (a in listOf(0f, 37f, -90f, 180f)) for (scale in listOf(0.2f, 1.2f)) {
                val c = abs(cos(Math.toRadians(a.toDouble()))).toFloat()
                val s = abs(sin(Math.toRadians(a.toDouble()))).toFloat()
                for (x in listOf(0f, 0.5f, 1f)) for (y in listOf(0f, 0.5f, 1f)) {
                    val field = image.copy(imageX = x, imageY = y, imageRotation = a, imageSize = scale)
                    val p = ImageWatermark.placementForAspect(field, 0.45f, null, width, height)
                    val halfW = (c * p.w + s * p.h) / 2
                    val halfH = (s * p.w + c * p.h) / 2
                    assertTrue(p.cx - halfW >= m - 0.001f && p.cx + halfW <= width - m + 0.001f)
                    assertTrue(p.cy - halfH >= m - 0.001f && p.cy + halfH <= height - m + 0.001f)
                    equal(when (x) { 0f -> m + halfW; 1f -> width - m - halfW; else -> width / 2f }, p.cx)
                    equal(when (y) { 0f -> m + halfH; 1f -> height - m - halfH; else -> height / 2f }, p.cy)
                    equal(0.45f, p.w / p.h)
                }
            }
        }
    }

    @Test fun rotatedPreviewMatchesUprightPhotoAndVideo() {
        for (r in listOf(-90f, 0f, 90f, 180f)) {
            val swapped = abs(r) == 90f
            val b = text.copy(rotationDeg = r, gravityRollDeg = r)
            val p = ImageWatermark.placementForAspect(image, 1.3f, b, 1080, 1920)
            val saved = ImageWatermark.placementForAspect(
                image, 1.3f, text, if (swapped) 1920 else 1080, if (swapped) 1080 else 1920,
            )
            val (x, y) = rotateImageAnchor(p.cx / 1080, p.cy / 1920, -r)
            equal(saved.cx, x * if (swapped) 1920 else 1080)
            equal(saved.cy, y * if (swapped) 1080 else 1920)
            equal(saved.w, p.w)
            val video = ImageWatermark.placementForAspect(image.rotateFramePosition(r), 1.3f, text.copy(rotationDeg = r), 1080, 1920)
            equal(p.cx, video.cx)
            equal(p.cy, video.cy)
        }
    }

    @Test fun draggingAndHandleTransformsRoundTripAfterSelectingCorner() {
        for (roll in listOf(-90f, 0f, 90f, 180f)) {
            val b = text.copy(rotationDeg = roll, gravityRollDeg = roll)
            val free = ImageWatermark.fieldFromCenter(image, b, 750, 1000, 237f, 616f, 340f, 170f, roll + 37f)
            assertEquals(ImagePositionMode.FRAME_FREE, free.imagePosition)
            val p = ImageWatermark.placementForAspect(free, 2f, b.copy(centerY = 170f), 750, 1000)
            equal(237f, p.cx)
            equal(616f, p.cy)
            equal(340f, p.w)
            equal(170f, p.h)
            equal(roll + 37f, p.rotation)
            val saved = Json.decodeFromString(WatermarkField.serializer(), Json.encodeToString(WatermarkField.serializer(), free))
            assertEquals(free, saved)
        }
    }

    @Test fun oldProjectKeepsRelativeCoordinatesAndDragDoesNotReattachFrameAnchors() {
        val old = Json.decodeFromString(WatermarkField.serializer(), """{"id":"old","type":"IMAGE","label":"","value":""}""")
        assertEquals(ImagePositionMode.BLOCK, old.imagePosition)
        val p = ImageWatermark.placementForAspect(old, 1f, text, 1080, 1920)
        equal(text.centerX, p.cx)
        equal(text.centerY - text.height / 2, p.cy + p.h / 2)
        assertTrue(!ImageWatermark.aboveBlock(5, old))
        val updated = ImageWatermark.reattachAll(
            listOf(image), mapOf(image.id to ImageWatermark.AbsCenter(31f, 42f, 55f, 18f)), text, 1080, 1920,
        )
        assertSame(image, updated.single())
    }
}
