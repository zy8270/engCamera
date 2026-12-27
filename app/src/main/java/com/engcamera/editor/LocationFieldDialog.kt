package com.engcamera.editor

import com.engcamera.ui.ScrollingTextField
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
    initialContinuousLocation: Boolean,
    preciseLocationGranted: Boolean,
    busy: Boolean,
    hint: String?,
    hintAction: String?,
    error: String,
    onHint: () -> Unit,
    onRequestPrecision: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onApply: (field: WatermarkField, style: WatermarkStyle, reset: Boolean, save: Boolean, continuous: Boolean?) -> Unit,
) {
    // 地址来源与手填坐标分开：展开完整地点、恢复跟随时始终能读到原始值。
    var draft by remember(field.id) { mutableStateOf(field.copy(customCoordinates = null)) }
    var input by remember(field.id) { mutableStateOf(field.customCoordinates?.let(CoordinateInput::from)) }
    var style by remember(field.id) { mutableStateOf(initialStyle) }
    var continuous by remember(field.id) { mutableStateOf(initialContinuousLocation && !frozen) }
    var confirmContinuous by remember { mutableStateOf(false) }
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
        continuous -> "持续定位"
        else -> "自动定位"
    })
    val loc = draft.locationLines(dynamic, style)
    val unavailable = auto && (loc.address == I18n.t("未获取定位") || loc.address == I18n.t("定位中…"))
    val shown = typed ?: loc.address.takeUnless { unavailable }.orEmpty()
    val palette = MaterialTheme.colorScheme
    val address = picked ?: dynamic.addressParts
    val canDetail = !manual && (address.hasStructured() || address.hasCoords())
    val canSubmit = !style.showLatLng || input == null || input?.point != null
    fun apply(save: Boolean) {
        if (!canSubmit) return
        // 隐藏坐标行会保留已填好的数值，未完成的输入不会写入工程。
        val custom = input?.let { it.point ?: field.customCoordinates }
        val result = draft.copy(value = if (picked == null) draft.value else loc.address, customCoordinates = custom)
        onApply(result, style, false, save, continuous.takeUnless { frozen })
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
                if (auto && continuous && !frozen) {
                    PulsingLocationPin()
                } else if (!frozen || !auto) {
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
                                continuous -> "恢复持续定位"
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
                    ScrollingTextField(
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
                                typed != null && frozen -> "拍摄位置"
                                typed != null -> if (continuous) "留空持续定位" else "留空自动定位"
                                unavailable -> if (busy) "定位中…" else "未获取定位"
                                else -> "当前层级无地址"
                            }), style = MaterialTheme.typography.bodySmall)
                        },
                        modifier = Modifier.weight(1f), maxLines = 4, shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                }
                val needsPrecision = continuous && !preciseLocationGranted
                if (!frozen && auto && !busy && !needsPrecision) {
                    when {
                        hint != null && hintAction != null -> LocationHintInline(hint, hintAction, onHint)
                        hint != null -> LocationHintInline(
                            if (continuous) I18n.t("暂时无法获取定位，请稍候") else hint, null, onHint,
                        )
                        error.isNotBlank() -> ErrorLine(I18n.t("上次失败：{e}").replace("{e}", error))
                    }
                }
                if (!manual) {
                    AddressOptionsSection(
                        order = style.addressOrder, hidden = style.addressHidden,
                        onOrderChange = { style = style.copy(addressOrder = it) },
                        onHiddenChange = { style = style.copy(addressHidden = it) },
                    )
                }
                CoordinatesPanel(style, loc.coordinates, manual, input,
                    onCustom = { custom ->
                        stopEditing()
                        input = if (custom) CoordinateInput.from(draft.sourceCoordinates(dynamic, style)) else null
                        style = style.copy(coordinateStyle = style.coordinates)
                    },
                    onInput = { input = it },
                ) { enabled, format ->
                    stopEditing()
                    style = style.copy(showLatLng = enabled, coordinateStyle = format)
                }
                if (!frozen) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceContainerLow)
                            .toggleable(continuous, role = Role.Switch) { enabled ->
                                stopEditing()
                                if (enabled) confirmContinuous = true else continuous = false
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 6.dp)) {
                            Text(I18n.t("持续定位"), style = MaterialTheme.typography.titleSmall)
                            Text(I18n.t("拍摄时高精度刷新，按工程保存"),
                                style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                        }
                        Switch(checked = continuous, onCheckedChange = null)
                    }
                    if (needsPrecision) {
                        LocationHintInline(I18n.t("高精度定位需要允许使用精确位置"), I18n.t("去授权"), onRequestPrecision)
                    }
                }
            }
        },
        confirmButton = {
            FieldActions(onDismiss, onPrimary = { apply(true) }, onApply = { apply(false) }, enabled = canSubmit,
                onReset = { onApply(draft.copy(value = "", pickedAddress = null), initialStyle, true, false,
                    if (frozen) null else false) })
        },
    )
    if (confirmContinuous) {
        AlertDialog(
            onDismissRequest = { confirmContinuous = false },
            title = { Text(I18n.t("开启持续定位？")) },
            text = { Text(I18n.t("拍摄时会持续使用高精度定位，增加耗电。此设置仅对当前工程生效。")) },
            confirmButton = {
                TextButton(onClick = { confirmContinuous = false; continuous = true }) {
                    Text(I18n.t("开启"))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmContinuous = false }) { Text(I18n.t("取消")) }
            },
        )
    }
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
private fun PulsingLocationPin() {
    val transition = rememberInfiniteTransition(label = "continuousLocation")
    val opacity = transition.animateFloat(
        initialValue = 1f, targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(1_200), RepeatMode.Reverse),
        label = "pinOpacity",
    )
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.LocationOn, I18n.t("持续定位已开启"),
            Modifier.graphicsLayer { alpha = opacity.value }, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun CoordinatesPanel(
    style: WatermarkStyle,
    coords: String?,
    manual: Boolean,
    input: CoordinateInput?,
    onCustom: (Boolean) -> Unit,
    onInput: (CoordinateInput) -> Unit,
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
                if (!enabled) Text(I18n.t(if (input?.point != null) "仅隐藏文字，开启导航码仍会分享自定义坐标" else "在地址下方单独显示"),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant)
            }
            Switch(checked = enabled, onCheckedChange = null)
        }
        if (enabled) {
            Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceBar(listOf(I18n.t("跟随地点"), I18n.t("自定义")), if (input == null) 0 else 1) {
                    // 重复点选当前模式不能清空尚未提交的数值。
                    if ((it == 1) != (input != null)) onCustom(it == 1)
                }
                val sample = if (input == null) {
                    if (coords == null) Text(
                        I18n.t(if (manual) "手填地址未含坐标，可搜索地点或自定义" else "此地点暂无坐标，可自定义"),
                        style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant,
                    )
                    coords ?: (I18n.t("示例") + "  " + options.format(23.1291, 113.2644))
                } else {
                    Text(I18n.t("请输入 WGS-84 十进制度。开启导航码后，扫码将前往此坐标。"),
                        style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    CoordinateEntry(I18n.t("纬度"), input.latitude, input.latitudeError, ImeAction.Next) {
                        onInput(input.copy(latitude = it))
                    }
                    CoordinateEntry(I18n.t("经度"), input.longitude, input.longitudeError, ImeAction.Done) {
                        onInput(input.copy(longitude = it))
                    }
                    val point = input.point
                    if (point == null) {
                        Text(I18n.t("纬度须在 −90 到 90 之间，经度须在 −180 到 180 之间。"),
                            style = MaterialTheme.typography.bodySmall, color = palette.error)
                    } else if (!NavigationLinks.valid(point.latitude, point.longitude, options.decimalPlacesForQr)) {
                        Text(I18n.t("此坐标仅显示为文字，无法生成导航码。"),
                            style = MaterialTheme.typography.bodySmall, color = palette.error)
                    }
                    point?.let { options.format(it) }
                }
                if (sample != null) Text(sample, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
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
private fun CoordinateEntry(
    label: String,
    value: String,
    invalid: Boolean,
    action: ImeAction,
    onValue: (String) -> Unit,
) {
    ScrollingTextField(
        value = value, onValueChange = onValue,
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) }, isError = invalid && value.isNotBlank(),
        shape = RoundedCornerShape(12.dp), textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = action),
        trailingIcon = {
            val description = label + " · " + I18n.t("切换正负号")
            IconButton(onClick = { onValue(value.flipCoordinateSign()) },
                modifier = Modifier.semantics { contentDescription = description }) {
                Text("±", style = MaterialTheme.typography.titleLarge)
            }
        },
    )
}

@Composable
internal fun ChoiceBar(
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
