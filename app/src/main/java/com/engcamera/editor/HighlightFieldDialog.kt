package com.engcamera.editor

import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import com.engcamera.ui.ValueSliderRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.engcamera.data.DynamicValues
import com.engcamera.data.WatermarkState
import com.engcamera.data.WatermarkStyle
import com.engcamera.i18n.I18n
import com.engcamera.ui.Disclosure
import com.engcamera.ui.disclosureArrow
import com.engcamera.watermark.FieldHighlight
import com.engcamera.watermark.WatermarkRenderer

/**
 * 字段高亮面板（v0.6.66，用户需求 2026-12-11）。
 *
 * 用户原话：「弹出一个面板最上方是高亮的开关。下方是高亮预设的模板可视化可选，和字体选项」。
 * 所以结构固定为：开关 → 预设可视化卡片 → 字号/发光强度 → 折叠的高级（发光颜色）。
 *
 * 所有改动都经过 [onChange] 立即落盘（[com.engcamera.editor.EditorViewModel.setFieldHighlight]），
 * 关掉面板不用再点确定。
 */
@Composable
internal fun HighlightFieldDialog(
    fieldLabel: String,
    enabled: Boolean,
    preset: Int,
    scale: Float,
    glow: Float,
    color: Long,
    style: WatermarkStyle,
    supported: Boolean,
    /** 实时预览用：当前完整水印状态（其余字段保持原样，只把目标字段换成正在调的高亮参数） */
    previewState: WatermarkState,
    previewDynamic: DynamicValues,
    fieldId: String,
    /** (启用, 预设编号, 字号倍率, 发光强度, 发光色, 是否立即落盘) */
    onChange: (Boolean, Int, Float, Float, Long, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var advanced by remember { mutableStateOf(false) }
    val presets = remember(style) { FieldHighlight.presets(style) }
    val hasBackground = FieldHighlight.supportsBackground(style)
    val currentPreset = when {
        hasBackground && !enabled && preset == 0 && scale < 0 && glow < 0 && color == 0L -> FieldHighlight.BACKGROUND
        else -> preset.takeIf { it in presets.indices } ?: 0
    }
    val background = currentPreset == FieldHighlight.BACKGROUND
    var pickingColor by remember { mutableStateOf(false) }
    if (pickingColor) {
        ColorPickerDialog(
            title = I18n.t("背景颜色"),
            initial = if (color == 0L) com.engcamera.data.TODAY_CARD_BLUE else color,
            allowAlpha = false,
            onDismiss = { pickingColor = false },
            onConfirm = {
                pickingColor = false
                onChange(enabled, currentPreset, scale, glow, it, true)
            },
        )
    }
    val effectiveScale = if (scale > 0f) scale else presets[currentPreset].sizeScale
    val effectiveGlow = if (glow >= 0f) glow else 1f
    val maxScale = FieldHighlight.maxScale(style)

    EditorDialog(
        compact = true,
        onDismissRequest = onDismiss,
        title = {
            FieldHeader(I18n.t("字段高亮"), I18n.t(fieldLabel)) {
                Switch(
                    checked = enabled, enabled = supported,
                    onCheckedChange = { on -> onChange(on, currentPreset, scale, glow, color, true) },
                    modifier = Modifier.semantics { contentDescription = I18n.t("启用高亮") },
                )
            }
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!supported) {
                    Text(
                        I18n.t("当前水印模板暂不支持字段高亮，切换到原生模板后生效"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                // ---------- 顶部实时预览（仅原生模板，所见即所得） ----------
                if (supported) {
                    HighlightLivePreview(
                        state = previewState,
                        fieldId = fieldId,
                        dynamic = previewDynamic,
                        enabled = enabled,
                        preset = currentPreset,
                        scale = scale,
                        glow = glow,
                        color = color,
                    )
                }
                Disclosure(enabled && supported) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // ---------- 预设可视化 ----------
                        Text(
                            I18n.t("高亮预设"),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FieldHighlight.displayOrder(style).forEach { i ->
                                val p = presets[i]
                                HighlightPresetCard(
                                    style = style,
                                    index = i,
                                    name = I18n.t(p.name),
                                    selected = i == currentPreset,
                                    onClick = {
                                        // 换预设 = 回到该预设的默认字号/发光/颜色
                                        onChange(true, i, -1f, -1f, 0L, true)
                                    },
                                )
                            }
                        }
                        HighlightSliderRow(
                            label = I18n.t("字号"),
                            value = effectiveScale,
                            range = 1f..maxScale,
                            onChange = { onChange(enabled, currentPreset, it, glow, color, false) },
                            onFinished = { v -> onChange(enabled, currentPreset, v, glow, color, true) },
                        )
                        if (background) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { pickingColor = true }) {
                                    Box(Modifier.size(22.dp).clip(CircleShape).background(
                                        Color(if (color == 0L) com.engcamera.data.TODAY_CARD_BLUE else color)
                                    ))
                                    Text(I18n.t("背景颜色"), Modifier.padding(start = 8.dp))
                                }
                                TextButton(onClick = { onChange(enabled, currentPreset, -1f, -1f, 0L, true) }) {
                                    Text(I18n.t("恢复预设默认"))
                                }
                            }
                        } else {
                            HighlightSliderRow(
                                label = I18n.t("发光强度"),
                                value = effectiveGlow,
                                range = 0f..2f,
                                onChange = { onChange(enabled, currentPreset, scale, it, color, false) },
                                onFinished = { v -> onChange(enabled, currentPreset, scale, v, color, true) },
                            )
                            // ---------- 折叠：高级 ----------
                            TextButton(
                                onClick = { advanced = !advanced },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                            ) {
                                Text(
                                    I18n.t("高级选项 ▼").removeSuffix(" ▼"),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(
                                    "▼", modifier = Modifier.padding(start = 4.dp).disclosureArrow(advanced),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            Disclosure(advanced) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        I18n.t("发光颜色"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    HighlightColorRow(
                                        selected = color,
                                        onSelect = {
                                            onChange(enabled, currentPreset, scale, glow, it, true)
                                        },
                                    )
                                    TextButton(
                                        onClick = { onChange(enabled, currentPreset, -1f, -1f, 0L, true) },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                                    ) {
                                        Text(
                                            I18n.t("恢复预设默认"),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(I18n.t("完成")) }
        },
    )
}

/** 预设卡片：一张按当前模板配色实时绘制的示例图 + 预设名 */
@Composable
private fun HighlightPresetCard(
    style: WatermarkStyle,
    index: Int,
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val density = LocalDensity.current
    val wPx = with(density) { 76.dp.roundToPx() }
    val hPx = with(density) { 44.dp.roundToPx() }
    val sample = I18n.t("示例")
    val backdrop = Color(FieldHighlight.previewBackdrop(style))
    val thumb = remember(style, index, wPx, hPx, sample) {
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(if (index == FieldHighlight.BACKGROUND) com.engcamera.data.TODAY_CARD_BLUE.toInt() else backdrop.toArgb())
        // 发光基准按字号放大：面板缩略图很小，按卡片宽算出来的光晕会看不见
        val textPx = hPx * 0.34f
        val paint = FieldHighlight.previewPaint(
            style = style,
            presetIndex = index,
            textSizePx = textPx,
            glowBase = textPx * 30f,
            sample = sample,
        )
        val tw = paint.measureText(sample)
        val fm = paint.fontMetrics
        canvas.drawText(sample, (wPx - tw) / 2f, hPx / 2f - (fm.ascent + fm.descent) / 2f, paint)
        bmp
    }
    Column(
        Modifier.width(76.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(76.dp, 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                    },
                    shape = RoundedCornerShape(8.dp),
                ),
        ) {
            Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = name,
                modifier = Modifier.size(76.dp, 44.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun HighlightSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: (Float) -> Unit,
) {
    // 拖动期间用本地值：onValueChangeFinished 触发时父级可能还没重组，
    // 直接读外部 value 会把刚拖到的位置又写回预设默认
    var local by remember(value) { mutableFloatStateOf(value) }
    ValueSliderRow(
        label, "${(local * 100).roundToInt()}%", local, range,
        onValueChange = { local = it; onChange(it) },
        onValueChangeFinished = { onFinished(local) },
    )
}

/** 发光颜色：0 = 跟随预设，其余为自定义色 */
@Composable
private fun HighlightColorRow(
    selected: Long,
    onSelect: (Long) -> Unit,
) {
    val colors = listOf(
        0L to I18n.t("预设"),
        0xFFFFFFFFL to I18n.t("白"),
        0xFFFFD54FL to I18n.t("金"),
        0xFF66E0FFL to I18n.t("青"),
        0xFF5C8DFFL to I18n.t("蓝"),
        0xFFB07BFFL to I18n.t("紫"),
        0xFF62E08AL to I18n.t("绿"),
        0xFFFF5C6CL to I18n.t("红"),
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 304.dp) 8 else 4
        Column {
            colors.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { (argb, label) ->
                        val active = selected == argb
                        val palette = MaterialTheme.colorScheme
                        Box(Modifier.weight(1f).height(48.dp).semantics { contentDescription = label }
                            .selectable(active, role = Role.RadioButton) { onSelect(argb) },
                            contentAlignment = Alignment.Center) {
                            Box(Modifier.size(32.dp).clip(CircleShape)
                                .background(if (argb == 0L) palette.surfaceVariant else Color(argb))
                                .border(if (active) 2.dp else 1.dp,
                                    if (active) palette.primary else palette.outline.copy(alpha = .5f), CircleShape),
                                contentAlignment = Alignment.Center) {
                                if (argb == 0L) {
                                    Icon(Icons.Default.Refresh, null, Modifier.size(16.dp), tint = palette.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 实时预览窗口（v0.6.66，用户需求 2026-12-11）：把"正在调的这行高亮"套进真实模板里
 * 实时画出来，拖动字号/发光拉杆时所见即所得。
 *
 * 做法：克隆一份 [WatermarkState]，只把目标字段的 highlight 五件套替换成面板当前值，
 * 其余字段/样式原样保留，交给 [WatermarkRenderer.render] 出图——和相机取景器、成片
 * 完全同一套渲染管线，所以预览=成片。
 */
@Composable
private fun HighlightLivePreview(
    state: WatermarkState,
    fieldId: String,
    dynamic: DynamicValues,
    enabled: Boolean,
    preset: Int,
    scale: Float,
    glow: Float,
    color: Long,
) {
    // 左上角红点呼吸：强化"实时"感（取景器/直播的录制指示灯，主流审美）
    val transition = rememberInfiniteTransition(label = "hlLiveDot")
    val dotAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
        label = "hlLiveDotAlpha",
    )
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                // 模拟照片底色：深色取景器，发光/渐变在上面最容易看出效果
                Brush.verticalGradient(listOf(Color(0xFF12141A), Color(0xFF2A2F3A))),
            ),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        // 渲染宽度封顶 720px：预览窗口不需要超清，小位图重绘更快，拖动拉杆不卡；
        // 发光半径按渲染宽等比换算，显示时再等比放大，相对观感与成片一致
        val renderW = with(density) { maxWidth.toPx() }.roundToInt().coerceIn(1, 720)
        val previewState = remember(state, fieldId, enabled, preset, scale, glow, color) {
            state.copy(
                fields = state.fields.map { f ->
                    if (f.id == fieldId) {
                        f.copy(
                            highlight = enabled,
                            highlightPreset = preset,
                            highlightScale = scale,
                            highlightGlow = glow,
                            highlightColor = color,
                        )
                    } else {
                        f
                    }
                },
            )
        }
        val block = rememberEditorPreview(previewState, renderW, dynamic)
        if (block != null) {
            block.glass?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                )
            }
            Image(
                bitmap = block.bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(10.dp),
            )
        } else {
            Text(
                "…",
                color = Color.White.copy(alpha = 0.4f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .background(Color(0xFFFF4D4F), CircleShape),
            )
            Text(
                I18n.t("实时预览"),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}
