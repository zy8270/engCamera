package com.engcamera.gallery

import android.app.Activity
import android.net.Uri
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.engcamera.i18n.I18n
import com.engcamera.util.MediaSaver.MediaEntry
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
internal fun GalleryViewer(
    album: Album,
    open: MediaEntry,
    grid: LazyGridState,
    gridBounds: Rect,
    thumbnails: Thumbnails,
    onPage: (MediaEntry) -> Unit,
    onDismiss: () -> Unit,
    onAction: (GalleryAction, MediaEntry) -> Unit,
) {
    val pager =
        rememberPagerState(initialPage = album.positions.getValue(open.uri)) { album.items.size }
    val item = album.items.getOrNull(pager.currentPage) ?: open
    val scope = rememberCoroutineScope()
    var chrome by remember { mutableStateOf(true) }
    var closing by remember { mutableStateOf(false) }
    var play by remember(item.uri) { mutableStateOf(false) }
    var zoomed by remember(item.uri) { mutableStateOf(false) }
    var drag by remember(item.uri) { mutableFloatStateOf(0f) }
    val travel = remember { Animatable(0f) }
    // 变换只读取当前单元的位置。分页后将目标单元带回可见区，再从当前位置收起。
    fun cell(): Rect? {
        val info =
            grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == item.uri } ?: return null
        val x = gridBounds.left + info.offset.x
        val y = gridBounds.top + info.offset.y
        return Rect(x, y, x + info.size.width, y + info.size.height)
    }
    var origin by remember { mutableStateOf(cell()) }
    LaunchedEffect(Unit) { travel.animateTo(1f, tween(225, easing = FastOutSlowInEasing)) }
    LaunchedEffect(pager.settledPage, album) {
        val index = pager.settledPage
        val current = album.items.getOrNull(index) ?: return@LaunchedEffect
        onPage(current)
        val info = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == current.uri }
        if (
            info == null ||
                info.offset.y < 0 ||
                info.offset.y + info.size.height > gridBounds.height
        ) {
            grid.scrollToItem(album.gridIndex(index))
        }
        origin = cell()
    }
    fun close() {
        if (closing) return
        closing = true
        origin = cell()
        scope.launch {
            travel.animateTo(0f, tween(190, easing = FastOutSlowInEasing))
            onDismiss()
        }
    }
    val window = (LocalContext.current as? Activity)?.window
    DisposableEffect(chrome, play, window) {
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val bars = WindowInsetsCompat.Type.systemBars()
        val original = controller?.systemBarsBehavior
        if (!chrome && !play)
            controller?.let {
                it.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(bars)
            }
        onDispose {
            if (!chrome && !play && original != null) {
                controller.show(bars)
                controller.systemBarsBehavior = original
            }
        }
    }
    BackHandler { if (play) play = false else close() }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize()
                .graphicsLayer {
                    alpha = travel.value * (1f - (drag / size.height).coerceIn(0f, .72f))
                }
                .background(Color.Black)
        )
        HorizontalPager(
            state = pager,
            key = { album.items[it].uri },
            userScrollEnabled = !zoomed && !closing && !play,
            pageSpacing = 12.dp,
            modifier =
                Modifier.fillMaxSize().graphicsLayer {
                    val r = origin
                    val out = 1f - travel.value
                    val pull = (drag / size.height).coerceIn(0f, .8f)
                    val scale = if (r == null) .86f else (r.width / size.width).coerceIn(.05f, 1f)
                    scaleX = (1f + (scale - 1f) * out) * (1f - .3f * pull)
                    scaleY = scaleX
                    translationX = if (r == null) 0f else out * (r.center.x - size.width / 2)
                    translationY =
                        drag * travel.value +
                            if (r == null) 0f else out * (r.center.y - size.height / 2)
                    alpha = (travel.value * 3f).coerceIn(0f, 1f)
                },
        ) { index ->
            val entry = album.items[index]
            key(entry.uri) {
                ViewerPage(
                    entry,
                    thumbnails,
                    onTap = { chrome = !chrome },
                    onZoom = { if (index == pager.currentPage) zoomed = it },
                    onPull = { if (index == pager.currentPage) drag = it },
                    onClose = { close() },
                    onPlay = { play = true },
                )
            }
        }
        AnimatedVisibility(
            chrome && !closing && !play && drag < 12f,
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(90)),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(Color(0xd0101418))
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton({ close() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            I18n.t("返回相册"),
                            tint = Color.White,
                        )
                    }
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            remember(item) {
                                SimpleDateFormat("yyyy-MM-dd  HH:mm", Locale.US).format(item.timeMs)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 1,
                        )
                        Text(
                            "${pager.currentPage+1} / ${album.items.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.LightGray,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton({ onAction(GalleryAction.DETAILS, item) }) {
                        Icon(Icons.Default.Info, I18n.t("文件信息"), tint = Color.White)
                    }
                }
                Spacer(Modifier.weight(1f))
                GalleryActions(Modifier.navigationBarsPadding(), true, dark = true) {
                    onAction(it, item)
                }
            }
        }
        if (play)
            Playback(
                item.uri,
                { play = false },
                {
                    play = false
                    onAction(GalleryAction.OPEN, item)
                },
            )
    }
}

@Composable
private fun ViewerPage(
    item: MediaEntry,
    cache: Thumbnails,
    onTap: () -> Unit,
    onZoom: (Boolean) -> Unit,
    onPull: (Float) -> Unit,
    onClose: () -> Unit,
    onPlay: () -> Unit,
) {
    val context = LocalContext.current
    val zoomChanged by rememberUpdatedState(onZoom)
    val pullChanged by rememberUpdatedState(onPull)
    val close by rememberUpdatedState(onClose)
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var aspect by remember { mutableFloatStateOf(1f) }
    var loading by remember { mutableStateOf(!item.isVideo) }
    var failed by remember { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }
    val shownScale by
        animateFloatAsState(scale, if (touching) snap() else tween(175), label = "zoom")
    val shownPan by animateOffsetAsState(pan, if (touching) snap() else tween(175), label = "pan")
    fun transform(w: Float, h: Float, focus: Offset, delta: Offset, next: Float) {
        val fitW = minOf(w, h * aspect)
        val fitH = minOf(h, w / aspect)
        val dx = ((fitW * next - w) / 2).coerceAtLeast(0f)
        val dy = ((fitH * next - h) / 2).coerceAtLeast(0f)
        val point = focus - Offset(w / 2, h / 2)
        val adjusted = point + (pan - point) * (next / scale) + delta
        pan = Offset(adjusted.x.coerceIn(-dx, dx), adjusted.y.coerceIn(-dy, dy))
        if ((scale > 1f) != (next > 1f)) zoomChanged(next > 1f)
        scale = next
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(item.uri) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { point ->
                        if (!item.isVideo)
                            transform(
                                size.width.toFloat(),
                                size.height.toFloat(),
                                point,
                                Offset.Zero,
                                if (scale > 1f) 1f else 2.5f,
                            )
                    },
                )
            }
            .pointerInput(item.uri) {
                awaitEachGesture {
                    val first = awaitFirstDown(false, PointerEventPass.Initial)
                    var pull = false
                    var multi = false
                    var distance = 0f
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.none { it.pressed }) break
                            val change = event.changes.first()
                            val delta = change.position - first.position
                            if (event.changes.size > 1) {
                                multi = true
                                pull = false
                                pullChanged(0f)
                            }
                            if (multi || scale > 1f) {
                                if (
                                    !multi &&
                                        delta.getDistance() < viewConfiguration.touchSlop &&
                                        !touching
                                )
                                    continue
                                touching = true
                                if (!item.isVideo)
                                    transform(
                                        size.width.toFloat(),
                                        size.height.toFloat(),
                                        event.calculateCentroid(useCurrent = false).let {
                                            if (it == Offset.Unspecified) first.position else it
                                        },
                                        event.calculatePan(),
                                        (scale * event.calculateZoom()).coerceIn(1f, 5f),
                                    )
                            } else {
                                if (!pull && delta.getDistance() > viewConfiguration.touchSlop) {
                                    if (delta.y <= abs(delta.x)) break
                                    pull = true
                                }
                                if (!pull) continue
                                distance = delta.y.coerceAtLeast(0f)
                                pullChanged(distance)
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } finally {
                        touching = false
                    }
                    if (pull && distance > size.height * .14f) close()
                    else if (pull) pullChanged(0f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (item.isVideo) {
            Thumbnail(item, cache, 720, Modifier.fillMaxWidth().aspectRatio(1f))
            IconButton(onPlay, Modifier.size(66.dp).background(Color(0x99000000), CircleShape)) {
                Icon(
                    Icons.Default.PlayArrow,
                    I18n.t("播放视频"),
                    Modifier.size(42.dp),
                    tint = Color.White,
                )
            }
        } else {
            val request =
                remember(item) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .size(2560, 2560)
                        .memoryCacheKey("full:${item.uri}:${item.modified}:${item.generation}")
                        .build()
                }
            if (loading)
                cache.peek(item)?.let {
                    Image(
                        it.asImageBitmap(),
                        null,
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
            AsyncImage(
                request,
                item.name,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = shownScale
                    scaleY = shownScale
                    translationX = shownPan.x
                    translationY = shownPan.y
                },
                contentScale = ContentScale.Fit,
                onSuccess = {
                    val drawable = it.result.drawable
                    if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0)
                        aspect = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                    loading = false
                },
                onError = {
                    loading = false
                    failed = true
                },
            )
            if (failed) Text(I18n.t("图片读取失败"), color = Color.White)
        }
    }
}

@Composable
private fun Playback(uri: Uri, close: () -> Unit, fallback: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val video = remember(uri) { VideoView(context) }
    DisposableEffect(video, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) video.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            video.stopPlayback()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        AndroidView(
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
                    video.setMediaController(MediaController(ctx))
                    video.setOnCompletionListener { close() }
                    video.setOnErrorListener { _, _, _ ->
                        fallback()
                        true
                    }
                    video.setVideoURI(uri)
                    video.start()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        IconButton(close, Modifier.padding(8.dp).background(Color(0x99000000), CircleShape)) {
            Icon(Icons.Default.Close, I18n.t("关闭"), tint = Color.White)
        }
    }
}
