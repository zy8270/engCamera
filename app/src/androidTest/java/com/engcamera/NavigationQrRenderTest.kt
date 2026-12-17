package com.engcamera

import android.graphics.Bitmap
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

    @Test fun changingCoordinatesUpdatesPhotoAndFooterThenReturnsToSelectedPlace() {
        WatermarkRenderer.ensureFonts(InstrumentationRegistry.getInstrumentation().targetContext)
        val photo = Bitmap.createBitmap(1080, 1440, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val qr = defaultNavigationField().copy(enabled = true,
            navStyle = NavigationQrStyle(sizePercent = 30, opacityPercent = 100, caption = ""))
        val location = WatermarkField("loc", FieldType.LOCATION, "位置", "", enabled = false,
            pickedAddress = AddressParts(lat = 39.915, lng = 116.404))
        val fs = FullScreenWatermark()
        fun checkPoint(point: WatermarkCoordinates?, query: String, values: DynamicValues) {
            val expected = "https://engcamera.vgcad.com/nav/?$query"
            val state = WatermarkState(fields = listOf(location.copy(customCoordinates = point), qr), marksEnabled = false)
            val overlay = photo.copy(Bitmap.Config.ARGB_8888, true)
            WatermarkRenderer.drawOnCanvas(Canvas(overlay), photo.width, photo.height, state, values, 0f,
                fullScreenWatermark = fs)
            assertEquals(expected, decode(overlay))
            overlay.recycle()
            val footer = state.copy(photoFooter = true)
            val preview = requireNotNull(PhotoFooter.preview(photo.width, photo.height, footer, values, fs))
            assertEquals(expected, decode(preview))
            preview.recycle()
            val output = PhotoFooter.append(photo, footer, values, fs)
            assertEquals(expected, decode(output))
            output.recycle()
        }
        val gps = DynamicValues(navigationFix = 22.5 to 114.1)
        checkPoint(WatermarkCoordinates(23.129112, 113.264385), "lat=23.126435&lng=113.269715", gps)
        checkPoint(WatermarkCoordinates(-23.125, -113.25), "lat=-23.125000&lng=-113.250000", DynamicValues())
        checkPoint(null, "lat=39.916404&lng=116.410244", gps)
        photo.recycle()
    }
}
