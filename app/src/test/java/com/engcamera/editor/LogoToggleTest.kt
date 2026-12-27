package com.engcamera.editor

import com.engcamera.data.WatermarkState
import com.engcamera.data.WatermarkStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class LogoToggleTest {
    @Test fun disablingOrResettingLogoRestoresDot() {
        for (layout in listOf("CLASSIC", "TODAY_CARD")) {
            val style = WatermarkStyle(layout = layout, recDot = true)
            val initial = WatermarkState(style = style)
            val imported = initial.withLogoEnabled(true, "logo.png")
            assertEquals(false, imported.style.recDot)
            assertEquals(initial.copy(logoFile = "logo.png"), imported.withLogoEnabled(false))
            assertEquals(initial, imported.withLogoEnabled(false, ""))
        }
    }

    @Test fun markTemplatesKeepTheirStyle() {
        for (layout in listOf("MARK_CARD", "MARK_CARD_LIGHT")) {
            val style = WatermarkStyle(layout = layout, recDot = false)
            val state = WatermarkState(style = style).withLogoEnabled(true)
            assertEquals(style, state.withLogoEnabled(false).style)
        }
    }
}
