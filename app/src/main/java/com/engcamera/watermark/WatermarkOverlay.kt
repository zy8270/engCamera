package com.engcamera.watermark

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.engcamera.data.DynamicValues
import com.engcamera.data.WatermarkState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 相机帧快照：等比缩到 ≤maxDim 宽的自有位图。玻璃磨砂采样无需高分辨率——CPU 渲染走
 *  半分辨率卡片（480 恰好让其 1:1 采样），降采样越小后台管线每拍越轻（v168）。
 *  v230：静态图（添加水印/编辑器/确认页）折射要跟烧录一致，走全分辨率（maxDim=1080），
 *  半分辨率是相机实时帧时代的优化——CPU 路径如今只服务静态底，一次性渲染无需省。 */
private fun snapshotBackdrop(src: android.graphics.Bitmap, maxDim: Int = 480): android.graphics.Bitmap {
    val s = if (src.width > maxDim) maxDim.toFloat() / src.width else 1f
    if (s < 1f) {
        return android.graphics.Bitmap.createScaledBitmap(
            src,
            (src.width * s).roundToInt().coerceAtLeast(1),
            (src.height * s).roundToInt().coerceAtLeast(1),
            true,
        )
    }
    return src.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        ?: android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
}

/**
 * 预览上的水印悬浮层：与成片使用同一渲染引擎，所见即所得。
 * 点击进入水印编辑器，拖动改变位置（Compose 触摸 slop 天然区分点击与拖动）。
 * scaleByShortSide：烧录缩放基准是画面短边（WatermarkRenderer.drawOnCanvas），
 * 横向图片（宽=长边）的预览也须按短边缩放，否则预览比成片大。
 * backdropProvider：液态玻璃模板的实时画面来源（标注模式静态图；每次调用返回当前画面
 * 位图，生命周期归实现方管理，本层只读不回收；返回同一实例视为画面未变化）。
 * glassSource：液态玻璃的实时采样源 ViewGroup（相机预览 PreviewView）——非空且
 * API 33+ 时用库的 LiquidGlassView GPU 实时渲染玻璃卡；否则回退 CPU 版/占位。
 * gravityRollDeg：当前量化重力角（0/±90/180）。锚点是重力参照系（「下方」=物理重力方向），
 * 预览画在屏幕坐标系，先绕中心转到屏幕系（WYSIWYG：横拍时锚点落到预览的物理下方侧）；
 * 画面本身就摆正的场景（添加水印模式的图片、编辑器）传 0，换算恒等。
 */
@Composable
fun WatermarkOverlay(
    state: WatermarkState,
    dynamic: DynamicValues,
    rotationDeg: Float,
    onTap: () -> Unit,
    onDrag: (dxNorm: Float, dyNorm: Float) -> Unit,
    /**
     * 主水印拖动**结束**（用户 2026-12-08：「主水印拖动时单独动」）。
     *
     * 拖动期间图片被冻结在起始几何上（渲染不动），松手时宿主用这里的
     * 「图片绝对位置表」把每个图片重挂到最终块几何上：图片屏幕上不跳，
     * 存储值回到「相对新块」语义，之后再转手机就跟着新位置的水印转。
     *
     * @param abs 字段 id → 图片拖动前的画布绝对几何
     * @param finalBlock 松手后的水印块几何（null = 没有文字块）
     */
    onDragEnd: (
        abs: Map<String, ImageWatermark.AbsCenter>,
        finalBlock: ImageWatermark.BlockBox?,
        canvasW: Int,
        canvasH: Int,
        /** 图片尺寸基准（= scaleBasis），反解时与渲染必须同一个 */
        sizeBasis: Float,
    ) -> Unit = { _, _, _, _, _ -> },
    modifier: Modifier = Modifier,
    scaleByShortSide: Boolean = false,
    backdropProvider: (() -> android.graphics.Bitmap?)? = null,
    glassSource: android.view.ViewGroup? = null,
    gravityRollDeg: Float = 0f,
    // false = 不挂手势（确认标注页：水印只是冻结的展示层，手势全部让给
    // 标注/文字工具——否则水印块 down.consume() 会吞掉其覆盖区域的
    // 点按，文字工具点在水印上无法添加文字）
    interactive: Boolean = true,
    // 水印块/齿轮占位在浮层坐标系内的包围盒回调（v226）：宿主（添加水印标注态）
    // 据此做长按命中判定——按住水印块才接管拖动移动水印；不需要时传 null
    onBlockBounds: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    /**
     * 图片水印（v0.6.63，用户需求 2026-12-08）的交互回调；null = 只画不响应触摸
     * （确认页/添加水印等展示场景）。取景器里传实参才有"点选显示边框拉杆"那套。
     */
    imageInteraction: ImageInteraction? = null,
    /**
     * 是否画图片水印（默认画）。
     *
     * 水印编辑器的顶部预览传 false（用户 2026-12-09 拍板）：「水印编辑器里面的图片隐藏了
     * 吧，调了 n 个版本了，怎么调都调不准，干脆不显示了」。编辑器预览框宽扁（1080×450），
     * 与取景器（1280×1707）不同构，图片的相对位置在那里怎么调都对不齐——索性不显示，
     * 只显示主水印。**取景器/确认页/成片烧录不受影响**。
     */
    showImageWatermarks: Boolean = true,
    /**
     * 是否叠画全屏水印（v0.6.56，用户需求 2026-12-05）。
     *
     * 用户明确要求：全屏水印「只作用到相片和视频上面，不能作用到 app 界面上」。
     * 所以：
     * - **实时取景器**（相机主页 PreviewArea）传 false——那里是 app 界面，不是照片
     * - **代表照片的预览**（添加水印/拍照确认/编辑器预览/设置面板预览）传 true，
     *   因为它们展示的就是成片效果
     * 烧录侧不受此参数影响：drawOnCanvas 恒定先铺网格（照片底层）。
     */
    showFullScreenWatermark: Boolean = true,
) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.roundToInt()
        val heightPx = with(density) { maxHeight.toPx() }.roundToInt()
        val context = androidx.compose.ui.platform.LocalContext.current
        // 网页模板渲染完成会 bump tick，触发重组取新缓存位图
        val webTick by WebTemplateRenderer.tick.collectAsState()
        // 网页模板预览用"时间截断到分钟"的动态值（缓存键稳定，不每秒重渲 WebView）；
        // 成片烧录走真实时间，不受影响
        val isWeb = com.engcamera.data.WatermarkTemplates.find(state.templateId)
            ?.backend == com.engcamera.data.TemplateBackend.WEB
        val effDynamic = remember(dynamic, isWeb) {
            if (isWeb) WebTemplateRenderer.previewDynamic(dynamic) else dynamic
        }
        val isLiquid = state.style.layout == "LIQUID_GLASS"
        // 玻璃卡 GPU 路径（库 LiquidGlassView 实时采样）。库的采样不感知视图旋转
        // （LiquidGlassimpl.record() 按窗口坐标差裁剪，旋转视图会错向/裁出源外），
        // 但玻璃卡是纯折射效果：透过内容=背后画面（与卡朝向无关）、形状=屏幕区域，
        // 「旋转 90° 倍数的卡」≡「未旋转、宽高互换、同中心的卡」——±90/180 用
        // 未旋转等价卡走 GPU（与竖屏同性能，用户拍板 2026-10-16），仅任意角度的
        // 手动旋转（非 90° 倍数，等价性不成立）回退 CPU 后台渲染路径
        val rotNorm = ((rotationDeg.roundToInt() % 360) + 360) % 360
        val useRealGlassView = isLiquid && glassSource != null &&
            android.os.Build.VERSION.SDK_INT >= 33 &&
            (rotNorm == 0 || rotNorm == 90 || rotNorm == 180 || rotNorm == 270)

        // 液态玻璃 CPU 回退路径不在组合期取帧——整条管线（取帧→降采样→渲染）在下方
        // 分支内的后台协程里跑，主线程只在成品就绪时替换一次位图（v168 性能重构）

        // 渲染结果只依赖字段/样式/动态文本与尺寸——与锚点无关（锚点每帧拖动会变，
        // 若作为 key 会导致每帧重建位图，拖动卡顿）。液态玻璃这里只出纯文本块。
        val scaleBasis = if (scaleByShortSide) minOf(widthPx, heightPx) else widthPx
        // 水印整体透明度（v0.6.17）：预览三个绘制点统一乘 alpha，与烧录侧 blockAlpha 同一来源
        val overallAlpha = state.style.overallOpacity.coerceIn(10, 100) / 100f
        // 图片水印（v0.6.63）不参与文字块渲染，且拖动图片时 fields 每帧都变——
        // 必须从 key 里摘掉，否则拖图片会逐帧重渲整个水印块（卡顿）
        val textFieldsKey = remember(state.fields) {
            state.fields.filter { it.type != com.engcamera.data.FieldType.IMAGE }
        }
        val block = remember(
            textFieldsKey, state.style, effDynamic, widthPx, heightPx, scaleByShortSide, rotationDeg, webTick,
            // 品牌 logo（v0.6.16）：logo 位图参与渲染，切换/开关/换图都要重渲
            state.logoEnabled, state.logoFile,
        ) {
            if (widthPx > 0) {
                // 渐变底栏拉满模式：块宽覆盖当前旋转方向上的画面整边（横屏=高边）
                val fullBar = WatermarkRenderer.isFullWidthBar(state)
                val override = if (fullBar) {
                    val vertical = ((rotationDeg.roundToInt() % 180 + 180) % 180) == 90
                    if (vertical) heightPx else widthPx
                } else {
                    null
                }
                WatermarkRenderer.render(state, scaleBasis, effDynamic, blockWidthOverride = override)
            } else {
                null
            }
        }

        // 网页模板：缓存未命中时触发后台渲染（完成经 tick 回来重组）
        // key 必须含 templateId：网页模板间切换时 fields/style 结构相等，效应不重启会漏渲（同 EditorScreen 预览 2026-10-14）。
        // v0.6.63：用 textFieldsKey（已摘掉图片字段）——拖动图片每帧都改 fields，用它会让效应逐帧重启
        LaunchedEffect(state.templateId, textFieldsKey, state.style, effDynamic, widthPx, heightPx) {
            if (widthPx > 0) {
                val key = WatermarkRenderer.webCacheKey(state, effDynamic, widthPx)
                if (key != null && WebTemplateRenderer.current(key) == null) {
                    com.engcamera.data.WatermarkTemplates.find(state.templateId)?.let { tpl ->
                        WebTemplateRenderer.warmAsync(context, key, tpl, state, effDynamic, widthPx)
                    }
                }
            }
        }

        if (widthPx > 0 && heightPx > 0) {
            // 全屏水印（v0.6.55；v0.6.56 加开关）：画在**最底层**——原图之上、
            // 拍摄水印之下。与烧录 drawOnCanvas 的绘制顺序同构（那边也是开头先铺）。
            //
            // v0.6.58（用户需求 2026-12-05）：**必须 clipToBounds**。平铺是在旋转后的
            // 坐标系里按对角线外接方铺的，会画到本浮层矩形之外；Compose 的 Canvas
            // 默认**不裁剪**子绘制，于是网格溢出取景框、糊满整个 app 界面（用户：
            // "app 全屏都有，丑死了"）。裁剪后只留在照片/取景框区域内。
            val fsWatermark by com.engcamera.data.FullScreenWatermarkStore.state.collectAsState()
            if (showFullScreenWatermark && fsWatermark.enabled) {
                androidx.compose.foundation.Canvas(
                    Modifier.fillMaxSize().clipToBounds(),
                ) {
                    com.engcamera.util.FullScreenWatermarkRenderer.drawOnCanvas(
                        this.drawContext.canvas.nativeCanvas,
                        size.width.roundToInt(),
                        size.height.roundToInt(),
                        fsWatermark,
                    )
                }
            }
            // 锚点：重力参照系 → 本浮层所在的屏幕参照系（见参数注释）
            val (anchorSx, anchorSy) = WatermarkRenderer.rotateAnchor(state.anchorX, state.anchorY, gravityRollDeg)
            // 齿轮占位两用：全字段关闭，或网页模板尚未渲染出图（可拖动=改锚点，点击=进编辑器）
            val blockReady = block != null && block.width > 1
            // v0.6.63：图片字段不算"文字字段"——只有图片时不该弹齿轮占位
            // （齿轮画在锚点处，会正好压在默认居中的图片上）。
            // 没选图的图片字段视同关闭（否则它会挡住齿轮、画面上却什么都没有）
            val hasTextFields = state.fields.any {
                it.enabled && it.type != com.engcamera.data.FieldType.IMAGE
            }
            val anyEnabled = state.fields.any {
                it.enabled && (it.type != com.engcamera.data.FieldType.IMAGE || it.imageFile.isNotBlank())
            }
            // 块相对图片需要文字几何。九宫格图片只使用画幅、旋转与重力方向。
            var blockDw = block?.contentW ?: 0
            var blockDh = block?.contentH ?: 0
            if (isWeb && block != null && block.width > 1 && scaleBasis > 0) {
                val f = WebTemplateRenderer.webDrawFraction(state) * scaleBasis / block.width
                blockDw = (block.contentW * f).roundToInt().coerceAtLeast(1)
                blockDh = (block.contentH * f).roundToInt().coerceAtLeast(1)
            }
            val hasRealBlock = block != null && hasTextFields && block.width > 1
            val blockLeftTop = if (hasRealBlock) {
                WatermarkRenderer.positionBlock(
                    widthPx, heightPx,
                    blockDw, blockDh,
                    anchorSx, anchorSy,
                    rotationDeg,
                    edgeToEdge = WatermarkRenderer.isFullWidthBar(state),
                    // 布局级底部放宽（马克·打卡整体下沉，v252）：负值=底部钳位额外放宽
                    extraBottomMarginPx = -WatermarkRenderer.bottomMarginAllowance(state, widthPx),
                )
            } else {
                null
            }
            // 块中心 = 左上角 + 半宽高（块绕自身中心旋转，与 positionBlock 的约定一致）。
            // 没有文字块时传 null，图片层会退回「画面正中虚拟块」，行为与之前一致。
            val imageBlock = blockLeftTop?.let {
                ImageWatermark.BlockBox(
                    centerX = it.first + blockDw / 2f,
                    centerY = it.second + blockDh / 2f,
                    width = blockDw.toFloat(),
                    height = blockDh.toFloat(),
                    rotationDeg = rotationDeg,
                    gravityRollDeg = gravityRollDeg,
                )
            }
            // 文字全关或 Web 模板渲染中仍需要把屏幕方向传给独立图片。
            val imageFrame = imageBlock ?: ImageWatermark.BlockBox(0f, 0f, 0f, 0f, rotationDeg, gravityRollDeg)
            // 拖动主水印期间 / 松手后的图片**冻结绝对几何**（用户 2026-12-08：「主水印拖动时单独动」）。
            // 非空时图片层直接按这里的画布绝对几何渲染，完全不看块与字段偏移 →
            // 手指怎么拖，图片在屏幕上纹丝不动。
            //
            // ⚠⚠⚠ v0.6.78 重写（用户："第一次移动正常，第二次图片就跟着动了"）：
            // v0.6.77 用 `LaunchedEffect` + `snapshotFlow`/固定 delay 等仓库追上再解冻 ——
            // 那个清理是**异步**的，会在**下一次拖动进行到一半**时把冻结清掉，图片于是跟块走
            // （第一次没有前一轮的清理协程，所以正常）。现在**没有任何协程/延时**：
            // - [frozenAbs] 在 down 时**无条件覆盖**为本轮快照（绝不跨轮残留）；
            // - 拖动中、以及松手后到「重挂值落库」之前，都用它渲染（绝对几何，不可能动）；
            // - 清理只在 [isDragging] == false 时的值比较里，且**只认两种情况**：
            //   ① `state.fields != frozenSnapFields` = 重挂值已落库；
            //   ② 块的**旋转角或宽高**变了（重力旋转 / 换模板 / 改字号）= 冻结的绝对几何
            //      已不再代表正确位置。
            //   拖动进行中永远不清 → 第二次拖动绝不会被打断。
            //
            // ⚠⚠ **绝不能把「块位置变了」当清理条件**：拖动本身就会移动块，松手时块必然
            // 与 down 时不同，那样会立刻清掉冻结 → 用「新块 + 旧偏移」渲染 = 图片反向平移
            // 一下（这正是 v0.6.77 的「闪」）。纯平移导致的块变化不算失效：只要偏移没落库，
            // 冻结的绝对几何就是唯一正确的画面。
            var frozenAbs by remember { mutableStateOf<Map<String, ImageWatermark.AbsCenter>>(emptyMap()) }
            // 手势进行中（down=true / up=false）：拖动期间禁止任何清理
            var isDragging by remember { mutableStateOf(false) }
            // 冻结时的字段快照（松手前）与 down 时的块几何（只用来比旋转角/宽高）
            var frozenSnapFields by remember {
                mutableStateOf<List<com.engcamera.data.WatermarkField>?>(null)
            }
            var frozenBlockShape by remember { mutableStateOf<ImageWatermark.BlockBox?>(null) }
            androidx.compose.runtime.SideEffect {
                if (!isDragging && frozenAbs.isNotEmpty()) {
                    val landed = frozenSnapFields != null && state.fields != frozenSnapFields
                    // 只比「形状」：旋转角与未旋转宽高。位置（centerX/centerY）故意不参与
                    val shapeChanged = frozenBlockShape != null && imageBlock != null &&
                        (imageBlock.rotationDeg != frozenBlockShape!!.rotationDeg ||
                            imageBlock.width != frozenBlockShape!!.width ||
                            imageBlock.height != frozenBlockShape!!.height)
                    if (landed || shapeChanged) {
                        frozenAbs = emptyMap()
                        frozenSnapFields = null
                        frozenBlockShape = null
                    }
                }
            }
            // 图片层实际渲染用的 state（冻结期间字段值不影响位置，直接用 state）
            val renderState = state
            // 图片字段列表。手势协程的 key 只有 rotationDeg，闭包会捕获**创建那一刻**的值，
            // 所以必须走 rememberUpdatedState，拖动开始时读到的才是当前字段
            val imageFieldsNow by androidx.compose.runtime.rememberUpdatedState(
                // 只有块相对的图片才需要在主水印拖动期间冻结与重新挂接。
                ImageWatermark.imageFields(state).filter { it.second.imagePosition == com.engcamera.data.ImagePositionMode.BLOCK },
            )
            // 同上：手势闭包里要用的基准也必须取最新值
            val sizeBasisNow by androidx.compose.runtime.rememberUpdatedState(scaleBasis.toFloat())
            // 手势协程里要读「最新已组合的块几何」（松手重挂用）。
            // ⚠⚠ pointerInput 的 key 只有 rotationDeg，协程**永不重启**——闭包里直接
            // 捕获 imageBlock 会永远停在协程创建那一刻的旧几何。凡是手势里要读的组合值
            // 都必须走 rememberUpdatedState，且**在 awaitFirstDown 之后**才读。
            val latestBlock by androidx.compose.runtime.rememberUpdatedState(imageBlock)
            // v0.6.67（用户需求 2026-12-08）：两层图片都套在**裁剪到取景框**的容器里。
            // 基点在画面内、图片本体可能超出取景框（左下/右下格 + 大图很常见），
            // 超出的部分必须被取景框边缘盖住——Compose 绘制默认不裁剪子节点，不套这个
            // 容器图片就会画到 app 背景、压住底部按钮之上（用户："现在就是盖到 app 背景上"）。
            Box(Modifier.fillMaxSize().clipToBounds()) {
                if (showImageWatermarks) {
                    ImageWatermarkLayer(
                        state = renderState,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        above = false,
                        interaction = imageInteraction,
                        block = imageFrame,
                        // 图片尺寸基准 = scaleBasis（与文字块渲染同一个基准）：
                        // imageSize 的历史语义就是「占画布宽的比例」，改基准会让老数据尺寸跳变。
                        // 两框只要 scaleBasis 相同，图片尺寸与纵向位置就完全一致。
                        sizeBasis = scaleBasis.toFloat(),
                        frozen = frozenAbs,
                    )
                }
            }
            if (!anyEnabled || (hasTextFields && !blockReady)) {                // 全部字段关闭：齿轮占位图标替代水印块（仅预览不烧录），
                // 位置=水印锚点（重新启用字段后水印出现在这里），点击进编辑器、可拖动
                androidx.compose.runtime.SideEffect {
                    // 零矩形=无可长按拖动的水印块（长按命中判定恒 false）
                    onBlockBounds?.invoke(androidx.compose.ui.geometry.Rect.Zero)
                }
                val iconPx = with(density) { 52.dp.toPx() }.roundToInt()
                val (gl, gt) = WatermarkRenderer.positionBlock(
                    widthPx, heightPx, iconPx, iconPx,
                    anchorSx, anchorSy, rotationDeg,
                )
                Box(
                    Modifier
                        .offset { IntOffset(gl.roundToInt(), gt.roundToInt()) }
                        .graphicsLayer { rotationZ = rotationDeg }
                        .then(
                            if (interactive) Modifier.pointerInput(rotationDeg) {                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    var isDrag = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (!isDrag) onTap()
                                        break
                                    }
                                    val deltaLocal = change.position - change.previousPosition
                                    if (!isDrag && deltaLocal.getDistance() > viewConfiguration.touchSlop) {
                                        isDrag = true
                                    }
                                    if (isDrag) {
                                        change.consume()
                                        val rad = Math.toRadians(rotationDeg.toDouble())
                                        val sx = (deltaLocal.x * cos(rad) - deltaLocal.y * sin(rad)).toFloat()
                                        val sy = (deltaLocal.x * sin(rad) + deltaLocal.y * cos(rad)).toFloat()
                                        if (widthPx > 0 && heightPx > 0) {
                                            onDrag(sx / widthPx, sy / heightPx)
                                        }
                                    }
                                }
                                }
                            } else Modifier,
                        )
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x66000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = "水印设置",
                        tint = Color(0xB3FFFFFF),
                        modifier = Modifier.size(28.dp),
                    )
                }
            } else if (block != null && hasTextFields && blockLeftTop != null) {
            // 网页位图按固定宽渲染，这里缩放到画面宽 × webScale 显示（与成片一致）；
            // 定位一律按内容区（带阴影外沿的布局外沿不参与钳位，v249）。
            // v0.6.63：dw/dh/left/top 已在上面为图片层算好，这里直接复用（同源几何）
            val dw = blockDw
            val dh = blockDh
            val (left, top) = blockLeftTop
            // 上报水印块包围盒（旋转后的视觉包围盒矩形，供宿主长按命中判定，v226）；
            // ±90° 时卡片绕中心转了 90°，视觉包围盒宽高互换（v232 修：确认页横拍
            // 冻结旋转 +90 时旧上报矩形偏向一侧，长按命中区与所见卡片错位）
            androidx.compose.runtime.SideEffect {
                val swapped = ((rotationDeg.roundToInt() % 180) + 180) % 180 == 90
                val rect = if (swapped) {
                    val l = left + (dw - dh) / 2f
                    val t = top + (dh - dw) / 2f
                    androidx.compose.ui.geometry.Rect(l, t, l + dh, t + dw)
                } else {
                    androidx.compose.ui.geometry.Rect(left, top, left + dw, top + dh)
                }
                onBlockBounds?.invoke(rect)
            }
            // 液态玻璃：文本块下面先铺玻璃卡——相机预览用库 LiquidGlassView（GPU 实时折射），
            // 标注模式/无源场景用 CPU 版（与库同公式）；编辑器缩略图等无采样时画占位示意
            if (isLiquid && dw > 1) {
                if (useRealGlassView) {
                    val gs = glassSource!!
                    val st = state.style
                    val glassScale = widthPx / 360f
                    // ±90°：未旋转等价卡——宽高互换、与旋转卡同中心（positionBlock 的旋转
                    // 包围盒即等价卡矩形，钳制后必在画面内）；不转（rotNorm 0/180 同样不转，
                    // 180° 的圆角矩形点对称，形状与采样均等价）
                    val swap = rotNorm == 90 || rotNorm == 270
                    val gw = (if (swap) dh else dw).coerceAtLeast(1)
                    val gh = (if (swap) dw else dh).coerceAtLeast(1)
                    val gl = if (swap) left + (dw - dh) / 2f else left
                    val gt = if (swap) top + (dh - dw) / 2f else top
                    androidx.compose.ui.viewinterop.AndroidView(
                        // 内置修复版（上游 updateConfig 竞态 NPE，启动即崩——见类注释）
                        factory = { ctx -> LiquidGlassViewSafe(ctx) },
                        update = { v ->
                            v.bind(gs)
                            // 圆角=占短边百分比 0~50（50%=正半圆封顶，与烧录同规则）
                            v.setCornerRadius(
                                WatermarkRenderer.glassCornerPx(st.glassCornerRadius, gw, gh),
                            )
                            v.setRefractionHeight(st.glassRefractionHeight * glassScale)
                            v.setRefractionOffset(st.glassRefractionOffset * glassScale)
                            v.setDispersion(st.glassDispersion)
                            v.setBlurRadius(st.glassBlurRadius.coerceAtLeast(0.01f))
                            v.setTintAlpha(st.glassTintAlpha)
                            v.setTintColorRed(st.glassTintRed)
                            v.setTintColorGreen(st.glassTintGreen)
                            v.setTintColorBlue(st.glassTintBlue)
                        },
                        modifier = Modifier
                            .offset { IntOffset(gl.roundToInt(), gt.roundToInt()) }
                            .requiredSize(with(density) { gw.toDp() }, with(density) { gh.toDp() })
                            .graphicsLayer { alpha = overallAlpha },
                    )
                } else {
                    // CPU 版玻璃卡（旋转方向/无采样源）：v230 起全分辨率渲染——本路径
                    // 只服务静态底（添加水印图片/编辑器图案/确认页照片），一次性渲染
                    // 无需省；半分辨率+480 快照是相机实时帧时代的优化，会把折射带
                    // 糊没（用户实测"预览没有扭曲衍射、成片却正确"）。取帧仍须主线程
                    // （TextureView 离开 UI 线程取不到画面——v168），降采样、逐像素
                    // 渲染、位图回收全在后台线程，成品就绪才回主线程换一次位图。
                    var glassBmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
                    // v232：left/top 不再作为 LaunchedEffect key，经 rememberUpdatedState
                    // 读最新值——拖动水印时锚点逐帧变化，作为 key 会每帧重启整条管线
                    // （取消旧协程+起新协程+新 Channel，多个僵尸渲染并发写 glassBmp），
                    // 真机表现为拖动后玻璃卡停在占位/陈旧帧、折射色散消失。现在管线按
                    // （样式/尺寸/采样源）长存，轮询发现位置变化就在原协程里以当前
                    // left/top 重渲一张（70ms 一拍 ≈14fps，静态底完全够跟手）
                    val leftCur by androidx.compose.runtime.rememberUpdatedState(left)
                    val topCur by androidx.compose.runtime.rememberUpdatedState(top)
                    LaunchedEffect(
                        state.style, block, dw, dh, rotationDeg,
                        widthPx, heightPx, scaleByShortSide, backdropProvider,
                    ) {
                        val provider = backdropProvider ?: return@LaunchedEffect
                        val frames = Channel<android.graphics.Bitmap>(
                            1, onBufferOverflow = BufferOverflow.DROP_OLDEST,
                        )
                        launch {
                            try {
                                while (true) {
                                    val fresh = runCatching { provider.invoke() }.getOrNull()
                                    if (fresh != null && !fresh.isRecycled) {
                                        frames.trySend(fresh)
                                    } else if (glassBmp == null) {
                                        // 无采样源：占位示意（淡底+描边），有图后自动换实采样
                                        glassBmp = runCatching {
                                            WatermarkRenderer.renderGlassCard(
                                                state, scaleBasis, dw, dh, null, placeholder = true,
                                            )
                                        }.getOrNull()
                                    }
                                    delay(70)
                                }
                            } finally {
                                frames.close()
                            }
                        }
                        withContext(kotlinx.coroutines.Dispatchers.Default) {
                            var lastFresh: android.graphics.Bitmap? = null
                            var lastLeft = Float.NaN
                            var lastTop = Float.NaN
                            var small: android.graphics.Bitmap? = null
                            try {
                                for (fresh in frames) {
                                    if (fresh.isRecycled) continue
                                    // 静态图（标注/编辑器/确认页）同实例只处理一次；相机帧一拍一换；
                                    // 拖动水印改 left/top 也触发重渲（采样区随卡片挪动）
                                    val posChanged = leftCur != lastLeft || topCur != lastTop
                                    if (fresh === lastFresh && !posChanged) continue
                                    lastFresh = fresh
                                    lastLeft = leftCur
                                    lastTop = topCur
                                    // v230：静态底全分辨率采样（上限 1080，与编辑器截帧同量级）。
                                    // 快照包 runCatching：提供方位图可能被宿主并发回收（确认页
                                    // 照片保存/丢弃即回收），失败跳过本拍等下一轮，不杀管线
                                    val s = runCatching { snapshotBackdrop(fresh, maxDim = 1080) }
                                        .getOrNull() ?: continue
                                    // 提供方帧一律不在这里回收：静态图归提供方所有（跨图切换时
                                    // 宿主已回收，重复回收无害但多余）；相机路径提供方自己在
                                    // 下一次采样时回收上一帧（PreviewArea backdropProvider）
                                    small?.recycle()
                                    small = s
                                    val frame = WatermarkRenderer.FrameContext(
                                        s, widthPx, heightPx, rotationDeg, leftCur, topCur,
                                    )
                                    // 玻璃卡成品不做任何手工回收（含替换与退出）：滑杆拖动会高频
                                    // 重启渲染效应，隔代回收会在主线程仍在绘制时把位图回收掉
                                    // （真机崩溃实锤 2026-10-16 "Canvas: trying to use a recycled
                                    // bitmap"）；成品位图量小，交给 GC
                                    val out = runCatching {
                                        WatermarkRenderer.renderGlassCard(
                                            state, scaleBasis, dw, dh, frame,
                                        )
                                    }.getOrNull()
                                    if (out != null) glassBmp = out
                                }
                            } finally {
                                small?.recycle()
                                // lastFresh 不在此回收：静态图归提供方所有，相机最后一帧交给 GC
                            }
                        }
                    }
                    DisposableEffect(Unit) {
                        onDispose { } // glassBmp 交给 GC（同上：手工回收有绘制竞态）
                    }
                    glassBmp?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier
                                .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                                .requiredSize(with(density) { dw.toDp() }, with(density) { dh.toDp() })
                                .graphicsLayer {
                                    rotationZ = rotationDeg
                                    alpha = overallAlpha
                                },
                        )
                    }
                }
            }
            Image(
                bitmap = block.bitmap.asImageBitmap(),
                contentDescription = "水印",
                modifier = Modifier
                    // 位图整体（含阴影外沿）回退内容区左上角摆放：left/top 是内容区定位点
                    .offset {
                        IntOffset(
                            (left - block.offsetX).roundToInt(),
                            (top - block.offsetY).roundToInt(),
                        )
                    }
                    // 原生按位图自然尺寸（阴影外沿在位图内）；网页按缩放后尺寸显示
                    .requiredSize(
                        with(density) { (if (isWeb) dw else block.width).toDp() },
                        with(density) { (if (isWeb) dh else block.height).toDp() },
                    )
                    .graphicsLayer {
                        rotationZ = rotationDeg
                        alpha = overallAlpha
                    }
                    // 单一手势源：位移超 slop 即拖动（本地增量按旋转角转回屏幕系，跟手方向不变），
                    // 未拖动抬手视为点击进入编辑器。避免 tap/drag 双检测器在旋转层互相干扰。
                    .then(
                        if (interactive) Modifier.pointerInput(rotationDeg) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                var isDrag = false
                                // 拖动开始时把每张图片**冻结**在当前的画布绝对几何上（用户
                                // 2026-12-08：「主水印拖动时单独动」）。拖动全程图片层直接按这份
                                // 绝对几何渲染 → 手指怎么拖图片都纹丝不动。
                                // ⚠ 不能每帧按手指增量补偿：块实际位移会被 positionBlock
                                // 的边距钳位与锚点 0..1 钳位削减，与手指增量不等，逐帧补偿会乱飘。
                                // ⚠⚠ 必须读 latestBlock（rememberUpdatedState），不能直接读
                                // imageBlock：本协程的 key 只有 rotationDeg、永不重启，直接捕获
                                // 会拿到**协程创建那一刻**的旧块 → 冻结到旧位置（v0.6.76 真因）。
                                // ⚠⚠ 空表也要赋值：上一轮若因某种原因留下了冻结，这里必须覆盖成
                                // 「本轮的快照」，绝不能让它跨轮存活（v0.6.78）。
                                // 同时置 isDragging：拖动期间禁止任何清理协程/副作用动冻结。
                                val frozenMap = imageFieldsNow.mapNotNull { (_, f) ->
                                    val bmp = com.engcamera.util.WatermarkImageStore.current(f.imageFile)
                                        ?: return@mapNotNull null
                                    // ⚠ 参数必须与图片层渲染路径**完全一致**（sizeBasis 要传），
                                    // 否则冻结算出的绝对位置与屏幕上看到的不是同一个点
                                    val p = ImageWatermark.placement(
                                        f, bmp, latestBlock, widthPx, heightPx,
                                        sizeBasis = sizeBasisNow,
                                    ) ?: return@mapNotNull null
                                    f.id to ImageWatermark.AbsCenter(p.cx, p.cy, p.w, p.h, p.rotation)
                                }.toMap()
                                frozenBlockShape = latestBlock
                                frozenAbs = frozenMap
                                isDragging = true
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (!isDrag) {
                                            isDragging = false
                                            frozenAbs = emptyMap()
                                            frozenSnapFields = null
                                            frozenBlockShape = null
                                            onTap()
                                        }
                                        break
                                    }
                                    val deltaLocal = change.position - change.previousPosition
                                    if (!isDrag && deltaLocal.getDistance() > viewConfiguration.touchSlop) {
                                        isDrag = true
                                    }
                                    if (isDrag) {
                                        change.consume()
                                        // 本地坐标 -> 屏幕坐标（与 graphicsLayer rotationZ 同一变换）
                                        val rad = Math.toRadians(rotationDeg.toDouble())
                                        val sx = (deltaLocal.x * cos(rad) - deltaLocal.y * sin(rad)).toFloat()
                                        val sy = (deltaLocal.x * sin(rad) + deltaLocal.y * cos(rad)).toFloat()
                                        if (widthPx > 0 && heightPx > 0) {
                                            onDrag(sx / widthPx, sy / heightPx)
                                        }
                                    }
                                }
                                // 松手：通知宿主把冻结的绝对几何重挂成「相对新块」的偏移（落库）。
                                // **冻结不在这里清** —— 由 SideEffect 在「仓库真的追上」或
                                // 「块变了」时清（isDragging=false 才允许）。这样松手后到落库完成
                                // 之间，图片仍按冻结的绝对几何渲染，与拖动中逐像素相同。
                                //
                                // ⚠⚠⚠ 为什么不能「等仓库 state 追上再解冻」用协程（v0.6.78）：
                                // 那个等待是异步的，会在**下一次拖动进行到一半**时清掉冻结，
                                // 图片于是开始跟块走（用户："第一次正常，第二次就跟着动了"）。
                                // 现在只有 SideEffect 里的值比较，且 isDragging 期间一律不清。
                                isDragging = false
                                if (isDrag) {
                                    if (frozenMap.isNotEmpty()) {
                                        // 快照取**松手这一刻**的字段：重挂写入后 state 必然与它不同，
                                        // 这就是「已落库」的判据。放在 up 而不是 down，是因为拖动
                                        // 期间字段本就不变，两处等价；放 up 更贴近"待落库"的语义。
                                        frozenSnapFields = state.fields
                                        onDragEnd(frozenMap, latestBlock, widthPx, heightPx, sizeBasisNow)
                                    } else {
                                        frozenAbs = emptyMap()
                                        frozenSnapFields = null
                                        frozenBlockShape = null
                                    }
                                } else {
                                    frozenAbs = emptyMap()
                                    frozenSnapFields = null
                                    frozenBlockShape = null
                                }
                            }
                        } else Modifier,
                    ),
            )
            }
            // 图片水印（v0.6.68）：字段列表最上面那张画在核心水印**之上**（用户拍板）。
            // 放在 if/else **外面**：没有文字字段（只剩图片）时也要画，否则整张图消失。
            // 位置是重力系绝对坐标（与主水印独立），同样裁剪到取景框
            Box(Modifier.fillMaxSize().clipToBounds()) {
                if (showImageWatermarks) {
                    ImageWatermarkLayer(
                        state = renderState,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        above = true,
                        interaction = imageInteraction,
                        block = imageFrame,
                        sizeBasis = scaleBasis.toFloat(),
                        frozen = frozenAbs,
                    )
                }
            }
            // 选中图片的白框 + 手柄（单独一层：图片本体受层级约束，手柄必须永远可点）
            if (imageInteraction != null && showImageWatermarks) {
                var chromeCoords by remember {
                    androidx.compose.runtime.mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null)
                }
                val selectedField = imageInteraction.selectedId?.let { id ->
                    state.fields.firstOrNull { it.id == id && it.type == com.engcamera.data.FieldType.IMAGE }
                }
                // 选中框**不裁剪**：手柄画在图片角外侧，裁掉就点不到了。
                // 但白框/手柄只是细线，不会像图片那样大面积盖住 app UI。
                Box(
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { chromeCoords = it },
                ) {
                    ImageSelectionChrome(
                        field = selectedField,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        interaction = imageInteraction,
                        layerCoords = { chromeCoords },
                        block = imageFrame,
                        sizeBasis = scaleBasis.toFloat(),
                    )
                }
            }
        }
        // 防伪码 + 品牌角标预览（v0.6.16 / v0.6.31）：防伪码只显示占位符 EngCameraRnzhy
        // （真实码按成片画面内容算，拍照时才生成）；角标按 state.brandBadge 独立开关。
        // 必须与烧录**同一套原生绘制**（同一函数/画笔/字号/留白/重力换算）才能所见即所得——
        // 用 Compose Text 会因字号基准（sp vs px）与边距不同而位置样式都偏。
        // 叠在最后 = 最上层，与烧录顺序一致（水印块拖到右下角时它们仍可见）。
        // v0.6.57（用户需求 2026-12-05）：marksEnabled 是总开关，关掉后两个分开关都不生效
        if (state.marksEnabled && (state.antiFake || state.brandBadge) && widthPx > 0 && heightPx > 0) {
            // 角标位图在组合期取一次（current 会查表/解码），不能放进逐帧 draw lambda
            val badgeBmp = remember(state.brandBadge, state.brandBadgeFile) {
                if (state.brandBadge) {
                    com.engcamera.util.BrandBadgeImage.current(state.brandBadgeFile)
                } else {
                    null
                }
            }
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                // drawContext.canvas 是 Compose 的 Canvas，nativeCanvas 才是 android.graphics.Canvas
                com.engcamera.util.BottomMarks.drawBottomCorner(
                    this.drawContext.canvas.nativeCanvas,
                    size.width.roundToInt(),
                    size.height.roundToInt(),
                    code = if (state.antiFake) com.engcamera.util.AntiCounterfeit.PLACEHOLDER else null,
                    badgeImage = badgeBmp,
                    rollDeg = gravityRollDeg,
                    line1 = state.brandBadgeLine1,
                    line2 = state.brandBadgeLine2,
                    pill = state.brandBadgePill,
                    badgeScale = state.brandBadgeScale,
                    // v0.6.42：开关关闭时连内置文字角标也不画（以前 badgeImage=null 会画出来）
                    badgeEnabled = state.brandBadge,
                )
            }
        }
    }
}
