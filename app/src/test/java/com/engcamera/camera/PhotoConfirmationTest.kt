package com.engcamera.camera

import com.engcamera.data.DynamicValues
import com.engcamera.data.FieldType
import com.engcamera.data.ProjectGroupEntry
import com.engcamera.data.ProjectGroups
import com.engcamera.data.TemplatePresets
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkState
import com.engcamera.data.incrementPhotoCount
import com.engcamera.data.photoCountText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PhotoConfirmationTest {
    @Test fun consecutivePhotosAdvanceFromTheDisplayedCount() {
        for (initial in listOf("", "1", "计数")) {
            val count = WatermarkField("count", FieldType.COUNT, "计数", initial, enabled = true)
            var state = WatermarkState(fields = listOf(count))
            val displayed = List(3) {
                val text = state.fields.single().photoCountText()
                state = state.incrementPhotoCount()
                text
            }
            assertEquals(listOf("1", "2", "3"), displayed)
        }
    }

    private val original = ProjectGroupEntry("a", "甲", WatermarkState(anchorX = .25f, anchorY = .75f))
    private val target = ProjectGroupEntry("b", "乙", WatermarkState(
        fields = listOf(
            WatermarkField("title", FieldType.PROJECT_NAME, "工程", "二号楼", isTitle = true),
            WatermarkField("count", FieldType.COUNT, "计数", "5", enabled = true),
            WatermarkField("qr", FieldType.NAV_QR, "", ""),
            WatermarkField("image", FieldType.IMAGE, "", "", imageFile = "second.png"),
        ),
        style = TemplatePresets.find("mark_card")!!.style,
        anchorX = .75f, anchorY = .25f, followGravity = false, rotationDeg = 45f,
        templateId = "mark_card", marksEnabled = false, antiFake = false, antiFakeCode = "custom",
        logoEnabled = true, logoFile = "logo.png", brandBadge = false, brandBadgeLine1 = "工程部",
    ))
    private val groups = ProjectGroups(original.id, listOf(original, target))
    private val switched = groups.copy(current = target.id)
    private val values = DynamicValues("2026-12-14 08:30:00", "现场", "晴", navigationFix = 23.11 to 113.25)
    private val photo = PhotoConfirmation(original.id, original.state, values, -90, 90)

    @Test fun switchingDirectlyReplacesCompleteWatermarkAndPreservesCaptureFacts() {
        assertEquals(target, photo.resolve(switched))
        assertSame(values, photo.dynamic)
        assertEquals(0f, photo.resolve(groups).state.rotationDeg + photo.frameRotation, 0f)
        assertEquals(original.state.copy(rotationDeg = -90f), photo.resolve(groups).state)
    }

    @Test fun targetWithGravityUsesShutterAngleEvenIfOriginalWasFixed() {
        val reversed = PhotoConfirmation(target.id, target.state, values, 90, 270)
        assertEquals(90f, reversed.resolve(groups).state.rotationDeg, 0f)
        assertEquals(target, reversed.resolve(switched))
    }

    @Test fun editsInSameProjectChangeContentButKeepShutterPose() {
        val edited = original.copy(state = target.state)
        val state = photo.resolve(groups.copy(projects = listOf(edited))).state
        assertEquals(target.state.copy(anchorX = .25f, anchorY = .75f, rotationDeg = -90f, followGravity = true), state)
    }

    @Test fun fixedAnchorSurvivesNoOpDragInEveryOrientation() {
        for (angle in listOf(0, 90, 180, 270)) {
            val capture = photo.copy(frameRotation = angle)
            assertEquals(target, capture.drag(switched, 0f, 0f).resolve(switched))
        }
    }

    @Test fun photoDragStartsAtTargetAndPersistsAcrossSwitchesOnlyForThisPhoto() {
        val moved = photo.drag(switched, -.25f, .125f)
        for (current in listOf(switched, groups, switched)) {
            val shown = moved.resolve(current).state
            val screen = if (shown.followGravity) shown.anchorX to shown.anchorY
                else com.engcamera.watermark.rotateImageAnchor(shown.anchorX, shown.anchorY, 90f)
            assertEquals(.5f to .875f, screen)
        }
        val edge = moved.drag(groups, 2f, -2f).resolve(switched).state
        assertEquals(0f, edge.anchorX, 0f)
        assertEquals(0f, edge.anchorY, 0f)
        assertEquals(target, photo.resolve(switched))
    }

    @Test fun sameStyleNewProjectAndRemovalOfOriginalAreBothResolvedById() {
        val third = target.copy(id = "c", name = "丙", state = target.state.copy(brandBadgeLine1 = "丙"))
        val afterDeletion = ProjectGroups("c", listOf(third, target))
        assertEquals(third, photo.resolve(afterDeletion))
        assertEquals(target, photo.resolve(afterDeletion.copy(current = "b")))
    }

    @Test fun snapshotTakenForSaveStaysUnchangedWhenSelectionAndCountChange() {
        val saved = photo.resolve(switched)
        val next = saved.state.incrementPhotoCount()
        assertEquals("6", next.fields.single { it.type == FieldType.COUNT }.value)
        assertEquals("5", saved.state.fields.single { it.type == FieldType.COUNT }.value)
        assertEquals("甲", photo.resolve(groups).name)
        assertEquals("乙", saved.name)
        val noCount = target.state.copy(fields = emptyList())
        assertSame(noCount, noCount.incrementPhotoCount())
    }

    @Test fun footerFollowsSelectedProjectAndCannotBeDraggedOverPhoto() {
        val below = target.copy(state = target.state.copy(photoFooter = true))
        val chosen = switched.copy(projects = listOf(original, below))
        assertEquals(below, photo.resolve(chosen))
        assertSame(photo, photo.drag(chosen, .5f, -.25f))
        assertEquals(false, photo.resolve(chosen.copy(current = original.id)).state.photoFooter)
    }

    @Test fun returningFromFooterUsesTheChosenCellInConfirmation() {
        val captured = photo.copy(original = original.state.copy(photoFooter = true))
        val right = original.copy(state = original.state.copy(anchorX = 1f, anchorY = 0f))
        val state = captured.resolve(groups.copy(projects = listOf(right))).state
        assertEquals(1f, state.anchorX)
        assertEquals(0f, state.anchorY)
        assertEquals(false, state.photoFooter)
    }
}
