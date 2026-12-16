package com.engcamera.projectgroup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.engcamera.data.DynamicValues
import com.engcamera.data.WatermarkState
import com.engcamera.data.WatermarkTemplates
import com.engcamera.i18n.I18n
import com.engcamera.util.WatermarkImageStore
import com.engcamera.watermark.ImageWatermark
import com.engcamera.watermark.WatermarkRenderer
import com.engcamera.watermark.WebTemplateRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val BASIS = 720
private const val FRAME_HEIGHT = BASIS * 4 / 3
private val previewDispatcher = Dispatchers.Default.limitedParallelism(1)
private class Preview(val bitmap: Bitmap? = null, val message: String? = null)

/** 一次打开面板共用一份动态值快照。仅在卡片可见时生成预览，不写工程或模板磁盘缓存。 */
@Composable
internal fun ProjectWatermarkPreview(
    state: WatermarkState,
    dynamic: DynamicValues,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier.fillMaxSize().background(Color(0xFF40556C)),
        contentAlignment = Alignment.Center,
    ) {
        val context = LocalContext.current
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        if (w < 2 || h < 2) return@BoxWithConstraints
        val scale = minOf(1f, 512f / maxOf(w, h))
        val width = (w * scale).roundToInt().coerceAtLeast(2)
        val height = (h * scale).roundToInt().coerceAtLeast(2)
        val margin = with(LocalDensity.current) { 8.dp.toPx() * scale }
        val result by produceState<Preview?>(
            null, state, dynamic, width, height, margin, I18n.isZh(),
        ) {
            value = null
            value = try {
                withContext(previewDispatcher) {
                    val frame = renderPreview(context, state, dynamic, width, height, margin)
                    if (frame == null) Preview(message = I18n.t("暂无水印")) else Preview(frame)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Preview(message = I18n.t("预览不可用"))
            }
        }
        result?.bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        }
        result?.message?.let {
            Text(it, color = Color.White, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private class Picture(
    val bitmap: Bitmap,
    val placement: ImageWatermark.Placement,
    val opacity: Int,
    val above: Boolean,
)

/** 块和图片在同一参考画面中布局，再把两者的旋转外接框整体缩放到卡片。 */
private suspend fun renderPreview(
    context: Context,
    state: WatermarkState,
    dynamic: DynamicValues,
    width: Int,
    height: Int,
    margin: Float,
): Bitmap? {
    val isWeb = WatermarkRenderer.webCacheKey(state, dynamic, BASIS) != null
    val values = if (isWeb) WebTemplateRenderer.previewDynamic(dynamic) else dynamic
    if (isWeb) {
        val key = checkNotNull(WatermarkRenderer.webCacheKey(state, values, BASIS))
        val template = checkNotNull(WatermarkTemplates.find(state.templateId))
        val ready = withTimeoutOrNull(6000L) {
            suspendCancellableCoroutine<Boolean> { continuation ->
                WebTemplateRenderer.warmAsync(context, key, template, state, values, BASIS) {
                    if (continuation.isActive) continuation.resume(it != null)
                }
            }
        }
        check(ready == true)
    }
    currentCoroutineContext().ensureActive()
    if (state.photoFooter) {
        val footer = com.engcamera.watermark.PhotoFooter.preview(
            BASIS, FRAME_HEIGHT, state, values, com.engcamera.data.FullScreenWatermarkStore.current,
        ) ?: return null
        return try {
            val scale = minOf(width.toFloat() / footer.width, height.toFloat() / footer.height)
            val top = height - footer.height * scale
            val x = (width - footer.width * scale) / 2f
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                Canvas(it).drawBitmap(footer, null, RectF(x, top, width - x, height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            }
        } finally {
            footer.recycle()
        }
    }
    val block = WatermarkRenderer.render(state, BASIS, values)
    val pictures = mutableListOf<Picture>()
    try {
        val factor = if (isWeb) WebTemplateRenderer.webDrawFraction(state) * BASIS / block.width else 1f
        val rotation = if (state.followGravity) 0f else state.rotationDeg
        // 工程缩略图按竖屏 3:4 参考画面排版，再裁到图文整体范围。
        val bw = block.contentW * factor
        val bh = block.contentH * factor
        val (left, top) = WatermarkRenderer.positionBlock(
            BASIS, FRAME_HEIGHT, bw.roundToInt(), bh.roundToInt(), state.anchorX, state.anchorY, rotation,
            edgeToEdge = WatermarkRenderer.isFullWidthBar(state),
            extraBottomMarginPx = -WatermarkRenderer.bottomMarginAllowance(state, BASIS),
        )
        val cx = left + bw / 2f
        val cy = top + bh / 2f
        val parent = ImageWatermark.BlockBox(cx, cy, bw, bh, rotation)
        val bounds = RectF()
        fun include(cx: Float, cy: Float, w: Float, h: Float, angle: Float): RectF {
            val rect = RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            val mapped = RectF()
            Matrix().apply { setRotate(angle, cx, cy) }.mapRect(mapped, rect)
            bounds.union(mapped)
            return rect
        }
        val target = if (block.width > 1) {
            include(cx, cy, block.width * factor, block.height * factor, rotation)
        } else null
        val fields = ImageWatermark.imageFields(state).filter { it.second.imageOpacity > 0 }
        // 即使某个工程有多张图片，也只在合成期间持有受限采样的小图。
        val edge = (512 / sqrt(fields.size.coerceAtLeast(1).toFloat())).roundToInt().coerceAtLeast(32)
        for ((index, field) in fields.asReversed()) {
            currentCoroutineContext().ensureActive()
            val bmp = WatermarkImageStore.thumbnail(field.imageFile, edge) ?: continue
            val p = ImageWatermark.placement(field, bmp, parent, BASIS, FRAME_HEIGHT)
            if (p == null) {
                bmp.recycle()
                continue
            }
            pictures += Picture(bmp, p, field.imageOpacity, ImageWatermark.aboveBlock(index, field))
            include(p.cx, p.cy, p.w, p.h, p.rotation)
        }
        if (bounds.isEmpty) return null
        val fit = minOf((width - margin * 2) / bounds.width(), (height - margin * 2) / bounds.height())
        if (!fit.isFinite() || fit <= 0f) return null
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(), 0xFF59748A.toInt(), 0xFF2C3D53.toInt(), Shader.TileMode.CLAMP,
        )
        canvas.drawPaint(paint)
        paint.shader = null
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(fit, fit)
        canvas.translate(-bounds.centerX(), -bounds.centerY())
        fun drawImages(above: Boolean) {
            for (image in pictures) {
                if (image.above == above) ImageWatermark.draw(canvas, image.placement, image.bitmap, image.opacity)
            }
        }
        drawImages(false)
        if (target != null) {
            currentCoroutineContext().ensureActive()
            canvas.save()
            canvas.rotate(rotation, cx, cy)
            paint.alpha = state.style.overallOpacity.coerceIn(10, 100) * 255 / 100
            if (state.style.layout == "LIQUID_GLASS" && !isWeb) {
                // 在小图上直接采样卡片底图和下层图片，沿用成片的折射、着色和模糊。
                val cw = (target.width() * fit).roundToInt().coerceAtLeast(1)
                val ch = (target.height() * fit).roundToInt().coerceAtLeast(1)
                val frame = WatermarkRenderer.FrameContext(
                    output, width, height, rotation,
                    (width - cw) / 2f + (cx - bounds.centerX()) * fit,
                    (height - ch) / 2f + (cy - bounds.centerY()) * fit,
                )
                val glass = WatermarkRenderer.renderGlassCard(state, (BASIS * fit).roundToInt(), cw, ch, frame)
                canvas.drawBitmap(glass, null, target, paint)
                glass.recycle()
            }
            canvas.drawBitmap(block.bitmap, null, target, paint)
            canvas.restore()
        }
        drawImages(true)
        return output
    } finally {
        pictures.forEach { it.bitmap.recycle() }
        // 网页模板的原始位图由 WebView 渲染器管理，卡片只持有合成后的缩略图。
        if (!isWeb) block.bitmap.recycle()
    }
}
