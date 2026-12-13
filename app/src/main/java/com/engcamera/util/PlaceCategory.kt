package com.engcamera.util

/**
 * 类别查询使用 OSM 主标签。只认完整的类别词，输入「天河区便利店」或
 * 「美宜佳便利店」仍按地点名查，避免把限定词和品牌抹掉。
 */
internal enum class PlaceCategory(
    val label: String,
    val tags: List<String>,
    vararg val aliases: String,
) {
    CONVENIENCE("便利店", listOf("shop.convenience"), "便利商店", "小卖部", "士多店", "便利店铺", "convenience store"),
    SUPERMARKET("超市", listOf("shop.supermarket"), "超级市场", "大型超市", "supermarket"),
    PHARMACY("药店", listOf("amenity.pharmacy"), "药房", "大药房", "pharmacy"),
    RESTAURANT("餐馆", listOf("amenity.restaurant", "amenity.fast_food"), "餐厅", "餐饮", "饭店", "restaurant"),
    PARKING("停车场", listOf("amenity.parking"), "停车", "parking"),
    FUEL("加油站", listOf("amenity.fuel"), "gas station", "petrol station"),
    BANK("银行", listOf("amenity.bank"), "bank"),
    HOTEL("酒店", listOf("tourism.hotel", "tourism.motel", "tourism.guest_house"), "宾馆", "旅馆", "hotel"),
    COFFEE("咖啡店", listOf("amenity.cafe"), "咖啡馆", "咖啡", "cafe", "coffee shop"),
    HOSPITAL("医院", listOf("amenity.hospital"), "hospital"),
    SCHOOL("学校", listOf("amenity.school", "amenity.college", "amenity.university"), "school"),
    MALL("商场", listOf("shop.mall"), "购物中心", "mall"),
    PARK("公园", listOf("leisure.park"), "park"),
    BUS("公交站", listOf("highway.bus_stop", "amenity.bus_station"), "公交车站", "巴士站", "bus stop"),
    TOILETS("卫生间", listOf("amenity.toilets"), "厕所", "公厕", "洗手间", "toilets");

    // 同一个 include 参数的多个值为并集。重复 include 会要求同时匹配所有类别。
    val include = tags.joinToString(",") { "osm.$it" }

    companion object {
        private fun key(text: String) = text.lowercase().replace(" ", "")
        private val byKeyword = buildMap {
            for (category in PlaceCategory.entries) {
                put(key(category.label), category)
                for (alias in category.aliases) put(key(alias), category)
            }
        }

        fun fromQuery(query: String): PlaceCategory? {
            val normalized = key(PlaceSearch.normalizeQuery(query))
            return byKeyword[normalized.removePrefix("附近的").removePrefix("附近")
                .removePrefix("周边的").removePrefix("周边")]
        }
    }
}
