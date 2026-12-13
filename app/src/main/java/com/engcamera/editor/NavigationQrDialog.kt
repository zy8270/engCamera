package com.engcamera.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.engcamera.data.NavigationQrStyle
import com.engcamera.data.WatermarkField
import com.engcamera.i18n.I18n
import com.engcamera.ui.Disclosure
import com.engcamera.ui.disclosureArrow
import kotlin.math.roundToInt

private val navPositions = listOf("左上", "上", "右上", "左", "中", "右", "左下", "下", "右下")
private val navColors = listOf("黑色", "深灰", "蓝色", "青色", "绿色", "紫色", "红色", "棕色")

internal fun navPositionLabel(position: Int): String = I18n.t(navPositions.getOrElse(position) { "右上" })

/** 仅编辑样式与锚点。启用状态始终由字段行控制，点保存不会开启位置分享。 */
@Composable
internal fun NavigationQrDialog(
    field: WatermarkField,
    locationStatus: @Composable () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Int, NavigationQrStyle) -> Unit,
) {
    var position by remember(field.id) { mutableIntStateOf(field.navPosition) }
    var style by remember(field.id) { mutableStateOf(field.navStyle.normalized()) }
    var expanded by remember(field.id) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    EditorDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.t("导航二维码"), style = type.titleLarge) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                locationStatus()
                Spacer(Modifier.height(12.dp))
                QrSettingLabel(I18n.t("二维码位置"), navPositionLabel(position))
                Spacer(Modifier.height(8.dp))
                QrPositionGrid(position, style, { position = it }, Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(12.dp))
                QrSlider(
                    I18n.t("二维码大小"), style.sizePercent,
                    NavigationQrStyle.MIN_SIZE, NavigationQrStyle.MAX_SIZE,
                ) { style = style.copy(sizePercent = it) }
                HorizontalDivider(color = colors.outlineVariant)
                val focus = LocalFocusManager.current
                val title = I18n.t("样式")
                val action = I18n.t(if (expanded) "收起 {t}" else "展开 {t}").replace("{t}", title)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable(onClickLabel = action, role = Role.Button) {
                            if (expanded) focus.clearFocus()
                            expanded = !expanded
                        }
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, Modifier.weight(1f), style = type.titleSmall)
                    Icon(
                        Icons.Default.KeyboardArrowDown, null,
                        Modifier.size(22.dp).disclosureArrow(expanded), tint = colors.onSurfaceVariant,
                    )
                }
                Disclosure(expanded) {
                    Column(Modifier.fillMaxWidth()) {
                        QrSlider(
                            I18n.t("不透明度"), style.opacityPercent, NavigationQrStyle.MIN_OPACITY, 100,
                        ) { style = style.copy(opacityPercent = it) }
                        if (style.opacityPercent < 70) {
                            Text(
                                I18n.t("背景复杂时可能难以扫码，建议调高不透明度。"),
                                style = type.bodySmall, color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        QrColorPalette(style.color) { style = style.copy(color = it) }
                        Spacer(Modifier.height(4.dp))
                        val caption = style.caption
                        val count = caption.codePointCount(0, caption.length)
                        OutlinedTextField(
                            value = caption,
                            onValueChange = { style = style.copy(caption = qrCaptionInput(it)) },
                            label = { Text(I18n.t("文字")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = type.bodyMedium,
                            shape = RoundedCornerShape(12.dp),
                            suffix = { Text("$count/${NavigationQrStyle.MAX_CAPTION}", style = type.bodySmall) },
                            trailingIcon = if (caption.isEmpty()) null else {
                                {
                                    IconButton(onClick = { style = style.copy(caption = "") }) {
                                        Icon(Icons.Default.Close, I18n.t("清空文字"), Modifier.size(18.dp))
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text(I18n.t("取消")) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onConfirm(position, style.normalized()) }) { Text(I18n.t("保存")) }
            }
        },
    )
}

// 输入时保留词间空格，提交时再统一规范化。按码点截断，避免粘贴 emoji 时切断代理对。
private fun qrCaptionInput(input: String): String {
    val line = input.replace(Regex("[\\r\\n\\u2028\\u2029]+"), " ")
    if (line.codePointCount(0, line.length) <= NavigationQrStyle.MAX_CAPTION) return line
    return line.substring(0, line.offsetByCodePoints(0, NavigationQrStyle.MAX_CAPTION))
}

@Composable
private fun QrSettingLabel(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun QrSlider(label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    QrSettingLabel(label, "$value%")
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt().coerceIn(min, max)) },
        valueRange = min.toFloat()..max.toFloat(),
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = label
            stateDescription = "$value%"
        },
    )
}

@Composable
private fun QrPositionGrid(
    selected: Int,
    style: NavigationQrStyle,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        modifier.widthIn(max = 204.dp).fillMaxWidth().selectableGroup()
            .clip(RoundedCornerShape(12.dp)).background(colors.outlineVariant),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        repeat(3) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                repeat(3) { col ->
                    // 锚点表示照片的物理方位，系统从右到左排版时也要保持左右不变。
                    val index = row * 3 + (if (rtl) 2 - col else col)
                    val active = index == selected
                    val desc = navPositionLabel(index)
                    Box(
                        Modifier.weight(1f).height(48.dp)
                            .background(if (active) colors.primary else colors.surfaceContainerHigh)
                            .semantics { contentDescription = desc }
                            .selectable(active, role = Role.RadioButton) { onSelect(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (active) {
                            Icon(
                                Icons.Default.QrCode2, null,
                                Modifier.size((style.sizePercent + 5).dp)
                                    .background(Color.White.copy(alpha = style.panelAlpha / 255f), RoundedCornerShape(4.dp)),
                                tint = Color(style.color.toInt()).copy(alpha = style.inkAlpha / 255f),
                            )
                        } else {
                            Box(Modifier.size(5.dp).background(colors.outline, CircleShape))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrColorPalette(selected: Long, onSelect: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val options = NavigationQrStyle.COLORS
    val index = options.indexOf(selected).coerceAtLeast(0)
    QrSettingLabel(I18n.t("颜色"), I18n.t(navColors[index]))
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        options.chunked(4).forEachIndexed { row, entries ->
            Row(Modifier.fillMaxWidth()) {
                entries.forEachIndexed { col, color ->
                    val active = selected == color
                    val desc = I18n.t(navColors[row * 4 + col])
                    Box(
                        Modifier.weight(1f).height(48.dp)
                            .semantics { contentDescription = desc }
                            .selectable(active, role = Role.RadioButton) { onSelect(color) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(38.dp)
                                .then(if (active) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier)
                                .padding(4.dp)
                                .background(Color(color.toInt()), CircleShape)
                                .border(1.dp, colors.outline.copy(alpha = 0.5f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (active) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}
