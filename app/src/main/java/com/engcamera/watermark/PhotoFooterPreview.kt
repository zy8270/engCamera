package com.engcamera.watermark

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import com.engcamera.data.DynamicValues
import com.engcamera.data.FullScreenWatermarkStore
import com.engcamera.data.TemplateBackend
import com.engcamera.data.WatermarkState
import com.engcamera.data.WatermarkTemplates
import com.engcamera.i18n.I18n
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 只生成短边受限的底栏，不抓取也不复制相机帧。动态字段更新时保留上一帧以免取景器跳动。 */
@Composable
internal fun rememberPhotoFooter(state: WatermarkState, dynamic: DynamicValues, aspect: Float): Bitmap? {
    if (!state.photoFooter) return null
    val fs by FullScreenWatermarkStore.state.collectAsState()
    val template = WatermarkTemplates.find(state.templateId)
    val web = template?.backend == TemplateBackend.WEB && state.fields.any { it.enabled && it.type.isText }
    val values = if (web) WebTemplateRenderer.previewDynamic(dynamic) else dynamic
    val ratio = aspect.takeIf { it.isFinite() && it > 0f } ?: .75f
    val width = (800f * ratio).roundToInt().coerceIn(800, 1440)
    val height = (width / ratio).roundToInt().coerceAtLeast(1)
    val tick = if (web) WebTemplateRenderer.tick.collectAsState().value else 0L
    if (web) {
        val ctx = LocalContext.current
        val basis = minOf(width, height)
        val id = WatermarkRenderer.webCacheKey(state, values, basis)
        LaunchedEffect(id) {
            if (id != null && WebTemplateRenderer.current(id) == null) {
                WebTemplateRenderer.warmAsync(ctx, id, template, state, values, basis)
            }
        }
    }
    return key(state.templateId, width, height) {
        produceState<Bitmap?>(null, state, values, fs, tick) {
            value = withContext(Dispatchers.Default) { PhotoFooter.preview(width, height, state, values, fs) }
        }.value
    }
}

/** 取景器与底栏合在一起等比放入可用空间。照片保留原画幅，焦点、镜像和辅助线仍以 PreviewView 为准。 */
@Composable
internal fun LivePhotoFrame(
    aspect: Float, roll: Int, below: Boolean, footer: Bitmap?, onEdit: () -> Unit,
    content: @Composable () -> Unit,
) {
    val angle = roll.mod(360)
    val sideways = angle == 90 || angle == 270
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            // 外层同时容纳照片和底栏，宽画幅时比实际照片宽。裁剪必须跟随内层照片尺寸。
            Box(Modifier.fillMaxSize().clipToBounds(), propagateMinConstraints = true) { content() }
            if (footer != null) {
                Image(
                    footer.asImageBitmap(), I18n.t("照片下方的水印"), Modifier.clickable(onClick = onEdit),
                    contentScale = ContentScale.FillBounds,
                )
            }
        },
    ) { children, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val stripRatio = if (footer != null) footer.height.toFloat() / footer.width else 0f
        // 以照片屏幕宽为 1。竖拍底栏增加高度，横拍底栏增加宽度。
        val extent = if (sideways) stripRatio / aspect else stripRatio
        val scale = minOf(w / (1f + if (sideways) extent else 0f), h / (1f / aspect + if (sideways) 0f else extent))
        val pw = if (below) scale.roundToInt().coerceIn(1, w.coerceAtLeast(1)) else w
        val ph = if (below) (scale / aspect).roundToInt().coerceIn(1, h.coerceAtLeast(1)) else h
        val sw = if (sideways) ph else pw
        val sh = (sw * stripRatio).roundToInt()
        val preview = children[0].measure(Constraints.fixed(pw, ph))
        val strip = children.getOrNull(1)?.measure(Constraints.fixed(sw, sh))
        val x = (w - pw - if (sideways) sh else 0) / 2
        val y = (h - ph - if (sideways) 0 else sh) / 2
        layout(w, h) {
            preview.place(x + if (angle == 90) sh else 0, y + if (angle == 180) sh else 0)
            if (strip != null) {
                val left = x + if (angle == 270) pw else 0
                val top = y + if (angle == 0) ph else 0
                // 旋转前的中心对齐到旋转后的矩形中心，防止 90° 或 270° 时落回原片上。
                val delta = if (sideways) (sh - sw) / 2f else 0f
                strip.placeWithLayer(left, top) {
                    rotationZ = angle.toFloat()
                    translationX = delta
                    translationY = -delta
                }
            }
        }
    }
}
