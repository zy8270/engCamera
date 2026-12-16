package com.engcamera.data

import kotlinx.serialization.Serializable

/**
 * 结构化地址（v0.6.21，Issue #3 用户需求 2026-11-12）。
 *
 * 此前位置文本是"拼完即弃"的一整串：系统 Geocoder 的 `getAddressLine(0)` 原样返回，
 * 于是巴西地址自带「邮政编码: 69100-000」、`Unnamed Road` 被译成「未命名的道路」，
 * 用户既关不掉邮编也控制不了任何层级。现在把各级拆开保存，由 [assembleAddress]
 * 按用户的顺序/开关重新拼装。
 *
 * 所有字段为空串时表示"没有结构化地址"（此时回退 [rawLine]）。
 */
@Serializable
data class AddressParts(
    /** 国家（如「巴西」「中国」） */
    val country: String = "",
    /** 省/州（Address.adminArea，巴西场景=Amazonas） */
    val province: String = "",
    /** 市（Address.locality） */
    val city: String = "",
    /** 区/街道（subLocality，缺则 subAdminArea） */
    val district: String = "",
    /** 路（thoroughfare） */
    val street: String = "",
    /** 地点/小区（featureName 或 premises） */
    val place: String = "",
    /** 邮政编码 */
    val postcode: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    /** 结构化字段太稀疏时的整行兜底（系统 Geocoder 原文，可能含邮编等杂质） */
    val rawLine: String = "",
) {

    /** 除 rawLine / 经纬度外，是否有任何可显示的层级 */
    fun hasStructured(): Boolean = listOf(
        country, province, city, district, street, place, postcode,
    ).any { it.isNotBlank() }

    /** 是否有有效坐标（0,0 视为无——几内亚湾海面不会有人拍工程照） */
    fun hasCoords(): Boolean = lat != 0.0 || lng != 0.0

    companion object {
        /** 层级 key（拼装顺序用逗号分隔串持久化，避免多一层嵌套结构） */
        const val KEY_COUNTRY = "country"
        const val KEY_PROVINCE = "province"
        const val KEY_CITY = "city"
        const val KEY_DISTRICT = "district"
        const val KEY_STREET = "street"
        const val KEY_PLACE = "place"
        const val KEY_COORDS = "coords"
        const val KEY_POSTCODE = "postcode"

        /** 全部层级（编辑器按此渲染列表，顺序以 style.addressOrder 为准） */
        val ALL_KEYS = listOf(
            KEY_COUNTRY, KEY_PROVINCE, KEY_CITY, KEY_DISTRICT,
            KEY_STREET, KEY_PLACE, KEY_COORDS, KEY_POSTCODE,
        )

        /**
         * 默认顺序（v0.6.34 用户拍板 2026-11-16）：**国家排最前**，保留旧坐标键用于兼容，显示时坐标始终独立成行。
         * 国家默认隐藏（见 [DEFAULT_HIDDEN]），所以默认输出仍与历史一致；
         * 但用户打开「国家」开关时它会出现在最前面。
         */
        const val DEFAULT_ORDER = "country,province,city,district,street,place,coords,postcode"

        /**
         * 默认隐藏 = 国家 + 邮编。
         * 这两项正是历史输出里从不出现的（结构化拼接刻意不读 countryName/postalCode），
         * 所以默认状态下地址文本与升级前**完全一致**，不会有用户觉得被改了。
         */
        const val DEFAULT_HIDDEN = "country,postcode"

        /** v0.6.33 及更早的默认顺序（国家在倒数第二位）：迁移用，见 WatermarkRepository */
        const val LEGACY_DEFAULT_ORDER = "province,city,district,street,place,coords,country,postcode"
    }
}

/** 层级的本地化标签（编辑器列表与拼装时前缀用） */
fun addressKeyLabel(key: String): String = when (key) {
    AddressParts.KEY_COUNTRY -> com.engcamera.i18n.I18n.t("国家")
    AddressParts.KEY_PROVINCE -> com.engcamera.i18n.I18n.t("省·州")
    AddressParts.KEY_CITY -> com.engcamera.i18n.I18n.t("市")
    AddressParts.KEY_DISTRICT -> com.engcamera.i18n.I18n.t("区·街道")
    AddressParts.KEY_STREET -> com.engcamera.i18n.I18n.t("路")
    AddressParts.KEY_PLACE -> com.engcamera.i18n.I18n.t("地点·小区")
    AddressParts.KEY_COORDS -> com.engcamera.i18n.I18n.t("经纬度")
    AddressParts.KEY_POSTCODE -> com.engcamera.i18n.I18n.t("邮编")
    else -> key
}

/** 逗号分隔串 → key 列表（过滤未知项，保持持久化数据向前兼容） */
fun parseAddressKeys(csv: String): List<String> =
    csv.split(',').map { it.trim() }.filter { it in AddressParts.ALL_KEYS }.distinct()

/** 只有实际的地址层级参与排序。旧数据的 coords 键仍可识别，但不参与分隔和折行。 */
internal fun addressLevels(parts: AddressParts, order: String, hidden: String, dotSep: Boolean): String {
    val hiddenKeys = parseAddressKeys(hidden).toSet()
    // order 里缺失的层级补在末尾，避免新增层级在老数据里永远不显示
    val ordered = (parseAddressKeys(order) + AddressParts.ALL_KEYS)
        .distinct()

    val pairs = mutableListOf<Pair<String, String>>()
    for (key in ordered) {
        if (key in hiddenKeys) continue
        val text = when (key) {
            AddressParts.KEY_COUNTRY -> parts.country
            AddressParts.KEY_PROVINCE -> parts.province
            AddressParts.KEY_CITY -> parts.city
            AddressParts.KEY_DISTRICT -> parts.district
            AddressParts.KEY_STREET -> parts.street
            AddressParts.KEY_PLACE -> parts.place
            AddressParts.KEY_POSTCODE -> parts.postcode
            else -> ""
        }.trim()
        if (text.isNotEmpty() && text != "null") pairs += key to text
    }

    // 分隔符：全 CJK 沿用无分隔（历史中文地址「广东省广州市天河区…」的观感）；
    // 只要混入非 CJK 就用 ", "，否则「AmazonasItacoatiara」会粘成一坨。
    // v0.6.62：dotSep 开启时全 CJK 改用「 · 」，并把市+区合并成一个地名组。
    val allCjk = pairs.all { it.second.isMostlyCjk() }
    val useDots = dotSep && allCjk
    val joiner = when {
        useDots -> " · "
        allCjk -> ""
        else -> ", "
    }
    val tokens = mutableListOf<String>()
    var i = 0
    while (i < pairs.size) {
        if (useDots && pairs[i].first == AddressParts.KEY_CITY &&
            i + 1 < pairs.size && pairs[i + 1].first == AddressParts.KEY_DISTRICT
        ) {
            // 市+区=一个地名组：「海口市龙华区」，与参考图一致
            tokens += pairs[i].second + pairs[i + 1].second
            i += 2
        } else {
            tokens += pairs[i].second
            i += 1
        }
    }
    return tokens.joinToString(joiner)
}

/** 该串是否以中日韩字符为主（决定拼装分隔符） */
private fun String.isMostlyCjk(): Boolean {
    if (isEmpty()) return true
    val cjk = count { c ->
        c.code in 0x4E00..0x9FFF || c.code in 0x3400..0x4DBF ||
            c.code in 0x3040..0x30FF || c.code in 0xAC00..0xD7AF
    }
    return cjk * 2 >= length
}
