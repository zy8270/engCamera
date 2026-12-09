package com.engcamera.util

import android.location.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 位置搜索（v0.6.55，用户需求 2026-12-04；v0.6.56 按用户反馈重做，2026-12-05）。
 *
 * 数据源与反查同一家：Photon（Komoot/OSM）——免 key、简体中文、国内可直连。
 *
 * 用户 2026-12-05 的三条核心诉求：
 * 1. **优先本地**：搜「便利店」应该先列当前点周围的便利店，不能把外地城市的也端上来。
 *    做法=带 `lat/lon` 给 Photon（它支持按坐标偏置排序），并且**先做一遍
 *    "本地搜索"**（带坐标 + 半径内筛选），本地结果不够才补"全国搜索"；
 * 2. **层级顺序听用户的**：拼装展示文本必须走 [com.engcamera.data.assembleAddress]，
 *    与国家/邮编等开关同源——用户没勾国家就不能出现国家；
 * 3. **打开弹窗先给推荐**：空输入时展示「当前位置附近」的推荐地点（反查 + 附近搜索），
 *    搜索历史只在用户点进输入框时显示。
 */
object PlaceSearch {

    data class Result(
        /** 展示文本（按用户地址层级设置拼装，点击即写入位置 input） */
        val text: String,
        /** 分组用的城市名（空串=未识别到城市） */
        val city: String,
        val lat: Double,
        val lon: Double,
        /** 与当前位置的距离（米）；-1 = 无定位坐标，无法计算 */
        val distanceMeters: Double,
        /**
         * 结构化地址（v0.6.57，用户需求 2026-12-05）：选中后编辑器要能对**这个地点**
         * 重新按层级开关拼装，而不是退回真实 GPS 位置。所以结果必须带上完整 parts。
         */
        val parts: com.engcamera.data.AddressParts = com.engcamera.data.AddressParts(),
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 本地结果视为"就在附近"的半径（米）：超出这个范围才去补全国结果 */
    private const val NEAR_RADIUS_M = 50_000.0

    /** 单次请求条数 / 本地结果上限（用户 2026-12-05：本地最多列 50 条） */
    private const val PAGE_LIMIT = 50

    /**
     * 关键词搜索。
     *
     * 用户 2026-12-05 明确要求：**先把当前位置附近的所有结果都列上去（最多 50 条），
     * 凑不够 50 条才往下追加其他城市的结果**。所以不再有"够 5 条就收工"的早退：
     * 1. 带坐标偏置搜一轮（limit=50）→ 只留半径内、按距离排序，最多 50 条；
     * 2. 本地太少（<10）时，用「城市/区 + 关键词」再搜一轮补充本地枚举——
     *    Photon 的坐标偏置只影响排序、不做范围限制，单轮常常漏掉附近同类 POI；
     * 3. 本地不足 50 条时，追加不带坐标的全国搜索（去重后跟在后面）。
     *
     * @param near 当前坐标（0,0 = 无定位，此时退化为单轮普通搜索）
     */
    suspend fun search(
        query: String,
        near: Pair<Double, Double>,
        style: com.engcamera.data.WatermarkStyle,
    ): List<Result> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val (myLat, myLon) = near
        val hasNear = myLat != 0.0 || myLon != 0.0
        if (!hasNear) {
            return@withContext groupByCity(fetch(q, 0.0, 0.0, style, PAGE_LIMIT).distinctBy { it.text })
        }

        val local = LinkedHashMap<String, Result>()
        fun addLocal(list: List<Result>) {
            list.filter { it.distanceMeters in 0.0..NEAR_RADIUS_M }
                .sortedBy { it.distanceMeters }
                .forEach { if (local.size < PAGE_LIMIT && !local.containsKey(it.text)) local[it.text] = it }
        }
        addLocal(fetch(q, myLat, myLon, style, PAGE_LIMIT))

        // 本地枚举不足：用城市/区名 + 关键词再搜一轮（"广州 便利店"这种组合
        // 能把坐标偏置搜不到的周边同类点补齐）
        if (local.size < 10) {
            val reverse = reverseParts(myLat, myLon)
            val area = listOfNotNull(
                reverse?.district?.takeIf { it.isNotBlank() },
                reverse?.city?.takeIf { it.isNotBlank() },
            ).distinct()
            for (a in area) {
                if (local.size >= PAGE_LIMIT) break
                addLocal(fetch("$a $q", myLat, myLon, style, PAGE_LIMIT))
            }
        }
        if (local.size >= PAGE_LIMIT) return@withContext groupByCity(local.values.toList())

        // 本地凑不满 50 条：追加其他城市（去重、按距离排在后面）
        val remote = fetch(q, 0.0, 0.0, style, PAGE_LIMIT)
            .filter { it.text !in local }
        groupByCity(local.values.toList() + remote)
    }

    /**
     * 「当前位置附近」推荐（v0.6.56，用户需求：打开弹窗先列附近的东西，不是历史）。
     *
     * 做法：反查当前坐标拿到城市/区名，再用这些名字做一次带坐标偏置的搜索；
     * 都没有时退化为纯反查结果（当前地址本身）。结果按距离排序。
     */
    suspend fun nearby(
        near: Pair<Double, Double>,
        style: com.engcamera.data.WatermarkStyle,
    ): List<Result> = withContext(Dispatchers.IO) {
        val (myLat, myLon) = near
        if (myLat == 0.0 && myLon == 0.0) return@withContext emptyList()

        // 1) 反查当前地址 → 拿城市/区做关键词
        val reverse = reverseParts(myLat, myLon)
        val keys = listOfNotNull(
            reverse?.city?.takeIf { it.isNotBlank() },
            reverse?.district?.takeIf { it.isNotBlank() },
            reverse?.place?.takeIf { it.isNotBlank() },
        ).distinct().take(2)

        val out = mutableListOf<Result>()
        for (k in keys) {
            out += fetch(k, myLat, myLon, style)
                .filter { it.distanceMeters in 0.0..NEAR_RADIUS_M }
        }
        // 2) 关键词都搜不到：直接把当前地址作为一条可点结果
        if (out.isEmpty() && reverse != null) {
            val text = com.engcamera.data.assembleAddress(
                parts = reverse,
                order = style.addressOrder,
                hidden = style.addressHidden,
                showCoords = style.showLatLng,
                dotSep = style.addressDotSep,
            )
            if (text.isNotBlank()) {
                out += Result(text, reverse.city, myLat, myLon, 0.0, reverse)
            }
        }
        groupByCity(out.distinctBy { it.text }.sortedBy { it.distanceMeters })
    }

    // ---------------- 内部 ----------------

    /** 一次 Photon 请求；lat/lon 非 0 时作为坐标偏置（影响排序，不限制范围） */
    private fun fetch(
        q: String,
        biasLat: Double,
        biasLon: Double,
        style: com.engcamera.data.WatermarkStyle,
        limit: Int = 40,
    ): List<Result> {
        val encoded = java.net.URLEncoder.encode(q, "UTF-8")
        val bias = if (biasLat != 0.0 || biasLon != 0.0) {
            "&lat=$biasLat&lon=$biasLon"
        } else {
            ""
        }
        val url = java.net.URL(
            "https://photon.komoot.io/api/?q=$encoded&limit=$limit&lang=default$bias",
        )
        val body = runCatching {
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "engCamera/1.0")
            conn.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyList()

        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return emptyList()
        val feats = root["features"] as? JsonArray ?: return emptyList()

        val out = mutableListOf<Result>()
        for (f in feats) {
            val fo = f as? JsonObject ?: continue
            val props = fo["properties"] as? JsonObject ?: continue
            fun s(k: String): String =
                (props[k] as? JsonPrimitive)?.content?.trim()
                    ?.takeIf { it.isNotBlank() && it != "null" }.orEmpty()

            val name = s("name").ifBlank { s("street") }
            if (name.isBlank()) continue

            // 坐标：GeoJSON geometry.coordinates = [lon, lat]
            val coords = (fo["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray
            val lon = (coords?.getOrNull(0) as? JsonPrimitive)?.content?.toDoubleOrNull()
            val lat = (coords?.getOrNull(1) as? JsonPrimitive)?.content?.toDoubleOrNull()
            if (lon == null || lat == null) continue

            // 结构化地址（v0.6.56）：必须走 assembleAddress 按用户开关拼装——
            // 否则没勾国家也会冒出国家（用户 2026-12-05 明确指出）
            val parts = com.engcamera.data.AddressParts(
                country = s("country"),
                province = s("state"),
                city = s("city"),
                district = s("district").ifBlank { s("county") }.ifBlank { s("locality") },
                street = s("street"),
                place = s("name"),
                postcode = s("postcode"),
                lat = lat,
                lng = lon,
            )
            val text = com.engcamera.data.assembleAddress(
                parts = parts,
                order = style.addressOrder,
                hidden = style.addressHidden,
                showCoords = style.showLatLng,
                dotSep = style.addressDotSep,
            )
            if (text.isBlank()) continue

            val dist = if (biasLat != 0.0 || biasLon != 0.0) {
                val r = FloatArray(1)
                Location.distanceBetween(biasLat, biasLon, lat, lon, r)
                r[0].toDouble()
            } else {
                -1.0
            }
            out += Result(text, parts.city, lat, lon, dist, parts)
        }
        return out
    }

    /** 反查当前坐标（Photon reverse）→ 结构化地址，供推荐关键词与兜底文案 */
    private fun reverseParts(lat: Double, lon: Double): com.engcamera.data.AddressParts? {
        val url = runCatching {
            java.net.URL(
                "https://photon.komoot.io/reverse?lat=$lat&lon=$lon&lang=default",
            )
        }.getOrNull() ?: return null
        val body = runCatching {
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull() ?: return null
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return null
        val feats = root["features"] as? JsonArray ?: return null
        val props = (feats.firstOrNull() as? JsonObject)?.get("properties") as? JsonObject
            ?: return null
        fun s(k: String): String =
            (props[k] as? JsonPrimitive)?.content?.trim()
                ?.takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        val parts = com.engcamera.data.AddressParts(
            country = s("country"),
            province = s("state"),
            city = s("city"),
            district = s("district").ifBlank { s("county") }.ifBlank { s("locality") },
            street = s("street"),
            place = s("name"),
            postcode = s("postcode"),
            lat = lat,
            lng = lon,
        )
        return parts.takeIf { it.hasStructured() }
    }

    /**
     * 分组：按城市聚，组按组内最近距离排，组内也按距离排。
     * 无距离的（-1）排在后面。
     */
    private fun groupByCity(list: List<Result>): List<Result> {
        fun key(r: Result) = if (r.distanceMeters < 0) Double.MAX_VALUE else r.distanceMeters
        val groups = list.distinctBy { it.text }.groupBy { it.city }
        return groups.entries
            .sortedWith(
                compareBy(
                    { e -> if (e.key.isBlank()) 1 else 0 },
                    { e -> e.value.minOf { key(it) } },
                ),
            )
            .flatMap { (_, v) -> v.sortedBy { key(it) } }
    }
}
