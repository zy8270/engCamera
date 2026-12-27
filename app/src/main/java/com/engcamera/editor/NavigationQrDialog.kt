package com.engcamera.editor

import com.engcamera.ui.ScrollingTextField
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.engcamera.ui.ValueSliderRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.engcamera.data.NavigationQrStyle
import com.engcamera.data.WatermarkField
import com.engcamera.i18n.I18n
import kotlin.math.roundToInt

private val navPositions = listOf("左上", "上", "右上", "左", "中", "右", "左下", "下", "右下")
private val navColors = listOf("黑色", "深灰", "蓝色", "青色", "绿色", "紫色", "红色", "棕色")

internal fun navPositionLabel(position: Int): String = I18n.t(navPositions.getOrElse(position) { "右上" })

/** 仅编辑样式与锚点。启用状态始终由字段行控制，点保存不会开启位置分享。 */
@Composable
internal fun NavigationQrDialog(
    field: WatermarkField,
    photoFooter: Boolean = false,
    locationStatus: @Composable () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Int, NavigationQrStyle) -> Unit,
) {
    var position by remember(field.id) { mutableIntStateOf(field.navPosition) }
    var style by remember(field.id) { mutableStateOf(field.navStyle.normalized()) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    EditorDialog(
        compact = true,
        onDismissRequest = onDismiss,
        title = { Text(I18n.t("导航二维码"), style = type.titleLarge) },
        text = {
            val focus = LocalFocusManager.current
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                locationStatus()
                val controls = @Composable { modifier: Modifier ->
                    Column(modifier) {
                        QrSlider(I18n.t("二维码大小"), style.sizePercent, NavigationQrStyle.MIN_SIZE,
                            NavigationQrStyle.MAX_SIZE) { style = style.copy(sizePercent = it) }
                        QrSlider(I18n.t("不透明度"), style.opacityPercent, NavigationQrStyle.MIN_OPACITY,
                            100) { style = style.copy(opacityPercent = it) }
                    }
                }
                if (photoFooter) {
                    Text(I18n.t("图外模式下由底栏自动排版"), style = type.bodySmall, color = colors.onSurfaceVariant)
                    controls(Modifier.fillMaxWidth())
                } else {
                    QrSettingLabel(I18n.t("二维码位置"), navPositionLabel(position))
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val grid = @Composable {
                            PositionGrid(position, { position = it }, Modifier.width(146.dp)) { name ->
                                Icon(Icons.Default.QrCode2, name, Modifier.size((style.sizePercent + 5).dp)
                                    .background(Color.White.copy(alpha = style.panelAlpha / 255f), RoundedCornerShape(4.dp)),
                                    tint = Color(style.color.toInt()).copy(alpha = style.inkAlpha / 255f))
                            }
                        }
                        if (maxWidth >= 280.dp && androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                grid()
                                controls(Modifier.weight(1f))
                            }
                        } else {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                grid()
                                controls(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                if (style.opacityPercent < 70) {
                    Text(I18n.t("背景复杂时可能难以扫码，建议调高不透明度。"),
                        style = type.bodySmall, color = colors.onSurfaceVariant)
                }
                HorizontalDivider(color = colors.outlineVariant)
                QrColorPalette(style.color) { style = style.copy(color = it) }
                val caption = style.caption
                val count = caption.codePointCount(0, caption.length)
                ScrollingTextField(
                    value = caption,
                    onValueChange = { style = style.copy(caption = it) }, filter = ::qrCaptionInput,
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
                    onKeyboardAction = { focus.clearFocus() },
                )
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
    ValueSliderRow(label, "$value%", value.toFloat(), min.toFloat()..max.toFloat(),
        onValueChange = { onChange(it.roundToInt().coerceIn(min, max)) })
}

@Composable
private fun QrColorPalette(selected: Long, onSelect: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val options = NavigationQrStyle.COLORS
    val index = options.indexOf(selected).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        QrSettingLabel(I18n.t("颜色"), I18n.t(navColors[index]))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 304.dp) 8 else 4
            Column {
                options.chunked(columns).forEachIndexed { row, entries ->
                    Row(Modifier.fillMaxWidth()) {
                        entries.forEachIndexed { col, color ->
                            val active = selected == color
                            val desc = I18n.t(navColors[row * columns + col])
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
    }
}
