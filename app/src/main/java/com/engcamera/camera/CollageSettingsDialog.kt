package com.engcamera.camera

import com.engcamera.ui.ScrollingTextField
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.engcamera.data.CollageFieldDef
import com.engcamera.data.CollageSettings
import com.engcamera.data.CollageTemplate
import com.engcamera.i18n.I18n

/** 拍摄页和连拍预览共用的即时设置面板。完成按钮固定，软键盘弹出时表单仍可滚动。 */
@Composable
internal fun CollageSettingsDialog(
    settings: CollageSettings,
    source: CollagePreviewSource,
    onDismiss: () -> Unit,
    onChange: (CollageSettings) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CollageSettingsPanel(settings, source, onDismiss, onChange)
    }
}

@Composable
internal fun CollageSettingsPanel(
    settings: CollageSettings,
    source: CollagePreviewSource,
    onDismiss: () -> Unit,
    onChange: (CollageSettings) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp).widthIn(max = 540.dp).fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.surface,
    ) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.t("拼图模板设置"), Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Button(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                    Icon(Icons.Default.Check, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(I18n.t("完成"))
                }
            }
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(top = 2.dp, bottom = 12.dp),
            ) {
                TemplateChooser(source, settings, onExpand = { expanded = true }, onChange = onChange)
                Spacer(Modifier.height(8.dp))
                ColumnPicker(settings.columns) { onChange(settings.copy(columns = it)) }
                OriginalSwitch(settings, source, onChange)
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = .6f))
                CollageFields(settings, onChange)
            }
        }
    }
    if (expanded) {
        ExpandedPage(source, settings, onClose = { expanded = false })
    }
}

@Composable
private fun TemplateChooser(
    source: CollagePreviewSource,
    settings: CollageSettings,
    onExpand: () -> Unit,
    onChange: (CollageSettings) -> Unit,
) {
    val layout = rememberPageLayout(source, settings)
    val colors = MaterialTheme.colorScheme
    val expandLabel = I18n.t("放大预览")
    val previewLabel = if (source.isSample) I18n.t("示例预览") else I18n.t("成片预览")
    // 短宽拼图横向通栏。长图在左侧按真实页宽展示开头，点开可滚动查看全部内容。
    val wide = layout.gridH < layout.pageW * .72f
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 386 ||
        LocalDensity.current.fontScale > 1.08f
    val preview: @Composable (Modifier) -> Unit = { modifier ->
        Column(
            modifier.clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceContainer)
                .border(1.dp, colors.outlineVariant.copy(alpha = .6f), RoundedCornerShape(12.dp))
                .clickable(onClickLabel = expandLabel, onClick = onExpand),
        ) {
            CollagePage(
                source, layout, settings.template,
                Modifier.fillMaxWidth().then(
                    if (wide) Modifier.heightIn(max = 212.dp) else Modifier.weight(1f),
                ),
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    previewLabel,
                    Modifier.weight(1f),
                    color = colors.onSurfaceVariant, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (I18n.isZh()) {
                    Text(I18n.t("{n}张").replace("{n}", source.items.size.toString()),
                        color = colors.onSurfaceVariant, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                }
                Icon(Icons.Default.OpenInFull, expandLabel, Modifier.size(16.dp), tint = colors.primary)
            }
        }
    }
    val choice: @Composable (CollageTemplate, Modifier) -> Unit = { template, modifier ->
        val selected = settings.template == template
        val shape = RoundedCornerShape(10.dp)
        val name = I18n.t(template.displayName)
        Row(
            modifier.clip(shape)
                .background(if (selected) colors.primaryContainer else colors.surfaceContainerLow)
                .then(if (selected) Modifier.border(1.5.dp, colors.primary, shape) else Modifier)
                .selectable(selected, role = Role.RadioButton) {
                    if (!selected) onChange(settings.copy(templateId = template.id))
                }
                .padding(horizontal = if (wide || narrow) 5.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide || narrow) 4.dp else 7.dp),
        ) {
            // 选择项也显示照片和真实页眉。缩略图只排前四张，避免为每个按钮处理整批照片。
            if (!wide) {
                TemplateThumbnail(source, settings, template)
            }
            Text(
                name, modifier = Modifier.weight(1f),
                textAlign = if (wide) TextAlign.Center else TextAlign.Start,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                fontSize = 13.sp, lineHeight = 15.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (selected && !narrow && !wide) {
                Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = colors.primary)
            }
        }
    }
    if (wide) {
        preview(Modifier.fillMaxWidth())
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            for (group in CollageTemplate.ordered.chunked(if (I18n.isZh()) 3 else 2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    group.forEach { template ->
                        choice(template, Modifier.weight(1f).heightIn(min = 44.dp).padding(top = 4.dp))
                    }
                }
            }
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            preview(Modifier.weight(if (I18n.isZh()) 1.29f else 1f).height(272.dp))
            Column(
                Modifier.weight(1f).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CollageTemplate.ordered.forEach { choice(it, Modifier.fillMaxWidth().height(42.dp)) }
            }
        }
    }
}

@Composable
private fun ColumnPicker(columns: Int, onChange: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(I18n.t("拼图列数"), fontWeight = FontWeight.Medium, fontSize = 14.sp)
        Spacer(Modifier.width(14.dp))
        Row(
            Modifier.weight(1f).selectableGroup().clip(RoundedCornerShape(12.dp))
                .background(colors.surfaceContainer).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (n in 1..4) {
                val selected = n == columns
                val ink = if (selected) colors.onPrimary else colors.onSurfaceVariant
                val label = I18n.t("{n} 列").replace("{n}", n.toString())
                Row(
                    Modifier.weight(1f).heightIn(min = 38.dp).clip(RoundedCornerShape(9.dp))
                        .background(if (selected) colors.primary else Color.Transparent)
                        .semantics { contentDescription = label }
                        .selectable(selected, role = Role.RadioButton) { onChange(n) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Canvas(Modifier.size(17.dp, 14.dp)) {
                        val gap = 1.5.dp.toPx()
                        val w = (size.width - (n - 1) * gap) / n
                        repeat(n) {
                            drawRoundRect(ink, Offset(it * (w + gap), 0f), Size(w, size.height), CornerRadius(1.dp.toPx()))
                        }
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(n.toString(), color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun OriginalSwitch(
    settings: CollageSettings,
    source: CollagePreviewSource,
    onChange: (CollageSettings) -> Unit,
) {
    val enabled = settings.keepCameraOriginals
    val count = settings.originalsFor(source.photos).size
    Row(
        Modifier.fillMaxWidth().heightIn(min = 62.dp)
            .toggleable(enabled, role = Role.Switch) { onChange(settings.copy(keepCameraOriginals = it)) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(I18n.t("保留拍照原图"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    enabled && !source.isSample && count == 0 -> I18n.t("本次全来自相册，不重复保存")
                    enabled && count > 0 -> I18n.t("生成时另存 {n} 张无水印原图，跳过相册图片").replace("{n}", "$count")
                    else -> I18n.t("生成时另存无水印原图，跳过相册图片")
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = enabled, onCheckedChange = null)
    }
}

@Composable
private fun CollageFields(settings: CollageSettings, onChange: (CollageSettings) -> Unit) {
    val template = settings.template
    val fields = remember(template) { CollageSettings.fieldsOf(template) }
    val colors = MaterialTheme.colorScheme
    if (template.hasHeader) {
        key(template) {
            val defaultTitle = CollageSettings.defaultTitleOf(template)
            ScrollingTextField(
                value = settings.titles[template.id] ?: defaultTitle,
                onValueChange = { onChange(settings.copy(titles = settings.titles + (template.id to it))) },
                label = { Text(I18n.t("大标题")) }, placeholder = { Text(defaultTitle) },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(10.dp), singleLine = true,
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(I18n.t("显示字段"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        val help = when {
            fields.any { it.key == "place" } -> I18n.t("日期、地点自动获取")
            fields.any { it.key == "date" } -> I18n.t("日期自动获取")
            else -> null
        }
        if (help != null) Text(help, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (fields.size == 1) FieldToggle(fields.first(), settings, onChange, Modifier.widthIn(min = 100.dp))
    }
    if (fields.size > 1) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val perRow = if (fields.size == 6 && I18n.isZh() && maxWidth >= 300.dp * LocalDensity.current.fontScale) 3 else 2
            Column {
                fields.chunked(perRow).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        group.forEach { FieldToggle(it, settings, onChange, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    fields.filter { !it.auto && settings.enabledOf(it) }.forEach { def ->
        key(def.key) {
            ScrollingTextField(
                value = settings.valueOf(def),
                onValueChange = { onChange(settings.copy(fieldValues = settings.fieldValues + (def.key to it))) },
                singleLine = def.key != "note", maxLines = if (def.key == "note") 4 else 1,
                label = { Text(I18n.t(def.label)) }, placeholder = { Text(I18n.t("选填")) },
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                shape = RoundedCornerShape(10.dp),
            )
        }
    }
}

@Composable
private fun FieldToggle(
    field: CollageFieldDef,
    settings: CollageSettings,
    onChange: (CollageSettings) -> Unit,
    modifier: Modifier,
) {
    val checked = settings.enabledOf(field)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.heightIn(min = 44.dp)
            .toggleable(checked, role = Role.Checkbox) { onChange(settings.copy(fieldEnabled = settings.fieldEnabled + (field.key to it))) }
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (checked) colors.primaryContainer.copy(alpha = .68f) else colors.surfaceContainer)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            if (checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
            null, Modifier.size(16.dp), tint = if (checked) colors.primary else colors.outline,
        )
        Text(I18n.t(field.label), fontSize = 13.sp, lineHeight = 18.sp,
            color = if (checked) colors.onPrimaryContainer else colors.onSurfaceVariant)
    }
}

@Composable
private fun ExpandedPage(source: CollagePreviewSource, settings: CollageSettings, onClose: () -> Unit) {
    val layout = rememberPageLayout(source, settings)
    var zoomed by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (source.isSample) I18n.t("示例预览") else I18n.t("成片预览"),
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOfNotNull(I18n.t(settings.template.displayName),
                                I18n.t("{n} 列").replace("{n}", settings.columns.toString()),
                                if (source.isSample) null else "${layout.pageW} × ${layout.pageH}").joinToString("  ·  "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { zoomed = !zoomed }) { Text(if (zoomed) "1×" else "2×") }
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, I18n.t("关闭")) }
                }
                CollagePage(source, layout, settings.template, Modifier.fillMaxSize(), zoom = if (zoomed) 2f else 1f)
            }
        }
    }
}
