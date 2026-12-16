package com.engcamera.watermark

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.engcamera.data.DynamicValues
import com.engcamera.data.FullScreenWatermark
import com.engcamera.data.FullScreenWatermarkStore
import com.engcamera.data.WatermarkState
import com.engcamera.data.navigationStamp
import com.engcamera.util.AntiCounterfeit
import com.engcamera.util.BrandBadgeImage
import com.engcamera.util.FullScreenWatermarkRenderer
import com.engcamera.util.WatermarkImageStore
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 照片底栏以 EXIF 转正、镜像处理后的画面为准，正文、图片、导航和角标分别测量。
 * 先排版再分配输出，成片仅分配一张全尺寸目标图。预览仅分配底栏。
 * 画布不引用原来的图内坐标，退出底栏时也不需要还原图片和二维码的位置。
 */
internal object PhotoFooter {
    /** 组件使用自身的局部坐标。阴影可越过组件边缘，但底栏的裁剪永不允许溢入照片。 */
    private class Part(val w: Float, val h: Float, val paint: (Canvas) -> Unit) {
        fun at(canvas: Canvas, x: Float, y: Float) {
            canvas.withSave {
                translate(x, y)
                paint(this)
            }
        }

        fun fit(width: Float, height: Float = Float.MAX_VALUE): Part {
            val k = minOf(width / w, height / h)
            if (k >= 1f) return this
            return Part(w * k, h * k) { c ->
                c.withSave {
                    scale(k, k)
                    paint(this)
                }
            }
        }
    }

    private fun row(parts: List<Part>, gap: Float): Part? {
        if (parts.isEmpty()) return null
        val w = parts.fold(0f) { a, b -> a + b.w } + gap * (parts.size - 1)
        val h = parts.maxOf { it.h }
        return Part(w, h) { c ->
            var x = 0f
            for (part in parts) {
                part.at(c, x, (h - part.h) / 2f)
                x += part.w + gap
            }
        }
    }

    private fun column(parts: List<Part>, gap: Float): Part? {
        if (parts.isEmpty()) return null
        val w = parts.maxOf { it.w }
        val h = parts.fold(0f) { a, b -> a + b.h } + gap * (parts.size - 1)
        return Part(w, h) { c ->
            var y = 0f
            for (part in parts) {
                part.at(c, (w - part.w) / 2f, y)
                y += part.h + gap
            }
        }
    }

    private fun images(state: WatermarkState, basis: Int): List<Part> =
        ImageWatermark.imageFields(state).mapNotNull { (_, field) ->
            val bmp = WatermarkImageStore.current(field.imageFile) ?: return@mapNotNull null
            if (field.imageOpacity <= 0 || bmp.isRecycled) return@mapNotNull null
            val angle = field.imageRotation.takeIf { it.isFinite() } ?: 0f
            val radians = Math.toRadians(angle.toDouble())
            val co = abs(cos(radians)).toFloat()
            val si = abs(sin(radians)).toFloat()
            val k = field.imageSize.coerceIn(ImageWatermark.MIN_SIZE, ImageWatermark.MAX_SIZE) *
                basis / maxOf(bmp.width, bmp.height)
            val w = bmp.width * k
            val h = bmp.height * k
            val bw = co * w + si * h
            val bh = co * h + si * w
            val p = ImageWatermark.Placement(bw / 2f, bh / 2f, w, h, angle)
            Part(bw, bh) { ImageWatermark.draw(it, p, bmp, field.imageOpacity) }
                .fit(basis * .45f, basis * .45f)
        }

    private fun qr(state: WatermarkState, values: DynamicValues, w: Int, h: Int): Part? {
        val stamp = state.navigationStamp(values) ?: return null
        val box = NavigationQrRenderer.placement(w, h, 0, style = stamp.style)
        return Part(box.width.toFloat(), box.height.toFloat()) { c ->
            // 浅色衬底保留码周围的静区。码本身仍按用户的墨色、说明和不透明度绘制。
            c.drawRect(0f, 0f, box.width.toFloat(), box.height.toFloat(), Paint().apply { color = Color.WHITE })
            c.withSave {
                translate(-box.left.toFloat(), -box.top.toFloat())
                NavigationQrRenderer.draw(this, w, h, stamp.url, 0, style = stamp.style,
                    fixedFonts = TemplateFonts.enabled(state.style.layout))
            }
        }
    }

    private fun marks(state: WatermarkState, basis: Int, code: () -> String?): Part? {
        if (!state.marksEnabled || (!state.brandBadge && !state.antiFake)) return null
        val badge = if (state.brandBadge) BrandBadgeImage.current(state.brandBadgeFile) else null
        val codeWidth = basis * .22f
        var width = 0f
        val inset = WatermarkRenderer.drawFrameMarks(
            Canvas(), basis, basis, state, AntiCounterfeit.PLACEHOLDER, null, badge = badge,
            measureWidth = { width = maxOf(width, it) }, codeWidthLimit = codeWidth,
        )
        val right = basis - AntiCounterfeit.stripRightInset(basis.toFloat())
        val height = (inset - AntiCounterfeit.stripBottomInset(basis.toFloat())).coerceAtLeast(1f)
        return Part(width.coerceAtLeast(1f), height) { c ->
            c.withSave {
                translate(width - right, inset - basis)
                WatermarkRenderer.drawFrameMarks(this, basis, basis, state, code(), null, badge = badge,
                    codeWidthLimit = codeWidth)
            }
        }.fit(basis * .38f)
    }

    /** 角标以最终成片右下角为基准。二维码可在它左侧或上方，正文和图片只占剩余宽度。 */
    private fun arrange(
        main: Part?, pictures: List<Part>, qr: Part?, marks: Part?, w: Int, h: Int, gap: Float,
    ): Part? {
        val end = if (marks == null) gap else AntiCounterfeit.stripRightInset(w.toFloat())
        val available = (w - gap - end).coerceAtLeast(1f)
        val both = qr != null && marks != null
        val combined = (qr?.w ?: 0f) + (marks?.w ?: 0f) + if (both) gap else 0f
        val stacked = both && (combined > available || pictures.isNotEmpty() ||
            (main != null && (combined + gap + main.w * .80f > available || main.h >= qr!!.h + gap + marks!!.h)))
        val sideW = if (stacked) maxOf(qr!!.w, marks!!.w) else combined
        val room = (available - sideW - if (sideW > 0f) gap else 0f).coerceAtLeast(1f)
        val rows = mutableListOf<Part>()
        val line = mutableListOf<Part>()
        var used = 0f
        for (part in listOfNotNull(main) + pictures) {
            val fit = part.fit(room)
            if (line.isNotEmpty() && used + gap + fit.w > room) {
                // Part 在布局完成后才绘制。每行必须冻结，不能复用后面还会清空的列表。
                rows += checkNotNull(row(line.toList(), gap))
                line.clear()
                used = 0f
            }
            used += fit.w + if (line.isEmpty()) 0f else gap
            line += fit
        }
        row(line.toList(), gap)?.let { rows += it }
        val left = column(rows, gap)
        if (left == null && qr == null && marks == null) return null
        val core = maxOf(left?.h ?: 0f, if (!stacked) qr?.h ?: 0f else 0f)
        // 底边距按最终总高度计算。反解最小底栏高度，让贴角的内容也永远留在照片之外。
        val cornerH = (marks?.h ?: 0f) + if (stacked) qr!!.h + gap else 0f
        val minStrip = if (marks == null) 0f else
            (gap + cornerH + AntiCounterfeit.stripBottomInset(h.toFloat())) /
                (1f - AntiCounterfeit.stripBottomInset(1f))
        val height = ceil(maxOf(core + 2 * gap, minStrip))
        val right = w - end
        val bottom = height - AntiCounterfeit.stripBottomInset(h + height)
        return Part(w.toFloat(), height) { c ->
            left?.at(c, gap, (height - left.h) / 2f)
            marks?.at(c, right - marks.w, bottom - marks.h)
            if (qr != null) {
                if (stacked) {
                    val limit = bottom - marks!!.h - gap
                    qr.at(c, right - qr.w, (gap + limit - qr.h) / 2f)
                } else {
                    val qrRight = if (marks == null) right else right - marks.w - gap
                    qr.at(c, qrRight - qr.w, (height - qr.h) / 2f)
                }
            }
        }
    }

    /** 返回新位图，不回收原图。没有可见项目时保持原尺寸。 */
    fun append(
        photo: Bitmap, state: WatermarkState, values: DynamicValues,
        fullScreen: FullScreenWatermark = FullScreenWatermarkStore.current,
        previewCode: Boolean = false,
    ): Bitmap = checkNotNull(render(photo.width, photo.height, state, values, fullScreen, photo, previewCode))

    fun preview(
        w: Int, h: Int, state: WatermarkState, values: DynamicValues, fullScreen: FullScreenWatermark,
    ): Bitmap? = render(w, h, state, values, fullScreen, null, true)

    private fun render(
        w: Int, h: Int, state: WatermarkState, values: DynamicValues, fs: FullScreenWatermark,
        photo: Bitmap?, previewCode: Boolean,
    ): Bitmap? {
        val basis = minOf(w, h)
        val gap = (basis * .018f).roundToInt().coerceAtLeast(1).toFloat()
        val hasText = state.fields.any { it.enabled && it.type.isText }
        val source = if (hasText && photo != null) WatermarkRenderer.resolveForOutput(state, values, basis) else state
        val web = hasText && WatermarkRenderer.webCacheKey(source, values, basis) != null
        val block = if (!hasText) null else WatermarkRenderer.render(
            source, basis, values, if (WatermarkRenderer.isFullWidthBar(source)) w else null,
        )
        var glass: Bitmap? = null
        try {
            val text = block?.takeIf { it.width > 1 && it.contentW > 0 && it.contentH > 0 }?.let { b ->
                val bw = if (web) WebTemplateRenderer.webDrawFraction(source) * basis else b.contentW.toFloat()
                val bh = if (web) b.height * bw / b.width else b.contentH.toFloat()
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = source.style.overallOpacity.coerceIn(10, 100) * 255 / 100
                }
                if (source.style.layout == "LIQUID_GLASS") {
                    glass = WatermarkRenderer.renderGlassCard(source, basis, b.contentW, b.contentH, null, placeholder = true)
                }
                Part(bw, bh) { c ->
                    glass?.let { c.drawBitmap(it, 0f, 0f, paint) }
                    if (web) c.drawBitmap(b.bitmap, null, RectF(0f, 0f, bw, bh), paint)
                    else c.drawBitmap(b.bitmap, -b.offsetX.toFloat(), -b.offsetY.toFloat(), paint)
                }
            }
            val manual = state.antiFakeCode.trim().takeIf { it.length == AntiCounterfeit.LENGTH }
            var code = manual ?: AntiCounterfeit.PLACEHOLDER
            val content = arrange(
                text, images(state, basis), qr(state, values, w, h), marks(state, w) { code },
                w, h, gap,
            )
            val tiled = fs.enabled && fs.text.isNotBlank() && fs.opacity > 0 && (fs.color ushr 24 and 255) > 0
            if (content == null && !tiled) return photo?.copy(Bitmap.Config.ARGB_8888, true)
            val stripHeight = content?.h?.toInt() ?: ceil(basis * fs.fontSizeRatio * 2f + gap * 2).toInt()
            val top = photo?.height ?: 0
            val result = Bitmap.createBitmap(w, top + stripHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            if (photo != null) canvas.drawBitmap(photo, null, android.graphics.Rect(0, 0, w, h), null)
            fun paintStrip() {
                canvas.withSave {
                    // 在铺底色、绘制阴影和旋转底纹之前裁剪，杜绝任何画笔进入上方照片。
                    clipRect(0, top, w, top + stripHeight)
                    translate(0f, top.toFloat())
                    drawColor(state.style.photoFooterColor.toInt() or Color.BLACK)
                    if (tiled) FullScreenWatermarkRenderer.drawOnCanvas(this, w, stripHeight, fs, basis.toFloat())
                    content?.at(this, 0f, 0f)
                }
            }
            paintStrip()
            // 验证工具按最终成片高度采样，不能沿用扩图前的采样网格或原来的图内二维码位置。
            if (!previewCode && state.marksEnabled && state.antiFake && manual == null) {
                code = AntiCounterfeit.compute(result)
                paintStrip()
            }
            return result
        } finally {
            glass?.recycle()
            if (!web) block?.bitmap?.recycle()
        }
    }
}
