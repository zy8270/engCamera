package com.engcamera.data

import com.engcamera.watermark.TemplateHtml
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LocationDisplayTest {
    private val loc = WatermarkField("loc", FieldType.LOCATION, "地点", "")
    private val point = AddressParts(city = "广州市", district = "天河区", street = "五山路",
        place = "综合楼", lat = 23.125, lng = 113.25, postcode = "510000")
    private val gps = DynamicValues(location = "原定位 (1.0,2.0)", addressParts = point,
        navigationFix = point.lat to point.lng)
    private val style = WatermarkStyle(showLatLng = true)

    @Test fun todayClock3CentersTimeAndShowsStreetWithoutCoordinates() {
        val template = requireNotNull(TemplatePresets.find("today_clock3"))
        assertEquals("今日-打卡3", template.name)
        assertEquals(0.5f, template.anchorX)
        assertEquals(1f, template.anchorY)
        assertEquals(listOf(FieldType.DATETIME, FieldType.LOCATION), template.fields.map { it.type })
        assertFalse(com.engcamera.util.TimeFormat.supported(template.style.layout))
        val fix = DynamicValues(addressParts = AddressParts(city = "东莞市", street = "东莞大道",
            lat = 23.0, lng = 113.7))
        assertEquals("东莞市 · 东莞大道", loc.locationText(fix, template.style))
    }

    @Test fun legacySortAndVisiblePostcodeCannotInsertCoordinatesInAddress() {
        val weak = style.copy(addressOrder = "coords,place,district,city,postcode", addressHidden = "")
        val lines = loc.locationLines(gps, weak)
        assertEquals("综合楼, 天河区, 广州市, 510000, 五山路", lines.address)
        assertEquals("23.125000, 113.250000", lines.coordinates)
        assertEquals(lines.address + "\n" + lines.coordinates, loc.locationText(gps, weak))
        assertEquals(lines.address, loc.locationText(gps, weak.copy(showLatLng = false)))
        assertEquals("广州市天河区 · 五山路 · 综合楼\n23.125000, 113.250000",
            loc.locationText(gps, style.copy(addressDotSep = true)))
    }

    @Test fun manualTailIsSeparatedWithoutTreatingStreetNumbersAsGps() {
        for (text in listOf("东门 (23.125, 113.25)", "东门（23.125，113.25）", "东门 23.125,113.25", "东门\n23.125, 113.25")) {
            val f = loc.copy(value = text)
            assertEquals("东门\n23.125000, 113.250000", f.locationText(gps, style))
            assertEquals("东门", f.locationText(gps, style.copy(showLatLng = false)))
        }
        for (address in listOf("门牌 (101)", "2号楼 (3.1)", "路口 1,2", "工地 (91,120)", "广州(2,3)东门", "A(101, 110)")) {
            assertEquals(address, loc.copy(value = address).locationText(gps, style))
        }
    }

    @Test fun legacyLiveTextAndRawAddressNeverDoubleCoordinates() {
        val legacy = DynamicValues(location = "市中心 (23.125,113.25)")
        val expected = "市中心\n23.125000, 113.250000"
        assertEquals(expected, loc.locationText(legacy, style))
        val raw = AddressParts(rawLine = "市中心 (23.125,113.25)", lat = 23.125, lng = 113.25)
        assertEquals(expected, loc.locationText(legacy.copy(addressParts = raw), style))
        assertEquals("市中心", loc.locationText(legacy.copy(addressParts = raw), WatermarkStyle()))
        assertEquals("23.125000, 113.250000", loc.locationText(DynamicValues(location = "23.125, 113.25"), style))
    }

    @Test fun searchAndManualAddressNeverBorrowCurrentGps() {
        val other = point.copy(city = "深圳市", district = "", street = "", place = "", lat = 22.5, lng = 114.1)
        val f = loc.copy(pickedAddress = other, value = "旧快照 (4.567,8.905)")
        assertEquals("深圳市\n22.500000, 114.100000", f.locationText(gps, style))
        assertEquals("深圳市", f.copy(pickedAddress = other.copy(lat=0.0, lng=0.0)).locationText(gps, style))
        assertEquals("固定地址", loc.copy(value = "固定地址").locationText(gps, style))
        assertEquals("22.500000, 114.100000", f.locationText(gps, style.copy(addressHidden = AddressParts.DEFAULT_ORDER)))
        assertEquals("", f.locationText(gps, style.copy(addressHidden = AddressParts.DEFAULT_ORDER, showLatLng=false)))
    }

    @Test fun decimalDirectionsMinutesSecondsAndAxisOrder() {
        val a = CoordinateStyle()
        assertEquals("-23.125000, -113.250000", a.format(-23.125,-113.25))
        assertEquals("113.2500°W, 23.1250°S", CoordinateStyle(CoordinateFormat.DIRECTION,true,0).format(-23.125,-113.25))
        assertEquals("23°07.500′N, 113°15.000′E", CoordinateStyle(CoordinateFormat.DM,false,1).format(23.125,113.25))
        assertEquals("113°15′00.00″E, 23°07′30.00″N", CoordinateStyle(CoordinateFormat.DMS,true).format(23.125,113.25))
        assertEquals("23°07′30″S, 113°15′00″W", CoordinateStyle(CoordinateFormat.DMS,false,0).format(-23.125,-113.25))
        assertEquals("0.0000, 100.0000", a.copy(precision=-10).format(-0.0000002,100.0))
    }

    @Test fun carryCrossesDegreesAndBadNumbersDoNotLeak() {
        val f = CoordinateStyle(CoordinateFormat.DMS)
        assertEquals("90°00′00.00″N, 180°00′00.00″W", f.format(89.99999999,-179.99999999))
        assertEquals("12°00.00′N, 24°00.00′E", f.copy(format = CoordinateFormat.DM,precision=0).format(11.9999999,23.9999999))
        assertNull(f.format(91.0,5.0))
        assertNull(f.format(1.0,Double.NaN))
        assertNull(f.format(0.0,0.0))
    }

    @Test fun automaticLocationUsesCaptureFixBeforeCachedOrLegacyAddressCoordinates() {
        val state = WatermarkState(fields = listOf(loc, defaultNavigationField().copy(enabled = true)), style = style)
        val fix = 23.129112 to 113.264385
        for (parts in listOf(point, AddressParts(), AddressParts(city = "广州"))) {
            val moved = gps.copy(addressParts = parts, navigationFix = fix)
            assertEquals("23.129112, 113.264385", loc.locationLines(moved, style).coordinates)
            assertEquals(WatermarkCoordinates(fix.first, fix.second), loc.sourceCoordinates(moved, style))
            assertEquals("https://engcamera.vgcad.com/nav/?lat=23.129112&lng=113.264385&map=gcj02",
                state.navigationStamp(moved)?.url)
        }
        // 失去可用定位时，地址缓存只能提供文字，不能冒充导航点。
        assertNull(state.navigationStamp(gps.copy(navigationFix = null)))
    }

    @Test fun formattingKeepsAxesAndMatchesDecimalPrecisionWithoutRoundingMinutesAsDegrees() {
        val state = WatermarkState(fields = listOf(loc, defaultNavigationField().copy(enabled = true)), style = style)
        val sample = gps.copy(navigationFix = 23.129112 to 113.264385)
        for (format in CoordinateFormat.entries) for (order in listOf(true, false)) for (n in 0..2) {
            val updated = style.copy(coordinateStyle = CoordinateStyle(format, order, n))
            val digits = if (format == CoordinateFormat.DECIMAL || format == CoordinateFormat.DIRECTION) n else 2
            val lat = listOf("23.1291", "23.12911", "23.129112")[digits]
            val lng = listOf("113.2644", "113.26439", "113.264385")[digits]
            assertEquals("https://engcamera.vgcad.com/nav/?lat=$lat&lng=$lng&map=gcj02",
                state.copy(style = updated).navigationStamp(sample)?.url)
            if (format == CoordinateFormat.DECIMAL) {
                assertEquals(if (order) "$lng, $lat" else "$lat, $lng", loc.locationLines(sample, updated).coordinates)
            }
        }
    }

    @Test fun qrAndTextRoundNegativeZeroAndCarryIdentically() {
        val state = WatermarkState(fields = listOf(loc, defaultNavigationField().copy(enabled = true)), style = style)
        val values = gps.copy(navigationFix = -0.0000002 to -113.99999999)
        assertEquals("0.000000, -114.000000", loc.locationLines(values, style).coordinates)
        assertEquals("https://engcamera.vgcad.com/nav/?lat=0.000000&lng=-114.000000", state.navigationStamp(values)?.url)
        assertNull(NavigationLinks.url(0.000001, -0.000001, 4))
    }

    @Test fun snapshotsAndOldStyles() {
        val json=Json { encodeDefaults=true }
        val old=json.decodeFromString<WatermarkStyle>("""{"layout":"TODAY_CLOCK2","showLatLng":true}""")
        assertEquals(CoordinateFormat.DIRECTION,old.coordinates.format)
        assertEquals(0xFF202831L,old.photoFooterColor)
        val new=old.copy(coordinateStyle=CoordinateStyle(CoordinateFormat.DMS,true,1),photoFooterColor=0xFF122232)
        assertEquals(new,json.decodeFromString<WatermarkStyle>(json.encodeToString(new)))
    }

    @Test fun allBuiltinsAndBothWebTemplatesGetOnlyOneCoordinateRow() {
        assertEquals(18,TemplatePresets.all.size)
        for (tpl in TemplatePresets.all) {
            val state=WatermarkState(fields=listOf(loc),templateId=tpl.id,
                style=tpl.style.copy(showLatLng=true,coordinateStyle=CoordinateStyle(CoordinateFormat.DMS,true,0)))
            val coords="113°15′00″E, 23°07′30″N"
            val value=TemplateHtml.valueOf(FieldType.LOCATION,loc.label,state,gps)
            assertEquals(tpl.id,2,value.lines().size)
            assertEquals(tpl.id,coords,value.lines().last())
            if (tpl.backend==TemplateBackend.WEB) {
                val html=TemplateHtml.buildDocument(tpl,state,gps)!!
                assertEquals(2,html.split(coords).size)
                assertTrue(html.contains("display:block"))
                assertFalse(TemplateHtml.buildDocument(tpl,state.copy(style=state.style.copy(showLatLng=false)),gps)!!.contains(coords))
            }
        }
    }

    @Test fun importedWebTemplateEscapesLocationAndHandlesExtraField() {
        val t=TemplatePresets.find("film")!!
        for (html in listOf("<div>{{LOCATION|label=位置}}</div>","<div data-extra></div>")) {
            val state=WatermarkState(fields=listOf(loc.copy(value="A<&> (23.125,113.25)")),style=style)
            val body=TemplateHtml.buildDocument(t.copy(html=html),state,gps)!!
            assertTrue(body.contains("A&lt;&amp;&gt;"))
            assertFalse(body.contains("A<&>"))
            assertTrue(body.contains("display:block"))
            assertEquals(2,body.split("23.125000, 113.250000").size)
        }
    }
}
