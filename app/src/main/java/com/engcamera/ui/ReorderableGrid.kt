package com.engcamera.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.engcamera.data.moveGridItem
import com.engcamera.i18n.I18n
import kotlin.math.abs
import kotlinx.coroutines.isActive

private fun LazyGridItemInfo.center(topPadding: Int) =
    Offset(offset.x + size.width / 2f, offset.y + topPadding + size.height / 2f)

/** 手势在网格上捕获，卡片移位、离开可视区域时不会丢掉本次拖动。 */
private class GridDrag(
    val from: Int,
    val start: Offset,
    private val originalCenter: Offset,
) {
    var pointer by mutableStateOf(start)
    var moving = false
    var edgeDirection by mutableIntStateOf(0)
    var to by mutableIntStateOf(from)
    val center get() = originalCenter + (pointer - start)

    fun target(grid: LazyGridState) {
        val layout = grid.layoutInfo
        // 先确定目标行，再找该行最近的卡片。末行未排满时，拖到空位也可以放在最后。
        val target = center
        val row = layout.visibleItemsInfo.minByOrNull {
            abs(it.center(layout.beforeContentPadding).y - target.y)
        }?.row ?: return
        val nearest = layout.visibleItemsInfo.minByOrNull {
            if (it.row == row) abs(it.center(layout.beforeContentPadding).x - target.x)
            else Float.POSITIVE_INFINITY
        } ?: return
        if (to != nearest.index) {
            // 列表使用稳定 ID；首个可见卡片被挪走时，仍让窗口停在原来的行。
            grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
            to = nearest.index
        }
    }
}

/** 长按后只在本地预排，松手时提交一次完整的 ID 顺序。列表增删、手势取消时放弃预排。 */
@Composable
internal fun <T> ReorderableGrid(
    entries: List<T>,
    key: (T) -> String,
    columns: Int,
    spacing: Dp,
    onMove: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reorderEnabled: Boolean = true,
    onLongPress: ((T) -> Unit)? = null,
    content: @Composable (entry: T, modifier: Modifier, lifted: Boolean) -> Unit,
) {
    val grid = rememberLazyGridState()
    val ids = remember(entries, key) { entries.map(key) }
    var drag by remember(ids, reorderEnabled) { mutableStateOf<GridDrag?>(null) }
    val active = drag
    val display = remember(entries, active, active?.to) {
        if (active == null) entries else entries.moveGridItem(active.from, active.to)
    }
    val haptics = LocalHapticFeedback.current
    val commit by rememberUpdatedState(onMove)
    val longPress by rememberUpdatedState { position: Int -> onLongPress?.invoke(entries[position]) }
    val edge = with(LocalDensity.current) { 44.dp.toPx() }
    val maxSpeed = with(LocalDensity.current) { 520.dp.toPx() }
    // 到达可见区边沿后，即使手指停住也可以滚过多屏。速度随靠近边缘程度增加。
    // 只有进入边缘才订阅逐帧回调。停在网格中部或已触顶/底时没有空转。
    LaunchedEffect(active, active?.edgeDirection) {
        if (active == null || active.edgeDirection == 0) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            val seconds = ((now - previous) / 1e9f).coerceIn(0f, 0.05f)
            previous = now
            val height = grid.layoutInfo.viewportSize.height
            val zone = minOf(edge, height / 3f)
            if (zone <= 0f) break
            val y = active.pointer.y
            val speed = when {
                y < zone -> (y - zone) / zone
                y > height - zone -> (y - height + zone) / zone
                else -> 0f
            }.coerceIn(-1f, 1f)
            if (speed == 0f || grid.scrollBy(speed * maxSpeed * seconds) == 0f) break
            active.target(grid)
        }
    }
    val gestures = if (!reorderEnabled) Modifier else Modifier.pointerInput(ids, grid) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val layout = grid.layoutInfo
            val item = layout.visibleItemsInfo.firstOrNull {
                val local = down.position - it.center(layout.beforeContentPadding)
                abs(local.x) <= it.size.width / 2f && abs(local.y) <= it.size.height / 2f
            } ?: return@awaitEachGesture
            // 长按前让卡片和网格正常处理点击、滑动。识别后优先于子控件截取移动和抬手，
            // 防止跨行拖动被竖向滚动抢走，或长按松手同时触发切换。
            val hold = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            if (item.key != ids.getOrNull(item.index)) return@awaitEachGesture
            val d = GridDrag(item.index, hold.position, item.center(layout.beforeContentPadding))
            drag = d
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull { it.id == hold.id } ?: break
                    if (event.changes.size > 1) {
                        event.changes.forEach { it.consume() }
                        break
                    }
                    if (change.isConsumed) break
                    change.consume()
                    // 抬手也可能带有最后一小段位移，应以松手位置为准。
                    d.pointer = change.position
                    if ((d.pointer - d.start).getDistance() > viewConfiguration.touchSlop) d.moving = true
                    if (d.moving) d.target(grid)
                    if (!change.pressed) {
                        if (!d.moving) longPress(d.from)
                        else if (d.from != d.to) commit(ids.moveGridItem(d.from, d.to))
                        break
                    }
                    if (d.moving) {
                        val zone = minOf(edge, size.height / 3f)
                        d.edgeDirection = when {
                            d.pointer.y < zone -> -1
                            d.pointer.y > size.height - zone -> 1
                            else -> 0
                        }
                    }
                }
            } finally {
                drag = null
            }
        }
    }
    val earlier = I18n.t("向前移动")
    val later = I18n.t("向后移动")
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = grid,
        modifier = modifier.then(gestures),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        itemsIndexed(display, key = { _, entry -> key(entry) }) { index, entry ->
            val id = key(entry)
            val lifted = active != null && id == ids[active.from]
            val movement = if (active != null && lifted) {
                Modifier.zIndex(1f).graphicsLayer {
                    val layout = grid.layoutInfo
                    val item = layout.visibleItemsInfo.firstOrNull { it.key == id }
                    if (item != null) {
                        val delta = active.center - item.center(layout.beforeContentPadding)
                        translationX = delta.x
                        translationY = delta.y
                    }
                    scaleX = 1.035f
                    scaleY = 1.035f
                    shadowElevation = 10.dp.toPx()
                    shape = RoundedCornerShape(16.dp)
                }
            } else {
                Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
            }
            val card = if (!reorderEnabled || active != null) movement else movement.semantics {
                customActions = buildList {
                    if (index > 0) add(CustomAccessibilityAction(earlier) {
                        onMove(ids.moveGridItem(index, index - 1))
                        true
                    })
                    if (index < ids.lastIndex) add(CustomAccessibilityAction(later) {
                        onMove(ids.moveGridItem(index, index + 1))
                        true
                    })
                }
            }
            content(entry, card, lifted)
        }
    }
}
