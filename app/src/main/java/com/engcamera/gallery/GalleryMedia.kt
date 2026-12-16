package com.engcamera.gallery

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.text.format.Formatter
import androidx.exifinterface.media.ExifInterface
import com.engcamera.i18n.I18n
import com.engcamera.util.MediaSaver
import com.engcamera.util.MediaSaver.MediaEntry
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal val MediaEntry.mime
    get() = mimeType.ifBlank { if (isVideo) "video/mp4" else "image/jpeg" }
internal val MediaEntry.durationLabel: String
    get() {
        val seconds = durationMs / 1000
        return if (seconds < 3600) String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
        else
            String.format(
                Locale.US,
                "%d:%02d:%02d",
                seconds / 3600,
                seconds / 60 % 60,
                seconds % 60,
            )
    }

internal fun shareIntent(items: List<MediaEntry>): Intent {
    val first = items.first()
    val many = items.size > 1
    return Intent(if (many) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
        type =
            when {
                !many -> first.mime
                items.all { it.isVideo } -> "video/*"
                items.none { it.isVideo } -> "image/*"
                else -> "*/*"
            }
        if (many)
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, items.mapTo(ArrayList()) { it.uri })
        else putExtra(Intent.EXTRA_STREAM, first.uri)
        clipData =
            ClipData.newRawUri("", first.uri).also { clip ->
                for (i in 1 until items.size) clip.addItem(ClipData.Item(items[i].uri))
            }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

internal fun openSystem(context: Context, entry: MediaEntry) {
    context.startActivity(
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(entry.uri, entry.mime)
            clipData = ClipData.newRawUri("", entry.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    )
}

internal fun readDetails(context: Context, item: MediaEntry): List<Pair<String, String>> =
    buildList {
        add("文件名" to item.name)
        item.projectKey()?.let { add("工程组" to it) }
        add(
            (if (item.takenAtMs > 0) "拍摄时间" else "入库时间") to
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(item.timeMs)
        )
        if (item.isVideo) add("时长" to item.durationLabel)
        val resolver = context.contentResolver
        runCatching {
            resolver.query(item.uri, arrayOf("width", "height", "_size"), null, null, null)?.use { c
                ->
                if (c.moveToFirst()) {
                    val w = c.getInt(0)
                    val h = c.getInt(1)
                    if (w > 0 && h > 0) add("分辨率" to "$w × $h")
                    if (c.getLong(2) > 0)
                        add("文件大小" to Formatter.formatFileSize(context, c.getLong(2)))
                }
            }
        }
        add("保存位置" to item.folder.ifBlank { item.uri.toString() })
        // 只显示系统允许读取的原文件坐标，绝不以手机当前位置补填。
        val coords =
            runCatching {
                    if (item.isVideo) {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, item.uri)
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
                        } finally {
                            retriever.release()
                        }
                    } else
                        resolver.openInputStream(item.uri)?.use {
                            ExifInterface(it).latLong?.let { p ->
                                String.format(Locale.US, "%.6f, %.6f", p[0], p[1])
                            }
                        }
                }
                .getOrNull()
        add("经纬度" to (coords ?: I18n.t("无可读坐标")))
    }

internal fun exportPath(entry: MediaEntry): Pair<String, String> {
    val project =
        entry
            .projectKey()
            ?.let { MediaSaver.sanitizeProjectName(it) }
            ?.takeUnless { it.isBlank() || it.all { c -> c == '.' } } ?: I18n.t("未分组")
    return project to SimpleDateFormat("yyyy-MM-dd", Locale.US).format(entry.timeMs)
}

/** 仅向用户选定的树中新建文档。复用同名目录，永远不打开已有文件写入。 */
internal suspend fun exportMedia(
    context: Context,
    tree: Uri,
    items: List<MediaEntry>,
    progress: (Int) -> Unit,
): Int {
    val resolver = context.contentResolver
    val root =
        DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    // 每层只读一次目录。即使文档提供方没有自动重名处理，也不会请求覆盖。
    class Directory(val uri: Uri) {
        val folders = mutableMapOf<String, Uri>()
        val names = mutableSetOf<String>()
        val ids = mutableSetOf<String>()

        init {
            val children =
                DocumentsContract.buildChildDocumentsUriUsingTree(
                    tree,
                    DocumentsContract.getDocumentId(uri),
                )
            val projection =
                arrayOf(
                    Document.COLUMN_DISPLAY_NAME,
                    Document.COLUMN_MIME_TYPE,
                    Document.COLUMN_DOCUMENT_ID,
                )
            val cursor =
                if (Build.VERSION.SDK_INT >= 26)
                    resolver.query(children, projection, Bundle.EMPTY, null)
                else resolver.query(children, projection, null, null, null)
            checkNotNull(cursor).use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val id = c.getString(2) ?: continue
                    names.add(name.lowercase(Locale.ROOT))
                    ids.add(id)
                    if (c.getString(1) == Document.MIME_TYPE_DIR)
                        folders[name] = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                }
            }
        }

        fun create(name: String, mime: String): Uri {
            val split =
                name.lastIndexOf('.').takeIf { it > 0 && mime != Document.MIME_TYPE_DIR }
                    ?: name.length
            var free = name
            var serial = 1
            while (free.lowercase(Locale.ROOT) in names) {
                free = name.take(split) + " (${serial++})" + name.drop(split)
            }
            val created = checkNotNull(DocumentsContract.createDocument(resolver, uri, mime, free))
            check(ids.add(DocumentsContract.getDocumentId(created)))
            names.add(free.lowercase(Locale.ROOT))
            return created
        }
    }
    val visited = mutableMapOf<Uri, Directory>()
    fun directory(parent: Uri, name: String): Uri {
        val listing = visited.getOrPut(parent) { Directory(parent) }
        return listing.folders.getOrPut(name) { listing.create(name, Document.MIME_TYPE_DIR) }
    }
    var success = 0
    val buffer = ByteArray(128 * 1024)
    items.forEachIndexed { index, item ->
        currentCoroutineContext().ensureActive()
        var pending: Uri? = null
        try {
            val (project, date) = exportPath(item)
            val folder = directory(directory(root, project), date)
            val name =
                item.name.substringAfterLast('/').substringAfterLast('\\').takeUnless {
                    it.isBlank() || it.all { c -> c == '.' }
                } ?: "media_${item.id}"
            val source = resolver.openInputStream(item.uri) ?: error("read")
            source.use { input ->
                val dest = visited.getOrPut(folder) { Directory(folder) }.create(name, item.mime)
                check(dest != item.uri)
                pending = dest
                val output = resolver.openOutputStream(dest) ?: error("write")
                output.use {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        it.write(buffer, 0, read)
                    }
                }
            }
            pending = null
            success++
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 单个文件不可读时继续其余项目。
        } finally {
            pending?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        }
        progress(index + 1)
    }
    return success
}
