package com.engcamera.data

import kotlin.random.Random
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TimeStepTest {
    private val field = WatermarkField("t", FieldType.DATETIME, "时间", "2026-12-31 23:59:42",
        timeStep = TimeStep(1, 1, 60, false))
    private fun state(f: WatermarkField) = WatermarkState(fields = listOf(f))

    @Test fun advancesOnceAcrossMidnightAndPersists() {
        val first = state(field)
        val second = first.advancePhotoTime(first)
        assertEquals("2027-01-01 00:00:42", second.fields.single().value)
        assertSame(second, second.advancePhotoTime(first))
        val restored = Json.decodeFromString<WatermarkState>(Json.encodeToString(second))
        assertEquals("2027-01-01 00:01:42", restored.advancePhotoTime(restored).fields.single().value)
    }

    @Test fun randomSubtractionIncludesBothLimits() {
        val saved = state(field.copy(timeStep = TimeStep(2, 4, 1, true)))
        val random = Random(123)
        val seconds = List(60) { saved.advancePhotoTime(saved, random).fields.single().value.takeLast(2) }
        assertEquals(setOf("38", "39", "40"), seconds.toSet())
    }

    @Test fun minuteAndHourRangesSampleIndividualSecondsInBothDirections() {
        val random = Random(379)
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
        val start = format.parse(field.value)!!.time
        for (unit in listOf(60, 3600)) for (backwards in listOf(false, true)) {
            val saved = state(field.copy(timeStep = TimeStep(1, 5, unit, backwards)))
            val intervals = List(30) {
                val next = saved.advancePhotoTime(saved, random).fields.single().value
                val delta = (format.parse(next)!!.time - start) / 1000
                if (backwards) -delta else delta
            }
            assertTrue(intervals.all { it in unit.toLong()..5L * unit })
            assertTrue(intervals.map { it % 60 }.distinct().size > 1)
        }
    }

    @Test fun skipsDisabledFixedLiveInvalidOrEditedTimes() {
        for (f in listOf(field.copy(enabled = false), field.copy(timeStep = null),
            field.copy(value = "", timeStep = null), field.copy(value = "abc"),
            field.copy(timeStep = TimeStep(4, 2, 1, false)))) {
            val s = state(f)
            assertSame(s, s.advancePhotoTime(s))
        }
        val edited = state(field.copy(value = "2026-01-01 08:00:00"))
        assertSame(edited, edited.advancePhotoTime(state(field)))
    }
}
