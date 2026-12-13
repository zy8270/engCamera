package com.engcamera.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.engcamera.data.FullScreenWatermark
import com.engcamera.i18n.I18n
import com.engcamera.ui.Disclosure
import com.engcamera.ui.disclosureArrow
import com.engcamera.util.FullScreenWatermarkRenderer
import kotlin.math.roundToInt

/**
 * 全屏水印设置面板（v0.6.55，用户需求 2026-12-04）。
 *
 * 版面顺序（v0.6.62，用户需求 2026-12-08 明确指定）：预览 → ①开关 →
 * ②「保留一张无水印照片」开关 → ③文字 → ④字体大小 → ⑤颜色 →
 * ⑥折叠的「其他文字选项」（密度/行间距/词间距/角度/透明度）→ 底部 重置/取消/确定。
 *
 * 面板内改动全部走本地草稿：点「确定」才生效并落盘，「取消」原样丢弃——避免用户
 * 边拖边改把取景器搅乱又没法反悔。
 */
@Composable
fun FullScreenWatermarkDialog(
    current: FullScreenWatermark,
    onDismiss: () -> Unit,
    onConfirm: (FullScreenWatermark) -> Unit,
) {
    var draft by remember { mutableStateOf(current) }
    var optionsExpanded by remember { mutableStateOf(false) }
    var showColorPicker by remember { mutableStateOf(false) }
    // 字号滑杆按"短边百分比"存，UI 上给用户看更直观的百分比数字
    val fontPercent = (draft.fontSizeRatio * 1000).roundToInt() / 10f

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.t("全屏水印")) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // ---------- 顶部预览：真实平铺效果（与烧录同一段绘制代码） ----------
                // v0.6.56（用户需求 2026-12-05）：背景取相机取景器画面（与水印编辑器
                // 预览同源 EditorBackdrop 截帧），比灰底更直观；拿不到截帧才退灰底
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF20242B)),
                ) {
                    // v0.6.57（用户需求 2026-12-05）：必须用相机取景框画面做预览背景。
                    // 这里**不能 remember**——EditorBackdrop.frame 是 Compose 状态，
                    // 打开面板时才截帧（见调用方），remember 会把首帧 null 永久钉住，
                    // 看起来就是"还是没用取景器预览"。
                    val frame = com.engcamera.camera.EditorBackdrop.frame?.takeIf { !it.isRecycled }
                    if (frame != null) {
                        Image(
                            // remember(frame)：拖滑杆时本面板每帧重组，不缓存会反复上传纹理
                            bitmap = remember(frame) { frame.asImageBitmap() },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        // 兜底：一点底纹模拟"照片"，让半透明文字有东西可压
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(Color(0xFF2E3540))
                            val step = 28.dp.toPx()
                            var x = 0f
                            while (x < size.width) {
                                drawRect(
                                    Color(0xFF39424F),
                                    androidx.compose.ui.geometry.Offset(x, 0f),
                                    androidx.compose.ui.geometry.Size(step / 2f, size.height),
                                )
                                x += step
                            }
                        }
                    }
                    // v0.6.58（用户需求 2026-12-05）：字号基准改成**预览框宽度**，
                    // 与取景器同口径（取景器是 3:4，短边=屏宽）。原来按 min(w,h) 算，
                    // 这个扁预览框的短边只有 140dp，字只有实际观感的三分之一，
                    // 用户看到"设置里的字比拍照界面小很多"。
                    androidx.compose.foundation.Canvas(
                        Modifier.fillMaxSize().clipToBounds(),
                    ) {
                        FullScreenWatermarkRenderer.drawOnCanvas(
                            this.drawContext.canvas.nativeCanvas,
                            size.width.roundToInt(),
                            size.height.roundToInt(),
                            draft,
                            basisOverride = size.width,
                        )
                    }
                }

                // ---------- ① 开关 ----------
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            I18n.t("开启全屏水印"),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            I18n.t("在整张照片上平铺半透明文字，压在拍摄水印之下"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = draft.enabled,
                        onCheckedChange = { draft = draft.copy(enabled = it) },
                    )
                }

                // ---------- ② 是否保留一张没有全屏水印的照片 ----------
                // v0.6.62（用户需求 2026-12-08）：默认开。开了之后每张照片多存一张
                // 「只有拍摄水印、没有全屏平铺」的成片（语义同"标注后保存两张"）。
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            I18n.t("保留一张无全屏水印照片"),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            I18n.t("相册里多存一张只有普通水印的照片，方便另作他用"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = draft.keepCleanCopy,
                        onCheckedChange = { draft = draft.copy(keepCleanCopy = it) },
                    )
                }

                // ---------- ③ 文字 ----------
                OutlinedTextField(
                    value = draft.text,
                    onValueChange = { draft = draft.copy(text = it) },
                    label = { Text(I18n.t("文字")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // ---------- ④ 字体大小 ----------
                FsSlider(
                    label = I18n.t("字体大小"),
                    valueText = String.format(java.util.Locale.US, "%.1f%%", fontPercent),
                    value = draft.fontSizeRatio,
                    range = 0.02f..0.12f,
                    onValueChange = { draft = draft.copy(fontSizeRatio = it) },
                )

                // ---------- ⑤ 颜色 ----------
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        I18n.t("颜色"),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    // 色块即入口：带棋盘格的半透明预览太复杂，这里用纯色块 + 边框即可
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(draft.color.toInt()))
                            .border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape)
                            .clickable { showColorPicker = true },
                    )
                }

                // ---------- ⑥ 折叠的「其他文字选项」（密度/行间距/词间距/角度/透明度） ----------
                // v0.6.64（用户反馈 2026-12-08）：标题文字的左边距必须与上方「字体大小」
                // 「颜色」「文字」等**完全对齐**。原来这一行自己带了 horizontal = 4.dp 的内边距，
                // 标题被推右 4dp（展开后的滑杆又额外 +4dp），肉眼就是"差了几个像素"。
                // 现在：行内不再加水平内边距，展开内容也不缩进——整组与上面同一条左基线。
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { optionsExpanded = !optionsExpanded }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        I18n.t("其他文字选项"),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        Icons.Default.ExpandMore,
                        contentDescription = if (optionsExpanded) I18n.t("收起") else I18n.t("展开"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp).disclosureArrow(optionsExpanded),
                    )
                }
                Disclosure(optionsExpanded) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        FsSlider(
                            label = I18n.t("密度"),
                            // 密度是"每行想铺几列"，整数
                            valueText = I18n.t("{n} 列").replace("{n}", "${draft.density}"),
                            value = draft.density.toFloat(),
                            range = 1f..8f,
                            onValueChange = {
                                draft = draft.copy(density = it.roundToInt().coerceIn(1, 8))
                            },
                        )
                        FsSlider(
                            label = I18n.t("行间距"),
                            valueText = String.format(java.util.Locale.US, "%.1f×", draft.rowSpacing),
                            value = draft.rowSpacing,
                            range = 1f..4f,
                            onValueChange = { draft = draft.copy(rowSpacing = it) },
                        )
                        FsSlider(
                            label = I18n.t("词间距"),
                            valueText = String.format(java.util.Locale.US, "%.1f×", draft.wordSpacing),
                            value = draft.wordSpacing,
                            range = 0f..3f,
                            onValueChange = { draft = draft.copy(wordSpacing = it) },
                        )
                        FsSlider(
                            label = I18n.t("角度"),
                            valueText = "${draft.angle.roundToInt()}°",
                            value = draft.angle,
                            range = -60f..60f,
                            onValueChange = { draft = draft.copy(angle = it) },
                        )
                        // 透明度（v0.6.58，用户需求 2026-12-05）：在颜色自带 alpha 之上
                        // 再乘一层，0~100%
                        FsSlider(
                            label = I18n.t("透明度"),
                            valueText = "${draft.opacity}%",
                            value = draft.opacity.toFloat(),
                            range = 0f..100f,
                            onValueChange = {
                                draft = draft.copy(opacity = it.roundToInt().coerceIn(0, 100))
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // 重置：回出厂默认（灰半透明、30°、3 列），但保留开关状态——
                // 用户点重置是想"恢复观感"，不是想把功能关掉；「保留无水印照片」
                // 同理（那是存盘策略不是观感），一并保留
                TextButton(onClick = {
                    draft = FullScreenWatermark.DEFAULTS.copy(
                        enabled = draft.enabled,
                        keepCleanCopy = draft.keepCleanCopy,
                    )
                }) { Text(I18n.t("重置")) }
                TextButton(onClick = onDismiss) { Text(I18n.t("取消")) }
                TextButton(onClick = { onConfirm(draft) }) { Text(I18n.t("确定")) }
            }
        },
    )

    if (showColorPicker) {
        com.engcamera.editor.ColorPickerDialog(
            title = I18n.t("全屏水印颜色"),
            initial = draft.color,
            onDismiss = { showColorPicker = false },
            onConfirm = { c ->
                draft = draft.copy(color = c)
                showColorPicker = false
            },
        )
    }
}

/** 面板内的拖动条行：左标签、右数值，下面整行 Slider（与设置抽屉的观感一致） */
@Composable
private fun FsSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                valueText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
