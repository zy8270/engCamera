package com.engcamera.gallery

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class RenamePatternTest {
    private val time = Calendar.getInstance().apply { set(2026, 11, 27, 9, 8, 7) }.timeInMillis

    @Test fun leadingZerosSetCustomWidthAndKeepTheNumericStart() {
        for (input in listOf("01", "02", "007", "0000")) {
            val options = BatchOptions().withStart(input)
            assertEquals(input.length, options.digits)
            assertEquals(input, options.sequence(3)!!.text(0))
        }
        val options = BatchOptions().withStart("01")
        assertEquals("02", options.withStart("2").sequence(3)!!.text(0))
        assertEquals("001", options.sequence(100)!!.text(0))
        assertEquals("1", options.copy(digits = -1).sequence(3)!!.text(0))
        assertEquals(0, BatchOptions().withStart("0").digits)
        assertEquals(0, BatchOptions().withStart("10").digits)
    }

    @Test fun autoPadsEntireBatchToLargestNumber() {
        val seq = BatchOptions().sequence(100)!!
        assertEquals("001", seq.text(0))
        assertEquals("100", seq.text(99))
        assertEquals("080", BatchOptions(start = "80").sequence(50)!!.text(0))
        assertEquals("1", BatchOptions().sequence(9)!!.text(0))
    }

    @Test fun customWidthExpandsAndNoPaddingNeverPads() {
        assertEquals("001", BatchOptions(digits = 2).sequence(100)!!.text(0))
        assertEquals("00001", BatchOptions(digits = 5).sequence(100)!!.text(0))
        assertEquals("1", BatchOptions(digits = -1).sequence(100)!!.text(0))
    }

    @Test fun nextNumberIncludesStepAndZeroStartIsAllowed() {
        val seq = BatchOptions(start = "0", step = "5").sequence(21)!!
        assertEquals("000", seq.text(0))
        assertEquals("100", seq.text(20))
        assertEquals(105L, seq.number(21))
        assertNull(BatchOptions(step = "0").sequence(2))
        assertNull(BatchOptions(start = "").sequence(2))
    }

    @Test fun basicAndAdvancedNames() {
        val o = BatchOptions(prefix = "施工", suffix = "东", separator = "-", first = true, start = "51")
        assertEquals("51-施工-东.JPG", RenamePattern(o.raw, true, o.sequence(3)!!).next("a.JPG", time, 0))
        val advanced = o.copy(advanced = true, template = "{date}_{name}_{num}")
        assertEquals("20261227_a.{num}_52.JPG",
            RenamePattern(advanced.raw, true, advanced.sequence(3)!!).next("a.{num}.JPG", time, 1))
        assertFalse(advanced.copy(template = "{wrong}").validTemplate)
        assertFalse(advanced.copy(template = "{name}").numbered)
    }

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
