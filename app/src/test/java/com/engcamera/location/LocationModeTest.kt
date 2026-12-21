package com.engcamera.location

import com.engcamera.data.FieldType
import com.engcamera.data.ProjectGroupEntry
import com.engcamera.data.ProjectGroups
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkState
import com.engcamera.data.defaultNavigationField
import com.engcamera.data.reorderedProjects
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LocationModeTest {
    private val location = WatermarkField("location", FieldType.LOCATION, "位置", "")
    private val state = WatermarkState(fields = listOf(location))
    private val projects = ProjectGroups("a", listOf(
        ProjectGroupEntry("a", "工地", state),
        ProjectGroupEntry("b", "工地", state),
    ))
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test fun legacyAndNewProjectsDefaultToOffEvenWithCopiedWatermark() {
        val old = json.decodeFromString<ProjectGroups>(
            """{"projects":[{"id":"default","name":"旧工程","state":{}}]}""",
        )
        assertFalse(old.currentEntry!!.continuousLocation)
        assertFalse(ProjectGroups().currentEntry!!.continuousLocation)
        val enabled = projects.withCurrentState(state, continuousLocation = true).currentEntry!!
        assertFalse(ProjectGroupEntry("new", "新工程", enabled.state).continuousLocation)
        assertFalse(json.encodeToString(enabled.state).contains("continuousLocation"))
    }

    @Test fun selectedProjectSurvivesReorderingTemplateChangesAndReload() {
        val edited = projects.withCurrentState(state, continuousLocation = true)
            .withCurrentState(state.copy(templateId = "new"))
            .reorderedProjects(listOf("b", "a"))
        val restored = json.decodeFromString<ProjectGroups>(json.encodeToString(edited))
        assertEquals(LocationMode.CONTINUOUS, restored.locationMode(cameraActive = true))
        assertEquals("new", restored.currentEntry!!.state.templateId)
        val b = restored.copy(current = "b")
        assertEquals(LocationMode.AUTOMATIC, b.locationMode(true))
        val both = b.withCurrentState(state, continuousLocation = true)
        val aOff = both.copy(current = "a").withCurrentState(state, continuousLocation = false)
        assertEquals(LocationMode.AUTOMATIC, aOff.locationMode(true))
        assertEquals(LocationMode.CONTINUOUS, aOff.copy(current = "b").locationMode(true))
    }

    @Test fun continuousRequiresShootingAndSurvivesReturningFromEditor() {
        val enabled = projects.withCurrentState(state, continuousLocation = true)
        assertFalse(projects.locationMode(true).keepTracking)
        assertTrue(enabled.locationMode(true).keepTracking)
        assertEquals(2_000L, enabled.locationMode(true).intervalMs)
        assertFalse(enabled.locationMode(false).keepTracking)
        assertEquals(LocationMode.CONTINUOUS, enabled.locationMode(true))
        assertFalse(enabled.copy(current = "deleted").locationMode(true).keepTracking)
    }

    @Test fun automaticQrRetainsItsOwnRateAndManualLocationDoesNotEnableIt() {
        val qr = defaultNavigationField().copy(enabled = true)
        val liveQr = state.copy(fields = listOf(location, qr))
        val enabled = projects.withCurrentState(liveQr, continuousLocation = true)
        assertEquals(LocationMode.CONTINUOUS, enabled.locationMode(true))
        val qrOnly = enabled.withCurrentState(liveQr, continuousLocation = false)
        assertEquals(LocationMode.NAVIGATION, qrOnly.locationMode(true))
        assertEquals(5_000L, qrOnly.locationMode(true).intervalMs)
        val manual = state.copy(fields = listOf(location.copy(value = "北门"), qr))
        assertEquals(LocationMode.AUTOMATIC, qrOnly.withCurrentState(manual).locationMode(true))
        assertEquals(LocationMode.CONTINUOUS, enabled.withCurrentState(manual).locationMode(true))
        assertEquals("北门", enabled.withCurrentState(manual).currentEntry!!.state.fields.first().value)
    }
}
