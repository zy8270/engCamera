package com.engcamera.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceHistoryEntryTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val site = AddressParts(city = "广州市", street = "天河路1号", place = "工地", lat = 23.13, lng = 113.32)

    @Test
    fun legacyTextIsKeptButAnEmptyNewListDoesNotRestoreDeletedHistory() {
        val original = """["旧工地", "旧工地", "", "海珠区"]"""
        assertEquals(
            listOf(PlaceHistoryEntry("旧工地"), PlaceHistoryEntry("海珠区")),
            PlaceHistoryEntry.restore(json, null, original),
        )
        assertTrue(PlaceHistoryEntry.restore(json, "[]", original).isEmpty())
        assertTrue(PlaceHistoryEntry.restore(json, "broken", null).isEmpty())
    }

    @Test
    fun selectedPlaceRetainsCoordinatesAndHiddenFieldsAcrossRestarts() {
        val history = listOf(PlaceHistoryEntry("工地", site), PlaceHistoryEntry("手动输入的地址"))
        val restored = PlaceHistoryEntry.restore(json, json.encodeToString(history), null)
        assertEquals(history, restored)
        assertEquals(
            "广州市天河路1号工地",
            assembleAddress(restored.first().parts!!, AddressParts.DEFAULT_ORDER, AddressParts.DEFAULT_HIDDEN),
        )
    }

    @Test
    fun changeOfDisplayStyleDoesNotDuplicateAPointOrDiscardOtherAddressesWithSameName() {
        val first = PlaceHistoryEntry("工地", site)
        val other = PlaceHistoryEntry("工地", site.copy(street = "天河路2号", lng = 113.33))
        val changed = PlaceHistoryEntry("广州市工地", site)
        assertEquals(listOf(changed, other), changed.prependTo(listOf(other, first)))
        assertEquals(listOf(first), first.prependTo(listOf(PlaceHistoryEntry("工地"))))
        assertEquals(2, PlaceHistoryEntry("工地").prependTo(listOf(first)).size)
    }

    @Test
    fun onlyTwentyMostRecentLocationsAreKept() {
        val entries = (1..25).map { PlaceHistoryEntry("工地$it") }
        val history = entries.fold(emptyList<PlaceHistoryEntry>()) { acc, item -> item.prependTo(acc) }
        assertEquals(entries.asReversed().take(20), history)
    }
}
