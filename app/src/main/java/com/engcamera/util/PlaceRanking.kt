package com.engcamera.util

import com.engcamera.util.PlaceSearch.Result
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal const val LOCAL_RADIUS_M = 50_000.0
internal const val CATEGORY_RADIUS_M = 5_000.0

internal fun validCoordinates(lat: Double, lon: Double): Boolean =
    lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)

/** 直线距离用于排序与半径过滤。两路数据源都以同一个设备坐标为参照。 */
internal fun distanceMeters(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Double {
    val dy = sin(Math.toRadians(toLat - fromLat) / 2)
    val dx = sin(Math.toRadians(toLon - fromLon) / 2)
    val a = dy * dy + cos(Math.toRadians(fromLat)) * cos(Math.toRadians(toLat)) * dx * dx
    return 2 * 6_371_000.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

private fun String.key() = PlaceSearch.normalizeQuery(this).lowercase().replace(" ", "")

internal fun searchTerms(query: String): List<String> =
    PlaceSearch.photonQuery(PlaceSearch.normalizeQuery(query)).lowercase().split(" ").filter { it.isNotBlank() }

/** 精确地点和门牌优先，其次是多个词均出现在地址中的结果，最后保留服务端的模糊匹配。 */
internal fun relevance(item: Result, terms: List<String>): Int {
    if (terms.isEmpty()) return 0
    val parts = item.parts
    val name = parts.place.key()
    val street = parts.street.key()
    val full = listOf(parts.country, parts.province, parts.city, parts.district, street, name)
        .joinToString("") { it.key() }
    val q = terms.joinToString("")
    if (q == name || q == street || q == full) return 0
    if (!terms.all { it in full }) return 2
    return if (name in terms || street in terms || (street.isNotEmpty() && q.endsWith(street))) 0 else 1
}

/**
 * 隐藏「地点」时同一路上的多个店铺可能有相同的水印。仅合并地名相同且坐标
 * 足够接近的点；同名异地、同楼不同店都要留给用户选择。
 */
private fun Result.identity(): String = with(parts) {
    place.ifBlank { street }.ifBlank { district }.ifBlank { city }.ifBlank { text }.key()
}

internal fun Result.samePlaceAs(other: Result): Boolean {
    if (identity() != other.identity()) return false
    val road = parts.street
    val sameAddress = road.isBlank() || other.parts.street.isBlank() || road.key() == other.parts.street.key()
    return sameAddress && distanceMeters(lat, lon, other.lat, other.lon) < 25.0
}

internal fun rankPlaces(
    query: String,
    places: List<Result>,
    localOnly: Boolean,
    category: PlaceCategory? = PlaceCategory.fromQuery(query),
): List<Result> {
    // 同类店铺按直线距离排。名称里没有「便利店」的罗森、全家等也是真实命中。
    val terms = if (category == null) searchTerms(query) else emptyList()
    val radius = if (category == null) LOCAL_RADIUS_M else CATEGORY_RADIUS_M
    val sorted = places.asSequence()
        .filter { !localOnly || it.distanceMeters in 0.0..radius }
        .map { it to relevance(it, terms) }
        .sortedWith(
            compareBy<Pair<Result, Int>>(
                { it.first.distanceMeters !in 0.0..radius },
                { it.second },
                { if (it.first.distanceMeters < 0) Double.MAX_VALUE else it.first.distanceMeters },
            ),
        )

    val byName = mutableMapOf<String, MutableList<Result>>()
    val ranked = mutableListOf<Result>()
    for ((place, _) in sorted) {
        val matches = byName.getOrPut(place.identity()) { mutableListOf() }
        if (matches.any(place::samePlaceAs)) continue
        matches += place
        // 只给相邻的同城结果加标题，避免同城的模糊命中挤掉另一座城市的精确命中。
        ranked += place
    }
    return ranked
}
