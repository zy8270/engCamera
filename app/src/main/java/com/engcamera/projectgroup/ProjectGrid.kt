package com.engcamera.projectgroup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.engcamera.data.DynamicValues
import com.engcamera.data.ProjectGroupEntry
import com.engcamera.data.ProjectGroups
import com.engcamera.data.moveProject
import com.engcamera.i18n.I18n
import kotlinx.coroutines.isActive

private fun LazyGridItemInfo.center(topPadding: Int) =
    Offset(offset.x + size.width / 2f, offset.y + topPadding + size.height / 2f)

/** 手势在网格上捕获，卡片移位、离开可视区域时不会丢掉本次拖动。 */
private class ProjectDrag(
    val from: Int,
    val start: Offset,
    private val originalCenter: Offset,
) {
    var pointer by mutableStateOf(start)
    var moving = false
    var atEdge by mutableStateOf(false)
    var to by mutableIntStateOf(from)
    val center get() = originalCenter + (pointer - start)

    fun target(grid: LazyGridState) {
        val layout = grid.layoutInfo
        val nearest = layout.visibleItemsInfo.minByOrNull {
            (it.center(layout.beforeContentPadding) - center).getDistanceSquared()
        } ?: return
        if (to != nearest.index) {
            // 列表使用稳定 ID；首个可见工程被挪走时，仍让窗口停在原来的行。
            grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
            to = nearest.index
        }
    }
}

@Composable
internal fun ProjectGrid(
    groups: ProjectGroups,
    dynamic: DynamicValues,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    onMove: (List<String>) -> Unit,
    onSelect: (ProjectGroupEntry) -> Unit,
    onLongPress: (ProjectGroupEntry) -> Unit,
    onRename: (ProjectGroupEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val grid = rememberLazyGridState()
    val ids = remember(groups.projects) { groups.projects.map { it.id } }
    var drag by remember(ids, selectionMode) { mutableStateOf<ProjectDrag?>(null) }
    val active = drag
    val display = remember(groups.projects, active, active?.to) {
        if (active == null) groups.projects else groups.projects.moveProject(active.from, active.to)
    }
    val haptics = LocalHapticFeedback.current
    val commit by rememberUpdatedState(onMove)
    val longPress by rememberUpdatedState(onLongPress)
    val edge = with(LocalDensity.current) { 44.dp.toPx() }
    val maxSpeed = with(LocalDensity.current) { 520.dp.toPx() }
    // 到达可见区边沿后，即使手指停住也可以滚过多屏。速度随靠近边缘程度增加。
    // 只有进入边缘才订阅逐帧回调。停在网格中部或已触顶/底时没有空转。
    LaunchedEffect(active, active?.atEdge) {
        if (active == null || !active.atEdge) return@LaunchedEffect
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
    val gestures = if (selectionMode) Modifier else Modifier.pointerInput(ids, grid) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val layout = grid.layoutInfo
            val item = layout.visibleItemsInfo.firstOrNull {
                val local = down.position - it.center(layout.beforeContentPadding)
                kotlin.math.abs(local.x) <= it.size.width / 2f &&
                    kotlin.math.abs(local.y) <= it.size.height / 2f
            } ?: return@awaitEachGesture
            // 长按前让卡片和网格正常处理点击、滑动。识别后优先于子控件截取移动和抬手，
            // 防止跨行拖动被竖向滚动抢走，或长按松手同时触发切换。
            val hold = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            val d = ProjectDrag(item.index, hold.position, item.center(layout.beforeContentPadding))
            drag = d
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull { it.id == hold.id } ?: break
                    if (change.isConsumed || event.changes.size > 1) break
                    change.consume()
                    if (!change.pressed) {
                        if (!d.moving) longPress(groups.projects[d.from])
                        else if (d.from != d.to) commit(ids.moveProject(d.from, d.to))
                        break
                    }
                    d.pointer = change.position
                    if ((d.pointer - d.start).getDistance() > viewConfiguration.touchSlop) d.moving = true
                    if (d.moving) {
                        d.target(grid)
                        val zone = minOf(edge, size.height / 3f)
                        d.atEdge = d.pointer.y < zone || d.pointer.y > size.height - zone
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
        columns = GridCells.Fixed(2),
        state = grid,
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp).then(gestures),
        contentPadding = PaddingValues(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(display, key = { _, entry -> entry.id }) { index, entry ->
            val lifted = active != null && entry.id == ids[active.from]
            val movement = if (active != null && lifted) {
                Modifier.zIndex(1f).graphicsLayer {
                    val layout = grid.layoutInfo
                    val item = layout.visibleItemsInfo.firstOrNull { it.key == entry.id }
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
            val position = if (active == null) index else -1
            val checked = entry.id in selectedIds
            val current = entry.id == groups.current
            val marked = if (selectionMode) checked else current
            val colors = MaterialTheme.colorScheme
            val shape = RoundedCornerShape(16.dp)
            androidx.compose.foundation.layout.Column(
                modifier = movement
                    .clip(shape)
                    .background(if (marked) colors.primaryContainer else colors.surface)
                    .then(if (marked || lifted) Modifier.border(2.dp, colors.primary, shape) else Modifier)
                    .semantics {
                        selected = marked
                        if (!selectionMode && position >= 0) {
                            customActions = buildList {
                                if (position > 0) add(CustomAccessibilityAction(earlier) {
                                    onMove(ids.moveProject(position, position - 1))
                                    true
                                })
                                if (position < ids.lastIndex) add(CustomAccessibilityAction(later) {
                                    onMove(ids.moveProject(position, position + 1))
                                    true
                                })
                            }
                        }
                    }
                    .clickable { if (drag == null) onSelect(entry) }
                    .padding(start = 5.dp, end = 5.dp, top = 5.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(12.dp))) {
                    ProjectWatermarkPreview(entry.state, dynamic, Modifier.fillMaxSize())
                }
                Row(
                    Modifier.fillMaxWidth().height(48.dp).padding(start = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (current && !selectionMode) {
                        Icon(
                            Icons.Default.CheckCircle, I18n.t("当前"), tint = colors.primary,
                            modifier = Modifier.padding(end = 4.dp).size(16.dp),
                        )
                    }
                    Text(
                        entry.name,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (marked) FontWeight.Bold else FontWeight.Medium,
                        color = if (marked) colors.onPrimaryContainer else colors.onSurface,
                    )
                    if (selectionMode) {
                        Checkbox(checked, onCheckedChange = null, modifier = Modifier.size(36.dp))
                    } else {
                        IconButton(
                            onClick = { if (drag == null) onRename(entry) },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                Icons.Default.Edit, I18n.t("重命名") + entry.name,
                                tint = if (marked) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
