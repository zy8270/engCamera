package com.engcamera.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.engcamera.data.FieldType
import com.engcamera.data.WatermarkField
import com.engcamera.i18n.I18n
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 添加字段 / 编辑图片字段对话框（v0.6.63，用户需求 2026-12-08）。
 *
 * 两个形态：
 * - **文字**（默认）：标签 + 内容两个输入框，右上角「添加图片」→ 拉起相册；
 * - **图片**：图片预览（右上角红 X）+ 透明度拉杆 + 折叠的「位置 / 图片大小」，
 *   右上角变成「重置」（= 改回文字字段，会丢图，二次确认）。
 *
 * 编辑已有的图片字段（[existingImage] 非空）直接以图片形态打开，确定=保存改动，
 * 重置=把该字段改回空文字字段。
 *
 * @param onSaveImage 选图后存盘（IO 在 VM 里做），回调 (文件名, 建议大小比例)
 */
@Composable
fun AddFieldDialog(
    onDismiss: () -> Unit,
    onSaveImage: (Uri, (String, Float) -> Unit) -> Unit,
    onConfirmText: (FieldType, String, String) -> Unit,
    onConfirmImage: (WatermarkField) -> Unit,
    /** 编辑已有图片字段时传该字段；null = 新增 */
    existingImage: WatermarkField? = null,
    /** 图片形态「重置」→ 改回空文字字段（编辑模式用；新增模式只回到文字输入框） */
    onResetToText: (WatermarkField) -> Unit = {},
) {
    var label by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    // 图片形态的字段草稿（非空 = 图片形态）
    var image by remember(existingImage?.id) { mutableStateOf(existingImage) }
    var confirmReset by remember { mutableStateOf(false) }
    var optionsOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        saving = true
        onSaveImage(uri) { name, ratio ->
            saving = false
            if (name.isBlank()) return@onSaveImage
            image = (image ?: WatermarkField(
                id = "c_${System.currentTimeMillis()}",
                type = FieldType.IMAGE,
                // 不能用「图片」当标签：词典里它是「Photos」（相册语境），行标题会翻错
                label = "图片水印",
                value = "",
                // 默认贴在**水印块上方**（用户原话「贴着蓝线上方放一张图片」）；
                // 图片太大压不住边时可以拖，也可以点 9 宫格换位置
                imageX = com.engcamera.watermark.ImageWatermark.DEFAULT_X,
                imageY = com.engcamera.watermark.ImageWatermark.DEFAULT_Y,
            )).copy(imageFile = name, imageSize = ratio)
        }
    }
    val launchPicker = {
        pickLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    // 重置二次确认（会丢图，按项目惯例必须确认）
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(I18n.t("改用文字字段？")) },
            text = { Text(I18n.t("将清除已选择的图片，这个字段会变回文字字段（内容为空）。")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    val cur = image
                    if (existingImage != null && cur != null) {
                        onResetToText(cur)
                    } else {
                        image = null
                        label = ""
                        value = ""
                    }
                }) { Text(I18n.t("确定")) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(I18n.t("取消")) }
            },
        )
    }

    val img = image
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.t(if (existingImage != null) "编辑字段" else "添加字段"))
                Spacer(Modifier.weight(1f))
                if (img != null) {
                    TextButton(onClick = { confirmReset = true }) { Text(I18n.t("重置")) }
                } else {
                    TextButton(onClick = { launchPicker() }, enabled = !saving) {
                        Text(I18n.t("添加图片"))
                    }
                }
            }
        },
        text = {
            if (img == null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text(I18n.t("标签（不填默认为备注）")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text(I18n.t("内容（可不填）")) },
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ImagePreviewBox(
                        fileName = img.imageFile,
                        saving = saving,
                        onReplace = { launchPicker() },
                        onClear = { confirmReset = true },
                    )
                    // 只有透明度放在外面，其余折叠（用户指定版式）
                    LabeledSlider(
                        label = I18n.t("透明度"),
                        valueText = "${img.imageOpacity}%",
                        value = img.imageOpacity.toFloat(),
                        range = 10f..100f,
                        onChange = { v ->
                            image = img.copy(imageOpacity = v.roundToInt().coerceIn(10, 100))
                        },
                    )
                    // 折叠：位置（9 宫格）+ 图片大小
                    //
                    // ⚠ 这里**不能**用 AnimatedVisibility / animateContentSize 做高度动画
                    // （v0.6.67 修「展开时很卡、一闪一闪」）：AlertDialog 的窗口是
                    // wrap_content，内容高度每帧变化 = 窗口每帧重新测量布局 + Surface
                    // 阴影重算，在 vivo/MIUI 上表现为明显闪烁。直接切换只触发一次布局。
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { optionsOpen = !optionsOpen }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            I18n.t("位置与大小"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            if (optionsOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (optionsOpen) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            ImageAnchorGrid(
                                x = img.imageX,
                                y = img.imageY,
                                onPick = { nx, ny -> image = img.copy(imageX = nx, imageY = ny) },
                            )
                            Spacer(Modifier.height(8.dp))
                            LabeledSlider(
                                label = I18n.t("图片大小"),
                                valueText = "${(img.imageSize * 100).roundToInt()}%",
                                value = img.imageSize,
                                range = 0.05f..1.2f,
                                onChange = { v -> image = img.copy(imageSize = v) },
                            )
                        }
                    }                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cur = image
                if (cur != null) {
                    if (cur.imageFile.isBlank()) {
                        // 还没选图就点确定：没意义，等同取消（不落一个空图片字段）
                        onDismiss()
                    } else {
                        onConfirmImage(cur)
                    }
                } else {
                    onConfirmText(FieldType.NOTE, label, value)
                }
            }) { Text(I18n.t(if (existingImage != null) "确定" else "添加")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(I18n.t("取消")) }
        },
    )
}

/** 图片预览（右上角红 X；点图片本身可换图） */
@Composable
private fun ImagePreviewBox(
    fileName: String,
    saving: Boolean,
    onReplace: () -> Unit,
    onClear: () -> Unit,
) {
    val bmp = remember(fileName) {
        com.engcamera.util.WatermarkImageStore.current(fileName)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(170.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { if (!saving) onReplace() },
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null && !bmp.isRecycled) {
            val image = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(6.dp),
            )
        } else {
            Text(
                I18n.t(if (saving) "正在读取图片…" else "点击选择图片"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (bmp != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0xF2E53935))
                    .clickable { onClear() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = I18n.t("删除"),
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

/** 图片相对水印块的位置 9 宫格（**水印块是母体**，用户 2026-12-08 定版）。
 *
 * 图片位置存在水印块自身坐标系里，按块旋转角在物理像素空间旋转，
 * 所以手机横过来、倒过来，图片与块的相对位置都不变。
 * 格子语义：
 * - 上排 = 水印块**上方**（y 为负，越上越远）；中排 = 块内；下排 = 块**下方**
 * - 左右同理（x 超出 0..1 = 块外侧）
 * 选中态按最近格判定。 */
@Composable
private fun ImageAnchorGrid(x: Float, y: Float, onPick: (Float, Float) -> Unit) {
    // x: -0.4=块左侧、0.5=块内居中、1.4=块右侧
    // y: -0.5=图片底边贴块顶沿（默认）、0.5=块内、1.5=图片顶边贴块底沿
    val xs = listOf(-0.4f, 0.5f, 1.4f)
    val ys = listOf(-0.5f, 0.5f, 1.5f)
    val labels = listOf(
        I18n.t("左上"), I18n.t("上"), I18n.t("右上"),
        I18n.t("左"), I18n.t("中"), I18n.t("右"),
        I18n.t("左下"), I18n.t("下"), I18n.t("右下"),
    )
    Column(
        Modifier
            .fillMaxWidth(0.62f)
            .height(180.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        var idx = 0
        ys.forEach { gy ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                xs.forEach { gx ->
                    val selected = abs(x - gx) < 0.5f && abs(y - gy) < 0.6f
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            .border(
                                width = if (selected) 0.dp else 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(6.dp),
                            )
                            .clickable { onPick(gx, gy) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            labels[idx],
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    idx++
                }
            }
        }
        // 说明「上」= 块上方（默认位置就贴在那里）
        Text(
            I18n.t("「上」= 水印块上方；「中」= 块内"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Text(
            "$label $valueText",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
        )
    }
}
