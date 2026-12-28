package com.engcamera.util

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.engcamera.data.CollageItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.engcamera.i18n.I18n

/**
 * MediaStore 读写：成片统一保存到 DCIM/Camera/，文件名前缀 engCamera_
 * （计划书 2.3；相册页按同样规则过滤）。
 */
object MediaSaver {

    const val RELATIVE_DIR = "DCIM/Camera/"
    const val FILE_PREFIX = "engCamera_"

    data class MediaEntry(
        val id: Long,
        val uri: Uri,
        val isVideo: Boolean,
        val name: String,
        val dateAdded: Long,
        val durationMs: Long,
        val mimeType: String,
        /** 拍摄时间（毫秒），部分来源可能为 0 */
        val takenAtMs: Long = 0L,
        val folder: String = "",
        val modified: Long = 0L,
        val generation: Long = 0L,
    )

    /** 排序键：优先拍摄时间，缺失回退入库时间（相册从新到旧） */
    private fun MediaEntry.sortKey(): Long = if (takenAtMs > 0) takenAtMs else dateAdded * 1000

    /** 工程组名进文件名前先清理：去掉文件系统非法字符，空白转下划线，限长避免超长文件名 */
    internal fun sanitizeProjectName(raw: String): String =
        raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "")
            .replace(Regex("\\s+"), "_")
            .trim('_')
            .take(24)

    /** engCamera_工程组名称_yyyyMMdd_HHmmss.ext；工程组名为空时退回 engCamera_yyyyMMdd_HHmmss.ext */
    fun timeStampName(ext: String, projectName: String? = null): String {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val group = sanitizeProjectName(projectName.orEmpty())
        return if (group.isEmpty()) "$FILE_PREFIX$ts.$ext" else "$FILE_PREFIX${group}_$ts.$ext"
    }

    /** 保存水印成片 JPEG，返回 Uri。takenAtMs 显式写入 DATE_TAKEN（不写则由系统猜，双张保存时排序不稳定）。
     *  quality 默认 95（拍照链路沿用）；拼图用 98，避免"拼"这一步再叠一代明显压缩（v0.6.19） */
    suspend fun saveBitmap(
        context: Context,
        bitmap: Bitmap,
        takenAtMs: Long? = null,
        treeUri: Uri? = null,
        projectName: String? = null,
        quality: Int = 95,
    ): Uri = withContext(Dispatchers.IO) {
        val filename = timeStampName(if (treeUri == null) "jpg" else "jpeg", projectName)
        writeJpeg(context, treeUri, filename, takenAtMs) { out ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) { I18n.t("无法写入照片") }
        }
    }

    /**
     * 不解码、不二次压缩原图，保留拍照 JPEG 及 EXIF。原图先写，合成图最后写。
     * 仅登记本批新建的 Uri，取消或失败时尝试撤回，保留连拍缓存供重试。
     */
    internal suspend fun saveCollage(
        context: Context,
        page: Bitmap,
        originals: List<CollageItem>,
        treeUri: Uri?,
        projectName: String?,
        onOriginal: (Int) -> Unit,
    ) {
        val created = mutableListOf<Uri>()
        val record: (Uri) -> Unit = { created.add(it) }
        try {
            withContext(Dispatchers.IO) {
                val name = timeStampName(if (treeUri == null) "jpg" else "jpeg", projectName)
                originals.forEachIndexed { index, item ->
                    ensureActive()
                    check(!item.fromGallery)
                    onOriginal(index + 1)
                    val suffix = (index + 1).toString().padStart(3, '0')
                    val originalName = name.substringBeforeLast('.') + "_original_$suffix.jpg"
                    val captured = item.file.lastModified().takeIf { it > 0 }
                    writeJpeg(context, treeUri, originalName, captured, record, waitForScan = false) { out ->
                        val bytes = item.file.inputStream().use { it.copyTo(out) }
                        check(bytes > 0 && bytes == item.file.length()) { I18n.t("无法写入照片") }
                    }
                }
                ensureActive()
                writeJpeg(context, treeUri, name, System.currentTimeMillis(), record) { out ->
                    check(page.compress(Bitmap.CompressFormat.JPEG, 98, out)) { I18n.t("无法写入照片") }
                }
                ensureActive()
            }
        } catch (failure: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) {
                created.asReversed().forEach { uri ->
                    runCatching {
                        if (treeUri == null) context.contentResolver.delete(uri, null, null)
                        else DocumentsContract.deleteDocument(context.contentResolver, uri)
                    }.onFailure { failure.addSuppressed(it) }
                }
            }
            throw failure
        }
    }

    internal suspend fun saveEncodedPhoto(
        context: Context, file: java.io.File, takenAtMs: Long, treeUri: Uri?, projectName: String?,
    ): Uri {
        val name = timeStampName(if (treeUri == null) "jpg" else "jpeg", projectName)
        var pending: Uri? = null
        try {
            return writeJpeg(context, treeUri, name, takenAtMs, onCreated = { pending = it }) { out ->
                file.inputStream().use { it.copyTo(out) }
            }
        } catch (t: Throwable) {
            pending?.let { uri ->
                runCatching {
                    if (treeUri == null) context.contentResolver.delete(uri, null, null)
                    else DocumentsContract.deleteDocument(context.contentResolver, uri)
                }
            }
            throw t
        }
    }

    private suspend fun writeJpeg(
        context: Context,
        treeUri: Uri?,
        name: String,
        takenAtMs: Long?,
        onCreated: (Uri) -> Unit = {},
        waitForScan: Boolean = true,
        write: (java.io.OutputStream) -> Unit,
    ): Uri {
        if (treeUri != null) {
            return saveToTree(context, treeUri, "image/jpeg", takenAtMs, name, onCreated, waitForScan, write)
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            takenAtMs?.let { put(MediaStore.MediaColumns.DATE_TAKEN, it) }
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error(I18n.t("MediaStore 插入失败"))
        onCreated(uri)
        resolver.openOutputStream(uri)?.use(write) ?: error(I18n.t("无法写入照片"))
        if (Build.VERSION.SDK_INT >= 29) {
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, done, null, null) > 0) { I18n.t("无法写入照片") }
        }
        return uri
    }

    /** 把缓存中的录像文件转存进 MediaStore，返回 Uri。takenAtMs 同 saveBitmap */
    suspend fun saveVideoFile(
        context: Context,
        src: File,
        takenAtMs: Long? = null,
        treeUri: Uri? = null,
        projectName: String? = null,
    ): Uri = withContext(Dispatchers.IO) {
        if (treeUri != null) {
            val doc = saveToTree(context, treeUri, "video/mp4", takenAtMs, timeStampName("mp4", projectName)) { out ->
                src.inputStream().use { it.copyTo(out) }
            }
            src.delete()
            return@withContext doc
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, timeStampName("mp4", projectName))
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            takenAtMs?.let { put(MediaStore.MediaColumns.DATE_TAKEN, it) }
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error(I18n.t("MediaStore 插入失败"))
        resolver.openOutputStream(uri)?.use { out ->
            src.inputStream().use { it.copyTo(out) }
        } ?: error(I18n.t("无法写入视频"))
        if (Build.VERSION.SDK_INT >= 29) {
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        }
        src.delete()
        uri
    }


    /** 写入用户自选目录（SAF tree），返回 document Uri 并触发媒体扫描；失败抛异常由调用方兜底 */
    private suspend fun saveToTree(
        context: Context,
        treeUri: Uri,
        mime: String,
        takenAtMs: Long?,
        name: String,
        onCreated: (Uri) -> Unit = {},
        waitForScan: Boolean = true,
        write: (java.io.OutputStream) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val treeDoc = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val doc = DocumentsContract.createDocument(resolver, treeDoc, mime, name)
            ?: error(I18n.t("无法在所选目录创建文件"))
        onCreated(doc)
        resolver.openOutputStream(doc)?.use { out -> write(out) } ?: error(I18n.t("无法写入所选目录"))
        // 等媒体扫描完成拿到 MediaStore Uri（缩略图/相册立即可见）；3 秒超时回退 document uri
        val mediaUri: Uri? = if (!waitForScan) {
            // 原图批量写入时不逐张等待媒体扫描。
            MediaScannerConnection.scanFile(context, arrayOf(doc.toString()), arrayOf(mime), null)
            null
        } else withTimeoutOrNull(3000) {
            suspendCancellableCoroutine<Uri?> { cont ->
                MediaScannerConnection.scanFile(context, arrayOf(doc.toString()), arrayOf(mime)) { _, u ->
                    if (cont.isActive) cont.resume(u)
                }
            }
        }
        val finalUri = mediaUri ?: doc
        // 尽力补写拍摄时间（SAF 文件 owner 是系统组件，可能被拒，失败不影响保存）
        if (takenAtMs != null) {
            runCatching {
                resolver.update(
                    finalUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.DATE_TAKEN, takenAtMs) },
                    null,
                    null,
                )
            }
        }
        finalUri
    }

    /** 查询本 App 拍摄的照片+录像，按添加时间倒序 */
    fun queryOwnMedia(context: Context): List<MediaEntry> = queryMedia(context, ownOnly = true)

    internal val newestFirst = compareByDescending<MediaEntry> { it.sortKey() }
        .thenByDescending { it.dateAdded }.thenByDescending { it.id }

    fun queryLatestOwnMedia(context: Context, folder: SaveFolder? = null): MediaEntry? =
        queryMedia(context, ownOnly = true, latestOnly = true, folder = folder).firstOrNull()

    private fun queryMedia(context: Context, ownOnly: Boolean, latestOnly: Boolean = false, folder: SaveFolder? = null): List<MediaEntry> {
        if (Build.VERSION.SDK_INT < 29 &&
            context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return emptyList()
        val out = mutableListOf<MediaEntry>()
        for (video in listOf(false, true)) {
            val entries = runCatching {
                readCollection(context, video, ownOnly = ownOnly, folder = folder)
            }.getOrDefault(emptyList())
            if (latestOnly) entries.minWithOrNull(newestFirst)?.let(out::add) else out.addAll(entries)
        }
        return out.sortedWith(newestFirst)
    }

    internal fun mediaUri(video: Boolean): Uri = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    /** MediaStore 中的存储卷与相对目录。 */
    data class SaveFolder(val volume: String, val relative: String)

    internal fun saveFolder(tree: Uri?): SaveFolder {
        if (tree == null) return SaveFolder("external_primary", RELATIVE_DIR)
        val id = if (tree.authority == "com.android.externalstorage.documents")
            runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() else null
        return parseFolder(id)
    }

    // 非本地文档提供方无法映射到 MediaStore，不能回退为全库。
    internal fun parseFolder(id: String?): SaveFolder {
        if (id == null || ':' !in id) return SaveFolder("", "")
        val volume = id.substringBefore(':').lowercase()
        val relative = id.substringAfter(':').trim('/')
        return SaveFolder(if (volume == "primary") "external_primary" else volume,
            if (relative.isEmpty()) "/" else "$relative/")
    }

    internal fun readCollection(
        context: Context, video: Boolean, ids: List<Long>? = null, ownOnly: Boolean = false,
        useGeneration: Boolean = false,
        folder: SaveFolder? = null,
    ): List<MediaEntry> {
        if (ids != null && ids.isEmpty()) return emptyList()
        val uri = mediaUri(video)
        val columns = mutableListOf("_id", "_display_name", "date_added", "mime_type", "datetaken", "date_modified")
        if (video) columns.add(MediaStore.Video.VideoColumns.DURATION)
        if (!ownOnly || folder != null) columns.add(if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else "_data")
        if (useGeneration && Build.VERSION.SDK_INT >= 30) columns.add(MediaStore.MediaColumns.GENERATION_MODIFIED)
        val baseSelection = when {
            ids != null -> "_id IN (${ids.joinToString(",") { "?" }})"
            ownOnly -> "_display_name LIKE ?"
            else -> null
        }
        val baseArgs = when {
            ids != null -> ids.map { it.toString() }.toTypedArray()
            ownOnly -> arrayOf("$FILE_PREFIX%")
            else -> null
        }
        if (folder != null && folder.volume.isBlank()) return emptyList()
        val legacyDir = if (folder != null && Build.VERSION.SDK_INT < 29) {
            val root = if (folder.volume == "external_primary")
                android.os.Environment.getExternalStorageDirectory().absolutePath else "/storage/${folder.volume.uppercase()}"
            "$root/${folder.relative.trim('/')}".trimEnd('/')
        } else null
        val clause = when {
            folder == null -> null
            Build.VERSION.SDK_INT >= 29 -> "volume_name = ? AND relative_path = ?"
            else -> "_data LIKE ? AND _data NOT LIKE ?"
        }
        val pathArgs = when {
            folder == null -> emptyArray()
            Build.VERSION.SDK_INT >= 29 -> arrayOf(folder.volume, folder.relative)
            else -> arrayOf("$legacyDir/%", "$legacyDir/%/%")
        }
        val selection = listOfNotNull(baseSelection, clause).joinToString(" AND ").ifEmpty { null }
        val args = if (folder == null) baseArgs else (baseArgs ?: emptyArray()) + pathArgs
        val cursor = context.contentResolver.query(uri, columns.toTypedArray(), selection, args, null)
            ?: error("MediaStore unavailable")
        return cursor.use { c ->
            val duration = c.getColumnIndex("duration")
            val folderColumn = c.getColumnIndex(if (Build.VERSION.SDK_INT >= 29) "relative_path" else "_data")
            val generation = c.getColumnIndex("generation_modified")
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val name = c.getString(1).orEmpty()
                    if (ownOnly && !name.startsWith(FILE_PREFIX, ignoreCase = true)) continue
                    val path = if (folderColumn >= 0) c.getString(folderColumn).orEmpty() else ""
                    if (legacyDir != null && path.substringBeforeLast('/') != legacyDir) continue
                    add(MediaEntry(
                        id, ContentUris.withAppendedId(uri, id), video, name, c.getLong(2),
                        if (duration >= 0) c.getLong(duration) else 0L, c.getString(3).orEmpty(),
                        c.getLong(4), if (Build.VERSION.SDK_INT >= 29) path else path.substringBeforeLast('/', ""),
                        c.getLong(5), if (generation >= 0) c.getLong(generation) else 0L,
                    ))
                }
            }
        }
    }

    /** EXIF 方向转旋转角（计划书 9：合成前必须旋转） */
    fun exifDegrees(path: String): Int = when (
        ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    ) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180
        else -> 0
    }
}
