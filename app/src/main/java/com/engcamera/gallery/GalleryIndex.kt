package com.engcamera.gallery

import android.Manifest.permission.*
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.engcamera.i18n.I18n
import com.engcamera.util.MediaSaver
import com.engcamera.util.MediaSaver.MediaEntry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun galleryPermissions() =
    when {
        Build.VERSION.SDK_INT >= 34 ->
            arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO)
        else -> arrayOf(READ_EXTERNAL_STORAGE)
    }

internal data class GalleryAccess(val photos: Boolean, val videos: Boolean, val partial: Boolean) {
    val full
        get() = photos && videos

    val granted
        get() = photos || videos || partial

    // 分区存储允许读取应用自己写入的媒体。范围由 MediaStore 裁定。
    fun canQuery(video: Boolean) = Build.VERSION.SDK_INT >= 29 || if (video) videos else photos
}

internal fun galleryAccess(context: Context): GalleryAccess {
    fun granted(key: String) = context.checkSelfPermission(key) == PackageManager.PERMISSION_GRANTED
    if (Build.VERSION.SDK_INT < 33) {
        val read = granted(READ_EXTERNAL_STORAGE)
        return GalleryAccess(read, read, false)
    }
    val photos = granted(READ_MEDIA_IMAGES)
    val videos = granted(READ_MEDIA_VIDEO)
    return GalleryAccess(
        photos,
        videos,
        Build.VERSION.SDK_INT >= 34 &&
            !(photos && videos) &&
            granted(READ_MEDIA_VISUAL_USER_SELECTED),
    )
}

internal data class GalleryStamp(val version: String, val generation: Long)

private fun currentStamp(context: Context): GalleryStamp? {
    if (Build.VERSION.SDK_INT < 30) return null
    return runCatching {
            // 聚合 URI 包含多个存储卷时，各卷的代数不可比较。
            val volume = MediaStore.getExternalVolumeNames(context).singleOrNull() ?: return null
            GalleryStamp(
                MediaStore.getVersion(context, volume),
                MediaStore.getGeneration(context, volume),
            )
        }
        .getOrNull()
}

/** 按卷版本和代数复用有序列表。授权子集会独立于媒体库发生变化，不能仅凭代数复用。 */
internal class GalleryIndex(
    private val context: Context,
    private val readStamp: () -> GalleryStamp? = { currentStamp(context) },
) {
    private var stamp: GalleryStamp? = null
    private var cached: List<MediaEntry> = emptyList()
    private val mutex = Mutex()

    suspend fun load(access: GalleryAccess, force: Boolean, folder: MediaSaver.SaveFolder? = null): List<MediaEntry> =
        mutex.withLock {
            // 限定目录时直接查询，避免全库增量扫描及跨目录缓存。
            val now = if (access.full && folder == null) readStamp() else null
            val previous = stamp
            if (!force && now != null && previous == now) return@withLock cached
            val result = ArrayList<MediaEntry>()
            var cacheable = now != null
            var failure: Exception? = null
            for (video in listOf(false, true)) {
                if (!access.canQuery(video)) continue
                try {
                    val rows =
                        if (now == null) MediaSaver.readCollection(context, video, folder = folder)
                        else
                            try {
                                if (
                                    previous != null &&
                                        previous.version == now.version &&
                                        previous.generation < now.generation
                                )
                                    delta(video)
                                else MediaSaver.readCollection(context, video, useGeneration = true)
                            } catch (_: Exception) {
                                // 部分系统相册不提供 generation_modified。
                                cacheable = false
                                MediaSaver.readCollection(context, video)
                            }
                    result.addAll(rows)
                } catch (e: Exception) {
                    cacheable = false
                    if (if (video) access.videos else access.photos) failure = e
                }
            }
            if (failure != null && result.isEmpty()) throw failure
            result.sortWith(MediaSaver.newestFirst)
            stamp = if (cacheable) now else null
            cached = if (cacheable) result else emptyList()
            result
        }

    /** 核对轻量 ID / 代数清单，同时发现已移除或移入回收站的媒体。 */
    private fun delta(video: Boolean): List<MediaEntry> {
        val old = cached.asSequence().filter { it.isVideo == video }.associateBy { it.id }
        val changed = ArrayList<Long>()
        val keep = ArrayList<MediaEntry>(old.size)
        val cursor =
            context.contentResolver.query(
                MediaSaver.mediaUri(video),
                arrayOf("_id", "generation_modified"),
                null,
                null,
                null,
            ) ?: error("MediaStore unavailable")
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                val entry = old[id]
                if (entry != null && entry.generation > 0 && entry.generation == it.getLong(1))
                    keep.add(entry)
                else changed.add(id)
            }
        }
        if (changed.size > 500)
            return MediaSaver.readCollection(context, video, useGeneration = true)
        changed.chunked(250).forEach {
            keep.addAll(MediaSaver.readCollection(context, video, it, useGeneration = true))
        }
        return keep
    }
}

internal enum class MediaFilter(val label: String) {
    ALL("全部"),
    CAMERA("本机拍摄"),
    PHOTO("照片"),
    VIDEO("视频"),
}

internal val MediaEntry.timeMs
    get() = takenAtMs.takeIf { it > 0 } ?: dateAdded * 1000L
private val projectPattern =
    Regex("""^engCamera_(.+)_\d{8}_\d{6}(?:\s*\(\d+\))?\.[^.]+$""", RegexOption.IGNORE_CASE)

internal fun MediaEntry.projectKey(): String? =
    if (name.startsWith(MediaSaver.FILE_PREFIX, true))
        projectPattern.matchEntire(name)?.groupValues?.get(1)
    else null

internal data class Filters(val kind: MediaFilter = MediaFilter.ALL, val project: String? = null) {
    fun accepts(entry: MediaEntry): Boolean =
        when (kind) {
            MediaFilter.ALL -> true
            MediaFilter.PHOTO -> !entry.isVideo
            MediaFilter.VIDEO -> entry.isVideo
            MediaFilter.CAMERA ->
                entry.name.startsWith(MediaSaver.FILE_PREFIX, true) ||
                    entry.folder.trimEnd('/').let {
                        it.equals("DCIM/Camera", true) || it.endsWith("/DCIM/Camera", true)
                    }
        }
}

internal data class AlbumDay(val time: Long, val start: Int, val count: Int, val header: Int)

internal data class ProjectChoice(val key: String, val label: String, val count: Int)

/** 网格含跨列的日期行，大图只含媒体。索引始终通过 URI 或日期段换算。 */
internal class Album(
    val items: List<MediaEntry> = emptyList(),
    val days: List<AlbumDay> = emptyList(),
    val projects: List<ProjectChoice> = emptyList(),
    val filter: Filters = Filters(),
    val total: Int = 0,
) {
    val positions = items.withIndex().associate { it.value.uri to it.index }

    fun entry(uri: Uri?) = uri?.let { positions[it] }?.let(items::get)

    val cells
        get() = items.size + days.size

    fun dayAtCell(index: Int): AlbumDay {
        val pos = days.binarySearchBy(index) { it.header }
        return days[if (pos >= 0) pos else (-pos - 2).coerceAtLeast(0)]
    }

    fun gridIndex(item: Int): Int {
        val pos = days.binarySearchBy(item) { it.start }
        return item + 1 + (if (pos >= 0) pos else -pos - 2)
    }

    fun inDay(day: AlbumDay) = items.subList(day.start, day.start + day.count)
}

internal fun buildAlbum(all: List<MediaEntry>, filters: Filters, names: List<String>): Album {
    val aliases = names.associateBy { MediaSaver.sanitizeProjectName(it) }
    val counts = linkedMapOf<String, Int>()
    val visible = ArrayList<MediaEntry>()
    val days = ArrayList<AlbumDay>()
    val time = Calendar.getInstance()
    var start = 0
    var midnight = Long.MAX_VALUE
    fun commitDay() {
        if (visible.size > start)
            days.add(AlbumDay(midnight, start, visible.size - start, start + days.size))
    }
    for (entry in all) {
        val key = entry.projectKey()
        if (key != null) counts[key] = (counts[key] ?: 0) + 1
        if (!filters.accepts(entry) || (filters.project != null && filters.project != key)) continue
        if (entry.timeMs < midnight) {
            commitDay()
            start = visible.size
            time.timeInMillis = entry.timeMs
            time.set(Calendar.HOUR_OF_DAY, 0)
            time.set(Calendar.MINUTE, 0)
            time.set(Calendar.SECOND, 0)
            time.set(Calendar.MILLISECOND, 0)
            midnight = time.timeInMillis
        }
        visible.add(entry)
    }
    commitDay()
    return Album(
        visible,
        days,
        counts.map { ProjectChoice(it.key, aliases[it.key] ?: it.key, it.value) },
        filters,
        all.size,
    )
}

internal fun dateLabel(millis: Long, relative: Boolean = true): String {
    val zh = I18n.isZh()
    val today = Calendar.getInstance()
    today.set(Calendar.HOUR_OF_DAY, 0)
    today.set(Calendar.MINUTE, 0)
    today.set(Calendar.SECOND, 0)
    today.set(Calendar.MILLISECOND, 0)
    if (relative && millis >= today.timeInMillis && millis <= System.currentTimeMillis())
        return I18n.t("今天")
    today.add(Calendar.DAY_OF_MONTH, -1)
    if (relative && millis == today.timeInMillis) return I18n.t("昨天")
    return SimpleDateFormat(
            if (zh) "yyyy年M月d日" else "MMM d, yyyy",
            if (zh) Locale.CHINA else Locale.US,
        )
        .format(millis)
}
