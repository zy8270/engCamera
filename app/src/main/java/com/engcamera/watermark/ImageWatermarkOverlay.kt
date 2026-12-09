package com.engcamera.watermark

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkState
import com.engcamera.i18n.I18n
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * 图片水印的交互回调；null = 只画不响应触摸。
 *
 * 用户拍板交互（参考标注文字元素）：
 * - 默认不显示边框与拉杆；**点按或拖动**图片即选中，出现白框 + 左上角红 X + 右下角拉杆；
 * - 右下角拉杆：拖动同时改角度与大小（绕**左上角**不动点）；**双击**把角度归零；
 * - 点/操作其他任意位置 → 宿主调 [onSelect]（null）收起边框。
 */
class ImageInteraction(
    /** 当前选中的图片字段 id（null=都没选中） */
    val selectedId: String?,
    val onSelect: (String?) -> Unit,
    /** 拖动/缩放/旋转中的实时更新（每帧调，宿主应只写内存不落盘） */
    val onChange: (WatermarkField) -> Unit,
    /** 手势结束 → 宿主落盘一次（与锚点拖动同款防抖） */
    val onCommit: () -> Unit,
    /** 左上角 X：宿主弹二次确认（会丢数据，按项目惯例必须确认） */
    val onRequestDelete: (WatermarkField) -> Unit,
    /**
     * 「屏幕任意位置被按下」的通知：用户要求点屏幕**任意位置**（图片本身除外）
     * 都收起边框拉杆。宿主在根节点 Initial pass 只观察不消费地调它。
     */
    val onTouch: (() -> Unit)? = null,
    /** 拉杆引导气泡是否已被「不再提示」（持久化，v0.6.62） */
    val hintDismissed: Boolean = true,
    /** 点「不再提示」→ 宿主永久关闭拉杆引导气泡（v0.6.62） */
    val onDismissHint: () -> Unit = {},
)

/**
 * 图片水印层：按层级画一层图片。
 *
 * **水印块是母体**（用户 2026-12-08 定版）：「以水印为母体，优化图片整体的逻辑，
 * 不要再修了一个问题又恢复了另一个问题」。图片的偏移量存在块自身坐标系里，
 * 按块旋转角在**物理像素空间**里旋转 —— 横过来、倒过来，图片与块的相对位置逐像素不变。
 *
 * @param block 水印块落位（母体）；null = 只剩图片字段，用画面正中的虚拟块
 * @param above true=字段列表最上面那张（画在核心水印**之上**）；false=其余（画在核心水印之下）
 *
 * ⚠ 手势块**不能**以 [interaction] 作 pointerInput 的 key：点选会立刻重建
 * ImageInteraction（宿主 remember(selectedId)），key 一变手势协程就重启，
 * 拖动在第一帧就被打断（"点一下可以，拖不动"）。回调统一走 rememberUpdatedState。
 */
@Composable
internal fun ImageWatermarkLayer(
    state: WatermarkState,
    widthPx: Int,
    heightPx: Int,
    above: Boolean,
    interaction: ImageInteraction?,
    block: ImageWatermark.BlockBox?,
    /** 图片尺寸基准，必须与文字水印块同一个（见 ImageWatermark.placement） */
    sizeBasis: Float = minOf(widthPx, heightPx).toFloat(),
    /**
     * 拖动主水印期间 / 松手后新偏移落盘前的**冻结绝对几何**（字段 id → 画布绝对中心+宽高）。
     *
     * 非空时该图片直接按这里的几何渲染，**完全不看块与字段偏移** —— 主水印怎么拖、
     * 重挂写入的新偏移何时进入 state，图片在屏幕上都一动不动。
     * ⚠ 不能用「冻结块 + 新偏移」代替（v0.6.77 修「松手闪一下」）：新偏移是相对**新块**
     * 的，配旧块渲染等于把图片反向平移一次，松手瞬间先瞬移再跳回。
     */
    frozen: Map<String, ImageWatermark.AbsCenter> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    if (widthPx <= 0 || heightPx <= 0) return
    val items = ImageWatermark.imageFields(state)
    val list = if (above) items.filter { it.first == 0 } else items.filter { it.first != 0 }
    if (list.isEmpty()) return
    val interactionNow by rememberUpdatedState(interaction)
    val blockNow by rememberUpdatedState(block)
    // 图片之间按字段顺序叠：越靠上越靠前 → 先画靠下的
    list.asReversed().forEach { (_, f) ->
        val bmp = com.engcamera.util.WatermarkImageStore.current(f.imageFile) ?: return@forEach
        // 冻结中：直接按绝对几何（含冻结时的旋转角）；否则按「块 + 块内偏移」算
        val fr = frozen[f.id]
        val p = if (fr != null) {
            ImageWatermark.Placement(fr.cx, fr.cy, fr.w, fr.h, fr.rotation)
        } else {
            ImageWatermark.placement(f, bmp, block, widthPx, heightPx, sizeBasis)
        } ?: return@forEach
        val currentField by rememberUpdatedState(f)
        val placementNow by rememberUpdatedState(p)
        val density = LocalDensity.current
        // key 带文件名：拖动排序后循环位置会变，只按位置 remember 会拿到上一张的位图
        val image = remember(f.imageFile, bmp) { bmp.asImageBitmap() }
        // 本节点的 LayoutCoordinates：拖动增量必须用**根坐标**算（见手势注释）
        var selfCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Box(
            modifier = Modifier
                .offset { IntOffset((p.cx - p.w / 2f).roundToInt(), (p.cy - p.h / 2f).roundToInt()) }
                .requiredSize(with(density) { p.w.toDp() }, with(density) { p.h.toDp() })
                .graphicsLayer { rotationZ = p.rotation }
                .onGloballyPositioned { selfCoords = it }
                .then(
                    if (interaction != null) {
                        Modifier
                            // ⚠ 单一手势源（项目既有教训：tap/drag 两个检测器叠在同一节点会
                            // 互相吞事件）。手写 awaitEachGesture：越过 touchSlop=拖动，
                            // 未越过抬手=选中。down 不 consume 会漏给下层对焦点击，所以立刻 consume。
                            //
                            // ⚠⚠ 增量必须在**根坐标**里算：这个 Box 自己是跟着手指移动的，
                            // `change.position` 是它的**局部坐标**，节点移动会抵消手指位移。
                            // 用 localToRoot 把两个采样点映射到根坐标，差值才是真正的手指位移。
                            //
                            // ⚠⚠⚠ 起点几何必须**在手势里实时读**（v0.6.68 修「拖动突然闪现一段」）：
                            // pointerInput 的 key 只有 f.id，协程不会重启；若在 composable 作用域
                            // 直接捕获 `p`，闭包会永远停在**创建那一刻**的旧几何——手指一按下去
                            // 图片就跳到很早以前的旧位置。必须用 rememberUpdatedState 再在
                            // awaitFirstDown 之后读，拿到的才是当前值。
                            .pointerInput(f.id) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    interactionNow?.onTouch?.invoke()
                                    interactionNow?.onSelect(f.id)
                                    fun toRoot(pnt: Offset): Offset =
                                        selfCoords?.localToRoot(pnt) ?: pnt
                                    // 按下点换算到根坐标**只算一次**：这个节点会跟着手指移动，
                                    // 每帧重算 down 的根坐标会把它算到新位置上（自己追自己）
                                    val downRoot = toRoot(down.position)
                                    val startField = currentField
                                    val startPlacement = placementNow
                                    val startBlock = blockNow
                                    var total = Offset.Zero
                                    var dragging = false
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        // 绝对位移（不是逐帧累加）：钳位/丢帧都不会让图片越拖越偏
                                        total = toRoot(change.position) - downRoot
                                        if (!dragging && total.getDistance() > viewConfiguration.touchSlop) {
                                            dragging = true
                                        }
                                        if (dragging) {
                                            change.consume()
                                            val act = interactionNow ?: break
                                            // 拖动时把**手指落点**（= 图片中心）钳在画面内：
                                            // 渲染层不再按画布钳位（否则取景器与编辑器预览位置不一致），
                                            // 「基点不许移出取景框」这条约束就由手势来保证。
                                            // 从钳位后的中心反解，而不是按位移累加存储值——
                                            // 否则贴边后存储值继续往画面外跑，往回拖得先"消耗"
                                            // 这段虚位才动（贴边死区）。
                                            val rawCx = startPlacement.cx + total.x
                                            val rawCy = startPlacement.cy + total.y
                                            val cx = rawCx.coerceIn(0f, widthPx.toFloat())
                                            val cy = rawCy.coerceIn(0f, heightPx.toFloat())
                                            // 屏幕系中心 → 块内归一化偏移（存储语义）。
                                            // 反解在块坐标系里做，与持机方向无关
                                            act.onChange(
                                                ImageWatermark.fieldFromCenter(
                                                    field = startField,
                                                    block = startBlock,
                                                    canvasW = widthPx,
                                                    canvasH = heightPx,
                                                    cx = cx,
                                                    cy = cy,
                                                    w = startPlacement.w,
                                                    h = startPlacement.h,
                                                    rotDeg = startPlacement.rotation,
                                                    sizeBasis = sizeBasis,
                                                ),
                                            )
                                        }
                                    }
                                    if (dragging) interactionNow?.onCommit()
                                }
                            }
                    } else {
                        Modifier
                    },
                ),
        ) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = currentField.imageOpacity.coerceIn(0, 100) / 100f
                },
            )
        }
    }
}

/**
 * 选中图片的白框 + 两个操作手柄。**单独一层画在最上面**——
 * 图片本体要遵守"在水印上面还是下面"的层级，但手柄必须永远可见可点。
 *
 * 几何与 [ImageWatermark.placement] 完全一致；手柄用根坐标算角度/距离，任意旋转角都跟手。
 */
@Composable
internal fun ImageSelectionChrome(
    field: WatermarkField?,
    widthPx: Int,
    heightPx: Int,
    interaction: ImageInteraction,
    /** 未旋转的外层坐标（手柄算根坐标用） */
    layerCoords: () -> LayoutCoordinates?,
    block: ImageWatermark.BlockBox?,
    sizeBasis: Float = minOf(widthPx, heightPx).toFloat(),
) {
    val f = field ?: return
    if (widthPx <= 0 || heightPx <= 0) return
    val bmp = com.engcamera.util.WatermarkImageStore.current(f.imageFile) ?: return
    val p = ImageWatermark.placement(
        f, bmp, block, widthPx, heightPx, sizeBasis,
    ) ?: return
    val currentField by rememberUpdatedState(f)
    val placementNow by rememberUpdatedState(p)
    val blockNow by rememberUpdatedState(block)
    val interactionNow by rememberUpdatedState(interaction)
    val density = LocalDensity.current
    val halfHandle = 11.dp
    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // 双击检测（拉杆上）：上一次点按的时刻
    var lastTapAt by remember(f.id) { mutableStateOf(0L) }

    Box(
        Modifier
            .offset { IntOffset((p.cx - p.w / 2f).roundToInt(), (p.cy - p.h / 2f).roundToInt()) }
            .requiredSize(with(density) { p.w.toDp() }, with(density) { p.h.toDp() })
            .graphicsLayer { rotationZ = p.rotation },
    ) {
        // 白色标定框：恒 1dp（内缩半线宽，描边整条落在盒内）
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val sw = 1.dp.toPx()
            drawRect(
                Color.White,
                topLeft = Offset(sw / 2f, sw / 2f),
                size = androidx.compose.ui.geometry.Size(
                    (size.width - sw).coerceAtLeast(0f),
                    (size.height - sw).coerceAtLeast(0f),
                ),
                style = androidx.compose.ui.graphics.drawscope.Stroke(sw),
            )
        }
        // 左上：删除（红底白 X）。图标反向旋转保持正立
        Box(
            Modifier
                .offset { IntOffset((-halfHandle.toPx()).roundToInt(), (-halfHandle.toPx()).roundToInt()) }
                .size(22.dp)
                .graphicsLayer { rotationZ = -p.rotation }
                .clip(CircleShape)
                .background(Color(0xF2E53935))
                .pointerInput(f.id) {
                    // 手写点按（不用 clickable）：down 时先告诉宿主「落在手柄上」，
                    // 否则页根观察器抬手就把选中框收走，二次确认弹窗还没出来框就没了。
                    // 仍按 clickable 的语义判点击：位移超过 touchSlop 或按住过久都不算。
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        interactionNow.onTouch?.invoke()
                        var total = Offset.Zero
                        var upTime = down.uptimeMillis
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                upTime = ch.uptimeMillis
                                break
                            }
                            total += ch.position - ch.previousPosition
                            ch.consume()
                        }
                        val isClick = total.getDistance() <= viewConfiguration.touchSlop &&
                            upTime - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
                        if (isClick) interactionNow.onRequestDelete(currentField)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = I18n.t("删除"),
                tint = Color.White,
                modifier = Modifier.size(13.dp),
            )
        }
        // 右下：旋转 + 缩放（拖动），双击角度归零
        Box(
            Modifier
                .offset {
                    IntOffset(
                        (p.w - halfHandle.toPx()).roundToInt(),
                        (p.h - halfHandle.toPx()).roundToInt(),
                    )
                }
                .size(22.dp)
                .graphicsLayer { rotationZ = -p.rotation }
                .clip(CircleShape)
                .background(Color(0xF2FFFFFF))
                .onGloballyPositioned { c -> handleCoords = c }
                .pointerInput(f.id) {
                    // 单一手势源：拖动=旋转+缩放，快速双击=角度归零。
                    // （tap 与 drag 两个检测器叠在同一节点会互相吞事件，项目已有教训）
                    //
                    // ⚠⚠ 以**左上角为不动点**（用户 2026-12-08 明确要求）：
                    // 「不管怎么拉拉杆，图片左上角的 X 应该钉死在原位不动，右下角的拉杆
                    // 跟随我手指去旋转、缩放」。绕**中心**做时四个角同时跑，无法预测。
                    //
                    // ⚠⚠⚠ 起点几何必须**在手势里实时读**（v0.6.68 修同类"闪现"）：
                    // pointerInput 的 key 只有 f.id，协程不重启，composable 作用域捕获的
                    // `p` 会永远停在创建那一刻。统一走 rememberUpdatedState。
                    fun toRoot(pnt: Offset): Offset = handleCoords?.localToRoot(pnt) ?: pnt
                    var ang0 = 0.0
                    var dist0 = 1.0
                    var rot0 = 0f
                    var w0 = 1f
                    var h0 = 1f
                    // 不动点（画布未旋转系）在**按下时固定一次**
                    var anchorLocal = Offset.Zero
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        // 告诉宿主「这一轮按下落在手柄上」：否则页根观察器在抬手时
                        // 会把选中框收起，旋转/缩放刚做完就丢选中
                        interactionNow.onTouch?.invoke()
                        val downTime = down.uptimeMillis
                        val f0 = toRoot(down.position)
                        val pl = placementNow
                        val tl = ImageWatermark.topLeftOf(pl)
                        anchorLocal = Offset(tl.x, tl.y)
                        // 左上角在根坐标里的位置（与手指同一坐标系）
                        val anchor = layerCoords()?.localToRoot(anchorLocal) ?: f0
                        ang0 = atan2(
                            (f0.y - anchor.y).toDouble(),
                            (f0.x - anchor.x).toDouble(),
                        )
                        dist0 = kotlin.math.hypot(
                            (f0.x - anchor.x).toDouble(),
                            (f0.y - anchor.y).toDouble(),
                        ).coerceAtLeast(1.0)
                        rot0 = pl.rotation
                        w0 = pl.w.coerceAtLeast(1f)
                        h0 = pl.h.coerceAtLeast(1f)
                        var moved = false
                        var lastTime = downTime
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            lastTime = change.uptimeMillis
                            if (!change.pressed) break
                            val f1 = toRoot(change.position)
                            // 位移判定必须用**根坐标**的绝对位移：手柄自己是跟着手指
                            // 转/走的，局部增量会被节点位移抵消
                            if (!moved && (f1 - f0).getDistance() > viewConfiguration.touchSlop) {
                                moved = true
                            }
                            if (moved) {
                                change.consume()
                                val ang = atan2(
                                    (f1.y - anchor.y).toDouble(),
                                    (f1.x - anchor.x).toDouble(),
                                )
                                val dist = kotlin.math.hypot(
                                    (f1.x - anchor.x).toDouble(),
                                    (f1.y - anchor.y).toDouble(),
                                ).coerceAtLeast(1.0)
                                var da = Math.toDegrees(ang - ang0)
                                while (da > 180) da -= 360.0
                                while (da < -180) da += 360.0
                                val scale = (dist / dist0).toFloat()
                                val newRot = rot0 + da.toFloat()
                                // 左上角直接用画布 px（反解在块坐标系里做，与持机方向无关）
                                interactionNow.onChange(
                                    ImageWatermark.fieldFromTopLeft(
                                        field = currentField,
                                        block = blockNow,
                                        canvasW = widthPx,
                                        canvasH = heightPx,
                                        anchor = android.graphics.PointF(anchorLocal.x, anchorLocal.y),
                                        w = w0 * scale,
                                        h = h0 * scale,
                                        rotDeg = newRot,
                                        sizeBasis = sizeBasis,
                                    ),
                                )
                            }
                        }
                        if (moved) {
                            interactionNow.onCommit()
                        } else if (lastTime - downTime < viewConfiguration.longPressTimeoutMillis) {
                            // 没动 + 时间短 = 点按；连点两下（双击）→ 角度归零（回到块的正立朝向）。
                            // 同样以左上角为不动点，否则归零那一下图片会整体跳位。
                            val now = System.currentTimeMillis()
                            if (now - lastTapAt < 400) {
                                lastTapAt = 0L
                                interactionNow.onChange(
                                    ImageWatermark.fieldFromTopLeft(
                                        field = currentField,
                                        block = blockNow,
                                        canvasW = widthPx,
                                        canvasH = heightPx,
                                        anchor = android.graphics.PointF(anchorLocal.x, anchorLocal.y),
                                        w = w0,
                                        h = h0,
                                        rotDeg = blockNow?.rotationDeg ?: 0f,
                                        sizeBasis = sizeBasis,
                                    ),
                                )
                                interactionNow.onCommit()
                            } else {
                                lastTapAt = now
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.OpenInFull,
                contentDescription = I18n.t("旋转缩放"),
                tint = Color(0xB3101216),
                modifier = Modifier.size(13.dp),
            )
        }
        // 拉杆引导气泡（v0.6.62，用户需求 2026-12-09）：
        // 「拖动调整大小和角度，双击回正【不再提示】」，每次启动只显示 3 秒。
        //
        // 只在**选中的那张图片**的拉杆旁显示（本 composable 只画选中字段，天然满足
        // 「多张图片只显示在最后激活的那个拉杆上」）。
        // ⚠ 气泡必须**反向旋转**保持正立：外层 Box 带着图片的旋转角，气泡跟着转就歪了。
        if (!interactionNow.hintDismissed) {
            var bubbleVisible by remember { mutableStateOf(false) }
            LaunchedEffect(f.id) {
                if (!com.engcamera.util.HintSession.imageHandleShown.value) {
                    com.engcamera.util.HintSession.imageHandleShown.value = true
                    bubbleVisible = true
                    kotlinx.coroutines.delay(3000)
                    bubbleVisible = false
                }
            }
            // 零尺寸布局 + 手动 place：气泡有宽度、两行字，正常参与测量会把外层 Box 撑大
            // （外层是 requiredSize 的图片盒，撑不动，但会挤压手柄位置）。与确认页气泡同款做法。
            androidx.compose.animation.AnimatedVisibility(
                visible = bubbleVisible,
                enter = androidx.compose.animation.fadeIn(
                    androidx.compose.animation.core.tween(180),
                ),
                exit = androidx.compose.animation.fadeOut(
                    androidx.compose.animation.core.tween(220),
                ),
                modifier = Modifier
                    .offset { IntOffset((p.w - halfHandle.toPx()).roundToInt(), (p.h - halfHandle.toPx()).roundToInt()) }
                    .graphicsLayer { rotationZ = -p.rotation }
                    .then(
                        Modifier.layout { measurable, constraints ->
                            val c = constraints.copy(minWidth = 0, minHeight = 0)
                            val pm = measurable.measure(c)
                            val gap = 8.dp.roundToPx()
                            layout(0, 0) {
                                // 浮在手柄**上方**（放下面在图片贴底时会出画）
                                pm.placeRelative(0, -pm.height - gap)
                            }
                        },
                    ),
            ) {
                Column(
                    Modifier
                        .widthIn(max = 220.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xE6141416))
                        // 单一手势源（项目既有教训：clickable + 别的检测器叠同一节点会互吞）：
                        // 按下先 onTouch 占位——否则页根观察器在抬手时把选中框收走，
                        // 「不再提示」还没点完气泡就没了。判点击语义同红 X。
                        .pointerInput(f.id) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                interactionNow.onTouch?.invoke()
                                var total = Offset.Zero
                                var upTime = down.uptimeMillis
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) {
                                        upTime = ch.uptimeMillis
                                        break
                                    }
                                    total += ch.position - ch.previousPosition
                                    ch.consume()
                                }
                                val isClick = total.getDistance() <= viewConfiguration.touchSlop &&
                                    upTime - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
                                if (isClick) {
                                    bubbleVisible = false
                                    interactionNow.onDismissHint()
                                }
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        I18n.t("拖动调整大小和角度，双击回正"),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        I18n.t("不再提示"),
                        color = Color(0xFF7FB3FF),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}
