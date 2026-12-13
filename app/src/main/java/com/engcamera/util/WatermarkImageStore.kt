package com.engcamera.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File

/**
 * 图片水印的图片存储（v0.6.63，用户需求 2026-12-08）。
 *
 * 与 [BrandLogo] / [BrandBadgeImage] 同一套契约：
 * - 渲染器是纯函数、拿不到 Context，所以位图必须**无参可取**（[current] 只吃文件名）；
 * - 系统相册选择器的授权是临时的 → 选图后必须**复制**进 `filesDir/watermark_images/`；
 * - 目录/前缀独立（`wmimg_`），不会被另外两个 store 的 `deleteOld` 误删。
 *
 * 与它们的两点不同：
 * 1. **EXIF 转正**：用户选的竖拍照片像素往往是横的 + 方向元数据，直接画会躺倒；
 * 2. 上限更大（[MAX_SIDE]）：图片水印最长可能占画面短边的 40%，成片短边常在 3000px 上下，
 *    1024 会明显糊；2048 足够且内存可控（约 16MB 峰值）。
 */
object WatermarkImageStore {

    private const val DIR = "watermark_images"
    private const val PREFIX = "wmimg_"
    private const val MAX_SIDE = 2048

    private var appContext: Context? = null
    private val cache = HashMap<String, Bitmap>()
    /**
     * 每张图的**原始**长边像素（解码前读的 bounds）。
     *
     * 为什么需要：落盘前会降采样到 [MAX_SIDE]，若拿降采样后的尺寸算「默认大小」，
     * 一张 500px 的小图也会被算成 ~2048px → 强行夹到 40%，违背用户定的
     * 「小于 20% 放大、大于 40% 缩小、**其他情况不变**」。必须用原图尺寸。
     */
    private val originalLongEdge = HashMap<String, Int>()

    /** 启动时记录 context（Application.onCreate 调用） */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 当前生效的图片：文件名空/文件丢失/解码失败都返回 null（调用方跳过不画，不崩） */
    fun current(fileName: String): Bitmap? {
        val ctx = appContext ?: return null
        if (fileName.isBlank()) return null
        cache[fileName]?.let { if (!it.isRecycled) return it }
        val bmp = runCatching { decode(fileOf(ctx, fileName)) }.getOrNull() ?: return null
        cache[fileName] = bmp
        return bmp
    }

    /** 工程组缩略图只读小图，不把所有工程的原图塞进拍摄缓存。调用方负责回收。 */
    internal fun thumbnail(fileName: String, maxSide: Int): Bitmap? {
        val ctx = appContext ?: return null
        if (!fileName.startsWith(PREFIX) || File(fileName).name != fileName) return null
        return runCatching { decode(fileOf(ctx, fileName), maxSide.coerceIn(1, 512)) }.getOrNull()
    }

    /** 图片的宽高比（宽/高，已按 EXIF 转正）；取不到返回 null（调用方按 1:1 兜底） */
    fun aspectOf(fileName: String): Float? {
        val b = current(fileName) ?: return null
        if (b.width <= 0 || b.height <= 0) return null
        return b.width.toFloat() / b.height.toFloat()
    }
    /**
     * 保存用户选的图并返回文件名。解码是 IO 活（调用方须放后台协程）。
     * 旧文件由调用方随后用 [deleteUnused] 清理。
     */
    fun save(context: Context, uri: Uri): String? = runCatching {
        val (bmp, longEdge) = decodeUri(context, uri) ?: return null
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val name = "$PREFIX${System.currentTimeMillis()}.png"
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache[name] = bmp
        originalLongEdge[name] = longEdge
        name
    }.getOrNull()

    /** 图片**原始**长边像素（解码前 bounds，EXIF 转正后语义）；未知返回 null */
    fun originalLongEdgeOf(fileName: String): Int? = originalLongEdge[fileName]

    /**
     * 图片像素尺寸（宽 × 高），给编辑器字段行显示「1080px × 1440px」用。
     *
     * 只读文件头 bounds、**不解码整张位图**——列表每行都可能显示尺寸，
     * 为了一行文字去解一张 2048px 的图不值当。落盘时已按 EXIF 转正，
     * 所以文件本身的宽高就是最终朝向。
     */
    fun dimensionsOf(fileName: String): Pair<Int, Int>? {
        val ctx = appContext ?: return null
        if (fileName.isBlank()) return null
        return runCatching {
            val f = fileOf(ctx, fileName)
            if (!f.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
            else bounds.outWidth to bounds.outHeight
        }.getOrNull()
    }

    /**
     * 清理不再被任何工程引用的图片文件（启动时跑一次）。
     *
     * 为什么不在删除字段时立即删：同一张图可能被多个工程组引用（新建工程会复制当前工程），
     * 也可能因为用户撤销/切工程组而"暂时"不被引用——按引用集合统一清理最简单可靠。
     */
    fun deleteUnused(context: Context, keep: Set<String>) {
        runCatching {
            val dir = File(context.filesDir, DIR)
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith(PREFIX) && f.name !in keep) {
                    cache.remove(f.name)
                    f.delete()
                }
            }
        }
    }

    private fun fileOf(context: Context, name: String): File =
        File(File(context.filesDir, DIR), name)

    private fun decode(f: File, thumbnailLimit: Int? = null): Bitmap? {
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        var sample = 1
        val edge = maxOf(bounds.outWidth, bounds.outHeight)
        // 取景器与成片保留原有的精度。缩略图则优先限制解码后的长边上限。
        val limit = thumbnailLimit ?: (MAX_SIDE * 2 - 1)
        while (edge / sample > limit) sample *= 2
        return BitmapFactory.decodeFile(
            f.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    /** 解码并返回 (位图, 原始长边像素)；EXIF 转正后长边取 max(outWidth,outHeight) */
    private fun decodeUri(context: Context, uri: Uri): Pair<Bitmap, Int>? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val originalLong = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIDE || bounds.outHeight / (sample * 2) >= MAX_SIDE) {
            sample *= 2
        }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        // EXIF 转正（相册里躺着的竖拍照片，像素是横的 + 方向元数据）
        val deg = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        }.getOrDefault(0)
        if (deg == 0) return raw to originalLong
        val m = Matrix().apply { postRotate(deg.toFloat()) }
        val upright = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also {
            if (it !== raw) raw.recycle()
        }
        // 转正后长边不变（只是宽高互换），所以 originalLong 可直接沿用
        upright to originalLong
    }.getOrNull()
}
