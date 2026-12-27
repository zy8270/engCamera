package com.engcamera.gallery

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class RenamePatternTest {
    private val time = Calendar.getInstance().apply { set(2026, 11, 27, 9, 8, 7) }.timeInMillis

    @Test fun singleKeepsExtensionAndLiteralTokens() {
        assertEquals("新图.JPG", RenamePattern("新图.JPG", false).next("old.JPG", time, 0))
        assertEquals("{num}.mp4", RenamePattern("{num}", false).next("old.mp4", time, 0))
    }

    @Test fun mixedBatch() {
        val pattern = RenamePattern("工地_{time}_{num}", true)
        assertEquals("工地_20261227_090807_001.jpg", pattern.next("a.jpg", time, 0))
        assertEquals("工地_20261227_090807_002.mp4", pattern.next("b.mp4", time, 1))
    }

    @Test fun sameSecond() {
        val pattern = RenamePattern("{time}", true)
        val targets = RenameTargets()
        val first = pattern.next("a.jpg", time, 0)!!
        assertTrue(targets.reserve("A", first, 1))
        assertFalse(targets.reserve("A", pattern.next("b.jpg", time, 1)!!, 2))
        assertTrue(targets.reserve("B", first, 3))
    }

    @Test fun existingName() {
        val targets = RenameTargets()
        targets.reserve("Camera/", "Test.jpg", 1)
        assertTrue(targets.conflicts("Camera/", "test.JPG", 2))
        assertFalse(targets.conflicts("Camera/", "Test.jpg", 1))
        assertFalse(targets.conflicts("Other/", "Test.jpg", 2))
    }

    @Test fun appendNumber() {
        assertEquals("现场002.jpg", RenamePattern("现场", true).next("a.jpg", time, 1))
        assertEquals("001.jpg", RenamePattern("", true).next("a.jpg", time, 0))
    }

    @Test fun invalidNames() {
        for (input in listOf("", "../a", "a:b", "图".repeat(85), ".jpg"))
            assertNull(RenamePattern(input, false).next("a.jpg", time, 0))

    }
}
