package com.engcamera.util

import android.content.Context
import android.location.Address
import android.location.Geocoder
import com.engcamera.data.AddressParts
import com.engcamera.data.assembleAddress
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.math.cos
import kotlin.math.round

/** 搜索只返回候选地址。水印始终使用真实坐标和用户指定的地址层级重新拼装。 */
object PlaceSearch {
    data class Result(
        val text: String,
        val city: String,
        val lat: Double,
        val lon: Double,
        /** 米，-1 表示没有参照坐标。 */
        val distanceMeters: Double,
        val parts: AddressParts = AddressParts(),
    ) {
        // 标题只占一个地址层级。其余层级按地理顺序展示，互不受水印开关影响。
        private val heading = with(parts) {
            when {
                place.isNotBlank() -> AddressParts.KEY_PLACE to place
                street.isNotBlank() -> AddressParts.KEY_STREET to street
                district.isNotBlank() -> AddressParts.KEY_DISTRICT to district
                city.isNotBlank() -> AddressParts.KEY_CITY to city
                province.isNotBlank() -> AddressParts.KEY_PROVINCE to province
                country.isNotBlank() -> AddressParts.KEY_COUNTRY to country
                postcode.isNotBlank() -> AddressParts.KEY_POSTCODE to postcode
                else -> null
            }
        }
        val title: String get() = heading?.second ?: text
        val addressLine: String = heading?.let { (key, _) ->
            assembleAddress(parts, AddressParts.DEFAULT_ORDER, hidden = key)
        }.orEmpty()
        val coordinates: String = if (validCoordinates(lat, lon)) {
            String.format(Locale.US, "%.6f, %.6f", lat, lon).takeUnless { it == title }.orEmpty()
        } else {
            ""
        }
    }

    private const val PAGE_LIMIT = 50
    private const val TIMEOUT_MS = 4_500L
    private const val ONLINE_TIMEOUT_MS = 10_000L
    val categorySuggestions = PlaceCategory.entries.take(8).map { it.label }

    fun isCategory(query: String): Boolean = PlaceCategory.fromQuery(query) != null
    fun localRadiusKm(query: String): Int =
        ((if (isCategory(query)) CATEGORY_RADIUS_M else LOCAL_RADIUS_M) / 1_000).toInt()

    // 老版本系统的 Geocoder 可能长时间阻塞。隔离两个数据源，限制快速改词时的并发。
    @OptIn(ExperimentalCoroutinesApi::class)
    private val geocoderIO = Dispatchers.IO.limitedParallelism(2)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val photonIO = Dispatchers.IO.limitedParallelism(3)

    /** 两路并发，各发一次。回调与返回值都在调用方的协程中交付，切换关键词即取消。 */
    suspend fun search(
        query: String,
        near: Pair<Double, Double>,
        context: Context,
        localOnly: Boolean = true,
        onPartial: ((List<Result>) -> Unit)? = null,
    ): List<Result> = coroutineScope {
        val q = normalizeQuery(query)
        if (q.isBlank()) return@coroutineScope emptyList()
        val lookup = lookupFor(q, near, localOnly)
        suspend fun ranked(items: List<Result>) = withContext(Dispatchers.Default) {
            rankPlaces(q, items, lookup.localOnly, lookup.category)
        }

        val system = async(Dispatchers.Default) {
            request(geocoderIO) {
                if (!Geocoder.isPresent()) throw IOException("No geocoder")
                val geocoder = Geocoder(context.applicationContext, Locale.CHINA)
                val keyword = lookup.category?.label ?: q
                val bounds = lookup.bounds
                @Suppress("DEPRECATION")
                val addresses = if (bounds == null) {
                    geocoder.getFromLocationName(keyword, 20)
                } else {
                    geocoder.getFromLocationName(keyword, 20, bounds.south, bounds.west, bounds.north, bounds.east)
                }
                addresses?.mapNotNull { address ->
                    // 厂商服务有时只返回城市、街道，不能把它们当成门店。
                    addressParts(address)?.takeIf { lookup.category == null || it.place.isNotBlank() }
                } ?: throw IOException("No geocoder response")
            }?.mapNotNull { resultFor(it, near) }
        }
        val online = async(Dispatchers.Default) {
            photon(lookup.params, lookup.category)?.mapNotNull { resultFor(it, near) }
        }

        val results = collectPlaces(system, online, hasOrigin = lookup.hasOrigin, query = q) { first ->
            if (onPartial != null) {
                val visible = ranked(first)
                if (visible.isNotEmpty()) onPartial(visible)
            }
        }
        ranked(results)
    }

    internal data class Lookup(
        val params: String,
        val bounds: Bounds?,
        val category: PlaceCategory?,
        val localOnly: Boolean,
        val hasOrigin: Boolean,
    )

    /** 分类走范围反查；用户主动扩大范围时保留标签，改用无边界的正查。 */
    internal fun lookupFor(query: String, near: Pair<Double, Double>, localOnly: Boolean = true): Lookup {
        val bias = biasFor(near)
        val nearby = localOnly && bias != null
        val category = if (bias != null) PlaceCategory.fromQuery(query) else null
        val radiusKm = localRadiusKm(query) + 1 // 留出对外坐标取整余量，最终按设备原坐标裁切。
        val bounds = if (nearby) searchBounds(bias, radiusKm) else null
        val params = buildString {
            if (category != null && bias != null) {
                if (nearby) append("reverse?radius=$radiusKm") else append("api/?location_bias_scale=0")
                append("&lat=${bias.first}&lon=${bias.second}&include=${category.include}")
                // Photon 默认可能按名称、邮编合并同品牌门店，这里交给客户端按位置去重。
                append("&dedupe=0")
            } else {
                append("api/?q=").append(URLEncoder.encode(photonQuery(query), "UTF-8"))
                if (bias != null) append("&lat=${bias.first}&lon=${bias.second}&location_bias_scale=0.15")
                if (bounds != null) append("&bbox=${bounds.west},${bounds.south},${bounds.east},${bounds.north}")
            }
            append("&limit=").append(PAGE_LIMIT)
        }
        return Lookup(params, bounds, category, nearby, bias != null)
    }

    /** 分类检索不能因系统服务先返回一两条而提前取消真正的附近 POI 查询。 */
    internal suspend fun collectPlaces(
        system: Deferred<List<Result>?>,
        online: Deferred<List<Result>?>,
        hasOrigin: Boolean,
        query: String,
        onPartial: suspend (List<Result>) -> Unit = {},
    ): List<Result> {
        val (first, pending) = select {
            system.onAwait { it to online }
            online.onAwait { it to system }
        }
        val category = hasOrigin && isCategory(query)
        val radius = if (category) CATEGORY_RADIUS_M else LOCAL_RADIUS_M
        val terms = searchTerms(query)
        val ready = first.orEmpty().any {
            (!hasOrigin || it.distanceMeters in 0.0..radius) && (category || relevance(it, terms) < 2)
        }
        if (ready && !pending.isCompleted) onPartial(first.orEmpty())
        val shortWait = ready && (!category || pending !== online)
        val second = if (shortWait) withTimeoutOrNull(500L) { pending.await() } else pending.await()
        pending.cancel()
        if (first == null && second == null) throw IOException("Place search unavailable")
        return first.orEmpty() + second.orEmpty()
    }

    /** 真正的周边地点，一次半径反查代替拿整座城市的名字反复搜索。 */
    suspend fun nearby(
        near: Pair<Double, Double>,
    ): List<Result> = withContext(Dispatchers.Default) {
        val (lat, lon) = biasFor(near) ?: return@withContext emptyList()
        val addresses = photon("reverse?lat=$lat&lon=$lon&radius=6&limit=30")
            ?: throw IOException("Nearby search unavailable")
        val places = addresses.mapNotNull { resultFor(it, near) }
            .filter { it.distanceMeters in 0.0..CATEGORY_RADIUS_M }
        rankPlaces("", places, localOnly = true)
    }

    /** 打开面板时即可选用已有定位；位置更新后不复用上个工地的旧地址。 */
    fun currentPlace(near: Pair<Double, Double>, current: AddressParts): Result? =
        current.takeIf { it.hasStructured() }?.let { resultFor(it, near) }
            ?.takeIf { it.distanceMeters in 0.0..200.0 }

    /** 搜索、附近推荐和历史共用完整资料。仅选中后，编辑器才按水印样式拼装。 */
    fun resultFor(
        parts: AddressParts,
        near: Pair<Double, Double>,
    ): Result? {
        val text = assembleAddress(
            parts, AddressParts.DEFAULT_ORDER, hidden = "", showCoords = true,
        )
        if (text.isBlank()) return null
        val distance = if (validCoordinates(near.first, near.second) && validCoordinates(parts.lat, parts.lng)) {
            distanceMeters(near.first, near.second, parts.lat, parts.lng)
        } else {
            -1.0
        }
        return Result(text, parts.city, parts.lat, parts.lng, distance, parts)
    }

    internal fun biasFor(near: Pair<Double, Double>): Pair<Double, Double>? =
        near.takeIf { validCoordinates(it.first, it.second) }?.let { (lat, lon) ->
            round(lat * 100) / 100 to round(lon * 100) / 100
        }

    internal data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double)

    private fun searchBounds(center: Pair<Double, Double>, radiusKm: Int): Bounds? {
        val (lat, lon) = center
        // 比实际半径略大，留出坐标取整余量。跨日界线时仅在客户端做半径过滤。
        val dy = radiusKm / 110.0
        val dx = dy / cos(Math.toRadians(lat))
        if (lon - dx < -180 || lon + dx > 180) return null
        return Bounds((lat - dy).coerceAtLeast(-90.0), lon - dx, (lat + dy).coerceAtMost(90.0), lon + dx)
    }

    /**
     * null 表示超时或服务错误，空集合表示请求成功但无匹配。
     * 不可中断的旧 Geocoder 调用占用受限的 IO 槽位，不延长搜索协程的超时。
     */
    private suspend fun request(
        dispatcher: CoroutineDispatcher,
        timeout: Long = TIMEOUT_MS,
        load: (CancellableContinuation<List<AddressParts>?>) -> List<AddressParts>,
    ): List<AddressParts>? = withTimeoutOrNull(timeout) {
        suspendCancellableCoroutine<List<AddressParts>?> { continuation ->
            dispatcher.dispatch(EmptyCoroutineContext) {
                if (continuation.isActive) {
                    val addresses = try {
                        load(continuation)
                    } catch (_: Exception) {
                        null
                    }
                    continuation.resume(addresses)
                }
            }
        }
    }

    // 短时复用同一区域、同一分类的原始结果。仅内存，不缓存用户输入、精确定位和失败请求。
    private data class Cached(val time: Long, val places: List<AddressParts>)
    private val recent = linkedMapOf<String, Cached>()
    private val cacheTtl = TimeUnit.MINUTES.toNanos(2)

    private suspend fun photon(params: String, category: PlaceCategory? = null): List<AddressParts>? {
        val cacheable = category != null || params.startsWith("reverse?")
        if (cacheable) synchronized(recent) {
            recent[params]?.let { if (System.nanoTime() - it.time < cacheTtl) return it.places }
        }
        val places = fetchPhoton(params, category)
        if (cacheable && !places.isNullOrEmpty()) synchronized(recent) {
            recent[params] = Cached(System.nanoTime(), places)
            if (recent.size > 8) recent.remove(recent.keys.first())
        }
        return places
    }

    private suspend fun fetchPhoton(
        params: String,
        category: PlaceCategory?,
    ): List<AddressParts>? = request(photonIO, ONLINE_TIMEOUT_MS) { continuation ->
        val conn = URL("https://photon.komoot.io/$params&lang=default").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 5_000
            conn.readTimeout = 8_500
            conn.setRequestProperty("User-Agent", "engCamera/1.0")
            continuation.invokeOnCancellation {
                Dispatchers.IO.dispatch(EmptyCoroutineContext) { conn.disconnect() }
            }
            if (!continuation.isActive) return@request emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            parsePhoton(body, category)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parsePhoton(body: String, category: PlaceCategory? = null): List<AddressParts> {
        val root = Json.parseToJsonElement(body) as? JsonObject
        val features = root?.get("features") as? JsonArray ?: throw IOException("Invalid Photon response")
        return features.mapNotNull { feature ->
            val item = feature as? JsonObject ?: return@mapNotNull null
            val props = item["properties"] as? JsonObject ?: return@mapNotNull null
            val coords = (item["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray
            val lon = (coords?.getOrNull(0) as? JsonPrimitive)?.content?.toDoubleOrNull()
            val lat = (coords?.getOrNull(1) as? JsonPrimitive)?.content?.toDoubleOrNull()
            if (lon == null || lat == null || !validCoordinates(lat, lon)) return@mapNotNull null
            fun field(key: String) = (props[key] as? JsonPrimitive)?.content.clean()
            val type = field("type")
            val name = field("name")
            if (category != null) {
                val tag = field("osm_key") + "." + field("osm_value")
                if (tag !in category.tags || name.isBlank()) return@mapNotNull null
            }
            val street = field("street").ifBlank { if (type == "street") name else "" }
            val city = field("city").ifBlank { if (type == "city") name else "" }
            val district = field("district").ifBlank { field("county") }.ifBlank { field("locality") }
            val number = field("housenumber")
            val road = numberedStreet(street, number)
            val place = name.takeUnless { it in listOf(street, road, city, district, number) }.orEmpty()
            AddressParts(
                country = field("country"),
                province = field("state"),
                city = city,
                district = district,
                street = road,
                place = place,
                postcode = field("postcode"),
                lat = lat, lng = lon,
            ).takeIf { name.isNotBlank() || street.isNotBlank() || district.isNotBlank() || city.isNotBlank() }
        }
    }

    private fun addressParts(a: Address): AddressParts? {
        if (!a.hasLatitude() || !a.hasLongitude() || !validCoordinates(a.latitude, a.longitude)) return null
        val street = a.thoroughfare.clean()
        val number = a.subThoroughfare.clean()
        val city = a.locality.clean()
        val district = a.subLocality.clean().ifBlank { a.subAdminArea.clean() }
        val road = numberedStreet(street, number)
        val place = listOf(a.featureName.clean(), a.premises.clean()).firstOrNull {
            it.isNotBlank() && it !in listOf(city, district, street, number, road, a.adminArea.clean(), a.countryName.clean())
        }.orEmpty()
        if (place.isBlank() && road.isBlank() && district.isBlank() && city.isBlank()) return null
        return AddressParts(
            country = a.countryName.clean(), province = a.adminArea.clean(),
            city = city, district = district, street = road, place = place,
            postcode = a.postalCode.clean(), lat = a.latitude, lng = a.longitude,
        )
    }

    private fun String?.clean() = this?.trim()?.takeUnless { it == "null" }.orEmpty()

    private fun numberedStreet(street: String, number: String): String {
        if (number.isBlank() || street.endsWith(number) || street.endsWith("${number}号")) return street
        if (street.isBlank()) return number
        if (street.none { it in '\u3400'..'\u9fff' }) return "$number $street"
        return street + number + if (number.last().isDigit()) "号" else ""
    }

    private val separators = Regex("[\\s,，;；]+")
    internal fun normalizeQuery(input: String): String =
        Normalizer.normalize(input, Normalizer.Form.NFKC).replace(separators, " ").trim()

    // 系统服务保留完整地名；Photon 单独拆分连续书写的行政区和门牌。
    private val area = Regex("([\u3400-\u9fff]{2,8}?[省市区县])(?=[\u3400-\u9fff])")
    private val house = Regex("([路街巷道弄])(?=[0-9])")
    internal fun photonQuery(input: String): String =
        input.replace(area, "$1 ").replace(house, "$1 ")
}
