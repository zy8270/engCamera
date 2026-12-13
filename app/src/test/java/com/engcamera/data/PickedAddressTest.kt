package com.engcamera.data

import com.engcamera.watermark.TemplateHtml
import org.junit.Assert.assertEquals
import org.junit.Test

class PickedAddressTest {
    private val gps = DynamicValues(
        location = "实时定位原文",
        addressParts = AddressParts(city = "北京市", street = "长安街", lat = 39.9, lng = 116.4),
    )
    private val shop = AddressParts(city = "广州市", district = "海珠区", place = "便利店", lat = 23.11, lng = 113.32)
    private val selected = WatermarkField("location", FieldType.LOCATION, "地点", "旧地址", pickedAddress = shop)

    private fun assertLocation(expected: String, field: WatermarkField, style: WatermarkStyle) {
        assertEquals(expected, field.locationText(gps, style))
        val state = WatermarkState(fields = listOf(field), style = style)
        assertEquals(expected, TemplateHtml.valueOf(FieldType.LOCATION, field.label, state, gps))
    }

    @Test fun hiddenSelectionDoesNotFallBackToLiveLocationOrFieldLabel() {
        val hidden = WatermarkStyle(addressHidden = AddressParts.DEFAULT_ORDER)
        val saved = selected.copy(value = "")
        assertLocation("", saved, hidden)
        assertLocation("海珠区", saved, hidden.copy(addressHidden = "city,place"))
    }

    @Test fun missingStreetDoesNotUseGpsStreetOrSavedSnapshot() {
        val onlyStreet = WatermarkStyle(addressHidden = "country,province,city,district,place,postcode")
        assertLocation("", selected, onlyStreet)
    }

    @Test fun selectedPlaceFollowsOrderAndSeparator() {
        val style = WatermarkStyle(addressOrder = "place,city,district", addressDotSep = true)
        assertLocation("便利店 · 广州市海珠区", selected, style)
    }

    @Test fun coordinateOnlySelectionUsesTheShopAndHonorsSeparateCoordinateRow() {
        val style = WatermarkStyle(addressHidden = AddressParts.DEFAULT_ORDER, showLatLng = true)
        assertLocation("23.110000, 113.320000", selected, style)
        assertEquals("", selected.locationText(gps, style, suppressCoords = true))
        assertLocation("", selected.copy(pickedAddress = shop.copy(lat = 0.0, lng = 0.0)), style)
    }

    @Test fun manualAndAutomaticLocationsRetainTheirBehavior() {
        val manual = selected.copy(pickedAddress = null, value = "工地东门")
        assertLocation("工地东门", manual, WatermarkStyle(addressHidden = AddressParts.DEFAULT_ORDER))
        assertLocation("北京市长安街", manual.copy(value = ""), WatermarkStyle())
    }
}
