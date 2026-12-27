package com.engcamera.watermark

import com.engcamera.data.FieldType
import com.engcamera.data.TODAY_CARD_BLUE
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkStyle
import org.junit.Assert.*
import org.junit.Test

class RowBackgroundTest {
    private val cards = listOf("TODAY_CARD", "CLASSIC", "MARK_CARD", "MARK_CARD_LIGHT")
    private val field = WatermarkField("id", FieldType.CUSTOM, "备注", "施工单位")
    private val manual = field.copy(highlight = true, highlightPreset = FieldHighlight.BACKGROUND)

    @Test fun onlyTodayMatchesUnitLabels() {
        for (layout in cards) {
            val style = WatermarkStyle(layout = layout)
            assertNull(FieldHighlight.background(field, style))
            for (name in listOf("施工单位", "建设 单位", "项目监理单位")) {
                val unit = field.copy(label = name)
                assertEquals(if (layout == "TODAY_CARD") TODAY_CARD_BLUE else null,
                    FieldHighlight.background(unit, style))
                assertNull(FieldHighlight.background(unit, style, coordinate = true))
            }
        }
    }

    @Test fun customColorOverridesAutomaticBlueAndCanBeCleared() {
        for (layout in cards) {
            val style = WatermarkStyle(layout = layout)
            assertEquals(TODAY_CARD_BLUE, FieldHighlight.background(manual, style))
            assertEquals(0xFF773344L, FieldHighlight.background(
                manual.copy(label = "施工单位", highlightColor = 0xFF773344L), style))
            assertNull(FieldHighlight.background(manual.copy(highlight = false), style))
            assertEquals(listOf(5, 0, 1, 2, 3, 4), FieldHighlight.displayOrder(style))
            assertEquals("背景高亮", FieldHighlight.preset(style, 5).name)
        }
        assertEquals(-1, FieldHighlight.foreground(TODAY_CARD_BLUE))
        assertEquals(0xFF111111.toInt(), FieldHighlight.foreground(0xFFFFFFFF))
    }

    @Test fun otherLayoutsKeepOriginalPresets() {
        val style = WatermarkStyle(layout = "TODAY_CLOCK")
        assertEquals((0..4).toList(), FieldHighlight.displayOrder(style))
        assertNull(FieldHighlight.background(manual, style))
        assertEquals(5, FieldHighlight.presets(style).size)
    }

    @Test fun adjacentUnitsShareOneSolidBand() {
        val colors = listOf(null, TODAY_CARD_BLUE, TODAY_CARD_BLUE, TODAY_CARD_BLUE)
        for (width in listOf(720, 1080, 1440, 1920, 4032)) {
            val gap = width * 0.0083f
            val pitch = width * 0.034f + gap
            val bottom = (pitch * 5).toInt()
            val bands = mutableListOf<Triple<Long, Int, Int>>()
            drawHighlightBands(colors.size, bottom, { colors[it] }, { it * pitch }) { color, start, end ->
                bands.add(Triple(color, start, end))
            }
            assertEquals(listOf(Triple(TODAY_CARD_BLUE, kotlin.math.round(pitch).toInt(), bottom)), bands)
        }
    }

    @Test fun mixedColorsSharePixelEdgeAfterWrappedRow() {
        val colors = listOf(1L, 1L, 2L, 3L)
        val starts = listOf(0f, 71.6f, 209.51f, 279.3f)
        val bands = mutableListOf<Triple<Long, Int, Int>>()
        drawHighlightBands(4, 350, { colors[it] }, { starts[it] }) { color, start, end ->
            bands.add(Triple(color, start, end))
        }
        assertEquals(listOf(Triple(1L, 0, 210), Triple(2L, 210, 279), Triple(3L, 279, 350)), bands)
    }
}
