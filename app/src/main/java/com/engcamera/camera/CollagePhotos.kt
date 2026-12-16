package com.engcamera.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.engcamera.data.CellFill
import com.engcamera.data.CollageItem
import com.engcamera.util.AntiCounterfeit
import com.engcamera.util.MediaSaver
import com.engcamera.watermark.CollageRenderer
import com.engcamera.watermark.WatermarkRenderer
import com.engcamera.watermark.PhotoFooter
import kotlin.math.roundToInt

/** 预览和导出共用的照片处理。预览缓存缩略图，导出每画完一格就释放。 */
internal object CollagePhotos {
    class Photo(val image: Bitmap, val background: Bitmap?) {
        fun recycle() {
            image.recycle()
            background?.recycle()
        }
    }

    /** 接管可变位图。预览使用同长度占位码，不将缩略图指纹当作原片指纹。 */
    fun prepare(
        item: CollageItem,
        image: Bitmap,
        blur: Boolean,
        code: (() -> String?)? = null,
    ): Photo {
        // 模糊背景必须取自烧水印之前的照片。
        val background = if (blur) runCatching { blurForFill(image) }.getOrNull() else null
        try {
            if (!item.fromGallery && item.watermark.photoFooter) {
                val extended = PhotoFooter.append(image, item.watermark, item.dynamic, previewCode = code == null)
                image.recycle()
                return Photo(extended, background)
            }
            if (!item.fromGallery) {
                WatermarkRenderer.drawOnCanvas(
                    Canvas(image), image.width, image.height,
                    item.watermark, item.dynamic, item.rotationDeg, item.frameRotation,
                    backdrop = image, gravityAnchor = true, antiFakeCode = if (code != null) code() else
                        item.watermark.antiFakeCode.trim().takeIf { it.length == AntiCounterfeit.LENGTH }
                            ?: AntiCounterfeit.PLACEHOLDER,
                )
            }
            return Photo(image, background)
        } catch (error: Throwable) {
            image.recycle()
            background?.recycle()
            throw error
        }
    }

    fun draw(canvas: Canvas, layout: CollageRenderer.Layout, index: Int, photo: Photo) {
        val rect = layout.cellRect(index)
        if (layout.fixedGrid) drawCellFill(canvas, rect, photo.background, layout.fill)
        val image = photo.image
        val dst = fitCenter(image.width, image.height, rect)
        canvas.drawBitmap(image, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    /**
     * 解码一张连拍到接近目标尺寸（采样降载），并按 EXIF 转正。
     * 注意：烧水印需要"未加水印"的原始位图，所以这里返回的是转正后的纯照片。
     */
    fun decode(item: CollageItem, targetW: Int, targetH: Int, preview: Boolean = false): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(item.file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            // 目标尺寸按转正后算，采样时用原始尺寸比较即可（采样是 2 的幂，误差可接受）
            while (bounds.outWidth / (sample * 2) >= targetW.coerceAtLeast(1) &&
                bounds.outHeight / (sample * 2) >= targetH.coerceAtLeast(1)
            ) {
                sample *= 2
            }
            // 预览再限制最长边。超长图的短边可能一直小于格子，不能靠宽高同时满足来降采样。
            if (preview) {
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                // 必须可变：水印直接烧在这张位图上（BitmapFactory 默认给不可变位图，
                // Canvas(immutable) 会抛 IllegalStateException）。inMutable 省掉
                // 一次全分辨率拷贝——拼图逐格处理，拷贝次数直接决定峰值内存
                inMutable = true
            }
            val src = BitmapFactory.decodeFile(item.file.absolutePath, opts) ?: return@runCatching null
            val deg = runCatching { MediaSaver.exifDegrees(item.file.absolutePath) }.getOrDefault(0)
            // 成片镜像（v0.6.52）：与取景器同一个开关，按快门瞬间定格在 item.mirror 上
            if (deg == 0 && !item.mirror) {
                // inMutable 在个别解码器上仍可能返回不可变位图，兜底拷一份可变的
                if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true).also { src.recycle() }
            } else {
                val m = Matrix().apply {
                    if (deg != 0) postRotate(deg.toFloat())
                    if (item.mirror) postScale(-1f, 1f)
                }
                Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also {
                    if (it !== src) src.recycle()
                }
            }
        }.getOrNull()
    }

    /** 等比放进目标矩形并居中（不裁切、不放大超出） */
    private fun fitCenter(srcW: Int, srcH: Int, dst: android.graphics.Rect): android.graphics.RectF {
        if (srcW <= 0 || srcH <= 0) return android.graphics.RectF(dst)
        val sc = minOf(dst.width().toFloat() / srcW, dst.height().toFloat() / srcH)
        val w = srcW * sc
        val h = srcH * sc
        val left = dst.left + (dst.width() - w) / 2f
        val top = dst.top + (dst.height() - h) / 2f
        return android.graphics.RectF(left, top, left + w, top + h)
    }

    /**
     * 铺格子留白（v0.6.26，按模板选择）：
     * - [CellFill.GRAY]：浅灰实色 #F0F0F0（今日系参考图，实测 RGB 240,240,240）
     * - [CellFill.BLUR]：**干净原图**的模糊副本放大铺满（马克系参考图）
     * - 其余：不铺（旧版布局走不到这里）
     *
     * [blurBg] 由调用方在**烧水印之前**生成（用未烧水印的原图），本函数只负责贴图。
     * 早期版本在这里直接拿烧过水印的位图做模糊，导致背景里出现一份重复的水印文字
     * （用户反馈 2026-11-15）。传 null 表示模糊失败，退回灰底。
     */
    private fun drawCellFill(
        canvas: Canvas,
        rect: android.graphics.Rect,
        blurBg: Bitmap?,
        fill: CellFill,
    ) {
        when (fill) {
            CellFill.GRAY -> {
                canvas.drawRect(
                    rect.left.toFloat(), rect.top.toFloat(),
                    rect.right.toFloat(), rect.bottom.toFloat(),
                    Paint().apply { color = CollageRenderer.FILL_GRAY },
                )
            }

            CellFill.BLUR -> {
                // 模糊底只在**本格内**铺：cover 语义会把图放大到溢出格子边界，
                // 不裁剪就会盖到相邻照片上（用户实测反馈 2026-11-15）
                canvas.save()
                canvas.clipRect(
                    rect.left.toFloat(), rect.top.toFloat(),
                    rect.right.toFloat(), rect.bottom.toFloat(),
                )
                if (blurBg != null) {
                    val cover = coverRect(blurBg.width, blurBg.height, rect)
                    canvas.drawBitmap(blurBg, null, cover, Paint().apply {
                        isFilterBitmap = true
                        isAntiAlias = true
                    })
                } else {
                    // 模糊失败退回灰底（保证不出现白边）
                    canvas.drawRect(
                        rect.left.toFloat(), rect.top.toFloat(),
                        rect.right.toFloat(), rect.bottom.toFloat(),
                        Paint().apply { color = CollageRenderer.FILL_GRAY },
                    )
                }
                canvas.restore()
            }

            CellFill.NONE -> Unit
        }
    }

    /**
     * 生成一张模糊副本（格子留白 BLUR 填充的采样源；调用方负责回收）。
     *
     * 做法：先缩到长边 ~160px，再在这么小的图上做两趟盒式模糊（横/纵各一遍），
     * 最后靠绘制时的双线性放大补足平滑度。全程 O(小图面积)，与照片原生分辨率无关。
     *
     * 强度（用户两轮反馈 2026-11-15「拉太糊了不好看」→「再调小一点」）：
     * 48px+r2（只剩色块）→ 110px+r1 → 现在 **160px+r1**，背景仍明显虚化但保留
     * 场景结构，看得出是同一张照片。
     */
    private fun blurForFill(photo: Bitmap): Bitmap? {
        val maxDim = 160
        val sc = maxDim.toFloat() / maxOf(photo.width, photo.height)
        val tw = (photo.width * sc).roundToInt().coerceAtLeast(2)
        val th = (photo.height * sc).roundToInt().coerceAtLeast(2)
        val scaled = Bitmap.createScaledBitmap(photo, tw, th, true)
        // 尺寸恰好相同时 createScaledBitmap 会原样返回入参——绝不能把调用方的照片位图
        // 当模糊副本交回去（调用方会 recycle 它，随后的照片贴图就读到已回收的位图），
        // 这里拷一份独立可变副本
        val small = if (scaled === photo) {
            photo.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        } else {
            scaled
        }
        if (!small.isMutable) {
            val copy = small.copy(Bitmap.Config.ARGB_8888, true) ?: return null
            if (small !== scaled) small.recycle() else scaled.recycle()
            return blurInPlace(copy)
        }
        return blurInPlace(small)
    }

    /** 对一张小图原地做两趟盒式模糊（横 + 纵），返回同一实例 */
    private fun blurInPlace(small: Bitmap): Bitmap {
        val w = small.width
        val h = small.height
        val src = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
        val tmp = IntArray(w * h)
        boxBlurPass(src, tmp, w, h, radius = 1, horizontal = true)
        boxBlurPass(tmp, src, w, h, radius = 1, horizontal = false)
        small.setPixels(src, 0, w, 0, 0, w, h)
        return small
    }

    /** 一趟盒式模糊（horizontal=true 横方向，否则纵方向） */
    private fun boxBlurPass(
        input: IntArray,
        output: IntArray,
        w: Int,
        h: Int,
        radius: Int,
        horizontal: Boolean,
    ) {
        val outer = if (horizontal) h else w
        val inner = if (horizontal) w else h
        for (o in 0 until outer) {
            for (i in 0 until inner) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                for (d in -radius..radius) {
                    val j = (i + d).coerceIn(0, inner - 1)
                    val idx = if (horizontal) o * w + j else j * w + o
                    val px = input[idx]
                    a += (px ushr 24) and 0xFF
                    r += (px shr 16) and 0xFF
                    g += (px shr 8) and 0xFF
                    b += px and 0xFF
                    n++
                }
                val outIdx = if (horizontal) o * w + i else i * w + o
                output[outIdx] = ((a / n) shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
    }

    /** cover 语义：铺满目标矩形（放大裁切，不改变宽高比） */
    private fun coverRect(srcW: Int, srcH: Int, dst: android.graphics.Rect): android.graphics.RectF {
        if (srcW <= 0 || srcH <= 0) return android.graphics.RectF(dst)
        val sc = maxOf(dst.width().toFloat() / srcW, dst.height().toFloat() / srcH)
        val w = srcW * sc
        val h = srcH * sc
        val left = dst.left + (dst.width() - w) / 2f
        val top = dst.top + (dst.height() - h) / 2f
        return android.graphics.RectF(left, top, left + w, top + h)
    }
}
