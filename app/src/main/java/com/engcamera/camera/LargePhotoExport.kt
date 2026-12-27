package com.engcamera.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Picture
import com.engcamera.data.DynamicValues
import com.engcamera.data.FullScreenWatermark
import com.engcamera.data.WatermarkState
import com.engcamera.data.hasVisibleFields
import com.engcamera.data.navigationStamp
import com.engcamera.util.AntiCounterfeit
import com.engcamera.watermark.NavigationQrRenderer
import com.engcamera.watermark.PhotoFooter
import com.engcamera.watermark.TemplateFonts
import com.engcamera.watermark.WatermarkRenderer
import java.io.File

/** Record drawing commands once in final coordinates, then replay into each strip. */
internal class LargePhotoExport(
    private val photo: StripPhoto,
    private val preview: Bitmap,
    private val state: WatermarkState,
    private val values: DynamicValues,
    private val rotation: Int,
    private val fullScreen: FullScreenWatermark,
    private val annotations: ((Canvas, Float, Float) -> Unit)?,
) {
    private val w = photo.width
    private val h = photo.height
    private val stamp = state.navigationStamp(values)
    private val marked = state.hasVisibleFields(stamp) ||
        (state.marksEnabled && (state.antiFake || state.brandBadge)) || fullScreen.enabled

    // Match the verification grid of the finished photo. Reuse one row of cells
    // at a time, including any navigation code covering the sampling region.
    private fun fingerprint(footer: Bitmap?): String? {
        if (!state.marksEnabled || !state.antiFake) return null
        state.antiFakeCode.trim().takeIf { it.length == AntiCounterfeit.LENGTH }?.let { return it }
        val qr = stamp.takeUnless { state.photoFooter }
        val inset = if (qr?.position == 8) {
            WatermarkRenderer.drawFrameMarks(Canvas(), w, h, state, AntiCounterfeit.PLACEHOLDER, null)
        } else 0f
        var row: Bitmap? = null
        var top = -1
        try {
            val levels = AntiCounterfeit.levelsFromCells(w, h + (footer?.height ?: 0)) { pixels, x, y, cw, ch ->
                if (top != y) {
                    row?.recycle()
                    val stripe = photo.read(y, ch, footer)
                    row = stripe
                    top = y
                    if (qr != null) {
                        val c = Canvas(stripe)
                        c.translate(0f, -y.toFloat())
                        NavigationQrRenderer.draw(c, w, h, qr.url, qr.position, bottomInset = inset,
                            style = qr.style, fixedFonts = TemplateFonts.enabled(state.style.layout))
                    }
                }
                checkNotNull(row).getPixels(pixels, 0, cw, x, 0, cw, ch)
            }
            return AntiCounterfeit.encode(levels)
        } finally {
            row?.recycle()
        }
    }

    fun render(saveOriginal: Boolean, create: (offset: Long) -> File) {
        fun write(offset: Long, footer: Bitmap?, overlay: Picture?) {
            val file = create(offset)
            file.outputStream().buffered().use { photo.encode(it, footer, overlay) }
            // Reject an unreadable vendor JPEG before publishing any of the variants.
            val options = BitmapFactory.Options().apply { inSampleSize = 8 }
            val checkImage = checkNotNull(BitmapFactory.decodeFile(file.path, options))
            checkImage.recycle()
            check(options.outWidth > 0 && options.outHeight > 0)
        }
        if (saveOriginal) write(0, null, null)
        fun variant(fs: FullScreenWatermark, clean: Boolean) {
            val below = marked && state.photoFooter
            var footer = if (below) PhotoFooter.preview(w, h, state, values, fs) else null
            try {
                val code = if (marked) fingerprint(footer) else null
                if (footer != null && code != null && code != state.antiFakeCode.trim()) {
                    footer.recycle()
                    footer = PhotoFooter.preview(w, h, state.copy(antiFakeCode = code), values, fs)
                }
                val overlay = Picture()
                val c = overlay.beginRecording(w, h)
                if (marked && !below) {
                    WatermarkRenderer.drawOnCanvas(
                        c, w, h, state, values, state.rotationDeg, rotation,
                        backdrop = preview, gravityAnchor = true, antiFakeCode = code, fullScreenWatermark = fs,
                    )
                }
                overlay.endRecording()
                if (!clean && marked && annotations != null) write(1000, footer, overlay)
                val result = if (annotations == null) overlay else Picture().apply {
                    val target = beginRecording(w, h)
                    target.clipRect(0, 0, w, h)
                    target.drawPicture(overlay)
                    annotations.invoke(target, w.toFloat(), h.toFloat())
                    endRecording()
                }
                write(when {
                    clean -> 500L
                    marked && annotations != null -> 2000L
                    else -> 1000L
                }, footer, result)
            } finally {
                footer?.recycle()
            }
        }
        variant(fullScreen, false)
        if (fullScreen.enabled && fullScreen.keepCleanCopy) variant(fullScreen.copy(enabled = false), true)
    }
}
