package com.engcamera.gallery

import com.engcamera.ui.ScrollingTextField
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.engcamera.i18n.I18n
import com.engcamera.util.MediaSaver.MediaEntry
import java.io.File
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

internal data class MediaWritePermission(val sender: IntentSender?)
internal data class RenameFile(val item: MediaEntry, val target: String)

@Composable
internal fun RenameDialog(items: List<MediaEntry>, close: () -> Unit, submit: (List<RenameFile>, BatchOptions?) -> Unit) {
    val batch = items.size > 1
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var options by rememberSaveable { mutableStateOf(if (batch) BatchOptions.load(context) else BatchOptions()) }
    val next = remember { BatchOptions.prefs(context).getLong("next", -1).takeIf { it >= 0 } }
    var input by rememberSaveable { mutableStateOf(items.first().name) }
    var checking by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val sequence = options.sequence(items.size)
    val pattern = remember(input, options, items.size) {
        if (sequence == null || !options.validTemplate) null
        else RenamePattern(if (batch) options.raw else input, batch, sequence)
    }
    val preview = remember(pattern, items) {
        val targets = RenameTargets()
        items.mapIndexed { index, file ->
            pattern?.next(file.name, file.timeMs, index)?.takeIf { targets.reserve(file.folder, it, file.id) }
        }
    }
    val valid = null !in preview
    val dismiss = { if (!checking) close() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            if (batch) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.t("批量重命名"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Text(I18n.t("已选 {n} 项").replace("{n}", items.size.toString()),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            } else Text(I18n.t("重命名"))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (batch) BatchForm(options, items.size, next) { options = it; error = null }
                else ScrollingTextField(input, { input = it; error = null }, Modifier.fillMaxWidth(),
                    singleLine = true, isError = !valid || error != null, label = { Text(I18n.t("文件名")) })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (valid) {
                    if (batch) RenamePreview(preview, expanded) { expanded = !expanded }
                    else Text(preview.first()!!, color = MaterialTheme.colorScheme.primary)
                } else if (sequence != null) Text(I18n.t("请检查文件名、长度、重复名称或占位符"), color = MaterialTheme.colorScheme.error)
                Text(I18n.t("保留原扩展名。修改文件名可能影响工程筛选。"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button({
            checking = true
            scope.launch {
                try {
                    val files = withContext(Dispatchers.IO) {
                        prepareRename(context, items, requireNotNull(pattern))
                    }
                    submit(files, options.takeIf { batch })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RenameFailure) {
                    error = e.message
                } catch (_: Exception) {
                    error = I18n.t("无法检查同名文件，请检查相册权限")
                } finally {
                    checking = false
                }
            }
        }, enabled = valid && !checking) { Text(I18n.t(if (batch) "重命名" else "确定")) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dismissButton = { TextButton(dismiss, enabled = !checking) { Text(I18n.t("取消")) } },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = !batch),
        modifier = if (batch) Modifier.padding(horizontal = 10.dp).widthIn(max = 520.dp).fillMaxWidth() else Modifier,
    )
}

@Composable
private fun RenamePreview(names: List<String?>, expanded: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    @Composable fun Entry(i: Int) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((i + 1).toString(), Modifier.widthIn(min = 32.dp), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
            Text(names[i]!!, style = MaterialTheme.typography.bodyMedium, color = colors.primary)
        }
    }
    Surface(shape = RoundedCornerShape(12.dp), color = colors.primary.copy(alpha = .055f)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth().clickable(enabled = names.size > 4, onClick = toggle)
                .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(I18n.t("命名预览 · 按选择顺序"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                if (names.size > 4) Text(I18n.t(if (expanded) "收起" else "查看全部"),
                    color = colors.primary, style = MaterialTheme.typography.labelMedium)
            }
            if (expanded) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                    items(names.size) { Entry(it) }
                }
            } else {
                repeat(minOf(3, names.size)) { Entry(it) }
                if (names.size > 3) Entry(names.lastIndex)
            }
        }
    }
}

private class RenameFailure(message: String) : Exception(message)

private fun prepareRename(context: Context, items: List<MediaEntry>, pattern: RenamePattern): List<RenameFile> {
    fun conflict(name: String): Nothing =
        throw RenameFailure(I18n.t("重命名失败，存在同名文件「{name}」，请重新输入").replace("{name}", name))

    val targets = RenameTargets()
    val files = items.mapIndexed { i, item ->
        val name = pattern.next(item.name, item.timeMs, i)
            ?: throw RenameFailure(I18n.t("请检查文件名、长度或占位符"))
        if (!targets.reserve(item.folder, name, item.id)) conflict(name)
        RenameFile(item, name)
    }.filter { it.target != it.item.name }

    // Check the whole batch against the live directory, including files outside the active filter.
    if (Build.VERSION.SDK_INT < 29) {
        for (file in files) {
            if (File(file.item.folder, file.target).exists()) conflict(file.target)
        }
    } else {
        for (folders in files.map { it.item.folder }.distinct().chunked(400)) {
            val cursor = context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                arrayOf("_id", "relative_path", "_display_name"),
                "relative_path IN (" + folders.joinToString(",") { "?" } + ")",
                folders.toTypedArray(), null
            ) ?: error("MediaStore unavailable")
            cursor.use {
                while (it.moveToNext()) {
                    val name = it.getString(2) ?: continue
                    if (targets.conflicts(it.getString(1), name, it.getLong(0))) conflict(name)
                }
            }
        }
    }
    return files
}

internal fun RenameFile.applyTo(context: Context): Boolean {
    val resolver = context.contentResolver
    val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, target) }
    if (Build.VERSION.SDK_INT >= 29) {
        if (resolver.update(item.uri, values, null, null) != 1) return false
        return resolver.query(item.uri, arrayOf("_display_name"), null, null, null)?.use {
            it.moveToFirst() && it.getString(0) == target
        } == true
    }
    // Legacy MediaStore does not move the file when DISPLAY_NAME changes.
    val old = File(item.folder, item.name)
    val dest = File(item.folder, target)
    if (!old.isAbsolute || dest.exists() || !old.renameTo(dest)) return false
    var updated = false
    try {
        values.put("_data", dest.absolutePath)
        updated = resolver.update(item.uri, values, null, null) == 1
        return updated
    } finally {
        if (!updated) dest.renameTo(old)
    }
}
