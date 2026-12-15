package com.engcamera.data

import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CollageSettingsTest {
    private fun item(id: Long, gallery: Boolean) = CollageItem(
        id, File("same-name.jpg"), WatermarkState(), DynamicValues(), 0, 0f, 1280, 960, fromGallery = gallery,
    )
    private val cameraA = item(1, false)
    private val cameraB = item(2, false)
    private val gallery = item(3, true)
    private val enabled = CollageSettings(keepCameraOriginals = true)

    @Test fun legacySettingsKeepAllValuesAndDefaultOff() {
        val settings = Json.decodeFromString<CollageSettings>(
            """{"columns":3,"templateId":"visit","titles":{"visit":"巡检"},"fieldValues":{"note":"备注"},"fieldEnabled":{"note":true}}"""
        )
        assertEquals(3, settings.columns)
        assertEquals("巡检", settings.titleOf())
        assertEquals("备注", settings.fieldValues["note"])
        assertEquals(true, settings.fieldEnabled["note"])
        assertFalse(settings.keepCameraOriginals)
        assertTrue(settings.originalsFor(listOf(cameraA, gallery)).isEmpty())
    }

    @Test fun persistedAcrossTemplatesAndColumns() {
        CollageTemplate.ordered.forEach { template ->
            val saved = enabled.copy(templateId = template.id, columns = 4)
            assertEquals(saved, Json.decodeFromString<CollageSettings>(Json.encodeToString(saved)))
        }
    }

    @Test fun galleryAndEmptyProduceNoOriginalsEvenIfEnabled() {
        assertTrue(enabled.originalsFor(listOf(gallery)).isEmpty())
        assertTrue(enabled.originalsFor(emptyList()).isEmpty())
    }

    @Test fun onlyRemainingCapturesInTheirFinalOrder() {
        assertEquals(listOf(cameraB, cameraA), enabled.originalsFor(listOf(cameraB, gallery, cameraA)))
        assertEquals(listOf(cameraB), enabled.originalsFor(listOf(gallery, cameraB)))
        assertEquals(listOf(cameraA, cameraB), enabled.originalsFor(listOf(cameraA, cameraB)))
        assertTrue(enabled.copy(keepCameraOriginals = false).originalsFor(listOf(cameraA)).isEmpty())
    }
}
