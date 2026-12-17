package com.engcamera.data

import com.engcamera.watermark.TemplateHtml
import com.engcamera.watermark.rotateFramePosition
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class NavigationQrTest {
    private val nav = defaultNavigationField().copy(enabled = true)
    private val point = 23.129112 to 113.264385
    private val fix = DynamicValues(navigationFix = point)
    private val location = WatermarkField("loc", FieldType.LOCATION, "位置", "", enabled = false)

    @Test fun oldProjectMigratesWithoutOptingInAndKeepsOrdering() {
        val old = Json.decodeFromString<WatermarkState>(
            """{"fields":[{"id":"loc","type":"LOCATION","label":"位置","value":""},
                {"id":"n","type":"NOTE","label":"备注","value":"东门"}]}""",
        )
        val migrated = old.withNavigationField()
        val qr = migrated.fields[1]
        assertEquals(listOf("loc", "f_nav_qr", "n"), migrated.fields.map { it.id })
        assertEquals(FieldType.NAV_QR, qr.type)
        assertFalse(qr.enabled)
        assertFalse(qr.deletable)
        assertEquals(2, qr.navPosition)
        assertEquals(NavigationQrStyle(), qr.navStyle)
        assertNull(migrated.navigationStamp(fix))
        assertSame(migrated, migrated.withNavigationField())
        assertEquals(qr, defaultFields().first { it.type == FieldType.NAV_QR })
    }

    @Test fun eachTemplateContainsExactlyOneLockedQrFollowingLocation() {
        for (template in TemplatePresets.all) {
            val fields = template.fields.mapIndexed { i, t -> WatermarkField("f$i", t.type, t.label, "") }
            val bad = nav.copy(id = "bad", deletable = true, isTitle = true, navPosition = 95)
            val fixed = WatermarkState(fields = listOf(bad) + fields + nav).withNavigationField()
            val qr = fixed.fields.single { it.type == FieldType.NAV_QR }
            assertFalse(qr.deletable)
            assertFalse(qr.isTitle)
            assertEquals(2, qr.navPosition)
            val loc = fixed.fields.indexOfFirst { it.type == FieldType.LOCATION }
            assertEquals(if (loc >= 0) loc + 1 else fixed.fields.lastIndex, fixed.fields.indexOf(qr))
            assertEquals(fields, fixed.fields.filterNot { it.type == FieldType.NAV_QR })
        }
    }

    @Test fun roundTripIncludesSettingsButNeverLiveCoordinates() {
        for (pos in 0..8) for (color in NavigationQrStyle.COLORS) {
            val style = NavigationQrStyle(sizePercent = 22, opacityPercent = 90, color = color, caption = "扫码导航")
            val qr = nav.copy(navPosition = pos, navStyle = style)
            val s = WatermarkState(fields = listOf(location, qr))
            val stored = Json.encodeToString(s)
            val restored = Json.decodeFromString<WatermarkState>(stored).withNavigationField()
            assertEquals(s, restored)
            assertFalse(stored.contains("23.129112"))
            val expected = "https://engcamera.vgcad.com/nav/?lat=23.129112&lng=113.264385&map=gcj02"
            assertEquals(NavigationStamp(expected, pos, style), restored.navigationStamp(fix))
        }
    }

    @Test fun importedStylesClampAndKeepUnicodeIntact() {
        val raw = NavigationQrStyle(-80, 0, 0xFFFFFFFFL, "  12345678901\n🚧甲乙  ")
        val state = WatermarkState(fields = listOf(location, nav.copy(navStyle = raw))).withNavigationField()
        val style = state.fields.last().navStyle
        assertEquals(NavigationQrStyle(17, 30, 0xFF000000L, "12345678901🚧"), style)
        assertSame(style, style.normalized())
        assertEquals(36, raw.copy(sizePercent = 200).normalized().sizePercent)
        assertEquals(100, raw.copy(opacityPercent = 200).normalized().opacityPercent)
        assertEquals("", raw.copy(caption = "  ").normalized().caption)
        assertEquals(style, state.navigationStamp(fix)?.style)
    }

    @Test fun legacySolidDefaultMigratesOnceWithoutLosingCaptionOrCustomOpacity() {
        fun load(alpha: Int) = Json.decodeFromString<WatermarkField>(
            """{"id":"q","type":"NAV_QR","label":"码","value":"","navStyle":{"caption":"扫码","opacityPercent":$alpha}}""",
        )
        assertEquals(NavigationQrStyle(caption = "扫码"), load(100).navStyle)
        assertEquals(83, load(83).navStyle.opacityPercent)
        val solid = load(100).copy(navStyle = NavigationQrStyle(opacityPercent = 100))
        assertEquals(solid, Json.decodeFromString<WatermarkField>(Json.encodeToString(solid)))
    }

    @Test fun defaultOpacityFollowsNewDefaultButStoredOpacityWins() {
        val json = Json { encodeDefaults = true }
        // 358 未自定义样式时省略整个 navStyle，即使改过九宫格位置。
        val old = json.decodeFromString<WatermarkField>(
            """{"id":"q","type":"NAV_QR","label":"码","value":"","navPosition":6}""",
        )
        assertEquals(6, old.navPosition)
        assertEquals(50, old.navStyle.opacityPercent)
        assertFalse("navStyle" in json.encodeToString(old))
        for (opacity in listOf(30, 50, 68, 75, 100)) {
            val custom = json.decodeFromString<WatermarkField>(
                """{"id":"q","type":"NAV_QR","label":"码","value":"","navStyle":{"panelOpacityPercent":$opacity,"sizePercent":23}}""",
            )
            assertEquals(opacity, custom.navStyle.opacityPercent)
            assertEquals(custom, json.decodeFromString<WatermarkField>(json.encodeToString(custom)))
        }
    }

    @Test fun defaultCaptionMigratesAndUserCanClearItPermanently() {
        assertEquals("扫码导航", defaultNavigationField().navStyle.caption)
        fun loadLegacy(text: String) = Json.decodeFromString<WatermarkField>(
            """{"id":"q","type":"NAV_QR","label":"码","value":"","navStyle":{"sizePercent":23,"caption":"$text"}}""",
        )
        val old = loadLegacy("")
        assertEquals(23, old.navStyle.sizePercent)
        assertEquals("扫码导航", old.navStyle.caption)
        assertEquals("现场入口", loadLegacy("现场入口").navStyle.caption)
        val cleared = old.copy(navStyle = old.navStyle.copy(caption = "", opacityPercent = 30))
        assertEquals(cleared, Json.decodeFromString<WatermarkField>(Json.encodeToString(cleared)))
    }

    @Test fun nonNavFieldsDoNotGrowWithQrSettings() {
        val encoded = Json { encodeDefaults = true }.encodeToString(location)
        assertFalse("navStyle" in encoded || "navPosition" in encoded)
    }

    @Test fun oldExperimentalTargetCannotOverrideWebsite() {
        val raw = """{"id":"q","type":"NAV_QR","label":"码","value":"","enabled":true,"navTarget":"BAIDU"}"""
        val restored = Json { ignoreUnknownKeys = true }.decodeFromString<WatermarkField>(raw)
        val state = WatermarkState(fields = listOf(restored)).withNavigationField()
        assertEquals("https://engcamera.vgcad.com/nav/?lat=23.129112&lng=113.264385&map=gcj02", state.navigationStamp(fix)?.url)
        assertFalse("navTarget" in Json.encodeToString(state))
    }

    @Test fun selectedPointWinsOverGpsEvenWhenAddressIsHidden() {
        val selected = location.copy(value = "工地", pickedAddress = AddressParts(lat = 33.610160, lng = 119.015285))
        val s = WatermarkState(fields = listOf(selected, nav), style = WatermarkStyle(showLatLng = false))
        assertEquals("https://engcamera.vgcad.com/nav/?lat=33.610160&lng=119.015285&map=gcj02", s.navigationStamp(fix)?.url)
        assertEquals(s.navigationStamp(fix), s.navigationStamp(DynamicValues()))
        assertTrue(s.hasVisibleFields(s.navigationStamp(fix)))
    }

    @Test fun noSilentFallbackToTypedTextCachedAddressOrPhone() {
        val stale = DynamicValues(location = "23.1, 113.2", addressParts = AddressParts(lat = 23.1, lng = 113.2))
        assertNull(navigationPoint(location, stale))
        assertNull(navigationPoint(location.copy(value = "移动办公室"), fix))
        for (bad in listOf(0.0 to 0.0, Double.NaN to 90.0, 1.0 to 181.0, 0.0 to 1e-8)) {
            assertNull(navigationPoint(location.copy(pickedAddress = AddressParts(lat = bad.first, lng = bad.second)), fix))
        }
        val onlyQr = WatermarkState(fields = listOf(nav))
        assertFalse(onlyQr.hasVisibleFields(onlyQr.navigationStamp(stale)))
        assertTrue(onlyQr.hasVisibleFields(onlyQr.navigationStamp(fix)))
    }

    @Test fun navIsNotTextAndNeverLeaksIntoWebTemplate() {
        val fragment = """<p>{{LOCATION}}</p><div data-f="NAV_QR">QR {{NAV_QR}}</div><div data-extra></div>"""
        val template = WatermarkTemplate("x", "x", TemplateBackend.WEB, html = fragment)
        val state = WatermarkState(fields = listOf(location, nav))
        val result = TemplateHtml.buildDocument(template, state, fix)!!
        assertFalse("QR" in result || "导航" in result || "113." in result)
        assertEquals(listOf(FieldType.LOCATION), TemplateHtml.parseImport(fragment, "x")!!.second.map { it.type })
    }

    @Test fun videoGridRotatesInQuarterTurns() {
        for (i in 0..8) {
            val f = nav.copy(navPosition = i)
            val moved = f.rotateFramePosition(90f)
            assertEquals((i % 3) * 3 + 2 - i / 3, moved.navPosition)
            assertEquals(f, moved.rotateFramePosition(-90f))
        }
    }
}
