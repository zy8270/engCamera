package com.engcamera.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer

@Serializable
data class NavigationQrStyle(
    /** 包含四周留白的码宽，占基准边的百分比。长图放大基准，避免分享缩图后丢失细节。 */
    val sizePercent: Int = 19,
    @SerialName("panelOpacityPercent") val opacityPercent: Int = 50,
    val color: Long = 0xFF000000L,
    /** 可选的码下说明，不写入导航链接。 */
    @SerialName("captionText") val caption: String = "扫码导航",
) {
    companion object {
        // 限制最小尺寸、透明程度和前景亮度，降低压缩、复杂背景导致的识别失败。
        const val MIN_SIZE = 17
        const val MAX_SIZE = 36
        const val MIN_OPACITY = 30
        const val MAX_CAPTION = 12
        val COLORS = listOf(
            0xFF000000L, 0xFF344054L, 0xFF154F99L, 0xFF006368L,
            0xFF16623AL, 0xFF59388AL, 0xFF9A2334L, 0xFF6D432CL,
        )
        private const val FULL_CONTRAST_FROM = 50
        private fun alpha(percent: Int) = (percent * 255 + 50) / 100
    }

    // 白底默认 50%，黑色码点和文字为 75%。非黑色墨迹亮度较高，保留额外对比度。
    internal val panelAlpha: Int get() = alpha(opacityPercent)
    internal val inkAlpha: Int get() {
        // 将原有 70%~100% 档的对比度补偿延伸至 50%，减轻照片压缩造成的漏扫。
        val panel = opacityPercent.coerceAtLeast(FULL_CONTRAST_FROM)
        val ink = if (color == COLORS.first()) alpha((100 + panel + 1) / 2)
            else 255 - (255 - alpha(panel)) / 10
        if (opacityPercent >= FULL_CONTRAST_FROM) return ink

        // 30%~50% 线性过渡，最低档的白底、码点与文字都达到真实的 30%。
        val low = alpha(MIN_OPACITY)
        val range = FULL_CONTRAST_FROM - MIN_OPACITY
        return low + ((ink - low) * (opacityPercent - MIN_OPACITY) + range / 2) / range
    }
    internal val panelArgb: Int get() = (panelAlpha shl 24) or 0xffffff
    internal val inkArgb: Int get() = (inkAlpha shl 24) or (color.toInt() and 0xffffff)

    /** 模板导入与本地保存使用同一套限制，截断时不拆开增补字符。 */
    fun normalized(): NavigationQrStyle {
        val line = caption.trim().filterNot { it.isISOControl() || it == '\u2028' || it == '\u2029' }
        val text = if (line.codePointCount(0, line.length) <= MAX_CAPTION) line
            else line.substring(0, line.offsetByCodePoints(0, MAX_CAPTION))
        if (text == caption && sizePercent in MIN_SIZE..MAX_SIZE &&
            opacityPercent in MIN_OPACITY..100 && color in COLORS
        ) return this
        return copy(
            sizePercent = sizePercent.coerceIn(MIN_SIZE, MAX_SIZE),
            opacityPercent = opacityPercent.coerceIn(MIN_OPACITY, 100),
            color = color.takeIf { it in COLORS } ?: COLORS.first(),
            caption = text,
        )
    }
}

/** 356 的默认实底随旧版样式升级。保留手调的半透明值，后续显式选择 100% 也能往返保存。 */
internal object StoredNavigationQrStyle : JsonTransformingSerializer<NavigationQrStyle>(NavigationQrStyle.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        val source = element as? JsonObject ?: return element
        if ("opacityPercent" !in source && "caption" !in source) return source
        val fields = source.toMutableMap()
        val old = fields.remove("opacityPercent")
        if (old != null && "panelOpacityPercent" !in fields && old != JsonPrimitive(100)) fields["panelOpacityPercent"] = old
        // 旧版空文案升级为默认文字。新版主动清空时会保存 captionText=""，下次不会再补字。
        val previous = fields.remove("caption") as? JsonPrimitive
        if (previous != null && previous.isString && previous.content.isNotBlank() && "captionText" !in fields) {
            fields["captionText"] = previous
        }
        return JsonObject(fields)
    }
}

internal fun defaultNavigationField() = WatermarkField(
    id = "f_nav_qr",
    type = FieldType.NAV_QR,
    label = "导航二维码",
    value = "",
    enabled = false,
    deletable = false,
)

/**
 * 旧工程、导入模板和手动排序共用。二维码是一层独立的画面元素，紧跟位置，
 * 不改变其余字段的相对顺序。没有位置占位符的 HTML 模板仍可在列表末尾使用。
 */
internal fun WatermarkState.withNavigationField(): WatermarkState {
    val index = fields.indexOfFirst { it.type == FieldType.NAV_QR }
    val location = fields.indexOfFirst { it.type == FieldType.LOCATION }
    val old = fields.getOrNull(index)
    val style = old?.navStyle?.normalized()
    if (old != null && style == old.navStyle && !old.deletable && !old.isTitle && old.navPosition in 0..8 &&
        index == (if (location >= 0) location + 1 else fields.lastIndex) &&
        fields.indexOfLast { it.type == FieldType.NAV_QR } == index
    ) return this
    val nav = old?.copy(
        isTitle = false, deletable = false, navStyle = style ?: NavigationQrStyle(),
        navPosition = old.navPosition.takeIf { it in 0..8 } ?: 2,
    ) ?: defaultNavigationField()
    val next = fields.filterNot { it.type == FieldType.NAV_QR }.toMutableList()
    val at = next.indexOfFirst { it.type == FieldType.LOCATION }
    next.add(if (at >= 0) at + 1 else next.size, nav)
    return copy(fields = next)
}

/** 仅在导航码实际依赖实时定位时持续取点。位置文字开关不影响二维码。 */
internal fun WatermarkState.needsNavigationFix(): Boolean {
    if (fields.none { it.type == FieldType.NAV_QR && it.enabled }) return false
    val location = fields.firstOrNull { it.type == FieldType.LOCATION }
    return location?.customCoordinates == null && location?.pickedAddress == null && location?.value.isNullOrBlank()
}

/** 先选来源再校验，手填点无效时也不能泄露实际位置。选择坐标来源时不依赖文字显隐、顺序和格式。 */
internal fun navigationPoint(locationField: WatermarkField?, dynamic: DynamicValues): Pair<Double, Double>? {
    val custom = locationField?.customCoordinates
    val picked = locationField?.pickedAddress
    val point = when {
        custom != null -> custom.latitude to custom.longitude
        picked != null -> picked.lat to picked.lng
        !locationField?.value.isNullOrBlank() -> null // 手填地址绝不回落到手机所在位置
        else -> dynamic.navigationFix
    } ?: return null
    val (lat, lng) = point
    return point.takeIf { NavigationLinks.valid(lat, lng) }
}

internal fun navigationUrl(field: WatermarkField?, dynamic: DynamicValues, style: WatermarkStyle): String? {
    val (lat, lng) = navigationPoint(field, dynamic) ?: return null
    val decimals = if (field?.enabled == true && style.showLatLng) style.coordinates.decimalPlacesForQr else 6
    return NavigationLinks.url(lat, lng, decimals)
}

internal data class NavigationStamp(val url: String, val position: Int, val style: NavigationQrStyle)

internal fun WatermarkState.navigationStamp(dynamic: DynamicValues): NavigationStamp? {
    val qr = fields.firstOrNull { it.type == FieldType.NAV_QR && it.enabled } ?: return null
    val location = fields.firstOrNull { it.type == FieldType.LOCATION }
    val url = navigationUrl(location, dynamic, style) ?: return null
    return NavigationStamp(url, qr.navPosition, qr.navStyle.normalized())
}

/** 所有照片保存路径和预览使用同一判定。仅有码但缺坐标时不额外输出一张相同的图。 */
internal fun WatermarkState.hasVisibleFields(stamp: NavigationStamp?): Boolean =
    stamp != null || fields.any {
        it.enabled && it.type != FieldType.NAV_QR && (it.type != FieldType.IMAGE || it.imageFile.isNotBlank())
    }
