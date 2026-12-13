package com.engcamera.util

import com.engcamera.data.AddressParts
import com.engcamera.data.assembleAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PlaceSearchTest {
    private val near = 23.0 to 113.0
    private val base = AddressParts(
        country = "中国", province = "广东省", city = "广州市", district = "天河区",
        street = "五山路", place = "图书馆", postcode = "510000", lat = 23.01, lng = 113.0,
    )

    private fun result(parts: AddressParts) =
        requireNotNull(PlaceSearch.resultFor(parts, near))

    @Test fun normalizeFullWidthAndSplitDoorNumberForPhoton() {
        val query = PlaceSearch.normalizeQuery("  广州市天河区五山路１２３号，  ２栋　")
        assertEquals("广州市天河区五山路123号 2栋", query)
        assertEquals("广州市 天河区 五山路 123号 2栋", PlaceSearch.photonQuery(query))
        assertEquals("人民广场", PlaceSearch.photonQuery("人民广场"))
    }

    @Test fun parseDoorNumberAndRejectInvalidCoordinatesWithoutDroppingSiblings() {
        val parts = PlaceSearch.parsePhoton(
            """{"features":[
                {"geometry":{"coordinates":[113.0,23.01]},
                 "properties":{"street":"五山路","housenumber":"123","name":"图书馆","city":"广州市"}},
                {"geometry":{"coordinates":[113.0,23.02]},
                 "properties":{"street":"五山路123号","housenumber":"123","name":null}},
                {"geometry":{"coordinates":[113.0,230]},"properties":{"name":"无效坐标"}},
                {"geometry":{"coordinates":[0,0]},"properties":{"name":"无定位"}},
                {"properties":{"name":"没有坐标"}}
            ]}""",
        )
        assertEquals(2, parts.size)
        assertEquals("五山路123号", parts[0].street)
        assertEquals("五山路123号", parts[1].street)
        assertEquals("图书馆", parts[0].place)
        assertEquals(23.01, parts[0].lat, 0.0)
        assertEquals(113.0, parts[0].lng, 0.0)
    }

    @Test(expected = IOException::class)
    fun malformedServiceResponseIsNotAnEmptySearch() {
        PlaceSearch.parsePhoton("""{"error":"unavailable"}""")
    }

    @Test fun emptyCollectionAndMissingLocationAreNotServiceFailures() {
        assertTrue(PlaceSearch.parsePhoton("""{"features":[]}""").isEmpty())
        assertTrue(runBlocking { PlaceSearch.nearby(0.0 to 0.0) }.isEmpty())
    }

    @Test fun currentRecommendationRejectsStaleOrMissingFix() {
        assertNull(PlaceSearch.currentPlace(near, base))
        assertNull(PlaceSearch.currentPlace(0.0 to 0.0, base))
        val recent = base.copy(lat = 23.0001)
        val current = requireNotNull(PlaceSearch.currentPlace(near, recent))
        assertEquals(recent, current.parts)
        assertEquals("图书馆", current.title)
        assertTrue(current.addressLine.contains("510000"))
        assertEquals("23.000100, 113.000000", current.coordinates)
    }

    @Test(timeout = 5_000L) fun successfulSourceCanReturnWhileTheOtherIsStalled() = runBlocking {
        val places = listOf(result(base))
        val stalled = CompletableDeferred<List<PlaceSearch.Result>?>()
        assertEquals(places, PlaceSearch.collectPlaces(stalled, CompletableDeferred(places), hasOrigin = true, query = "图书馆"))
        assertTrue(stalled.isCancelled)
    }

    @Test fun oneProviderFailureRetainsOtherResultsAndValidEmptyResponse() = runBlocking {
        val places = listOf(result(base))
        assertEquals(
            places,
            PlaceSearch.collectPlaces(CompletableDeferred(value = null), CompletableDeferred(places), hasOrigin = true, query = "图书馆"),
        )
        assertTrue(
            PlaceSearch.collectPlaces(CompletableDeferred(emptyList()), CompletableDeferred(value = null), hasOrigin = true, query = "图书馆")
                .isEmpty(),
        )
    }

    @Test(expected = IOException::class)
    fun bothProvidersFailingIsNotAnEmptySearch() {
        runBlocking {
            PlaceSearch.collectPlaces(CompletableDeferred(value = null), CompletableDeferred(value = null), hasOrigin = false, query = "图书馆")
        }
    }

    @Test fun fullSearchAndHistoryRemainVisibleEvenIfEveryWatermarkLayerIsHidden() {
        val hidden = assembleAddress(base, AddressParts.DEFAULT_ORDER, hidden = AddressParts.DEFAULT_ORDER)
        assertEquals("", hidden)
        val item = result(base)
        assertEquals("图书馆", item.title)
        for (level in listOf("中国", "广东省", "广州市", "天河区", "五山路", "510000")) {
            assertTrue(level in item.addressLine)
            assertTrue(level in item.text)
        }
        assertTrue(item.title !in item.addressLine)
        assertEquals("23.010000, 113.000000", item.coordinates)
        assertTrue(item.coordinates in item.text)
        assertEquals(base, item.parts)
        assertEquals(1_112.0, item.distanceMeters, 1.0)
        val history = requireNotNull(PlaceSearch.resultFor(item.parts, 0.0 to 0.0))
        assertEquals(-1.0, history.distanceMeters, 0.0)
        assertEquals(item.text, history.text)
        assertEquals(item.addressLine, history.addressLine)
    }

    @Test fun manualEntriesAndCoordinateOnlyFallbackUseOneLine() {
        val manual = PlaceSearch.Result("手输的工程地址", "", 0.0, 0.0, -1.0)
        assertEquals("手输的工程地址", manual.title)
        assertEquals("", manual.addressLine)
        assertEquals("", manual.coordinates)
        val point = result(AddressParts(lat = 23.01, lng = 113.0))
        assertEquals("23.010000, 113.000000", point.title)
        assertEquals("", point.addressLine)
        assertEquals("", point.coordinates)
        assertNull(PlaceSearch.resultFor(AddressParts(), near))
    }

    @Test fun completeStreetAndBranchNameAreNotTruncated() {
        val road = "五山路123号" + "东门产业园地下商业街".repeat(15)
        val name = "美宜佳" + "天河东门分店".repeat(20)
        val item = result(base.copy(street = road, place = name))
        assertEquals(name, item.title)
        assertTrue(road in item.addressLine)
        assertTrue(name !in item.addressLine)
        val branch = result(base.copy(street = "五山路125号", place = name))
        assertEquals(item.title, branch.title)
        assertNotEquals(item.addressLine, branch.addressLine)
        assertEquals(2, rankPlaces("便利店", listOf(item, branch), true).size)
    }

    @Test fun districtCanStandInForMissingPlaceAndStreet() {
        val district = result(base.copy(place = "", street = ""))
        assertEquals("天河区", district.title)
        assertTrue("天河区" !in district.addressLine)
        assertTrue("广州市" in district.addressLine)
        assertTrue("510000" in district.addressLine)
    }

    @Test fun duplicateProviderRecordsMergeButDistinctPlacesRemain() {
        val library = result(base)
        val duplicate = result(base.copy(lat = 23.01001))
        val other = result(base.copy(place = "实验楼"))
        val farBranch = result(base.copy(lat = 23.02))
        val nextDoor = result(base.copy(street = "五山路123号", lat = 23.01002))
        assertEquals(library.addressLine, other.addressLine)
        assertNotEquals(library.title, other.title)
        assertEquals(
            listOf(library, other, nextDoor, farBranch),
            rankPlaces("", listOf(duplicate, farBranch, library, other, nextDoor), localOnly = false),
        )
    }

    @Test fun exactAddressAndAllTermsBeatNearbyUnrelatedMatch() {
        val partial = result(base.copy(place = "图书馆西门", lat = 23.001))
        val unrelated = result(base.copy(place = "宿舍", lat = 23.0001))
        val exact = result(base)
        val input = listOf(unrelated, partial, exact)
        assertEquals(listOf(exact, partial, unrelated), rankPlaces("图书馆", input, false))
        assertEquals(listOf(exact, partial, unrelated), rankPlaces("天河区 图书馆", input, true))
        assertEquals(listOf(exact, partial, unrelated), rankPlaces("天河区图书馆", input, true))
    }

    @Test fun remoteSameCityCannotJumpAheadOfAnotherLocalCity() {
        val remote = result(base.copy(lat = 24.0))
        val local = result(base)
        val otherCity = result(base.copy(city = "佛山市", lat = 23.1))
        val input = listOf(remote, otherCity, local)
        assertEquals(listOf(local, otherCity, remote), rankPlaces("图书馆", input, false))
        assertEquals(listOf(local, otherCity), rankPlaces("图书馆", input, true))
    }

    @Test fun exactMatchesInBothCitiesStayAheadOfUnrelatedAddresses() {
        val sameCity = result(base)
        val otherCity = result(base.copy(city = "佛山市", lat = 23.1))
        val unrelated = List(54) { i -> result(base.copy(place = "餐厅$i", lat = 23.001)) }
        val ranked = rankPlaces("图书馆", unrelated + sameCity + otherCity, false)
        assertEquals(listOf(sameCity, otherCity), ranked.take(2))
    }

    @Test fun doNotAppendTheDoorNumberTwiceWhenItIsAlsoThePlaceName() {
        val parts = PlaceSearch.parsePhoton(
            """{"features":[{"geometry":{"coordinates":[113.0,23.01]},
               "properties":{"street":"五山路","housenumber":"123","name":"五山路123号"}}]}""",
        ).single()
        assertEquals("", parts.place)
        val road = result(parts)
        assertEquals("五山路123号", road.title)
        assertEquals("", road.addressLine)
        assertEquals("23.010000, 113.000000", road.coordinates)
    }

    @Test(timeout = 5_000L) fun cityOnlyResponseDoesNotCancelSlowerMatchingAddress() = runBlocking {
        val city = result(base.copy(place = "", street = "", district = ""))
        val exact = result(base)
        val online = async { delay(650L); listOf(exact) }
        val combined = PlaceSearch.collectPlaces(
            CompletableDeferred(listOf(city)), online, hasOrigin = true, query = "图书馆",
        )
        assertEquals(listOf(exact, city), rankPlaces("图书馆", combined, false))
    }

    @Test fun searchBiasIgnoresMinorDriftAndChangesWhenMovingBetweenSites() {
        assertNull(PlaceSearch.biasFor(0.0 to 0.0))
        assertEquals(PlaceSearch.biasFor(near), PlaceSearch.biasFor(23.0001 to 113.0001))
        assertNotEquals(PlaceSearch.biasFor(near), PlaceSearch.biasFor(23.10 to 113.28))
    }

    @Test fun noFixDoesNotInventDistancesOrLocalMatches() {
        val items = listOf(base, base.copy(lat = 24.0)).mapNotNull {
            PlaceSearch.resultFor(it, 0.0 to 0.0)
        }
        assertEquals(items, rankPlaces("图书馆", items, false))
        assertTrue(rankPlaces("图书馆", items, true).isEmpty())
    }

    @Test fun categorySearchUsesRealNearbyPoisAndOnlyRoundedCoordinates() {
        val request = PlaceSearch.lookupFor("附近的便利店", 23.11031 to 113.31926)
        assertTrue(request.hasOrigin && request.localOnly)
        assertEquals(PlaceCategory.CONVENIENCE, request.category)
        assertEquals(5, PlaceSearch.localRadiusKm("便利店"))
        assertEquals(50, PlaceSearch.localRadiusKm("广州市天河路"))
        assertTrue(request.params.startsWith("reverse?"))
        assertTrue(request.params.contains("include=osm.shop.convenience"))
        assertTrue(request.params.contains("dedupe=0"))
        assertTrue(request.params.contains("lat=23.11&lon=113.32&"))
        assertTrue(request.params.contains("radius=6&"))
        val bounds = requireNotNull(request.bounds)
        assertTrue(bounds.north - bounds.south in 0.10..0.12)
        assertTrue(bounds.east - bounds.west in 0.11..0.13)
    }

    @Test fun aliasesWorkWithoutDiscardingBrandsOrAreaQualifiers() {
        assertTrue(PlaceSearch.categorySuggestions.all(PlaceSearch::isCategory))
        assertEquals(PlaceCategory.CONVENIENCE, PlaceCategory.fromQuery(" Convenience Store "))
        assertEquals(PlaceCategory.SUPERMARKET, PlaceCategory.fromQuery("周边超市"))
        assertEquals(PlaceCategory.PHARMACY, PlaceCategory.fromQuery("药房"))
        assertTrue(PlaceSearch.lookupFor("餐馆", near).params.contains("include=osm.amenity.restaurant,osm.amenity.fast_food"))
        for (q in listOf("美宜佳便利店", "天河区便利店", "南方医院", "上海银行")) {
            val request = PlaceSearch.lookupFor(q, near)
            assertNull(request.category)
            assertTrue(request.params.startsWith("api/?q="))
            assertTrue(request.params.contains("&bbox="))
        }
    }

    @Test fun noFixFallsBackToPlainSearchAndUserCanExplicitlyExpandTheArea() {
        for (invalid in listOf(0.0 to 0.0, Double.NaN to 113.0, 23.0 to 190.0)) {
            val request = PlaceSearch.lookupFor("便利店", invalid)
            assertTrue(!request.localOnly && !request.hasOrigin)
            assertNull(request.bounds)
            assertNull(request.category)
            assertTrue(request.params.startsWith("api/?q="))
            assertTrue(listOf("lat=", "lon=", "bbox=", "radius=").none { it in request.params })
        }
        val expanded = PlaceSearch.lookupFor("超市", near, localOnly = false)
        assertTrue(!expanded.localOnly && expanded.hasOrigin)
        assertNull(expanded.bounds)
        assertTrue(expanded.params.startsWith("api/?"))
        assertTrue("include=osm.shop.supermarket" in expanded.params)
        assertTrue("radius=" !in expanded.params && "bbox=" !in expanded.params)
        assertTrue("bbox=" !in PlaceSearch.lookupFor("天河路", near, localOnly = false).params)
    }

    @Test fun categoryMatchesWithoutLiteralKeywordAndRejectsOtherTypes() {
        val data = """{"features":[
            {"geometry":{"coordinates":[113.0,23.01]},"properties":{"name":"全家","osm_key":"shop","osm_value":"convenience"}},
            {"geometry":{"coordinates":[113.0,23.02]},"properties":{"name":"罗森","osm_key":"shop","osm_value":"convenience"}},
            {"geometry":{"coordinates":[113.0,23.03]},"properties":{"name":"便利店路","osm_key":"highway","osm_value":"residential"}},
            {"geometry":{"coordinates":[113.0,23.04]},"properties":{"name":"永旺","osm_key":"shop","osm_value":"supermarket"}},
            {"geometry":{"coordinates":[113.0,23.05]},"properties":{"city":"广州市","osm_key":"shop","osm_value":"convenience"}}
        ]}"""
        val stores = PlaceSearch.parsePhoton(data, PlaceCategory.CONVENIENCE)
        assertEquals(listOf("全家", "罗森"), stores.map { it.place })
        assertEquals("永旺", PlaceSearch.parsePhoton(data, PlaceCategory.SUPERMARKET).single().place)
    }

    @Test fun categorySortsByDistanceKeepsDifferentBranchesAndNeverPadsWithDistantCities() {
        val first = result(base.copy(place = "罗森", lat = 23.001))
        val duplicate = result(base.copy(place = "罗森", lat = 23.00101))
        val second = result(base.copy(place = "罗森", lat = 23.003))
        val third = result(base.copy(place = "便利店", lat = 23.0449))
        val outside = result(base.copy(place = "全家", lat = 23.0451))
        val remote = result(base.copy(place = "便利店", city = "深圳市", lat = 22.55))
        val input = listOf(remote, third, outside, second, first, duplicate)
        assertEquals(listOf(first, second, third), rankPlaces("便利店", input, localOnly = true))
        assertEquals(
            listOf(first, second, third, outside, remote),
            rankPlaces("便利店", input, localOnly = false),
        )
    }

    @Test(timeout = 5_000L) fun earlySystemMatchDoesNotCancelSlowerCategoryResults() = runBlocking {
        val first = result(base.copy(place = "便利店"))
        val shops = (1..30).map { result(base.copy(place = "全家", lat = 23.0 + it * 0.001)) }
        val online = async { delay(650L); shops }
        val partial = mutableListOf<PlaceSearch.Result>()
        val combined = PlaceSearch.collectPlaces(
            CompletableDeferred(listOf(first)), online, hasOrigin = true, query = "便利店",
        ) { partial.addAll(it) }
        assertEquals(listOf(first), partial)
        assertEquals(31, rankPlaces("便利店", combined, true).size)
    }
}
