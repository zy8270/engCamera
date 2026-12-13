package com.engcamera.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraQualityTest {
    @Test
    fun photoPreferenceUsesSensorSizeRegardlessOfDisplayCrop() {
        val photo = CameraEngine.PhotoQuality("4000×2250", "16:9", 4000, 3000)
        assertEquals("4000×3000", photo.preferenceKey)
        assertEquals(photo.preferenceKey, photo.copy(label = "3000×3000").preferenceKey)
    }

    @Test
    fun videoPreferenceAcceptsOldLabelsAcrossRatios() {
        val hd = CameraEngine.VideoQuality("720×720", "720p", 1, 1280, 720)
        assertTrue(hd.matchesPreference("960×720"))
        assertTrue(hd.matchesPreference("1280×720"))
        assertTrue(hd.matchesPreference(hd.copy(label = "1280×720").preferenceKey))
        assertFalse(hd.matchesPreference("1440×1080"))
        assertFalse(hd.matchesPreference("video:3"))
    }
}
