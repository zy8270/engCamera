package com.engcamera.watermark

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Paint
import android.graphics.Rect
import com.engcamera.data.NavigationQrStyle
import com.engcamera.util.AntiCounterfeit
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.roundToInt

/** 导航码与说明组成独立的矩形，以成片为参照系定位。 */
object NavigationQrRenderer {
    private const val MODULE_SCALE = 4
    // 说明区包含方码的下白边，居中基准为最下面一排码点至整块底边。
    private const val QUIET_ZONE = 4
    private const val LABEL_EXTRA = 0.10f

    // 预览与拍照可能在不同线程，只发布绘制完成的结果，不手动回收其他线程仍在用的位图。
    private class Entry(val url: String, val style: NavigationQrStyle, val qr: Bitmap, val label: Bitmap?, val fixedFonts: Boolean) {
        val codePaint = Paint(0)
        val labelPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    }

    @Volatile private var last: Entry? = null

    fun prepare(url: String, style: NavigationQrStyle, fixedFonts: Boolean = false) {
        entry(url, style, fixedFonts)
    }

    internal fun modules(url: String): BitMatrix = QRCodeWriter().encode(
        url, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to QUIET_ZONE),
    )

    private fun entry(url: String, raw: NavigationQrStyle, fixedFonts: Boolean): Entry? {
        if (url.isBlank()) return null
        val old = last
        if (old != null && old.url == url && old.style == raw && old.fixedFonts == fixedFonts) return old
        val style = raw.normalized()
        val sameInk = old?.takeIf { it.style.color == style.color && it.style.opacityPercent == style.opacityPercent }
        val qr = sameInk?.takeIf { it.url == url }?.qr ?: run {
            val bits = try {
                modules(url)
            } catch (_: WriterException) {
                return null
            }
            val size = bits.width * MODULE_SCALE
            val ink = style.inkArgb
            val panel = style.panelArgb
            val pixels = IntArray(size * size) { i ->
                if (bits[i % size / MODULE_SCALE, i / size / MODULE_SCALE]) ink else panel
            }
            Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        }
        val label = if (style.caption.isBlank()) null else
            sameInk?.takeIf { it.fixedFonts == fixedFonts && it.style.caption == style.caption && it.qr.width == qr.width }?.label
                ?: captionBitmap(style, qr.width / MODULE_SCALE, fixedFonts)
        return Entry(url, style, qr, label, fixedFonts).also { last = it }
    }

    // 在离屏位图中用墨色直接替换底色。文字与码点都只和照片混合一次。
    private fun captionBitmap(style: NavigationQrStyle, modules: Int, fixedFonts: Boolean): Bitmap {
        val w = 800
        val h = (w * (LABEL_EXTRA + QUIET_ZONE.toFloat() / modules)).roundToInt()
        val strip = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        strip.eraseColor(style.panelArgb)
        val text = style.caption
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (fixedFonts) typeface = TemplateFonts.body
            color = style.inkArgb
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
            textSize = w * 0.13f
        }
        // 按缩放后的实际字形边界水平、垂直居中，避免字体行距和基线改变视觉位置。
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        val fit = minOf(1f, w * 0.92f / bounds.width().coerceAtLeast(1), h * 0.60f / bounds.height().coerceAtLeast(1))
        if (fit < 1f) {
            paint.textSize *= fit
            paint.getTextBounds(text, 0, text.length, bounds)
        }
        val x = w / 2f - bounds.exactCenterX()
        val baseline = h / 2f - bounds.exactCenterY()
        Canvas(strip).drawText(text, x, baseline, paint)
        return strip
    }

    internal data class Box(val left: Int, val top: Int, val width: Int, val height: Int, val roll: Int) {
        val side get() = minOf(width, height)
    }

    internal fun placement(
        width: Int,
        height: Int,
        position: Int,
        gravityRollDeg: Float = 0f,
        bottomInset: Float = 0f,
        style: NavigationQrStyle,
    ): Box {
        val short = minOf(width, height)
        val margin = watermarkEdgeMargin(width, height).coerceAtMost((short - 1) / 2)
        val available = short - 2 * margin
        // 分享图片通常按长边限宽。超过 8:5 时适当补偿，比例上下限保证滑杆始终生效。
        val basis = (maxOf(width, height) / 1.6f).coerceIn(short.toFloat(), short * 1.35f)
        val side = (basis * style.sizePercent / 100f).roundToInt().coerceIn(1, available)
        val total = if (style.caption.isBlank()) side else
            (side + (side * LABEL_EXTRA).roundToInt()).coerceAtMost(available)
        val roll = (gravityRollDeg / 90f).roundToInt().mod(4)
        val w = if (roll % 2 == 0) side else total
        val h = if (roll % 2 == 0) total else side
        val i = if (position in 0..8) position else 2
        val (x, y) = rotateImageAnchor(i % 3 / 2f, i / 3 / 2f, gravityRollDeg)
        val inset = if (i == 8 && bottomInset.isFinite()) bottomInset.coerceAtLeast(0f) else 0f
        fun offset(span: Int, anchor: Float, shift: Float): Int =
            margin + (span * anchor + shift).roundToInt().coerceIn(0, span)
        // 右下角避让品牌条，方向始终是成片的正上方。
        val dx = if (roll == 1) inset else if (roll == 3) -inset else 0f
        val dy = if (roll == 0) -inset else if (roll == 2) inset else 0f
        return Box(offset(width - w - 2 * margin, x, dx), offset(height - h - 2 * margin, y, dy), w, h, roll)
    }

    private fun drawBlock(canvas: Canvas, entry: Entry, box: Box) {
        val side = box.side
        val total = maxOf(box.width, box.height)
        val dest = Rect(0, 0, side, side)
        if (entry.label == null || total <= side) {
            canvas.drawBitmap(entry.qr, null, dest, entry.codePaint)
            return
        }
        // 两个区域共用同一条整数像素边界，避免半透明白底重叠而出现亮线。
        val modules = entry.qr.width / MODULE_SCALE
        val start = side - side * QUIET_ZONE / modules
        val save = canvas.save()
        canvas.clipRect(0, 0, side, start)
        canvas.drawBitmap(entry.qr, null, dest, entry.codePaint)
        canvas.restoreToCount(save)
        dest.set(0, start, side, total)
        canvas.drawBitmap(entry.label, null, dest, entry.labelPaint)
    }

    /** 只复制落在防伪采样区内的原图小块，以相同的混合方式画半透明码及说明。 */
    internal fun fingerprintOverlay(
        src: Bitmap,
        url: String,
        position: Int,
        inset: Float,
        style: NavigationQrStyle,
        fixedFonts: Boolean = false,
    ): AntiCounterfeit.Overlay? {
        if (src.isRecycled) return null
        val entry = entry(url, style, fixedFonts) ?: return null
        val box = placement(src.width, src.height, position, 0f, inset, entry.style)
        val (x, y, w, h) = box
        val rows = minOf(h, src.height * 10 / 16 - y)
        if (rows <= 0) return null
        val patch = Bitmap.createBitmap(w, rows, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(patch)
        if (entry.style.panelAlpha < 255) {
            canvas.drawBitmap(src, Rect(x, y, x + w, y + rows), Rect(0, 0, w, rows), null)
        }
        drawBlock(canvas, entry, box)
        return AntiCounterfeit.Overlay(patch, x, y)
    }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        url: String,
        position: Int,
        gravityRollDeg: Float = 0f,
        bottomInset: Float = 0f,
        style: NavigationQrStyle,
        fixedFonts: Boolean = false,
    ) {
        if (width <= 0 || height <= 0) return
        val entry = entry(url, style, fixedFonts) ?: return
        val box = placement(width, height, position, gravityRollDeg, bottomInset, entry.style)
        val save = canvas.save()
        try {
            val x = if (box.roll == 1 || box.roll == 2) box.width else 0
            val y = if (box.roll >= 2) box.height else 0
            canvas.translate((box.left + x).toFloat(), (box.top + y).toFloat())
            canvas.rotate(box.roll * 90f)
            drawBlock(canvas, entry, box)
        } finally {
            canvas.restoreToCount(save)
        }
    }
}
