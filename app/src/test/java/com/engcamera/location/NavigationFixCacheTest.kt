package com.engcamera.location

import com.engcamera.data.AddressParts
import com.engcamera.data.FieldType
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkState
import com.engcamera.data.defaultNavigationField
import com.engcamera.data.needsNavigationFix
import org.junit.Assert.*
import org.junit.Test

class NavigationFixCacheTest {
    private val cache = NavigationFixCache()
    private val start = 1_000_000_000_000L
    private val second = 1_000_000_000L
    private val point = 23.129112 to 113.264385

    private fun put(measured: Long = start, now: Long = start, fine: Boolean = true) =
        cache.offer(point.first, point.second, measured, now, fine)

    @Test fun tenMinutesFromMeasurementInclusiveNotFromLastRead() {
        assertTrue(put(now = start + 590 * second))
        assertEquals(point, cache.current(start + 599 * second, true))
        assertFalse(put(now = start + 600 * second))
        assertEquals(point, cache.current(start + 600 * second, true))
        assertNull(cache.current(start + 600 * second + 1, true))
        assertFalse(put(now = start + 600 * second + 1))
    }

    @Test fun staleInvalidOrOutOfOrderPointsDoNotReplaceLatest() {
        assertTrue(put())
        for ((lat, lng) in listOf(0.0 to 0.0, Double.NaN to 1.0, 1.0 to Double.POSITIVE_INFINITY, 91.0 to 1.0, 1.0 to -181.0)) {
            assertFalse(cache.offer(lat, lng, start + 1, start + 2, true))
        }
        for (t in listOf(0L, -1L, start - 1, start, start + 2)) {
            assertFalse(cache.offer(1.0, 2.0, t, start + 1, true))
        }
        assertEquals(point, cache.current(start + 2, true))
        assertTrue(cache.offer(1.0, 2.0, start + 3, start + 3, true))
        assertEquals(1.0 to 2.0, cache.current(start + 3, true))
    }

    @Test fun stationaryMeasurementCanRenewButRetriesAndDuplicateCallbacksCannot() {
        assertTrue(cache.needsRefresh(start))
        assertTrue(put())
        assertFalse(cache.needsRefresh(start + 29 * second))
        assertTrue(cache.needsRefresh(start + 30 * second))
        assertFalse(put(now = start + 500 * second))
        assertTrue(cache.needsRefresh(start + 500 * second))
        assertTrue(put(start + 500 * second, start + 500 * second))
        assertFalse(cache.needsRefresh(start + 501 * second))
        assertEquals(point, cache.current(start + 1000 * second, true))
    }

    @Test fun precisionDowngradeRevocationAndTimeResetInvalidateCachedFix() {
        assertTrue(put())
        assertNull(cache.current(start + 1, false))
        assertNull(cache.current(start + 2, true))
        assertTrue(put(fine = false))
        assertEquals(point, cache.current(start + 2, false))
        cache.clear()
        assertNull(cache.current(start + 3, true))
        assertTrue(put())
        assertNull(cache.current(1, true))
    }

    @Test fun onlyAutomaticQrRequestsContinuousTracking() {
        val qr = defaultNavigationField().copy(enabled = true)
        val loc = WatermarkField("loc", FieldType.LOCATION, "位置", "", enabled = false)
        val live = WatermarkState(fields = listOf(loc, qr))
        assertTrue(live.needsNavigationFix())
        assertTrue(live.copy(fields = listOf(qr)).needsNavigationFix())
        assertFalse(live.copy(fields = listOf(loc)).needsNavigationFix())
        assertFalse(live.copy(fields = listOf(loc, qr.copy(enabled = false))).needsNavigationFix())
        assertFalse(live.copy(fields = listOf(loc.copy(value = "门口"), qr)).needsNavigationFix())
        assertFalse(live.copy(fields = listOf(loc.copy(pickedAddress = AddressParts(lat = 1.0, lng = 2.0)), qr)).needsNavigationFix())
    }
}
