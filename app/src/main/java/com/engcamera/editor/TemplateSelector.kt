package com.engcamera.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.engcamera.data.DynamicValues
import com.engcamera.data.FieldType
import com.engcamera.data.TemplateBackend
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkState
import com.engcamera.data.WatermarkTemplate
import com.engcamera.ui.theme.ChromeScrim
import com.engcamera.ui.ReorderableGrid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.engcamera.watermark.WebTemplateRenderer
import kotlin.math.roundToInt
import com.engcamera.i18n.I18n

/** 模板缩略图/编辑预览共用的示例动态值（虚构，无隐私） */
val SAMPLE_DYNAMIC = DynamicValues(
    time = "2026-10-12 16:30:00",
    location = I18n.t("广东省广州市天河区示例路 88 号 (23.1291,113.2644)"),
    weather = I18n.t("晴 26℃"),
)

/**
 * 水印模板选择器：点击应用，长按拖动所有模板。导入的模板通过卡片右上角按钮删除。
 */
@Composable
fun TemplateSelector(
    visible: Boolean,
    vm: EditorViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    val templates by vm.orderedTemplates.collectAsState()
    var deleteTarget by remember { mutableStateOf<WatermarkTemplate?>(null) }

    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    fun importSucceeded(name: String?) {
        android.widget.Toast.makeText(
            context,
            if (name != null) I18n.t("已导入：{name}").replace("{name}", name) else I18n.t("导入失败：无法识别的模板文本"),
            android.widget.Toast.LENGTH_SHORT,
        ).show()
        if (name != null) {
            showImport = false
            importText = ""
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            val name = text?.let {
                vm.importTemplateText(it, uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: I18n.t("导入模板"))
            }
            importSucceeded(name)
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 遮罩：独立淡入淡出
        androidx.compose.animation.AnimatedVisibility(
            visible = visible,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(ChromeScrim)
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = visible,
            enter = androidx.compose.animation.slideInVertically(
                androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            ) { it / 10 } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)),
            exit = androidx.compose.animation.slideOutVertically(
                androidx.compose.animation.core.tween(160, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            ) { it / 10 } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .fillMaxHeight(0.75f),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 12.dp,
            ) {
                Column(Modifier.padding(16.dp)) {
                    // 头部：标题 | 导入 导出 关闭
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                I18n.t("水印模板"),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                I18n.t("点按切换 · 长按拖动排序"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { showImport = true }) { Text(I18n.t("导入")) }
                        TextButton(onClick = {
                            val data = vm.exportTemplateText()
                            if (data == null) {
                                android.widget.Toast.makeText(context, I18n.t("当前没有可导出的模板"), android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                    as android.content.ClipboardManager
                                cm.setPrimaryClip(android.content.ClipData.newPlainText(I18n.t("engCamera模板"), data.second))
                                android.widget.Toast.makeText(
                                    context,
                                    I18n.t("已复制到剪贴板（{n} 字符），发给他人粘贴导入即可").replace("{n}", "${data.first}"),
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }) { Text(I18n.t("导出")) }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = I18n.t("关闭"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(8.dp))

                    ReorderableGrid(
                        entries = templates,
                        key = { it.id },
                        columns = 3,
                        spacing = 8.dp,
                        onMove = vm::reorderTemplates,
                        modifier = Modifier.weight(1f),
                        reorderEnabled = visible,
                    ) { tpl, movement, lifted ->
                        TemplateCard(
                            template = tpl,
                            selected = tpl.id == state.templateId,
                            modifier = movement,
                            lifted = lifted,
                            onApply = {
                                vm.applyTemplate(tpl.id)
                                onDismiss()
                            },
                            onDelete = { deleteTarget = tpl },
                        )
                    }
                }
            }
        }

        if (showImport) {
            AlertDialog(
                onDismissRequest = { showImport = false },
                title = { Text(I18n.t("导入模板")) },
                text = {
                    Column {
                        Text(
                            I18n.t("粘贴模板文本（JSON 或网页 HTML），也可从文件选择。"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = importText,
                            onValueChange = { importText = it },
                            placeholder = { Text(I18n.t("粘贴到这里")) },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(onClick = {
                            importLauncher.launch(arrayOf("text/*", "application/*"))
                        }) { Text(I18n.t("从文件选择…")) }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = importText.isNotBlank(),
                        onClick = {
                            val name = vm.importTemplateText(importText, I18n.t("导入模板"))
                            importSucceeded(name)
                        },
                    ) { Text(I18n.t("导入")) }
                },
                dismissButton = {
                    TextButton(onClick = { showImport = false }) { Text(I18n.t("取消")) }
                },
            )
        }

        if (deleteTarget != null) {
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text(I18n.t("删除模板")) },
                text = { Text(I18n.t("确定删除导入的模板《{name}》？").replace("{name}", deleteTarget?.name ?: "")) },
                confirmButton = {
                    TextButton(onClick = {
                        vm.deleteUserTemplate(deleteTarget!!.id)
                        deleteTarget = null
                    }) { Text(I18n.t("删除")) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteTarget = null }) { Text(I18n.t("取消")) }
                },
            )
        }
    }
}

private const val Toast_SHORT = 0

/** 三列网格里的单个模板卡片：预览缩略图 + 名称 */
@Composable
private fun TemplateCard(
    template: WatermarkTemplate,
    selected: Boolean,
    modifier: Modifier,
    lifted: Boolean,
    onApply: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (lifted) MaterialTheme.colorScheme.surface else Color.Transparent)
            .clickable(enabled = !lifted, onClick = onApply),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.25f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = if (selected || lifted) 2.dp else 1.dp,
                    color = if (selected || lifted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = RoundedCornerShape(12.dp),
                ),
        ) {
            TemplateThumb(template, Modifier.fillMaxSize().padding(5.dp))
            if (selected) {
                Box(
                    Modifier
                        .align(if (template.builtIn) Alignment.TopEnd else Alignment.TopStart)
                        .padding(5.dp)
                        .size(20.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = I18n.t("当前模板"),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            if (!template.builtIn) {
                IconButton(
                    onClick = onDelete,
                    enabled = !lifted,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(28.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = I18n.t("删除模板") + " " + template.name,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            I18n.t(template.name),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** 模板缩略图：原生直接绘制；网页走 WebView 缓存（miss 时触发渲染，tick 回来重组） */
@Composable
private fun TemplateThumb(template: WatermarkTemplate, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val context = LocalContext.current
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }.roundToInt().coerceAtLeast(1)
        val fakeState = remember(template) {
            // 全量快照模板（导入的）：直接用快照状态（含字段值），缩略图=导出时的样子。
            // 不再强制 maxWidthRatio=1f：缩略图宽度占比须与实际设置一致（用户反馈 2026-10-14）
            template.snapshot ?: WatermarkState(
                templateId = template.id,
                // id 带索引：今日·打卡1 有两个 CUSTOM 字段，裸类型 id 会重复
                fields = template.fields.mapIndexed { idx, it ->
                    WatermarkField(
                        id = "f_${it.type.name.lowercase()}_$idx",
                        type = it.type,
                        label = it.label,
                        value = if (it.type == FieldType.PROJECT_NAME) I18n.t("示例工程") else "",
                        enabled = it.enabled,
                        isTitle = it.isTitle,
                        deletable = it.deletable,
                    )
                },
                style = template.style,
            )
        }
        if (template.backend == TemplateBackend.WEB) {
            // 网页模板按成片参考宽渲染再等比缩放：用缩略图实际宽度会让
            // max-width 内容挤成窄竖条（用户反馈"预览宽度窄过了"）
            val webWidth = 1080
            val tick by WebTemplateRenderer.tick.collectAsState()
            val key = remember(fakeState, template) {
                WebTemplateRenderer.cacheKey(fakeState, template, SAMPLE_DYNAMIC, webWidth)
            }
            // 内存缓存优先；miss 时先显磁盘缓存的上次渲染结果（秒开，避免选择器开一片空白），
            // 后台渲染完成后 tick 重组自动换新图并覆盖写盘
            val bmp = remember(key, tick) { WebTemplateRenderer.current(key) }
            val diskBmp by produceState<android.graphics.Bitmap?>(null, key, bmp == null) {
                value = if (bmp == null) {
                    withContext(Dispatchers.IO) { WebTemplateRenderer.loadThumb(context, template.id) }
                } else null
            }
            LaunchedEffect(key) {
                if (WebTemplateRenderer.current(key) == null) {
                    WebTemplateRenderer.warmAsync(
                        context, key, template, fakeState, SAMPLE_DYNAMIC, webWidth,
                        diskThumbId = template.id,
                    )
                }
            }
            val shown = bmp ?: diskBmp
            if (shown != null) {
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.AutoFixHigh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(22.dp)
                            .alpha(0.4f),
                    )
                }
            }
        } else {
            // 首屏多张缩略图一起进入时不要在滑入动画里同步绘制。
            val block = rememberEditorPreview(fakeState, widthPx, SAMPLE_DYNAMIC)
                ?: return@BoxWithConstraints
            block.glass?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Image(
                bitmap = block.bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
