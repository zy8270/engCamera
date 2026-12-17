package com.engcamera.editor

import com.engcamera.data.WatermarkCoordinates
import java.math.BigDecimal

/** 输入期间保留负号、末尾的小数点和空值。只把完整的一对数值提交给位置字段。 */
internal data class CoordinateInput(val latitude: String, val longitude: String) {
    private val lat = parse(latitude, 90)
    private val lng = parse(longitude, 180)
    val latitudeError get() = lat == null
    val longitudeError get() = lng == null
    val point = if (lat != null && lng != null) WatermarkCoordinates(lat, lng) else null

    companion object {
        fun from(point: WatermarkCoordinates?) = CoordinateInput(
            point?.latitude.plainDecimal(), point?.longitude.plainDecimal(),
        )

        private fun Double?.plainDecimal() = this?.takeIf { it.isFinite() }
            ?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }.orEmpty()

        private val decimal = Regex("""[+-]?(?:[0-9]+(?:\.[0-9]+)?|\.[0-9]+)""")

        private fun parse(text: String, limit: Int): Double? {
            val number = text.trim().replace('−', '-').replace('－', '-')
                .replace(',', '.').replace('，', '.').replace('．', '.')
            if (!decimal.matches(number)) return null
            val value = number.toBigDecimalOrNull() ?: return null
            return value.takeIf { it.abs() <= BigDecimal(limit) }?.toDouble()
        }
    }
}

/** 部分手机的小数键盘不提供负号。 */
internal fun String.flipCoordinateSign(): String {
    val number = trim()
    return when (number.firstOrNull()) {
        '-', '−', '－' -> number.drop(1)
        else -> "-" + number.removePrefix("+")
    }
}
