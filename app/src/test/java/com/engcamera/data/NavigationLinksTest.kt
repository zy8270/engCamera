package com.engcamera.data

import java.net.URI
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationLinksTest {
    private fun website(lat: Double, lng: Double) =
        NavigationLinks.url(lat, lng)?.let { URI(it).query }

    @Test fun missingOutOfRangeAndNonFiniteCoordinatesAreRejected() {
        for ((lat, lng) in listOf(
            0.0 to -0.0, 0.0000001 to 0.0000002, Double.NaN to 114.0, 23.0 to Double.NaN,
            Double.NEGATIVE_INFINITY to 1.0, 1.0 to Double.POSITIVE_INFINITY,
            90.001 to 20.0, -90.001 to 20.0, 15.0 to 180.001, 15.0 to -180.001,
        )) {
            assertNull(NavigationLinks.url(lat, lng))
        }
        assertEquals("lat=0.000000&lng=15.000000", website(0.0, 15.0))
        assertEquals("lat=51.500000&lng=0.000000", website(51.5, 0.0))
    }

    @Test fun mainlandAndSarDestinationsUseGcj02Once() {
        // 固定 WGS-84 样本，按独立实现 coordtransform 2.1.2 核对至小数点后六位。
        assertEquals("lat=23.126435&lng=113.269715", website(23.129112, 113.264385)) // 广州
        assertEquals("lat=33.608765&lng=119.020742", website(33.610160, 119.015285)) // 淮安
        assertEquals("lat=20.029924&lng=110.335561", website(20.031971, 110.331190)) // 海口
        assertEquals("lat=22.316554&lng=114.174328", website(22.319303, 114.169361)) // 香港
        assertEquals("lat=22.195806&lng=113.548976", website(22.198745, 113.543873)) // 澳门
    }

    @Test fun outsideMapOffsetAreaPreservesGpsEvenInsideBoundingRectangle() {
        assertEquals("lat=25.033000&lng=121.565400", website(25.033, 121.5654)) // 台北
        assertEquals("lat=37.566500&lng=126.978000", website(37.5665, 126.978)) // 首尔
        assertEquals("lat=21.027800&lng=105.834200", website(21.0278, 105.8342)) // 河内
        assertEquals("lat=28.613900&lng=77.209000", website(28.6139, 77.209)) // 新德里
        assertEquals("lat=-23.550520&lng=-46.633308", website(-23.55052, -46.633308)) // 圣保罗
    }

    @Test fun alwaysPointsAtOfficialSelectorWithAsciiDecimalPoints() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("https://engcamera.vgcad.com/nav/?lat=39.916404&lng=116.410244",
                NavigationLinks.url(39.915, 116.404))
        } finally {
            Locale.setDefault(original)
        }
    }
}
