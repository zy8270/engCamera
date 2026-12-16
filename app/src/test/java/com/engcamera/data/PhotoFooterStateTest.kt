package com.engcamera.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PhotoFooterStateTest {
    @Test fun legacyProjectsKeepTheOriginalAnchorAndOverlayMode() {
        val state = Json.decodeFromString<WatermarkState>("""{"anchorX":0.75,"anchorY":0.25}""")
        assertFalse(state.photoFooter)
        assertEquals(.75f, state.anchorX)
        assertEquals(.25f, state.anchorY)
    }

    @Test fun perProjectPositionAndTemplateSnapshotsSurviveRoundTrip() {
        val normal = WatermarkState(anchorX = 0f, anchorY = 0f)
        val below = normal.copy(photoFooter = true, anchorX = .5f, anchorY = 1f)
        val groups = ProjectGroups("one", listOf(
            ProjectGroupEntry("one", "甲", below), ProjectGroupEntry("two", "乙", normal),
        ))
        assertEquals(groups, Json.decodeFromString<ProjectGroups>(Json.encodeToString(groups)))
        val template = TemplatePresets.all.first().copy(snapshot = below)
        assertEquals(below, Json.decodeFromString<WatermarkTemplate>(Json.encodeToString(template)).snapshot)
    }
}
