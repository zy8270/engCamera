package com.engcamera.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.engcamera.data.TemplateOptionDef
import com.engcamera.data.WatermarkStyle
import com.engcamera.data.WatermarkTemplate
import com.engcamera.i18n.I18n
import com.engcamera.ui.DotSlider
import com.engcamera.ui.ValueSliderRow
import com.engcamera.ui.Disclosure
import com.engcamera.ui.disclosureArrow
import kotlin.math.roundToInt

/** 统一预设色板：黑 白 蓝 黄 绿 红（点选：背景 50% 半透明/文字不透明）；首格为模板原始颜色重置；彩虹圆圈自由取色 */
private val PRESET_COLORS = listOf(
    0xFF000000L, 0xFFFFFFFFL, 0xFF1D4E89L, 0xFFFFB300L, 0xFF43A047L, 0xFFE53935L,
)

private val RAINBOW = listOf(
    0xFFFF5252L, 0xFFFFD740L, 0xFF69F0AEL, 0xFF40C4FFL, 0xFF7C4DFFL, 0xFFFF4081L, 0xFFFF5252L,
)

private fun styleColor(key: String, style: WatermarkStyle): Long = when (key) {
    "photoFooterColor" -> style.photoFooterColor
    "accentColor" -> style.accentColor
    "titleBgColor" -> style.titleBgColor
    "titleTextColor" -> style.titleTextColor
    "bodyBgColor" -> style.bodyBgColor
    "bodyTextColor" -> style.bodyTextColor
    "borderColor" -> style.borderColor
    "recDotColor" -> style.recDotColor
    "gradientColor" -> style.gradientColor
    "softShadowColor" -> style.softShadowColor
    else -> 0xFF000000L
}

/** 不再按模板堆叠整页色板。只生成当前模板确实有的页签，导入的空选项模板也能调整位置。 */
@Composable
fun TemplateOptionsCard(
    template: WatermarkTemplate,
    style: WatermarkStyle,
    anchorX: Float,
    anchorY: Float,
    onAnchor: (Float, Float) -> Unit,
    onColor: (String, Long) -> Unit,
    onScalar: (String, Float) -> Unit,
    onSwitch: (String, Boolean) -> Unit,
    photoFooter: Boolean = false,
    onPhotoFooter: () -> Unit = {},
) {
    var expanded by rememberSaveable(template.id) { mutableStateOf(false) }
    val (colors, adjustments) = remember(template.options, photoFooter) {
        buildList {
            if (photoFooter) add(TemplateOptionDef("photoFooterColor", "不遮挡背景色", "color"))
            template.options.filterNotTo(this) {
                it.key == "logoSize" || it.key == "overallOpacity" || it.key == "photoFooterColor"
            }
        }.partition { it.kind == "color" }
    }
    val tabs = buildList {
        add("水印位置")
        if (colors.isNotEmpty()) add("配色")
        if (adjustments.isNotEmpty()) add("样式")
    }
    var chosenTab by rememberSaveable(template.id) { mutableStateOf(tabs.first()) }
    val tab = chosenTab.takeIf { it in tabs } ?: tabs.first()
    val index = (anchorY * 2).roundToInt().coerceIn(0, 2) * 3 + (anchorX * 2).roundToInt().coerceIn(0, 2)
    val label = if (photoFooter) I18n.t("照片下方") else navPositionLabel(index)
    val palette = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp), color = palette.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = !expanded }.heightIn(min = 50.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.Tune, null, Modifier.size(20.dp), tint = palette.primary)
                Text(I18n.t("模板选项"), style = MaterialTheme.typography.titleSmall)
                Text(
                    I18n.t(template.name), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text("$label · ${style.overallOpacity}%", color = palette.primary,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(
                    Icons.Default.ExpandMore,
                    I18n.t(if (expanded) "收起 {t}" else "展开 {t}").replace("{t}", I18n.t("模板选项")),
                    Modifier.size(20.dp).disclosureArrow(expanded), tint = palette.onSurfaceVariant,
                )
            }
            Disclosure(expanded) {
                Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (tabs.size > 1) {
                        Row(
                            Modifier.fillMaxWidth().selectableGroup()
                                .background(palette.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(horizontal = 3.dp),
                        ) {
                            tabs.forEach { name ->
                                val selected = name == tab
                                Box(
                                    Modifier.weight(1f).selectable(selected, role = Role.Tab) { chosenTab = name }
                                        .padding(vertical = 4.dp)
                                        .background(if (selected) palette.surfaceContainerLowest else Color.Transparent, RoundedCornerShape(9.dp))
                                        .heightIn(min = 36.dp).padding(horizontal = 3.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(I18n.t(name), color = if (selected) palette.primary else palette.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                    when (tab) {
                        "配色" -> TemplateColors(colors, template.style, style, onColor)
                        "样式" -> TemplateAdjustments(adjustments, style, onScalar, onSwitch)
                        else -> PositionOptions(
                            if (photoFooter) null else index, style.overallOpacity,
                            { onAnchor(it % 3 / 2f, it / 3 / 2f) },
                            onPhotoFooter, { onScalar("overallOpacity", it.toFloat()) },
                            style.watermarkScale, { onScalar("watermarkScale", it.toFloat()) },
                        )
                    }
                }
            }
        }
    }
}

// 箭头是照片的物理方向，不跟随系统的文字方向镜像。
private val positionIcons = listOf(
    Icons.Default.NorthWest, Icons.Default.North, Icons.Default.NorthEast,
    Icons.Default.West, Icons.Default.CenterFocusStrong, Icons.Default.East,
    Icons.Default.SouthWest, Icons.Default.South, Icons.Default.SouthEast,
)

/** 照片、二维码、图片字段共用实体方向和点击区域。空选中态表示自由位置或图外排版。 */
@Composable
internal fun PositionGrid(
    selected: Int?, onGrid: (Int) -> Unit, modifier: Modifier = Modifier,
    selectedIcon: (@Composable (String) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(modifier.selectableGroup().clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerLowest)) {
        repeat(3) { row ->
            if (row != 0) HorizontalDivider(color = colors.surfaceContainerHigh)
            Row(Modifier.height(48.dp)) {
                repeat(3) { col ->
                    if (col != 0) VerticalDivider(color = colors.surfaceContainerHigh)
                    val i = row * 3 + if (rtl) 2 - col else col
                    val active = selected == i
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .selectable(active, role = Role.RadioButton) { onGrid(i) }
                            .padding(3.dp).background(
                                if (active) colors.primary else Color.Transparent, RoundedCornerShape(9.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (active && selectedIcon != null) selectedIcon(navPositionLabel(i))
                        else Icon(positionIcons[i], navPositionLabel(i), Modifier.size(21.dp),
                            tint = if (active) colors.onPrimary else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PositionOptions(
    selected: Int?,
    opacity: Int,
    onGrid: (Int) -> Unit,
    onFooter: () -> Unit,
    onOpacity: (Int) -> Unit,
    scale: Int,
    onScale: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 284.dp || LocalDensity.current.fontScale > 1.4f
            if (stacked) {
                Column {
                    PositionGrid(selected, onGrid, Modifier.fillMaxWidth())
                    PositionSliders(opacity, onOpacity, scale, onScale, Modifier.fillMaxWidth())
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PositionGrid(selected, onGrid, Modifier.width(146.dp))
                    PositionSliders(opacity, onOpacity, scale, onScale, Modifier.weight(1f))
                }
            }
        }
        val outside = selected == null
        val shape = RoundedCornerShape(12.dp)
        Row(
            Modifier.fillMaxWidth().clip(shape)
                .background(if (outside) colors.primaryContainer else colors.surfaceContainerLowest)
                .then(if (outside) Modifier.border(1.dp, colors.primary, shape) else Modifier)
                .selectable(outside, role = Role.RadioButton, onClick = onFooter)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Default.VerticalAlignBottom, null, Modifier.size(22.dp), tint = colors.primary)
            Column(Modifier.weight(1f)) {
                Text(I18n.t("不遮挡水印"), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Text(I18n.t("原图下方放置全部水印，含二维码和角标"),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(if (outside) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                Modifier.size(21.dp), tint = if (outside) colors.primary else colors.outline)
        }
    }
}

@Composable
private fun PositionSliders(opacity: Int, onOpacity: (Int) -> Unit, scale: Int, onScale: (Int) -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PercentControl(I18n.t("不透明度"), opacity, onOpacity, 10f..100f, listOf(50, 75, 100))
        PercentControl(I18n.t("水印缩放"), scale, onScale, 50f..150f, listOf(50, 100, 150))
    }
}

@Composable
private fun PercentControl(label: String, value: Int, onChange: (Int) -> Unit,
                           range: ClosedFloatingPointRange<Float>, presets: List<Int>) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text("$value%", color = colors.primary, style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold)
        }
        DotSlider(
            value = value.toFloat().coerceIn(range),
            onValueChange = { if (it.roundToInt() != value) onChange(it.roundToInt()) },
            valueRange = range,
            modifier = Modifier.fillMaxWidth().height(26.dp).semantics { contentDescription = label; stateDescription = "$value%" },
        )
        Row(
            Modifier.fillMaxWidth().selectableGroup()
                .background(colors.surfaceContainerHigh, RoundedCornerShape(8.dp)).padding(2.dp),
        ) {
            presets.forEach { level ->
                Box(
                    Modifier.weight(1f).heightIn(min = 20.dp).clip(RoundedCornerShape(6.dp))
                        .background(if (level == value) colors.primary else Color.Transparent)
                        .selectable(value == level, role = Role.RadioButton) { onChange(level) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$level%", color = if (level == value) colors.onPrimary else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TemplateAdjustments(
    options: List<TemplateOptionDef>,
    style: WatermarkStyle,
    onScalar: (String, Float) -> Unit,
    onSwitch: (String, Boolean) -> Unit,
) {
    val groups = remember(options) {
        options.groupBy {
            when {
                it.key.startsWith("glass") -> "背景选项"
                it.key.startsWith("rec") -> "记录点"
                it.key.startsWith("softShadow") -> "背景阴影"
                it.key.startsWith("shadow") || it.key == "textShadow" -> "文字阴影"
                else -> ""
            }
        }
    }
    Column {
        groups[""].orEmpty().forEach { SliderOptionRow(it, style, onScalar) }
        groups.forEach { (name, entries) ->
            if (name.isNotBlank()) {
                val hasSwitch = entries.any { it.key == "recDot" }
                val sliders = entries.filterNot { it.kind == "switch" }
                var open by rememberSaveable(name) { mutableStateOf(false) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled = sliders.isNotEmpty()) { open = !open },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(I18n.t(name), style = MaterialTheme.typography.titleSmall)
                        if (sliders.isNotEmpty()) Icon(Icons.Default.ExpandMore, null, Modifier.size(20.dp).disclosureArrow(open))
                    }
                    if (hasSwitch) Switch(style.recDot, {
                        onSwitch("recDot", it)
                        if (it && sliders.isNotEmpty()) open = true
                    }, Modifier.semantics { contentDescription = I18n.t(name) })
                }
                Disclosure(open) {
                    Column { sliders.forEach { SliderOptionRow(it, style, onScalar) } }
                }
            }
        }
    }
}

@Composable
private fun SliderOptionRow(opt: TemplateOptionDef, style: WatermarkStyle, onScalar: (String, Float) -> Unit) {
    val current = when (opt.key) {
        "bgOpacity" -> style.bgOpacity.toFloat()
        "cornerRatio" -> style.cornerRatio
        "maxWidthRatio" -> style.maxWidthRatio
        "recDotSize" -> style.recDotSize
        "recDotOffset" -> style.recDotOffset
        "recGlow" -> style.recGlow
        "borderWidth" -> style.borderWidth
        "glassCornerRadius" -> style.glassCornerRadius
        "glassRefractionHeight" -> style.glassRefractionHeight
        "glassRefractionOffset" -> style.glassRefractionOffset
        "glassTintAlpha" -> style.glassTintAlpha
        "glassTintRed" -> style.glassTintRed
        "glassTintGreen" -> style.glassTintGreen
        "glassTintBlue" -> style.glassTintBlue
        "glassDispersion" -> style.glassDispersion
        "glassBlurRadius" -> style.glassBlurRadius
        "textShadow" -> style.textShadow
        "shadowSpread" -> style.shadowSpread
        "shadowAlpha" -> style.shadowAlpha
        "shadowOffsetY" -> style.shadowOffsetY
        // 今日·打卡/打卡1 椭圆放射阴影（v249）
        "softShadowW" -> style.softShadowW
        "softShadowH" -> style.softShadowH
        "softShadowAlpha" -> style.softShadowAlpha
        "softShadowSpread" -> style.softShadowSpread
        // 品牌 logo 容器大小（v0.6.16，占水印块宽比例）
        "logoSize" -> style.logoSize
        // 水印整体透明度（v0.6.17，10~100 整数百分比）
        "overallOpacity" -> style.overallOpacity.toFloat()
        // 今日·打卡2 备注字号（v0.6.62，占画面宽比例）
        "noteFontSize" -> style.noteFontSize
        // 今日·打卡2 备注行间距（v0.6.64，占画面宽比例）
        "noteGap" -> style.noteGap
        // 今日·打卡2 水印宽度 / 换行点（v0.6.65，占画面宽比例）
        "wrapWidthRatio" -> style.wrapWidthRatio
        else -> opt.min
    }
    val display = when (opt.key) {
        "bgOpacity", "overallOpacity" -> "${current.roundToInt()}%"
        // 倍率类（边框粗细/记录点大小/阴影大小·扩散·垂直偏移）按 ×N 显示
        "borderWidth", "recDotSize", "textShadow", "shadowSpread", "shadowOffsetY" ->
            "×" + "%.1f".format(current)
        // 液态玻璃圆角：占短边百分比 0~50（50%=正半圆封顶，默认 15%）
        "glassCornerRadius" -> "${current.roundToInt()}%"
        // 备注字号（v0.6.62）：比例值换算成百分比显示，与字号拉杆同口径
        "noteFontSize", "noteGap", "wrapWidthRatio" -> "%.1f%%".format(current * 100)
        // 液态玻璃库参数：dp/半径类按原始数值显示（标签已带单位）
        "glassRefractionHeight", "glassRefractionOffset", "glassBlurRadius" ->
            "${current.roundToInt()}"
        else -> "${(current * 100).roundToInt()}%"
    }
    val label = I18n.t(opt.label)
    if (opt.max <= opt.min) return
    ValueSliderRow(label, display, current, opt.min..opt.max, onValueChange = { onScalar(opt.key, it) })
}

@Composable
private fun TemplateColors(
    fields: List<TemplateOptionDef>,
    original: WatermarkStyle,
    style: WatermarkStyle,
    onColor: (String, Long) -> Unit,
) {
    if (fields.isEmpty()) return
    var active by rememberSaveable { mutableStateOf(fields.first().key) }
    var picker by remember { mutableStateOf(false) }
    val opt = fields.firstOrNull { it.key == active } ?: fields.first()
    val colors = MaterialTheme.colorScheme
    val current = styleColor(opt.key, style)
    val initial = styleColor(opt.key, original)
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        fields.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { field ->
                    val selected = field == opt
                    Row(
                        Modifier.weight(1f).clip(shape)
                            .background(if (selected) colors.primaryContainer else colors.surfaceContainerLowest)
                            .selectable(selected, role = Role.RadioButton) { active = field.key }
                            .heightIn(min = 44.dp).padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.size(18.dp).background(Color(styleColor(field.key, style)), CircleShape)
                            .border(1.dp, colors.outlineVariant, CircleShape))
                        Text(I18n.t(field.label), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        if (selected) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = colors.primary)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    val alpha = if (opt.key.endsWith("BgColor")) 0x80000000L else 0xff000000L
    val presets = PRESET_COLORS.map { (it and 0xffffffL) or alpha }
    val selectedIndex = when (current) {
        initial -> 0
        in presets -> presets.indexOf(current) + 1
        else -> 7
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 320.dp) 8 else 4
        Column(Modifier.fillMaxWidth()) {
            (0..7).chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { i ->
                        val selected = i == selectedIndex
                        val color = Color(if (i == 0) initial else presets.getOrNull(i - 1) ?: current)
                        val desc = when (i) {
                            0 -> I18n.t("重置到模板原始颜色")
                            7 -> I18n.t("自定义")
                            else -> I18n.t(listOf("黑色", "白色", "蓝色", "黄色", "绿色", "红色")[i - 1])
                        }
                        Box(
                            Modifier.weight(1f).height(48.dp).semantics { contentDescription = desc }
                                .selectable(selected, role = Role.Button) {
                                    when (i) {
                                        0 -> onColor(opt.key, initial)
                                        7 -> picker = true
                                        else -> onColor(opt.key, presets[i - 1])
                                    }
                                }, contentAlignment = Alignment.Center,
                        ) {
                            val brush = if (i == 7) Brush.sweepGradient(RAINBOW.map { Color(it) })
                                else androidx.compose.ui.graphics.SolidColor(color)
                            Box(
                                Modifier.size(36.dp)
                                    .then(if (selected) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier)
                                    .padding(4.dp).background(brush, CircleShape)
                                    .border(1.dp, colors.outlineVariant.copy(alpha = .7f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (i == 0 || selected) Icon(if (i == 0) Icons.Default.Refresh else Icons.Default.Check,
                                    null, Modifier.size(16.dp), tint = if (color.luminance() > .45f) Color.Black else Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
    if (picker) ColorPickerDialog(
        title = I18n.t("选择{label}").replace("{label}", I18n.t(opt.label)), initial = current,
        allowAlpha = opt.key != "photoFooterColor",
        onDismiss = { picker = false }, onConfirm = { onColor(opt.key, it); picker = false },
    )
}
