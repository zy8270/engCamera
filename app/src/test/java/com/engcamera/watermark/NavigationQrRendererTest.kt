package com.engcamera.watermark

import com.engcamera.data.NavigationLinks
import com.engcamera.data.NavigationQrStyle
import com.google.zxing.qrcode.decoder.Decoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class NavigationQrRendererTest {
    @Test fun qrKeepsFourWhiteModulesAndRoundTripsTheWebsiteUrl() {
        val url = requireNotNull(NavigationLinks.url(23.123456, 113.123456))
        assertTrue(url.startsWith("https://engcamera.vgcad.com/nav/"))
        val bits = NavigationQrRenderer.modules(url)
        val n = bits.width - 8
        assertArrayEquals(intArrayOf(4, 4, n, n), bits.enclosingRectangle)
        val data = Array(n) { y -> BooleanArray(n) { x -> bits[x + 4, y + 4] } }
        assertEquals(url, Decoder().decode(data).text)
    }

    @Test fun captionJoinsTheAnchorWithoutChangingTheCodeSize() {
        for ((w, h) in listOf(360 to 540, 1081 to 1081, 4032 to 3024, 600 to 960)) {
            val margin = watermarkEdgeMargin(w, h)
            for (percent in listOf(NavigationQrStyle.MIN_SIZE, 19, NavigationQrStyle.MAX_SIZE)) for (caption in listOf("", "扫码导航", "123456789012")) {
                val style = NavigationQrStyle(sizePercent = percent, caption = caption)
                for (i in 0..8) {
                    val box = NavigationQrRenderer.placement(w, h, i, bottomInset = 50f, style = style)
                    val side = (minOf(w, h) * percent / 100f).roundToInt()
                    assertEquals(side, box.width)
                    assertEquals(caption.isNotEmpty(), box.height > side)
                    assertEquals(listOf(margin, (w - side + 1) / 2, w - side - margin)[i % 3], box.left)
                    val y = listOf(margin, (h - box.height + 1) / 2, h - box.height - margin)[i / 3]
                    assertEquals(y - if (i == 8) 50 else 0, box.top)
                }
            }
        }
    }

    @Test fun longPhotosKeepScanDetailAndAllSliderSteps() {
        for ((w, h) in listOf(1080 to 1920, 960 to 2160, 600 to 3200)) {
            var last = 0
            for (scale in NavigationQrStyle.MIN_SIZE..NavigationQrStyle.MAX_SIZE) {
                val box = NavigationQrRenderer.placement(w, h, 8, style = NavigationQrStyle(sizePercent = scale))
                assertTrue(box.side > last)
                assertTrue(box.side > w * scale / 100)
                assertTrue(box.side <= w * 1.35f * scale / 100 + 1)
                assertTrue(box.left >= 0 && box.top >= 0 && box.left + box.width <= w && box.top + box.height <= h)
                last = box.side
            }
        }
    }

    @Test fun translucentPanelsProtectTheInkContrast() {
        for (color in NavigationQrStyle.COLORS) {
            var previous = 0
            for (opacity in 30..100) {
                val style = NavigationQrStyle(opacityPercent = opacity, color = color).normalized()
                assertEquals(opacity, style.opacityPercent)
                assertTrue(style.panelAlpha in 77..255)
                assertTrue(style.inkAlpha in style.panelAlpha..255)
                if (opacity > 30) assertTrue(style.inkAlpha - previous in 0..9)
                val black = color == NavigationQrStyle.COLORS.first()
                when (opacity) {
                    30 -> assertEquals(77, style.inkAlpha)
                    50 -> assertEquals(if (black) 191 else 243, style.inkAlpha)
                    70 -> assertEquals(if (black) 217 else 248, style.inkAlpha)
                    100 -> assertEquals(255, style.inkAlpha)
                }
                previous = style.inkAlpha
            }
        }
    }

    @Test fun blackInkIsTranslucentAndCaptionTakesOnlyTenPercentExtra() {
        val style = NavigationQrStyle()
        assertEquals(128, style.panelAlpha)
        assertEquals(191, style.inkAlpha)
        assertEquals(0x80FFFFFF.toInt(), style.panelArgb)
        assertEquals(0xBF000000.toInt(), style.inkArgb)
        val previous = style.copy(opacityPercent = 75)
        assertEquals(0xBFFFFFFF.toInt(), previous.panelArgb)
        assertEquals(0xE0000000.toInt(), previous.inkArgb)
        val layout = NavigationQrRenderer.placement(1000, 1200, 2, style = style)
        assertEquals(190, layout.side)
        assertEquals(209, layout.height)
        val plain = NavigationQrRenderer.placement(1000, 1200, 2, style = style.copy(caption = ""))
        assertEquals(190, plain.height)
    }

    @Test fun rotationPreservesTheUprightAnchorCaptionAndClearance() {
        val style = NavigationQrStyle(sizePercent = 36, opacityPercent = 70, caption = "扫码导航")
        for (i in 0..8) for (angle in listOf(0f, -90f, 90f, 180f)) {
            val p = NavigationQrRenderer.placement(1080, 1920, i, angle, 56f, style)
            val (ux, uy) = rotateImageAnchor((p.left + p.width / 2f) / 1080, (p.top + p.height / 2f) / 1920, -angle)
            val (w, h) = if (angle % 180f == 0f) 1080 to 1920 else 1920 to 1080
            val saved = NavigationQrRenderer.placement(w, h, i, bottomInset = 56f, style = style)
            assertEquals(saved.width, p.side)
            assertEquals(saved.height, maxOf(p.width, p.height))
            assertEquals(saved.left + saved.width / 2f, ux * w, 1.01f)
            assertEquals(saved.top + saved.height / 2f, uy * h, 1.01f)
        }
    }

    @Test fun extremeInsetStaysInFrameAndSmallPreviewMatchesPhoto() {
        val style = NavigationQrStyle(caption = "扫码前往")
        val source = NavigationQrRenderer.placement(960, 2160, 2, style = style)
        val preview = NavigationQrRenderer.placement(480, 1080, 2, style = style)
        assertTrue(abs(2 * preview.side - source.side) <= 1)
        assertTrue(abs(2 * preview.height - source.height) <= 2)
        assertEquals(preview, NavigationQrRenderer.placement(480, 1080, -1, style = style))
        for (angle in listOf(0f, -90f, 90f, 180f)) {
            val b = NavigationQrRenderer.placement(480, 1080, 8, angle, Float.MAX_VALUE, style)
            val margin = watermarkEdgeMargin(480, 1080)
            assertTrue(b.left >= margin && b.top >= margin)
            assertTrue(b.left + b.width <= 480 - margin && b.top + b.height <= 1080 - margin)
        }
    }
}
