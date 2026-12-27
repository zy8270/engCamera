package com.engcamera.camera

import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.engcamera.data.DynamicValues
import com.engcamera.data.FullScreenWatermark
import com.engcamera.data.WatermarkState
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StripPhotoTest {
    @Test fun rotateMirrorAndDrawAcrossStripBoundary() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val input = File.createTempFile("source", ".jpg", dir)
        val output = File.createTempFile("result", ".jpg", dir)
        val source = Bitmap.createBitmap(1601, 901, Bitmap.Config.ARGB_8888)
        try {
            source.eraseColor(Color.BLUE)
            Canvas(source).drawRect(0f, 0f, 1601f, 450f, Paint().apply { color = Color.RED })
            input.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 98, it)) }
            ExifInterface(input.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            StripPhoto(input, mirror = true).use { photo ->
                val state = WatermarkState(fields = emptyList(), marksEnabled = false)
                LargePhotoExport(photo, source, state, DynamicValues(), 0, FullScreenWatermark()) { c, w, _ ->
                    c.drawRect(0f, 742f, w, 790f, Paint().apply { color = Color.GREEN })
                }.render(false) { output }
            }
            val result = checkNotNull(BitmapFactory.decodeFile(output.path))
            assertEquals(901, result.width)
            assertEquals(1601, result.height)
            assertTrue(Color.red(result.getPixel(10, 10)) > 220)
            assertTrue(Color.blue(result.getPixel(900, 1600)) > 220)
            for (y in 760..776) assertTrue(Color.green(result.getPixel(400, y)) > 220)
            result.recycle()
        } finally {
            source.recycle()
            input.delete()
            output.delete()
        }
    }

    @Test fun mate40FullSizeWithMarksAndAnnotation() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val input = File.createTempFile("source", ".jpg", dir)
        val files = mutableMapOf<Long, File>()
        try {
            // Create the fixture in small bands, independent of the phone's camera resolutions.
            input.outputStream().buffered().use { out ->
                val writer = JpegStrips(out, 7008, 5256, 416)
                for (y in 0 until 5256 step 416) {
                    val h = minOf(416, 5256 - y)
                    val bytes = java.io.ByteArrayOutputStream()
                    val data = ByteArray(7008 * h * 3 / 2) { 128.toByte() }
                    java.util.Arrays.fill(data, 0, 7008 * h, (40 + y / 32).toByte())
                    check(YuvImage(data, ImageFormat.NV21, 7008, h, null)
                        .compressToJpeg(Rect(0, 0, 7008, h), 95, bytes))
                    writer.append(bytes.toByteArray())
                }
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = previewSampleSize(7008, 5256) }
            val preview = checkNotNull(BitmapFactory.decodeFile(input.path, opts))
            assertEquals(3504, preview.width)
            assertEquals(2628, preview.height)
            StripPhoto(input, false).use { photo ->
                LargePhotoExport(photo, preview, WatermarkState(), DynamicValues(time = "2026-12-27 12:13:14"),
                    0, FullScreenWatermark()) { c, _, _ ->
                    c.drawRect(3150f, 365f, 3500f, 480f, Paint().apply { color = Color.GREEN })
                }.render(false) { offset ->
                    File.createTempFile("output", ".jpg", dir).also { files[offset] = it }
                }
            }
            preview.recycle()
            assertEquals(setOf(1000L, 2000L), files.keys)
            for ((offset, file) in files) {
                StripPhoto(file, false).use { image ->
                    assertEquals(7008, image.width)
                    assertEquals(5256, image.height)
                    val band = image.read(400, 32)
                    for (y in 0..31) assertEquals(offset == 2000L, Color.green(band.getPixel(3300, y)) > 220)
                    band.recycle()
                    val last = image.read(5190, 66)
                    assertTrue(Color.red(last.getPixel(3504, 64)) in 190..210)
                    last.recycle()
                }
            }
        } finally {
            input.delete()
            files.values.forEach { it.delete() }
        }
    }
}
