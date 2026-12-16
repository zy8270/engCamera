package com.engcamera.gallery

import android.net.Uri
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.engcamera.util.MediaSaver
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 由同一手势决定点开、长按涂抹或双指换列，避免捏合松手同时打开图片。 */
internal fun Modifier.galleryGestures(
    grid: LazyGridState,
    vm: GalleryViewModel,
    onColumnsPreview: (Int?) -> Unit,
    onOpen: (MediaSaver.MediaEntry) -> Unit,
) =
    pointerInput(grid, vm) {
        // 勾选圆心距上、右边各 16dp，保留原 36dp 点击热区。
        val inset = 16.dp.toPx()
        val radius = 18.dp.toPx()
        val edge = 80.dp.toPx()
        val speed = 420.dp.toPx()

        fun hit(position: Offset, checkOnly: Boolean = false): MediaSaver.MediaEntry? {
            val item =
                grid.layoutInfo.visibleItemsInfo.firstOrNull {
                    val x = position.x - it.offset.x
                    val y = position.y - it.offset.y
                    x >= 0f &&
                        x < it.size.width &&
                        y >= 0f &&
                        y < it.size.height &&
                        (!checkOnly ||
                            (abs(x - it.size.width + inset) <= radius && abs(y - inset) <= radius))
                } ?: return null
            // 日期标题也占网格索引。只根据当前可见单元的稳定 URI 命中。
            return vm.state.value.album.entry(item.key as? Uri)
        }

        coroutineScope {
            awaitEachGesture {
                val down =
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val browsing = !vm.state.value.selecting
                val start = hit(down.position)
                val fromCheck = !browsing && hit(down.position, checkOnly = true) != null
                val selecting = start?.uri !in vm.state.value.selected
                val focus = grid.firstVisibleItemIndex
                val offset = grid.firstVisibleItemScrollOffset
                val original = vm.columns.value
                var columns = original
                var zoom = 1f
                var pinch = false
                var scrolled = grid.isScrollInProgress
                var painting = false
                var pointer = down.position
                var lastUri = start?.uri
                var hold: Job? = null
                var scroll: Job? = null

                fun paint() {
                    val uri = hit(pointer)?.uri ?: return
                    if (uri != lastUri) {
                        vm.mark(uri, selecting)
                        lastUri = uri
                    }
                }

                fun edgeSpeed(): Float {
                    val h = grid.layoutInfo.viewportSize.height
                    val zone = minOf(edge, h / 3f)
                    if (zone <= 0f) return 0f
                    return speed *
                        when {
                            pointer.y < zone -> (pointer.y - zone) / zone
                            pointer.y > h - zone -> (pointer.y - h + zone) / zone
                            else -> 0f
                        }.coerceIn(-1f, 1f)
                }

                fun updateScroll() {
                    if (edgeSpeed() == 0f) {
                        scroll?.cancel()
                        return
                    }
                    if (scroll?.isActive == true) return
                    // 每次涂抹最多一个滚动任务。停在边缘时也会补选经过的图片。
                    scroll = launch {
                        var previous = withFrameNanos { it }
                        while (isActive) {
                            val now = withFrameNanos { it }
                            val seconds = ((now - previous) / 1e9f).coerceIn(0f, 0.05f)
                            previous = now
                            val dy = edgeSpeed() * seconds
                            if (dy == 0f || grid.scrollBy(dy) == 0f) break
                            paint()
                        }
                    }
                }

                fun stopPainting() {
                    hold?.cancel()
                    scroll?.cancel()
                    painting = false
                }

                if (start != null && !scrolled) {
                    hold = launch {
                        delay(viewConfiguration.longPressTimeoutMillis)
                        vm.mark(start.uri, selecting)
                        painting = true
                    }
                }
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (pinch || event.changes.size > 1) {
                            if (!pinch) {
                                stopPainting()
                                pinch = true
                            }
                            zoom = (zoom * event.calculateZoom()).coerceIn(0.5f, 2.2f)
                            val continuous = (original / zoom).coerceIn(3f, 6f)
                            // 只在跨过整数列阈值时重排，略留回差以避免临界位置来回跳动。
                            if (abs(continuous - columns) > 0.55f) {
                                columns = continuous.roundToInt()
                                onColumnsPreview(columns)
                                grid.requestScrollToItem(focus, offset)
                            }
                            event.changes.forEach { it.consume() }
                            if (event.changes.none { it.pressed }) {
                                val target = continuous.roundToInt()
                                if (target != original) {
                                    vm.setColumns(target)
                                    grid.requestScrollToItem(focus, offset)
                                }
                                break
                            }
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        pointer = change.position
                        if (
                            !painting &&
                                (pointer - down.position).getDistance() >
                                    viewConfiguration.touchSlop
                        ) {
                            hold?.cancel()
                            if (fromCheck && start != null && !scrolled) {
                                vm.mark(start.uri, selecting)
                                painting = true
                            } else scrolled = true
                        }
                        if (!change.pressed) {
                            if (
                                !painting &&
                                    !scrolled &&
                                    start != null &&
                                    hit(pointer)?.uri == start.uri
                            ) {
                                if (browsing) onOpen(start) else vm.toggle(start.uri)
                            }
                            break
                        }
                        if (painting) {
                            if (!vm.state.value.selecting) break
                            change.consume()
                            // 快速掠过多个缩略图时补选中间各格。
                            val end = pointer
                            val distance = end - change.previousPosition
                            val steps =
                                (distance.getDistance() / 20.dp.toPx()).toInt().coerceIn(0, 48) + 1
                            for (i in 1..steps) {
                                pointer = change.previousPosition + distance * (i.toFloat() / steps)
                                paint()
                            }
                            updateScroll()
                        }
                    }
                } finally {
                    stopPainting()
                    if (pinch) onColumnsPreview(null)
                }
            }
        }
    }
