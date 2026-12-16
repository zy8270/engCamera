package com.engcamera.data

import com.engcamera.i18n.I18n
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToLong

/** 仅影响水印文字。地址、原始经纬度、照片快照和导航链接都保留原始精度和顺序。 */
@Serializable
enum class CoordinateFormat(val label: String, val minDecimals: Int) {
    DECIMAL("十进制度", 4),
    DIRECTION("带方位", 4),
    DM("度分", 2),
    DMS("度分秒", 0),
}

@Serializable
data class CoordinateStyle(
    val format: CoordinateFormat = CoordinateFormat.DECIMAL,
    val longitudeFirst: Boolean = false,
    /** 同一档保留相近的地面精度。度、分、秒分别用 4–6、2–4、0–2 位小数。 */
    val precision: Int = 2,
) {
    val decimals: Int get() = format.minDecimals + precision.coerceIn(0, 2)

    fun format(lat: Double, lng: Double): String? {
        if (!NavigationLinks.valid(lat, lng)) return null
        val latitude = component(lat, if (lat < 0) 'S' else 'N')
        val longitude = component(lng, if (lng < 0) 'W' else 'E')
        return if (longitudeFirst) "$longitude, $latitude" else "$latitude, $longitude"
    }

    private fun component(value: Double, direction: Char): String {
        val n = decimals
        val factor = when (format) {
            CoordinateFormat.DM -> 60L
            CoordinateFormat.DMS -> 3600L
            else -> 1L
        }
        val scale = POWERS[n]
        // 先对整个角度取整再拆分，59.999… 自动向分、度进位，避免显示 60 秒。
        val ticks = (abs(value) * factor * scale).roundToLong()
        val units = ticks / scale
        val fraction = if (n == 0) "" else "." + (ticks % scale).toString().padStart(n, '0')
        val degrees = units / factor
        val minute = ((units / (factor / 60).coerceAtLeast(1)) % 60).toString().padStart(2, '0')
        return when (format) {
            CoordinateFormat.DECIMAL -> (if (value < 0 && ticks > 0) "-" else "") + degrees + fraction
            CoordinateFormat.DIRECTION -> "$degrees$fraction°$direction"
            CoordinateFormat.DM -> "$degrees°$minute$fraction′$direction"
            CoordinateFormat.DMS -> "$degrees°$minute′${(units % 60).toString().padStart(2, '0')}$fraction″$direction"
        }
    }

    private companion object {
        val POWERS = longArrayOf(1, 10, 100, 1000, 10000, 100000, 1000000)
    }
}

/** 没有设置过格式的旧工程保留各自的数字或方位风格。 */
internal val WatermarkStyle.coordinates: CoordinateStyle
    get() = coordinateStyle ?: when (layout) {
        "TODAY_CLOCK2", "MARK_CARD_LIGHT" -> CoordinateStyle(CoordinateFormat.DIRECTION)
        else -> CoordinateStyle()
    }

internal data class LocationLines(val address: String, val coordinates: String? = null) {
    val text: String get() = when {
        coordinates == null -> address
        address.isBlank() -> coordinates
        else -> "$address\n$coordinates"
    }
}

private data class LocationSourceText(
    val address: String,
    val point: Pair<Double, Double>? = null,
)

// 旧版定位缓存与手填内容都有可能带坐标。仅认行尾的完整数对，不能吞掉楼号、门牌或普通括号。
private const val NUMBER = """([+-]?\d{1,3}(?:\.\d+)?)"""
private const val PAIR = """$NUMBER[ \t]*[,，][ \t]*$NUMBER"""
private val bracketed = Regex("""[（(][ \t]*$PAIR[ \t]*[)）][ \t]*$""")
private val bare = Regex("""(?:^|\s+)(?:经纬度[：:]\s*)?$PAIR[ \t]*$""")

private fun splitLocation(text: String): LocationSourceText {
    val raw = text.trimEnd()
    val enclosed = bracketed.find(raw)
    val m = enclosed ?: bare.find(raw) ?: return LocationSourceText(raw)
    val a = m.groupValues[1]
    val b = m.groupValues[2]
    if (enclosed == null && m.range.first != 0 && ('.' !in a || '.' !in b)) return LocationSourceText(raw)
    val lat = a.toDoubleOrNull() ?: return LocationSourceText(raw)
    val lng = b.toDoubleOrNull() ?: return LocationSourceText(raw)
    if (!NavigationLinks.valid(lat, lng)) return LocationSourceText(raw)
    return LocationSourceText(raw.take(m.range.first).trimEnd(), lat to lng)
}

internal fun addressWithoutCoordinates(text: String): String = splitLocation(text).address

private fun AddressParts.locationSource(order: String, hidden: String, dotSep: Boolean): LocationSourceText {
    val base = if (hasStructured()) {
        LocationSourceText(addressLevels(this, order, hidden, dotSep))
    } else splitLocation(rawLine)
    return if (NavigationLinks.valid(lat, lng)) base.copy(point = lat to lng) else base
}

private fun LocationSourceText.display(show: Boolean, style: CoordinateStyle) = LocationLines(
    localizeDynamicPlaceholder(address),
    if (show) point?.let { (lat, lng) -> style.format(lat, lng) } else null,
)

/** 搜索、历史和定位提示沿用这个入口，坐标固定在全部地址层级（包括邮编）之后。 */
fun assembleAddress(
    parts: AddressParts,
    order: String,
    hidden: String,
    showCoords: Boolean = false,
    dotSep: Boolean = false,
): String = parts.locationSource(order, hidden, dotSep).display(showCoords, CoordinateStyle()).text

private fun DynamicValues.automaticLocation(style: WatermarkStyle): LocationSourceText {
    val p = addressParts
    if (p.hasStructured() || p.hasCoords() || p.rawLine.isNotBlank()) {
        return p.locationSource(style.addressOrder, style.addressHidden, style.addressDotSep)
    }
    val legacy = splitLocation(location)
    val point = legacy.point ?: navigationFix?.takeIf { NavigationLinks.valid(it.first, it.second) }
    val text = when {
        point != null && location in listOf("", "未获取定位", "定位中…") -> ""
        location.isBlank() -> I18n.t("未获取定位")
        else -> legacy.address
    }
    return LocationSourceText(text, point)
}

internal fun WatermarkField.locationLines(dynamic: DynamicValues, style: WatermarkStyle): LocationLines {
    // 选中的地点与手动地址是独立来源，缺少坐标时绝不借用手机或上一张照片的定位。
    val source = when {
        pickedAddress != null -> pickedAddress.locationSource(style.addressOrder, style.addressHidden, style.addressDotSep)
        value.isNotBlank() -> splitLocation(value)
        else -> dynamic.automaticLocation(style)
    }
    return source.display(style.showLatLng, style.coordinates)
}

internal fun WatermarkField.locationText(
    dynamic: DynamicValues, style: WatermarkStyle, suppressCoords: Boolean = false,
): String = locationLines(dynamic, style).let { if (suppressCoords) it.address else it.text }

/** 拼图标题等不依赖单个字段的调用方。旧数据无结构化地址时由调用方决定兜底。 */
fun assembledLocation(
    dynamic: DynamicValues, style: WatermarkStyle, suppressCoords: Boolean = false,
): String? {
    val parts = dynamic.addressParts
    if (!parts.hasStructured() && !parts.hasCoords() && parts.rawLine.isBlank()) return null
    return dynamic.automaticLocation(style).display(style.showLatLng && !suppressCoords, style.coordinates).text
}
