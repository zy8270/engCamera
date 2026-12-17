package com.engcamera.data

import com.engcamera.camera.PhotoConfirmation
import com.engcamera.editor.CoordinateInput
import com.engcamera.editor.flipCoordinateSign
import com.engcamera.watermark.TemplateHtml
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CustomCoordinatesTest {
    private val field = WatermarkField("loc", FieldType.LOCATION, "位置", "")
    private val style = WatermarkStyle(showLatLng = true)
    private val gps = DynamicValues(addressParts = AddressParts(city = "广州", lat = 23.1, lng = 113.2),
        navigationFix = 23.1 to 113.2)
    private val point = WatermarkCoordinates(-23.125, -113.25)
    private val custom = field.copy(customCoordinates = point)

    @Test fun acceptsSignedDecimalDegreesBoundariesAndLocalSeparators() {
        assertEquals(point, CoordinateInput(" −23,125 ", "－113．25").point)
        assertEquals(WatermarkCoordinates(.25, -1.5), CoordinateInput("+.25", "-1，5").point)
        assertEquals(WatermarkCoordinates(-90.0, 180.0), CoordinateInput("-90", "+180.00").point)
        assertEquals(WatermarkCoordinates(90.0, -180.0), CoordinateInput("90", "-180").point)
        assertEquals("-23", "+23".flipCoordinateSign())
        assertEquals("113.25", "−113.25".flipCoordinateSign())
        assertEquals("-", "".flipCoordinateSign())
    }

    @Test fun incompleteNonDecimalAndOutOfRangePairsCannotBeSubmitted() {
        for (bad in listOf("", " ", "-", "+", ".", "9.", "NaN", "Infinity", "1e1", "1f", "0x1.0p0", "1,2.3", "12°", "1 2")) {
            assertNull(bad, CoordinateInput(bad, "113").point)
            assertNull(bad, CoordinateInput("23", bad).point)
        }
        for (bad in listOf("90.00001", "-90.1", "90.000000000000000001", "113")) {
            assertTrue(CoordinateInput(bad, "1").latitudeError)
        }
        for (bad in listOf("-181", "180.00001", "-180.000000000000000001")) {
            assertTrue(CoordinateInput("1", bad).longitudeError)
        }
        assertNull(CoordinateInput.from(null).point)
    }

    @Test fun prefillUsesRealPointWithoutRoundingOrSwappingAxes() {
        val raw = WatermarkCoordinates(0.00000012, -123.987654321)
        val source = gps.copy(addressParts = gps.addressParts.copy(lat = raw.latitude, lng = raw.longitude))
        val dms = style.copy(coordinateStyle = CoordinateStyle(CoordinateFormat.DMS, true, 0))
        val input = CoordinateInput.from(field.sourceCoordinates(source, dms))
        assertEquals("0.00000012", input.latitude)
        assertEquals("-123.987654321", input.longitude)
        assertEquals(raw, input.point)
        assertNull(field.copy(value = "仅文字").sourceCoordinates(source, dms))
        assertEquals(point, field.copy(value = "A (-23.125,-113.25)").sourceCoordinates(source, dms))
    }

    @Test fun noFixStillDisplaysCustomRowWithoutPlaceholderOrGpsFallback() {
        for (s in listOf("", "未获取定位", "定位中…")) {
            val values = DynamicValues(location = s)
            assertEquals("-23.125000, -113.250000", custom.locationText(values, style))
            assertEquals(point.latitude to point.longitude, navigationPoint(custom, values))
        }
        val manual = custom.copy(value = "施工点 A")
        assertEquals("施工点 A\n-23.125000, -113.250000", manual.locationText(gps, style))
        assertEquals(point.latitude to point.longitude, navigationPoint(manual, gps))
        assertEquals("施工点 A", manual.copy(customCoordinates = null).locationText(gps, style))
    }

    @Test fun explicitOriginDoesNotChangeAutomaticOriginFiltering() {
        val origin = CoordinateInput("0", "0").point
        assertEquals("0.000000, 0.000000", field.copy(customCoordinates = origin).locationText(DynamicValues(), style))
        assertNull(style.coordinates.format(0.0, 0.0))
        assertNull(NavigationLinks.url(0.0, 0.0))
        for (p in listOf(origin, WatermarkCoordinates(0.0000001, -0.0000001))) {
            assertNull(navigationPoint(field.copy(customCoordinates = p), gps))
        }
    }

    @Test fun changingGpsAndAddressLevelsCannotReplaceCustomPoint() {
        val moved = gps.copy(addressParts = AddressParts(city = "深圳", lat = 22.5, lng = 114.1),
            navigationFix = 22.5 to 114.1)
        assertEquals("广州\n-23.125000, -113.250000", custom.locationText(gps, style))
        assertEquals("深圳\n-23.125000, -113.250000", custom.locationText(moved, style))
        assertEquals("深圳", custom.locationText(moved, style.copy(showLatLng = false)))
        assertEquals("-23.125000, -113.250000", custom.locationText(moved, style.copy(addressHidden = "city")))
        assertEquals("深圳\n22.500000, 114.100000", custom.copy(customCoordinates = null).locationText(moved, style))
    }

    @Test fun legacyCoordinateSuffixIsReplacedOnceAndRestoredOnFollow() {
        val manual = custom.copy(value = "东门 (23.1,113.2)")
        assertEquals("东门\n-23.125000, -113.250000", manual.locationText(gps, style))
        assertEquals("东门", manual.locationText(gps, style, suppressCoords = true))
        assertEquals("东门\n23.100000, 113.200000", manual.copy(customCoordinates = null).locationText(gps, style))
    }

    @Test fun customPointOverridesNavigationWithoutReplacingAddressAndFollowRestoresSource() {
        val qr = defaultNavigationField().copy(enabled = true)
        val other = AddressParts(city = "珠海", lat = 22.27, lng = 113.57)
        for (f in listOf(field, field.copy(pickedAddress = other), field.copy(value = "自填地点"))) {
            val before = WatermarkState(fields = listOf(f, qr), style = style)
            val edited = f.copy(customCoordinates = point)
            val after = before.copy(fields = listOf(edited, qr))
            assertFalse(after.needsNavigationFix())
            assertEquals("https://engcamera.vgcad.com/nav/?lat=-23.125000&lng=-113.250000",
                after.navigationStamp(gps)?.url)
            assertEquals(after.navigationStamp(gps), after.navigationStamp(DynamicValues()))
            val restored = after.copy(fields = listOf(edited.copy(customCoordinates = null), qr))
            assertEquals(f == field, restored.needsNavigationFix())
            assertEquals(before.navigationStamp(gps), restored.navigationStamp(gps))
            assertNotEquals(after.navigationStamp(gps), restored.navigationStamp(gps))
            assertEquals(f.locationLines(gps, style).address, edited.locationLines(gps, style).address)
            assertEquals("-23.125000, -113.250000", edited.locationLines(gps, style).coordinates)
        }
    }

    @Test fun qrUsesRawCoordinatesEvenWithHiddenTextOrRoundedLongitudeFirstFormat() {
        val qr = defaultNavigationField().copy(enabled = true)
        val location = field.copy(customCoordinates = WatermarkCoordinates(23.129112, 113.264385))
        val state = WatermarkState(fields = listOf(location, qr),
            style = style.copy(coordinateStyle = CoordinateStyle(CoordinateFormat.DMS, true, 0)))
        val hidden = state.copy(fields = listOf(location.copy(enabled = false), qr),
            style = style.copy(showLatLng = false))
        assertEquals("https://engcamera.vgcad.com/nav/?lat=23.126435&lng=113.269715", state.navigationStamp(gps)?.url)
        assertEquals(state.navigationStamp(gps), hidden.navigationStamp(DynamicValues()))
        assertNull(state.copy(fields = listOf(location, qr.copy(enabled = false))).navigationStamp(gps))
        assertNull(state.copy(fields = listOf(location)).navigationStamp(gps))
    }

    @Test fun changingProjectWhileConfirmingPhotoUpdatesNavigationInBothDirections() {
        val qr = defaultNavigationField().copy(enabled = true)
        val a = ProjectGroupEntry("a", "甲", WatermarkState(fields = listOf(field, qr)))
        val b = ProjectGroupEntry("b", "乙", WatermarkState(fields = listOf(custom, qr), photoFooter = true))
        val photo = PhotoConfirmation("a", a.state, gps, 0, 0)
        fun url(id: String) = photo.resolve(ProjectGroups(id, listOf(a, b))).state.navigationStamp(photo.dynamic)?.url
        assertEquals(NavigationLinks.url(23.1, 113.2), url("a"))
        assertEquals(NavigationLinks.url(point.latitude, point.longitude), url("b"))
        assertEquals(NavigationLinks.url(23.1, 113.2), url("a"))
    }

    @Test fun invalidImportedPointCannotLeakDeviceCoordinates() {
        for (p in listOf(point.copy(latitude = Double.NaN), point.copy(longitude = 181.0),
            point.copy(latitude = -91.0), point.copy(longitude = Double.POSITIVE_INFINITY))) {
            val invalid = field.copy(customCoordinates = p)
            assertEquals("广州", invalid.locationText(gps, style))
            assertNull(navigationPoint(invalid, gps))
            assertNull(navigationPoint(invalid.copy(pickedAddress = gps.addressParts), gps))
        }
    }

    @Test fun snapshotsAndProjectSwitchesKeepCoordinatesSeparate() {
        val json = Json { encodeDefaults = true }
        val a = ProjectGroupEntry("a", "甲", WatermarkState(fields = listOf(field), style = style))
        val b = ProjectGroupEntry("b", "乙", WatermarkState(fields = listOf(custom), style = style, photoFooter = true))
        val restored = json.decodeFromString<ProjectGroups>(json.encodeToString(ProjectGroups("a", listOf(a, b))))
        val photo = PhotoConfirmation("a", a.state, gps, 0, 0)
        fun text(id: String) = photo.resolve(restored.copy(current = id)).state.let {
            it.fields.single().locationText(photo.dynamic, it.style)
        }
        assertEquals("广州\n23.100000, 113.200000", text("a"))
        assertEquals("广州\n-23.125000, -113.250000", text("b"))
        assertEquals("广州\n23.100000, 113.200000", text("a"))
        assertFalse(json.encodeToString(field).contains("customCoordinates"))
        assertEquals(field, json.decodeFromString<WatermarkField>("""{"id":"loc","type":"LOCATION","label":"位置","value":""}"""))
    }

    @Test fun allTemplatesUseOnlyOneCustomRowInEveryFormat() {
        for (tpl in TemplatePresets.all) for (format in CoordinateFormat.entries) {
            val opts = CoordinateStyle(format, longitudeFirst = true, precision = 1)
            val state = WatermarkState(fields = listOf(custom), templateId = tpl.id,
                style = tpl.style.copy(showLatLng = true, coordinateStyle = opts))
            val row = requireNotNull(opts.format(point.latitude, point.longitude))
            assertEquals(tpl.id, "广州\n$row", TemplateHtml.valueOf(FieldType.LOCATION, field.label, state, gps))
            if (tpl.backend == TemplateBackend.WEB) {
                val html = TemplateHtml.buildDocument(tpl, state, gps)!!
                assertEquals(tpl.id, 2, html.split(row).size)
                assertFalse(html.contains(requireNotNull(opts.format(23.1, 113.2))))
            }
        }
    }
}
