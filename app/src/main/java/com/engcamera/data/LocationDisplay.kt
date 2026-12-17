package com.engcamera.data

import com.engcamera.i18n.I18n
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToLong

/** 手填的十进制度。与定位缓存分开保存，用户明确输入的 (0, 0) 也是有效坐标。 */
@Serializable
data class WatermarkCoordinates(val latitude: Double, val longitude: Double)

/** 显示格式不改写原始坐标。导航链接始终用有符号十进制度，纬度、经度分开编码。 */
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

    // 十进制度与带方位共用显示精度。度分、度分秒的位数属于分或秒，不能套到十进制度上。
    internal val decimalPlacesForQr: Int get() = when (format) {
        CoordinateFormat.DECIMAL, CoordinateFormat.DIRECTION -> decimals
        CoordinateFormat.DM, CoordinateFormat.DMS -> 6
    }

    fun format(lat: Double, lng: Double): String? {
        if (!NavigationLinks.valid(lat, lng)) return null
        return formatValues(lat, lng)
    }

    internal fun format(point: WatermarkCoordinates): String? {
        // 导入的工程或模板可能含有越界值，不能把无效值送进取整或回退到另一处定位。
        if (point.latitude !in -90.0..90.0 || point.longitude !in -180.0..180.0) return null
        return formatValues(point.latitude, point.longitude)
    }

    private fun formatValues(lat: Double, lng: Double): String {
        val latitude = component(lat, if (lat < 0) 'S' else 'N')
        val longitude = component(lng, if (lng < 0) 'W' else 'E')
        return if (longitudeFirst) "$longitude, $latitude" else "$latitude, $longitude"
    }

    private fun component(value: Double, direction: Char): String {
        val n = decimals
        val factor = when (format) {
            CoordinateFormat.DECIMAL -> return signedDegrees(value, n)
            CoordinateFormat.DIRECTION -> return signedDegrees(abs(value), n) + "°" + direction
            CoordinateFormat.DM -> 60L
            CoordinateFormat.DMS -> 3600L
        }
        val scale = POWERS[n]
        // 先对整个角度取整再拆分，59.999… 自动向分、度进位，避免显示 60 秒。
        val ticks = (abs(value) * factor * scale).roundToLong()
        val units = ticks / scale
        val fraction = if (n == 0) "" else "." + (ticks % scale).toString().padStart(n, '0')
        val degrees = units / factor
        val minute = ((units / (factor / 60)) % 60).toString().padStart(2, '0')
        return if (format == CoordinateFormat.DM) "$degrees°$minute$fraction′$direction"
            else "$degrees°$minute′${(units % 60).toString().padStart(2, '0')}$fraction″$direction"
    }

    companion object {
        // 直接复用水印的取整、进位及负零规则，不能从已经交换顺序的显示文本反推坐标。
        internal fun signedDegrees(value: Double, decimals: Int): String {
            val n = decimals.coerceIn(4, 6)
            val scale = POWERS[n]
            val ticks = (abs(value) * scale).roundToLong()
            val sign = if (value < 0 && ticks > 0) "-" else ""
            return sign + (ticks / scale) + "." + (ticks % scale).toString().padStart(n, '0')
        }

        internal fun roundsToZero(value: Double, decimals: Int) =
            (abs(value) * POWERS[decimals.coerceIn(4, 6)]).roundToLong() == 0L

        private val POWERS = longArrayOf(1, 10, 100, 1000, 10000, 100000, 1000000)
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
    // 反查地址可以缓存，坐标行必须优先使用与导航码同一帧的定位（相册为原图 EXIF）。
    val fix = navigationFix?.takeIf { NavigationLinks.valid(it.first, it.second) }
    val p = addressParts
    if (p.hasStructured() || p.hasCoords() || p.rawLine.isNotBlank()) {
        val source = p.locationSource(style.addressOrder, style.addressHidden, style.addressDotSep)
        return if (fix == null) source else source.copy(point = fix)
    }
    val legacy = splitLocation(location)
    val point = fix ?: legacy.point
    val text = when {
        point != null && location in listOf("", "未获取定位", "定位中…") -> ""
        location.isBlank() -> I18n.t("未获取定位")
        else -> legacy.address
    }
    return LocationSourceText(text, point)
}

// 选中的地点与手动地址是独立来源，缺少坐标时绝不借用手机或上一张照片的定位。
private fun WatermarkField.source(dynamic: DynamicValues, style: WatermarkStyle): LocationSourceText =
    when {
        pickedAddress != null -> pickedAddress.locationSource(style.addressOrder, style.addressHidden, style.addressDotSep)
        value.isNotBlank() -> splitLocation(value)
        else -> dynamic.automaticLocation(style)
    }

/** 开始手填时复制一次原始坐标，避免从舍入后或交换顺序后的水印反向解析。 */
internal fun WatermarkField.sourceCoordinates(dynamic: DynamicValues, style: WatermarkStyle): WatermarkCoordinates? =
    source(dynamic, style).point?.let { (lat, lng) -> WatermarkCoordinates(lat, lng) }

internal fun WatermarkField.locationLines(dynamic: DynamicValues, style: WatermarkStyle): LocationLines {
    val source = source(dynamic, style)
    val custom = customCoordinates
    if (!style.showLatLng || custom == null) return source.display(style.showLatLng, style.coordinates)
    val coordinates = style.coordinates.format(custom)
    val placeholder = pickedAddress == null && value.isBlank() &&
        (source.address == I18n.t("未获取定位") || source.address == "未获取定位" || source.address == "定位中…")
    return LocationLines(
        if (placeholder && coordinates != null) "" else localizeDynamicPlaceholder(source.address),
        coordinates,
    )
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
