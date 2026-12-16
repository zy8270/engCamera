package com.engcamera.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.engcamera.data.*
import com.engcamera.i18n.I18n

/**
 * 只在确认时一起提交地址、显示层级和坐标格式。预览文本从来源计算，
 * 位置更新或切换格式不会把自动定位冻结为手动值，也不会替换一个已选地点。
 */
@Composable
internal fun LocationFieldDialog(
    field: WatermarkField,
    initialStyle: WatermarkStyle,
    dynamic: DynamicValues,
    frozen: Boolean,
    busy: Boolean,
    hint: String?,
    hintAction: String?,
    error: String,
    onHint: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onApply: (WatermarkField, WatermarkStyle, Boolean, Boolean) -> Unit,
) {
    var draft by remember(field.id) { mutableStateOf(field) }
    var style by remember(field.id) { mutableStateOf(initialStyle) }
    var typed by remember(field.id) { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf(false) }
    val picked = draft.pickedAddress
    val manual = picked == null && draft.value.isNotBlank()
    val auto = picked == null && !manual
    val source = I18n.t(when {
        picked != null -> "已选地点"
        manual -> "手动输入"
        frozen -> "拍摄位置"
        else -> "自动定位"
    })
    val loc = draft.locationLines(dynamic, style)
    val unavailable = auto && (loc.address == I18n.t("未获取定位") || loc.address == I18n.t("定位中…"))
    val shown = typed ?: loc.address.takeUnless { unavailable }.orEmpty()
    val palette = MaterialTheme.colorScheme
    val address = picked ?: dynamic.addressParts
    val canDetail = !manual && (address.hasStructured() || address.hasCoords())
    fun apply(save: Boolean) {
        val result = if (picked == null) draft else draft.copy(value = loc.address)
        onApply(result, style, false, save)
    }

    EditorDialog(
        compact = true,
        onDismissRequest = onDismiss,
        title = {
            val stopEditing = dialogStopEditing()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.t("编辑地点"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Row(
                    Modifier.weight(1f).wrapContentWidth(Alignment.Start).clip(RoundedCornerShape(8.dp))
                        .background(palette.primaryContainer)
                        .clickable(enabled = canDetail) { detail = !detail }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(source, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium,
                        color = palette.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (canDetail) Icon(if (detail) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        I18n.t("完整地址"), Modifier.size(16.dp), tint = palette.onPrimaryContainer)
                }
                IconButton(onClick = { stopEditing(); search = true }) {
                    Icon(Icons.Default.Search, I18n.t("搜索位置"), tint = palette.primary)
                }
                if (!frozen || !auto) {
                    IconButton(
                        enabled = frozen || !busy,
                        onClick = {
                            stopEditing()
                            typed = null
                            detail = false
                            draft = draft.copy(value = "", pickedAddress = null)
                            if (!frozen) onRefresh()
                        },
                    ) {
                        if (busy && !frozen) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(if (auto) Icons.Default.Refresh else Icons.Default.MyLocation,
                            I18n.t(when {
                                frozen -> "恢复拍摄位置"
                                auto -> "刷新定位"
                                else -> "恢复自动定位"
                            }), tint = palette.primary)
                    }
                }
            }
        },
        text = {
            val stopEditing = dialogStopEditing()
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (canDetail && detail) {
                    val original = draft.locationLines(dynamic, style.copy(
                        addressOrder = AddressParts.DEFAULT_ORDER, addressHidden = "", showLatLng = true,
                    ))
                    Text(original.text, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(palette.surfaceContainerHigh).padding(10.dp),
                        style = MaterialTheme.typography.bodySmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft.label, onValueChange = { draft = draft.copy(label = it) },
                        label = { Text(I18n.t("标签")) }, singleLine = true,
                        modifier = Modifier.width(78.dp), shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = shown, onValueChange = {
                            if (it != shown) {
                                typed = it
                                draft = draft.copy(value = it, pickedAddress = null)
                                detail = false
                            }
                        },
                        label = { Text(I18n.t("地址")) },
                        placeholder = {
                            Text(I18n.t(when {
                                typed != null -> if (frozen) "拍摄位置" else "留空自动定位"
                                unavailable -> if (busy) "定位中…" else "未获取定位"
                                else -> "当前层级无地址"
                            }), style = MaterialTheme.typography.bodySmall)
                        },
                        modifier = Modifier.weight(1f), maxLines = 4, shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (auto && !frozen && !busy) {
                    if (hint != null) LocationHintInline(hint, hintAction, onHint)
                    else if (error.isNotBlank()) ErrorLine(I18n.t("上次失败：{e}").replace("{e}", error))
                }
                if (!manual) {
                    AddressOptionsSection(
                        order = style.addressOrder, hidden = style.addressHidden,
                        onOrderChange = { style = style.copy(addressOrder = it) },
                        onHiddenChange = { style = style.copy(addressHidden = it) },
                    )
                }
                CoordinatesPanel(style, loc.coordinates, manual) { enabled, format ->
                    stopEditing()
                    style = style.copy(showLatLng = enabled, coordinateStyle = format)
                }
            }
        },
        confirmButton = {
            FieldActions(onDismiss, onPrimary = { apply(true) }, onApply = { apply(false) },
                onReset = { onApply(draft.copy(value = "", pickedAddress = null), initialStyle, true, false) })
        },
    )
    if (search) {
        LocationSearchDialog(
            onDismiss = { search = false },
            onPick = { result ->
                typed = null
                detail = false
                val parts = result.parts.takeIf { it.hasStructured() || it.hasCoords() || it.rawLine.isNotBlank() }
                draft = draft.copy(value = result.text, pickedAddress = parts)
                search = false
            },
        )
    }
}

@Composable
private fun CoordinatesPanel(
    style: WatermarkStyle,
    coords: String?,
    manual: Boolean,
    onChange: (Boolean, CoordinateStyle) -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    val options = style.coordinates
    val enabled = style.showLatLng
    val title = I18n.t("显示经纬度")
    Column(Modifier.fillMaxWidth().background(palette.surfaceContainerLow, RoundedCornerShape(16.dp))) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .toggleable(enabled, role = Role.Switch, onValueChange = { onChange(it, options) })
                .semantics { contentDescription = title }
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Text(I18n.t("经纬度"), style = MaterialTheme.typography.titleSmall)
                if (!enabled) Text(I18n.t("在地址下方单独显示"), style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant)
            }
            Switch(checked = enabled, onCheckedChange = null)
        }
        if (enabled) {
            Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (coords == null) Text(
                    I18n.t(if (manual) "手填地址未含坐标，可搜索地点" else "此地点暂无坐标"),
                    style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant,
                )
                val sample = coords ?: (I18n.t("示例") + "  " + options.format(23.1291, 113.2644))
                Text(sample, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(palette.primaryContainer).padding(horizontal = 5.dp, vertical = 10.dp),
                    color = palette.onPrimaryContainer, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                ChoiceBar(CoordinateFormat.entries.map { I18n.t(it.label) }, options.format.ordinal) {
                    onChange(true, options.copy(format = CoordinateFormat.entries[it]))
                }
                val labelWidth = Modifier.width(if (I18n.isZh()) 44.dp else 60.dp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(I18n.t("顺序"), labelWidth, style = MaterialTheme.typography.labelMedium, color = palette.onSurfaceVariant)
                    ChoiceBar(listOf(I18n.t("纬度在前"), I18n.t("经度在前")), if (options.longitudeFirst) 1 else 0,
                        Modifier.weight(1f)) { onChange(true, options.copy(longitudeFirst = it == 1)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(I18n.t("小数位"), labelWidth, style = MaterialTheme.typography.labelMedium, color = palette.onSurfaceVariant)
                    ChoiceBar((0..2).map { (it + options.format.minDecimals).toString() },
                        options.precision.coerceIn(0, 2), Modifier.weight(1f)) {
                        onChange(true, options.copy(precision = it))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceBar(
    labels: List<String>, index: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().selectableGroup()
        .background(palette.surfaceContainerHigh, RoundedCornerShape(11.dp)).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, label ->
            val selected = i == index
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .background(if (selected) palette.surfaceContainerLowest else androidx.compose.ui.graphics.Color.Transparent)
                .selectable(selected, role = Role.RadioButton) { onSelect(i) }
                .heightIn(min = 36.dp).padding(horizontal = 2.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                    color = if (selected) palette.primary else palette.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}
