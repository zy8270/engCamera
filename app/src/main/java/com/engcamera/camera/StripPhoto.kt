package com.engcamera.camera

import android.graphics.*
import com.engcamera.util.MediaSaver
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.OutputStream

/** Decode only the source rectangle that maps to the requested upright rows. */
@Suppress("DEPRECATION")
internal class StripPhoto(file: File, mirror: Boolean) : Closeable {
    private val source = checkNotNull(BitmapRegionDecoder.newInstance(file.path, false))
    private val rotation = MediaSaver.exifDegrees(file.path)
    val width = if (rotation % 180 == 0) source.width else source.height
    val height = if (rotation % 180 == 0) source.height else source.width
    private val transform = Matrix().apply {
        setRotate(rotation.toFloat())
        if (mirror) postScale(-1f, 1f)
        val bounds = RectF(0f, 0f, source.width.toFloat(), source.height.toFloat())
        mapRect(bounds)
        postTranslate(-bounds.left, -bounds.top)
    }
    private val inverse = Matrix().also { check(transform.invert(it)) }

    fun read(top: Int, rows: Int, footer: Bitmap? = null): Bitmap {
        val strip = Bitmap.createBitmap(width, rows, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(strip)
        canvas.translate(0f, -top.toFloat())
        if (top < height) {
            val bounds = RectF(0f, top.toFloat(), width.toFloat(), minOf(top + rows, height).toFloat())
            inverse.mapRect(bounds)
            val region = Rect()
            bounds.round(region)
            val tile = checkNotNull(source.decodeRegion(region, null))
            try {
                canvas.save()
                canvas.concat(transform)
                canvas.drawBitmap(tile, null, region, null)
                canvas.restore()
            } finally {
                tile.recycle()
            }
        }
        if (footer != null && top + rows > height) {
            canvas.drawBitmap(footer, null, Rect(0, height, width, height + footer.height), null)
        }
        return strip
    }

    fun encode(out: OutputStream, footer: Bitmap?, overlay: Picture?) {
        val total = height + (footer?.height ?: 0)
        val rows = (3_000_000 / width / 16).coerceIn(1, 48) * 16
        val encoder = JpegStrips(out, width, total, rows)
        for (top in 0 until total step rows) {
            val strip = read(top, minOf(rows, total - top), footer)
            try {
                if (overlay != null) {
                    val canvas = Canvas(strip)
                    canvas.translate(0f, -top.toFloat())
                    canvas.drawPicture(overlay)
                }
                encoder.append(encodeStrip(strip))
            } finally {
                strip.recycle()
            }
        }
    }

    override fun close() = source.recycle()
}

// Prefer YuvImage because Bitmap.compress may optimize different coding tables per strip.
private fun encodeStrip(bitmap: Bitmap): ByteArray {
    val w = (bitmap.width + 1) and -2
    val h = (bitmap.height + 1) and -2
    val nv21 = toNv21(bitmap.width, bitmap.height) { pair, stride, y, count ->
        bitmap.getPixels(pair, 0, stride, 0, y, bitmap.width, count)
    }
    val bytes = ByteArrayOutputStream()
    check(YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(Rect(0, 0, w, h), 95, bytes))
    return bytes.toByteArray()
}
