package com.engcamera.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class AntiFakeScaleTest {
    @Test fun existingProjectsUseOriginalSize() {
        assertEquals(1f, Json.decodeFromString<WatermarkState>("{}").codeScale, 0f)
    }

    @Test fun sizePersistsIndependentlyOfCodeAndBadge() {
        val state = WatermarkState(antiFakeScale = 1.65f, brandBadgeScale = 0.7f, antiFakeCode = "12345678901234")
        val saved = Json.decodeFromString<WatermarkState>(Json.encodeToString(state))
        assertEquals(state, saved)
        assertEquals(1.65f, saved.copy(antiFake = false, antiFakeCode = "").codeScale, 0f)
    }

    @Test fun importedSizesStayWithinSliderRange() {
        assertEquals(0.4f, WatermarkState(antiFakeScale = -1f).codeScale, 0f)
        assertEquals(2f, WatermarkState(antiFakeScale = 3f).codeScale, 0f)
        assertEquals(1f, WatermarkState(antiFakeScale = Float.NaN).codeScale, 0f)
    }
}
