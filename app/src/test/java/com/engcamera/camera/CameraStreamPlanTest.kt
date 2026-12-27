package com.engcamera.camera

import com.engcamera.data.FrameRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraStreamPlanTest {
    @Test
    fun standardPhotoNeverSharesACropWithVideoOrAnalysis() {
        for (scan in listOf(false, true)) {
            val plans = cameraStreamPlans(FrameRatio.STANDARD, videoMode = false, scan = scan)
            assertTrue(plans.first().native4x3)
            assertEquals(scan, plans.first().analysis)
            assertTrue(plans.all { !it.video && !it.sharedViewport })
            assertTrue(plans.any { it.native4x3 && !it.analysis })
            assertTrue(plans.none { it.analysis && !scan })
            assertFalse(plans.last().native4x3)
            assertFalse(plans.last().analysis)
        }
    }

    @Test
    fun unsupportedThreeStreamCombinationKeepsNativePhotosFirst() {
        val plans = cameraStreamPlans(FrameRatio.STANDARD, videoMode = false, scan = true)
        val withoutScanner = plans.first { !it.analysis }
        assertTrue(withoutScanner.native4x3)
        assertFalse(withoutScanner.sharedViewport)
        val withoutNativeSizes = plans.first { !it.native4x3 }
        assertTrue(withoutNativeSizes.analysis)
        assertFalse(withoutNativeSizes.sharedViewport)
    }

    @Test
    fun nativeJpegNeedsNoAdditionalCropInAnyOrientation() {
        for ((width, height) in listOf(4000 to 3000, 4032 to 3024, 4096 to 3072, 640 to 480)) {
            assertTrue(FrameRatio.STANDARD.matchesBuffer(width, height))
            assertTrue(FrameRatio.STANDARD.matchesBuffer(height, width))
            assertFalse(FrameRatio.WIDE.matchesBuffer(width, height))
            assertFalse(FrameRatio.SQUARE.matchesBuffer(width, height))
        }
        assertFalse(FrameRatio.STANDARD.matchesBuffer(4000, 2250))
        assertFalse(FrameRatio.STANDARD.matchesBuffer(2250, 4000))
        assertTrue(FrameRatio.WIDE.matchesBuffer(1080, 1920))
        assertTrue(FrameRatio.SQUARE.matchesBuffer(3024, 3024))
    }

    @Test
    fun recordingNeverBindsAnalysisOrAPhotoAndKeepsACompatibleFallback() {
        for (ratio in FrameRatio.entries) {
            val plans = cameraStreamPlans(ratio, videoMode = true, scan = true)
            assertEquals(plans, cameraStreamPlans(ratio, videoMode = true, scan = false))
            assertTrue(plans.all { it.video && !it.analysis && it.sharedViewport })
            assertEquals(ratio == FrameRatio.STANDARD, plans.first().native4x3)
            assertFalse(plans.last().native4x3)
        }
    }

    @Test
    fun squareAndWideStillAlignPreviewAndPhotoWithoutARecordingStream() {
        for (ratio in listOf(FrameRatio.WIDE, FrameRatio.SQUARE)) {
            val plans = cameraStreamPlans(ratio, videoMode = false, scan = true)
            assertTrue(plans.first().sharedViewport && plans.first().analysis)
            assertTrue(plans.all { !it.video && !it.native4x3 })
            assertFalse(plans.last().sharedViewport)
        }
    }

    @Test
    fun onlyPhotoTimeoutsReducePreviewLoad() {
        assertEquals(PreviewRecovery(false, false), previewRecovery(false, 0))
        assertEquals(PreviewRecovery(true, false), previewRecovery(false, 1))
        assertEquals(PreviewRecovery(true, true), previewRecovery(false, 2))
        assertEquals(PreviewRecovery(false, false), previewRecovery(true, 2))
    }

    @Test
    fun sampleRespectsRotationAndBudgetWithoutReducingStandardPhotos() {
        val mb = 1024L * 1024
        assertEquals(1, photoSampleSize(4096, 3072, 128 * mb))
        assertEquals(1, photoSampleSize(4000, 3000, 256 * mb))
        assertEquals(2, photoSampleSize(6144, 4608, 256 * mb))
        assertEquals(2, photoSampleSize(4608, 6144, 256 * mb))
        assertEquals(1, photoSampleSize(6144, 4608, 512 * mb))
        assertEquals(2, photoSampleSize(8192, 6144, 1024 * mb))
        assertEquals(4, photoSampleSize(12000, 9000, 256 * mb))
    }
}
