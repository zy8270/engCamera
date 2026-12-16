package com.engcamera.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import coil.imageLoader
import coil.request.ImageRequest
import com.engcamera.i18n.I18n
import com.engcamera.util.MediaSaver.MediaEntry
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

/** 缩略图与大图分开缓存，视频只读缩略帧。离开相册后缓存随界面释放。 */
internal class Thumbnails(private val context: Context) {
    private val dispatcher = Dispatchers.IO.limitedParallelism(3)
    private val memory =
        object :
            LruCache<MediaEntry, Bitmap>(
                (Runtime.getRuntime().maxMemory() / 10).coerceIn(6L shl 20, 28L shl 20).toInt()
            ) {
            override fun sizeOf(key: MediaEntry, value: Bitmap) = value.allocationByteCount
        }

    fun peek(item: MediaEntry) = memory.get(item)

    @Suppress("DEPRECATION")
    suspend fun load(item: MediaEntry, size: Int): Bitmap? =
        withContext(dispatcher) {
            peek(item)?.let {
                return@withContext it
            }
            val resolver = context.contentResolver
            val image =
                runCatching {
                        if (Build.VERSION.SDK_INT >= 29)
                            resolver.loadThumbnail(item.uri, Size(size, size), null)
                        else if (item.isVideo)
                            MediaStore.Video.Thumbnails.getThumbnail(
                                resolver,
                                item.id,
                                MediaStore.Video.Thumbnails.MINI_KIND,
                                null,
                            )
                        else null
                    }
                    .getOrNull()
                    ?: if (item.isVideo) null
                    else {
                        ensureActive()
                        val request =
                            ImageRequest.Builder(context)
                                .data(item.uri)
                                .size(size, size)
                                .allowHardware(false)
                                .memoryCacheKey(
                                    "album:${item.uri}:${item.modified}:${item.generation}"
                                )
                                .build()
                        (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
                    }
            if (image != null) memory.put(item, image)
            image
        }
}

@Composable
internal fun Thumbnail(item: MediaEntry, cache: Thumbnails, size: Int, modifier: Modifier) {
    key(item) {
        val bitmap by
            produceState(cache.peek(item), item) {
                if (value == null) value = cache.load(item, size)
            }
        Box(
            modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            val pixels = bitmap
            if (pixels != null)
                Image(
                    pixels.asImageBitmap(),
                    null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            else
                Icon(
                    if (item.isVideo) Icons.Default.Movie else Icons.Default.Image,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f),
                )
        }
    }
}

@Composable
internal fun GalleryGrid(
    vm: GalleryViewModel,
    state: GalleryState,
    grid: LazyGridState,
    thumbnails: Thumbnails,
    onGridBounds: (Rect) -> Unit,
    onOpen: (MediaEntry) -> Unit,
) {
    val album = state.album
    val currentOpen by rememberUpdatedState(onOpen)
    val cols by vm.columns.collectAsState()
    var preview by remember { mutableStateOf<Int?>(null) }
    val columns = preview ?: cols
    val showChecks =
        animateFloatAsState(if (state.selecting) 1f else 0f, tween(145), label = "gallery.check")
    val drawChecks by remember { derivedStateOf { showChecks.value > 0f } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pixels = with(LocalDensity.current) { (maxWidth / 3).roundToPx().coerceIn(128, 512) }
        LaunchedEffect(album, grid, pixels, columns) {
            var prior = 0
            snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .collectLatest { end ->
                    val reverse = end < prior
                    prior = end
                    delay(75)
                    val last = if (reverse) grid.firstVisibleItemIndex else end
                    val index = last - (album.dayAtCell(last).header - album.dayAtCell(last).start)
                    val nearby =
                        if (reverse) index - 2 * columns until index
                        else index until index + 2 * columns
                    for (i in nearby) {
                        val entry = album.items.getOrNull(i) ?: continue
                        if (thumbnails.peek(entry) == null) thumbnails.load(entry, pixels)
                    }
                }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = grid,
            horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            contentPadding = PaddingValues(bottom = if (state.selecting) 80.dp else 16.dp),
            modifier =
                Modifier.fillMaxSize()
                    .onGloballyPositioned { onGridBounds(it.boundsInRoot()) }
                    .galleryGestures(grid, vm, { preview = it }, { currentOpen(it) }),
        ) {
            for (day in album.days) {
                item(
                    key = "day:${day.time}",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "day",
                ) {
                    val group = album.inDay(day)
                    val all =
                        state.selected.size >= day.count && group.all { it.uri in state.selected }
                    val title = dateLabel(day.time)
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(
                                start = 15.dp,
                                end = if (album.items.size > columns * 6) 24.dp else 8.dp,
                            )
                            .heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            day.count.toString(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Spacer(Modifier.weight(1f))
                        val desc = (if (all) I18n.t("取消全选") else I18n.t("全选")) + " · " + title
                        IconButton({ vm.toggleGroup(group) }, modifier = Modifier.size(42.dp)) {
                            Icon(
                                if (all) Icons.Default.CheckCircle
                                else Icons.Default.RadioButtonUnchecked,
                                desc,
                                Modifier.size(21.dp),
                                tint =
                                    if (all) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                }
                items(
                    day.count,
                    key = { album.items[it + day.start].uri },
                    contentType = { "media" },
                ) { index ->
                    val item = album.items[index + day.start]
                    val checked = item.uri in state.selected
                    Box(
                        Modifier.aspectRatio(1f)
                            .animateItem(
                                fadeInSpec = null,
                                fadeOutSpec = null,
                                placementSpec = tween(165),
                            )
                            .semantics(mergeDescendants = true) {
                                contentDescription = item.name
                                if (state.selecting) selected = checked
                                onClick {
                                    if (state.selecting) vm.toggle(item.uri) else currentOpen(item)
                                    true
                                }
                                onLongClick {
                                    vm.mark(item.uri, true)
                                    true
                                }
                            }
                    ) {
                        Thumbnail(item, thumbnails, pixels, Modifier.fillMaxSize())
                        if (checked)
                            Box(
                                Modifier.matchParentSize()
                                    .background(Color(0x50063062))
                                    .border(2.dp, MaterialTheme.colorScheme.primary)
                            )
                        if (item.isVideo)
                            Row(
                                Modifier.align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .background(Color(0xAA000000), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    I18n.t("视频"),
                                    Modifier.size(13.dp),
                                    tint = Color.White,
                                )
                                if (item.durationMs > 0)
                                    Text(
                                        item.durationLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                    )
                            }
                        if (drawChecks)
                            Box(
                                Modifier.align(Alignment.TopEnd)
                                    .padding(5.dp)
                                    .size(if (columns > 4) 19.dp else 23.dp)
                                    .graphicsLayer { alpha = showChecks.value }
                                    .background(
                                        if (checked) Color(0xff245fa6) else Color(0x44000000),
                                        CircleShape,
                                    )
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (checked)
                                    Icon(
                                        Icons.Default.Check,
                                        null,
                                        Modifier.size(15.dp),
                                        tint = Color.White,
                                    )
                            }
                    }
                }
            }
        }
        if (album.items.size > columns * 6 && !state.selecting) FastScroll(grid, album)
    }
}

@Composable
private fun BoxScope.FastScroll(grid: LazyGridState, album: Album) {
    val tall by
        remember(grid) { derivedStateOf { grid.canScrollForward || grid.canScrollBackward } }
    if (!tall) return
    var drag by remember { mutableStateOf<Float?>(null) }
    var shown by remember { mutableStateOf(false) }
    val moving = grid.isScrollInProgress
    LaunchedEffect(moving, drag != null) {
        if (moving || drag != null) shown = true
        else {
            delay(1600)
            shown = false
        }
    }
    val alpha by animateFloatAsState(if (shown) 1f else .56f, tween(160), label = "scroll")
    val handle = 44.dp
    BoxWithConstraints(
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(22.dp).padding(vertical = 6.dp)
    ) {
        val range = with(LocalDensity.current) { (maxHeight - handle).toPx().coerceAtLeast(1f) }
        fun fraction(): Float {
            val visible = grid.layoutInfo.visibleItemsInfo.size
            return drag
                ?: (grid.firstVisibleItemIndex.toFloat() / (album.cells - visible).coerceAtLeast(1))
                    .coerceIn(0f, 1f)
        }
        val offset = Modifier.offset { IntOffset(0, (fraction() * range).roundToInt()) }
        Box(
            offset.fillMaxWidth().height(handle).pointerInput(album, range) {
                detectVerticalDragGestures(
                    onDragStart = { drag = fraction() },
                    onDragCancel = { drag = null },
                    onDragEnd = { drag = null },
                ) { change, dy ->
                    change.consume()
                    val f = (fraction() + dy / range).coerceIn(0f, 1f)
                    drag = f
                    grid.requestScrollToItem((f * (album.cells - 1)).roundToInt())
                }
            },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(
                Modifier.graphicsLayer { this.alpha = alpha }
                    .padding(end = 2.dp)
                    .width(if (drag != null) 24.dp else 13.dp)
                    .height(38.dp)
                    .background(Color(0xD429435E), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(3.dp, 16.dp).background(Color.White, CircleShape))
            }
        }
        drag?.let { f ->
            val day = album.dayAtCell((f * (album.cells - 1)).roundToInt())
            Box(
                offset
                    .height(handle)
                    .wrapContentWidth(Alignment.End, unbounded = true)
                    .padding(end = 36.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    dateLabel(day.time, false),
                    Modifier.background(Color(0xE6192D45), CircleShape)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
