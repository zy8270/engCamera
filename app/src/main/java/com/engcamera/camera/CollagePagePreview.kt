package com.engcamera.camera

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import com.engcamera.R
import com.engcamera.data.CollageItem
import com.engcamera.data.CollageSettings
import com.engcamera.data.CollageTemplate
import com.engcamera.data.DynamicValues
import com.engcamera.data.FullScreenWatermarkStore
import com.engcamera.data.WatermarkState
import com.engcamera.i18n.I18n
import com.engcamera.watermark.CollageRenderer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 仅供预览。示例从内置图集读取，不进入相机队列、缓存目录或媒体库。 */
internal class CollagePreviewSource(
    private val resources: Resources,
    val photos: List<CollageItem>,
    sampleWatermark: WatermarkState,
) {
    val isSample = photos.isEmpty()
    // 只有 items 可含示例。UI 的数量、排序和保存始终以真实的 photos 为准。
    val items = photos.ifEmpty {
        val dynamic = DynamicValues(
            time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
            location = I18n.t("示例工程 · 1 号楼"),
            weather = I18n.t("晴 26℃"),
        )
        List(4) { index ->
            CollageItem(
                id = index.toLong(), file = File("sample-$index"), watermark = sampleWatermark,
                dynamic = dynamic, frameRotation = 0, rotationDeg = 0f,
                uprightWidth = 432, uprightHeight = 576,
            )
        }
    }

    // 同一面板内所有模板共用已加水印的缩略图。逐张准备，滚出视口的位图可由系统回收。
    private val cache = object : LruCache<Int, CollagePhotos.Photo>(12 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: CollagePhotos.Photo) =
            value.image.allocationByteCount + (value.background?.allocationByteCount ?: 0)
    }
    private val lock = Mutex()
    private val sample by lazy { BitmapFactory.decodeResource(resources, R.drawable.collage_sample) }

    private fun sampleImage(index: Int): Bitmap {
        val w = sample.width / 2
        val h = sample.height / 2
        val left = index % 2 * w
        val top = index / 2 * h
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            android.graphics.Canvas(it).drawBitmap(sample, -left.toFloat(), -top.toFloat(), null)
        }
    }

    suspend fun photo(index: Int): CollagePhotos.Photo = lock.withLock {
        cache.get(index)?.let { return it }
        withContext(Dispatchers.IO) {
            val item = items[index]
            val bitmap = if (isSample) sampleImage(index) else
                CollagePhotos.decode(item, 640, 640, preview = true) ?: error(I18n.t("图片读取失败"))
            CollagePhotos.prepare(item, bitmap, blur = true).also { cache.put(index, it) }
        }
    }
}

@Composable
internal fun rememberCollageSource(
    items: List<CollageItem>,
    sampleWatermark: WatermarkState,
): CollagePreviewSource {
    val resources = LocalContext.current.resources
    val sample = sampleWatermark.takeIf { items.isEmpty() }
    val fullScreen by FullScreenWatermarkStore.state.collectAsState()
    return remember(items, sample, fullScreen, I18n.isZh()) {
        CollagePreviewSource(resources, items, sampleWatermark)
    }
}

@Composable
internal fun rememberPageLayout(source: CollagePreviewSource, settings: CollageSettings): CollageRenderer.Layout =
    remember(source, settings.copy(keepCameraOriginals = false)) {
        CollageRenderer.outputLayout(source.items, settings)
    }

/** 一个可见行。所有坐标都取自导出的 Layout，连页眉和页脚也沿用原画布坐标。 */
@Composable
private fun PageRow(
    source: CollagePreviewSource,
    layout: CollageRenderer.Layout,
    template: CollageTemplate,
    row: Int,
    modifier: Modifier,
) {
    val start = row * layout.cols
    val end = minOf(start + layout.cols, layout.cells.size)
    val top = if (row == 0) 0 else layout.cells[start].top
    val photos = remember(source, start, end) { List(end - start) { mutableStateOf<CollagePhotos.Photo?>(null) } }
    var failed by remember(source, start, end) { mutableStateOf(false) }
    LaunchedEffect(source, start, end) {
        for (index in start until end) {
            try {
                photos[index - start].value = source.photo(index)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
    }
    Box(modifier.background(Color.White).clipToBounds(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val ratio = size.width / layout.pageW
            drawContext.canvas.nativeCanvas.withSave {
                scale(ratio, ratio)
                translate(0f, -top.toFloat())
                if (row == 0) CollageRenderer.drawHeader(this, layout, template)
                for (index in start until end) {
                    val photo = photos[index - start].value
                    if (photo != null) {
                        CollagePhotos.draw(this, layout, index, photo)
                    } else {
                        drawRect(layout.cells[index], android.graphics.Paint().apply { color = CollageRenderer.FILL_GRAY })
                    }
                }
                if (end == layout.cells.size) CollageRenderer.drawFooter(this, layout, template)
            }
        }
        if (failed) {
            Text(I18n.t("预览不可用"), style = MaterialTheme.typography.labelSmall, color = Color.DarkGray,
                modifier = Modifier.background(Color.White))
        }
    }
}

/** 长图按行加载，最多只为当前可见部分准备照片，无需创建一张巨大的预览位图。 */
@Composable
internal fun CollagePage(
    source: CollagePreviewSource,
    layout: CollageRenderer.Layout,
    template: CollageTemplate,
    modifier: Modifier = Modifier,
    zoom: Float = 1f,
    scrollable: Boolean = true,
) {
    val list = rememberLazyListState()
    val horizontal = rememberScrollState()
    LaunchedEffect(template, layout.cols, source) {
        list.scrollToItem(0)
        horizontal.scrollTo(0)
    }
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        // 常见的两行照片优先全页展示。过长的页面保留可读的列宽，按行滚动。
        val fitWidth = (maxHeight - 1.dp).coerceAtLeast(1.dp) * (layout.pageW.toFloat() / layout.pageH)
        val baseWidth = if (fitWidth >= maxWidth * .72f) minOf(maxWidth, fitWidth) else maxWidth
        val pageWidth = baseWidth * zoom
        Box(Modifier.horizontalScroll(horizontal, enabled = zoom > 1f)) {
            LazyColumn(
                modifier = Modifier.width(pageWidth),
                state = list,
                userScrollEnabled = scrollable,
            ) {
                items(layout.rows) { row ->
                    val top = if (row == 0) 0 else layout.cells[row * layout.cols].top
                    val bottom = layout.cells.getOrNull((row + 1) * layout.cols)?.top ?: layout.pageH
                    val height = pageWidth * ((bottom - top).toFloat() / layout.pageW)
                    PageRow(source, layout, template, row, Modifier.fillMaxWidth().height(height.coerceAtLeast(1.dp)))
                }
            }
        }
        if (scrollable && list.canScrollForward && zoom == 1f) {
            Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp)) {
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .42f))))
                val x = size.width / 2
                val y = size.height * .64f
                val dx = 6.dp.toPx()
                val center = Offset(x, y + dx / 2)
                drawLine(Color.White, Offset(x - dx, y), center, 1.6.dp.toPx())
                drawLine(Color.White, center, Offset(x + dx, y), 1.6.dp.toPx())
            }
        }
    }
}

/** 小图标保持两列，便于直接比较页眉。大图始终按用户选择的列数和全部照片绘制。 */
@Composable
internal fun TemplateThumbnail(source: CollagePreviewSource, settings: CollageSettings, template: CollageTemplate) {
    val title = settings.titleOf(template)
    val layout = remember(source, template, title) {
        val subset = source.items.take(4)
        val format = CollageSettings(
            columns = minOf(2, subset.size), templateId = template.id, titles = mapOf(template.id to title),
        )
        CollageRenderer.outputLayout(subset, format)
    }
    CollagePage(source, layout, template, Modifier.width(28.dp).height(32.dp), scrollable = false)
}
