package com.engcamera.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.engcamera.data.ImagePositionMode
import com.engcamera.data.WatermarkField
import com.engcamera.i18n.I18n
import com.engcamera.ui.Disclosure
import com.engcamera.ui.disclosureArrow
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
 * @param onConfirmImageAndSave 编辑图片字段时的「确定并保存」：保存后直接回相机页
 *        （v0.6.63，用户需求 2026-12-09：确定回水印编辑器，确定并保存回首页）
 * @param initialPick 从文字字段的「添加图片」过来时带上的相册图：对话框一出现就存盘，
 *        让普通字段可以就地转成图片字段（用户需求 2026-12-09）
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
    onConfirmImageAndSave: (WatermarkField) -> Unit = {},
    initialPick: Uri? = null,
) {
    // 文字形态的输入框初值取自原字段：普通字段「添加图片」转过来时，万一存图失败
    // 退回文字形态，用户看到的还是自己原来的标签/内容（不会被清空）
    var label by remember(existingImage?.id) { mutableStateOf(existingImage?.label.orEmpty()) }
    var value by remember(existingImage?.id) { mutableStateOf(existingImage?.value.orEmpty()) }
    // 图片形态的字段草稿（非空 = 图片形态）
    var image by remember(existingImage?.id) { mutableStateOf(existingImage) }
    var confirmReset by remember { mutableStateOf(false) }
    var optionsOpen by remember { mutableStateOf(false) }
    // 带图进来（就地转换）时一开框就在存盘，直接把加载态点亮，避免闪一下「点击选择图片」
    var saving by remember { mutableStateOf(initialPick != null) }

    // 已有图片 = 编辑；否则是**新加图片**（含把普通文字字段就地转成图片字段）。
    // 两者的按钮语义不同（用户需求 2026-12-09）：新加→「添加」直接回首页看效果；
    // 编辑→「确定」回水印编辑器，另有「确定并保存」直接回首页。
    val hasImage = existingImage?.imageFile?.isNotBlank() == true

    /**
     * 字段上是否**缓存着原文字内容**（用户需求 2026-12-09）。
     *
     * 普通文字字段「添加图片」就地转换时，原 label/value 一直留在字段上：
     * 图片形态下不渲染、列表里也不显示，就等着「删图切回文字字段」时还原。
     * 所以重置文案要说「还原」而不是「清空」。
     */
    val hasCachedText = existingImage != null && existingImage.imageFile.isNotBlank() &&
        existingImage.label.isNotBlank() && existingImage.label != "图片水印"

    /** 存盘成功后把文件名/大小比例写进草稿（首次进入时创建图片字段草稿） */
    fun applySavedImage(name: String, ratio: Float) {
        val base = image ?: WatermarkField(
            id = "c_${System.currentTimeMillis()}",
            type = FieldType.IMAGE,
            // 不能用「图片」当标签：词典里它是「Photos」（相册语境），行标题会翻错
            label = "图片水印",
            value = "",
            // 默认贴在**水印块上方**（用户原话「贴着蓝线上方放一张图片」）；
            // 图片太大压不住边时可以拖，也可以点 9 宫格换位置
            imageX = com.engcamera.watermark.ImageWatermark.DEFAULT_X,
            imageY = com.engcamera.watermark.ImageWatermark.DEFAULT_Y,
        )
        image = base.copy(
            imageFile = name,
            imageSize = ratio,
            // 普通文字字段就地转图片时草稿的类型还是 NOTE/CUSTOM，必须在这里改成 IMAGE
            // （否则「确定」写回的是个带图片文件名却仍按文字渲染的字段）。
            //
            // v0.6.63 修订（用户需求 2026-12-09）：**标签与内容原样保留**——它们是
            // 「用户原来写的文字」的缓存，图片形态下不参与渲染（渲染器过滤掉 IMAGE），
            // 也不显示在列表里（列表对图片行固定显示「图片水印」+ 尺寸）。
            // 用户删掉图片切回文字字段时，这两项就是被恢复的原内容。
            type = FieldType.IMAGE,
        )
    }

    fun savePicked(uri: Uri) {
        saving = true
        onSaveImage(uri) { name, ratio ->
            saving = false
            if (name.isBlank()) return@onSaveImage
            applySavedImage(name, ratio)
        }
    }

    // 从普通字段的「添加图片」进来时，相册图在进入对话框前就选好了——这里补存盘
    // （只跑一次：initialPick 不变则不重复存）
    LaunchedEffect(initialPick) {
        val uri = initialPick ?: return@LaunchedEffect
        savePicked(uri)
    }

    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        savePicked(uri)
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
            text = {
                Text(
                    // 有缓存文字（原文字字段转来的）→ 切回时内容会恢复，别吓用户说会清空
                    if (hasCachedText) {
                        I18n.t("将清除已选择的图片，这个字段会还原为原来的文字字段。")
                    } else {
                        I18n.t("将清除已选择的图片，这个字段会变回文字字段（内容为空）。")
                    },
                )
            },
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
    EditorDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.t(if (existingImage != null) "编辑字段" else "添加字段"))
                Spacer(Modifier.weight(1f))
                if (img != null) {
                    TextButton(onClick = { confirmReset = true }) { Text(I18n.t("重置")) }
                } else {
                    // v0.6.63 修订（用户反馈 2026-12-09）：新增字段时也要有图标，
                    // 与「编辑字段」标题栏里的「添加图片」保持同一视觉（原来只有纯文字）
                    TextButton(onClick = { launchPicker() }, enabled = !saving) {
                        Icon(
                            Icons.Default.AddPhotoAlternate,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(I18n.t("添加图片"))
                    }
                }
            }
        },
        text = {
            if (img == null) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                    // 动画限制在固定的 Dialog 窗口内，避免每帧重建窗口阴影。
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
                            Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp).disclosureArrow(optionsOpen),
                        )
                    }
                    Disclosure(optionsOpen) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            ImageAnchorGrid(
                                field = img,
                                onPick = { nx, ny ->
                                    image = img.copy(
                                        imagePosition = ImagePositionMode.FRAME_GRID,
                                        imageX = nx,
                                        imageY = ny,
                                    )
                                },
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
                    }
                }
            }
        },
        confirmButton = {
            // 按钮组语义（用户需求 2026-12-09）：
            // - 新加图片 → 单个「添加」，保存后**直接回首页**，让用户第一时间看到图片
            // - 编辑已有图片 → 「取消 / 确定（回水印编辑器）/ 确定并保存（回首页）」
            // - 文字形态 → 「取消 / 确定」或（新增）「取消 / 添加」
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DialogActionText(I18n.t("取消"), onDismiss)
                val cur = image
                if (cur != null) {
                    if (hasImage) {
                        // 编辑图片字段：确定 = 只回编辑器（用户还要继续调其他字段）
                        DialogActionText(I18n.t("确定")) {
                            if (cur.imageFile.isBlank()) onDismiss() else onConfirmImage(cur)
                        }
                        // 确定并保存：回首页（与文字字段的「确定并保存」同语义）
                        DialogActionText(I18n.t("确定并保存")) {
                            if (cur.imageFile.isBlank()) onDismiss() else onConfirmImageAndSave(cur)
                        }
                    } else {
                        // 新加图片：添加即回首页（用户需求：第一时间看到添加的图片）
                        DialogActionText(I18n.t("添加")) {
                            if (cur.imageFile.isBlank()) {
                                // 还没选图就点确定：没意义，等同取消（不落一个空图片字段）
                                onDismiss()
                            } else {
                                onConfirmImageAndSave(cur)
                            }
                        }
                    }
                } else {
                    DialogActionText(I18n.t(if (existingImage != null) "确定" else "添加")) {
                        onConfirmText(FieldType.NOTE, label, value)
                    }
                }
            }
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
    // 像素尺寸（用户需求 2026-12-09）：只读文件头，不解码
    val dim = remember(fileName) {
        com.engcamera.util.WatermarkImageStore.dimensionsOf(fileName)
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
        // 尺寸角标（左下角）：与编辑器列表里的副行同口径
        if (dim != null) {
            Text(
                "${dim.first}px × ${dim.second}px",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0x99000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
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

/** 以正立取景框为参照。拖动形成自由位置以后，不再高亮一个并未吸附的格子。 */
@Composable
private fun ImageAnchorGrid(field: WatermarkField, onPick: (Float, Float) -> Unit) {
    val stops = listOf(0f, 0.5f, 1f)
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
        stops.forEach { gy ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                stops.forEach { gx ->
                    val selected = field.imagePosition == ImagePositionMode.FRAME_GRID &&
                        field.imageX == gx && field.imageY == gy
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
        Text(
            I18n.t("按取景框定位"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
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
