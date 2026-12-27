package com.engcamera.gallery

import com.engcamera.ui.ScrollingTextField
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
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
internal fun RenameDialog(items: List<MediaEntry>, close: () -> Unit, submit: (List<RenameFile>) -> Unit) {
    val batch = items.size > 1
    var input by rememberSaveable { mutableStateOf(if (batch) "{time}_{num}" else items.first().name) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val preview = remember(input, items) {
        val pattern = RenamePattern(input, batch)
        items.take(2).mapIndexed { i, file -> pattern.next(file.name, file.timeMs, i) }
    }
    val valid = null !in preview
    AlertDialog(
        onDismissRequest = close,
        title = { Text(I18n.t(if (batch) "批量重命名" else "重命名")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScrollingTextField(input, { input = it; error = null }, Modifier.fillMaxWidth(),
                    enabled = !checking, singleLine = true, isError = !valid || error != null,
                    label = { Text(I18n.t(if (batch) "文件名模板" else "文件名")) })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (batch) Text(I18n.t("{num} 按选择顺序从 001 递增，{time} 为拍摄时间（缺失时用入库时间）。未填写占位符时自动在末尾添加 {num}。"))
                Text(I18n.t("保留原扩展名。修改文件名可能影响工程筛选。"), style = MaterialTheme.typography.bodySmall)
                if (valid) Text(preview.joinToString("\n"), color = MaterialTheme.colorScheme.primary)
                else Text(I18n.t("请检查文件名、长度或占位符"), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton({
            checking = true
            scope.launch {
                try {
                    val pattern = RenamePattern(input, batch)
                    input = pattern.template
                    val files = withContext(Dispatchers.IO) {
                        prepareRename(context, items, pattern)
                    }
                    submit(files)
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
        }, enabled = valid && !checking) { Text(I18n.t("确定")) } },
        dismissButton = { TextButton(close) { Text(I18n.t("取消")) } },
    )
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
