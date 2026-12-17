package com.engcamera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.engcamera.data.*
import com.engcamera.watermark.PhotoFooter
import com.engcamera.watermark.WatermarkRenderer
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** 从实际输出的像素读回终点，覆盖切换坐标时的二维码缓存和照片底栏。 */
@RunWith(AndroidJUnit4::class)
class NavigationQrRenderTest {
    private fun decode(image: Bitmap): String {
        val w = image.width
        val h = image.height
        val pixels = IntArray(w * h)
        image.getPixels(pixels, 0, w, 0, 0, w, h)
        val binary = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))
        return QRCodeReader().decode(binary, mapOf(DecodeHintType.TRY_HARDER to true)).text
    }

    private fun checkJpeg(image: Bitmap, url: String, row: String?) {
        val bytes = ByteArrayOutputStream().use {
            check(image.compress(Bitmap.CompressFormat.JPEG, 92, it))
            it.toByteArray()
        }
        val jpeg = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val decoded = decode(jpeg)
        jpeg.recycle()
        assertEquals(url, decoded)
        val uri = Uri.parse(decoded)
        val lat = uri.getQueryParameter("lat")
        val lng = uri.getQueryParameter("lng")
        assertEquals(row, "$lat, $lng")
    }

    @Test fun changingCoordinatesUpdatesPhotoAndFooterThenReturnsToSelectedPlace() {
        WatermarkRenderer.ensureFonts(InstrumentationRegistry.getInstrumentation().targetContext)
        val photo = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val qr = defaultNavigationField().copy(enabled = true,
            navStyle = NavigationQrStyle(sizePercent = 30, opacityPercent = 100, caption = ""))
        val location = WatermarkField("loc", FieldType.LOCATION, "位置", "", enabled = true,
            pickedAddress = AddressParts(lat = 39.915, lng = 116.404))
        val fs = FullScreenWatermark()
        fun checkPoint(point: WatermarkCoordinates?, query: String, values: DynamicValues,
                       base: WatermarkField = location, digits: Int = 2) {
            val expected = "https://engcamera.vgcad.com/nav/?$query"
            val field = base.copy(customCoordinates = point)
            val style = WatermarkStyle(showLatLng = true, coordinateStyle = CoordinateStyle(precision = digits))
            val state = WatermarkState(fields = listOf(field, qr), style = style, marksEnabled = false)
            val row = field.locationLines(values, style).coordinates
            val overlay = photo.copy(Bitmap.Config.ARGB_8888, true)
            WatermarkRenderer.drawOnCanvas(Canvas(overlay), photo.width, photo.height, state, values, 0f,
                fullScreenWatermark = fs)
            checkJpeg(overlay, expected, row)
            overlay.recycle()
            val footer = state.copy(photoFooter = true)
            val preview = requireNotNull(PhotoFooter.preview(photo.width, photo.height, footer, values, fs))
            assertEquals(expected, decode(preview))
            preview.recycle()
            val output = PhotoFooter.append(photo, footer, values, fs)
            checkJpeg(output, expected, row)
            output.recycle()
        }
        val gps = DynamicValues(navigationFix = 22.5 to 114.1)
        checkPoint(WatermarkCoordinates(23.129112, 113.264385), "lat=23.129112&lng=113.264385&map=gcj02", gps)
        checkPoint(WatermarkCoordinates(-23.125, -113.25), "lat=-23.125000&lng=-113.250000", DynamicValues())
        checkPoint(null, "lat=39.915000&lng=116.404000&map=gcj02", gps)
        checkPoint(WatermarkCoordinates(23.129112, 113.264385), "lat=23.1291&lng=113.2644&map=gcj02",
            DynamicValues(), digits = 0)
        checkPoint(null, "lat=22.500000&lng=114.100000&map=gcj02",
            gps.copy(addressParts = AddressParts(city = "广州", lat = 23.1, lng = 113.2)),
            base = location.copy(pickedAddress = null))
        photo.recycle()
    }
}
