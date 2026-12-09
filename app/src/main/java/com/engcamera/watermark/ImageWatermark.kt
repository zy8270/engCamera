package com.engcamera.watermark

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import com.engcamera.data.FieldType
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkState
import kotlin.math.cos
import kotlin.math.sin

/**
 * 图片水印的几何与绘制（2026-12-08 定版）。
 * 预览（[com.engcamera.watermark.ImageWatermarkOverlay]）与烧录（[WatermarkRenderer.drawOnCanvas]）
 * 共用本文件的 [placement] / [draw]，保证所见即所得。
 *
 * ## 核心模型：**水印块是母体**
 * 用户原话：「以水印为母体，优化图片整体的逻辑，不要再修了一个问题又恢复了另一个问题」。
 *
 * 图片的 `imageX/imageY` 是**水印块自身坐标系**里的归一化偏移（未旋转的块矩形）：
 * - (0,0)=块左上、(0.5,0.5)=块正中、(1,1)=块右下；
 * - `imageY < 0` = 块上方（「贴着蓝线上方」），`> 1` = 块下方，`imageX` 同理可越界；
 * - 落地时偏移量按**块旋转角**在**物理像素空间**里旋转 → 手机横过来/倒过来，
 *   图片与块的相对位置**逐像素不变**（这正是 v0.6.68 用归一化旋转做错的地方：
 *   预览是 3:4，归一化空间的 90° 旋转会把偏移方向与长度都拉歪，横屏后图片就漂了）。
 *
 * 图片**自身**的旋转角 = 块旋转角 + [WatermarkField.imageRotation]，
 * 所以图片永远跟着块的方向走；用户在拉杆上转的角度是相对块的自转。
 *
 * ## 大小
 * `imageSize` = 图片**长边占取景器短边**的比例。短边在任何持机方向下都是同一个物理量，
 * 所以旋转时图片大小恒定，不会因为横屏变大变小。
 *
 * ## 层级（用户拍板）
 * 字段列表里**排在最上（下标 0）的那张**画在核心水印之上；其余图片全部画在核心水印之下。
 * 图片之间按字段顺序叠：越靠上越靠前。
 */
object ImageWatermark {

    /**
     * 水印块在画布里的落位。
     *
     * `data class`：预览层要靠值比较判断「松手后待落库的重挂值是否还对应同一个块」
     * （块一变，那些偏移就过期了，必须立刻退回仓库 state）。
     *
     * @param centerX/centerY 块中心（画布未旋转坐标系，px）。块绕自身中心旋转，
     *        所以 [WatermarkRenderer.positionBlock] 的左上角 + 半个内容区宽高即为中心
     * @param width/height 块**未旋转**的内容区宽高（px）
     * @param rotationDeg 块旋转角（画布系，度）
     */
    data class BlockBox(
        val centerX: Float,
        val centerY: Float,
        val width: Float,
        val height: Float,
        val rotationDeg: Float,
    )

    /** 一张图片在画布里的最终几何（px，画布未旋转坐标系里的中心 + 宽高 + 旋转角） */
    class Placement(
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float,
        /** 最终旋转角（= 块旋转角 + 字段自转角） */
        val rotation: Float,
    )

    /** imageSize 的合法区间（长边占取景器短边的比例） */
    const val MIN_SIZE = 0.02f
    const val MAX_SIZE = 2f

    /** 无块时的虚拟块宽（占短边比例，与 `WatermarkStyle.maxWidthRatio` 同量级） */
    private const val FALLBACK_BLOCK_W_RATIO = 0.576f

    /** 把 null 块换成「画面正中的虚拟块」，让只剩图片字段时也有稳定的母体 */
    private fun effectiveBlock(block: BlockBox?, canvasW: Int, canvasH: Int): BlockBox {
        if (block != null && block.width > 1f) return block
        val basis = minOf(canvasW, canvasH).toFloat()
        return BlockBox(
            centerX = canvasW / 2f,
            centerY = canvasH / 2f,
            width = basis * FALLBACK_BLOCK_W_RATIO,
            height = 0f,
            rotationDeg = 0f,
        )
    }

    /**
     * 计算图片几何。位图取不到（文件丢失/解码失败）返回 null（调用方跳过）。
     *
     * @param block 水印块落位；null = 没有文字水印，退回画面正中的虚拟块
     * @param sizeBasis 图片尺寸的基准长度（px）。**用主水印块的宽度**（见
     *        `WatermarkOverlay`：`blockDw`）——块在任何预览框里都是同一个物理尺寸，
     *        所以「图片相对水印的大小」在任何宽高比的预览框里都恒定。
     *        不能用画布宽度/短边：取景器是 3:4（`aspectRatio` 在高度不足时会缩窄宽度）、
     *        编辑器预览是宽扁的，两者画布宽度不同 → 图片尺寸会有细微差异
     *        （用户 2026-12-09：「水印编辑器内的图片会比取景器高一点点」）。
     * ⚠ **绝不按画布钳位**（v0.6.76，用户 2026-12-09）：「取景框内的图片位置和水印编辑器
     * 预览内的图片位置不一样，需要把位置改成一样的（以主水印为母体）」。位置是**相对主水印块**
     * 的，钳位却是**相对画布**的——取景器 1280×1707、编辑器预览 1280×450，高度差 4 倍，
     * 同一个块内偏移钳出来的结果完全不同（图越大偏得越多，实测图高 1152 时编辑器把图片
     * 往下拉了 345px）。去掉钳位后三处（取景器 / 编辑器预览 / 烧录成片）逐像素同构。
     * 基点「不许移出取景框」由**拖动手势**保证（[com.engcamera.watermark.ImageWatermarkLayer]
     * 里把手指落点钳在画面内），不靠渲染钳位。
     */
    fun placement(
        field: WatermarkField,
        bmp: Bitmap,
        block: BlockBox?,
        canvasW: Int,
        canvasH: Int,
        sizeBasis: Float = minOf(canvasW, canvasH).toFloat(),
    ): Placement? {
        if (canvasW <= 0 || canvasH <= 0) return null
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return null
        val blk = effectiveBlock(block, canvasW, canvasH)
        val basis = sizeBasis.coerceAtLeast(1f)
        // 长边占基准长度的比例（与文字块同一基准 → 图片相对水印的比例恒定）
        val longEdge = field.imageSize.coerceIn(MIN_SIZE, MAX_SIZE) * basis
        val aspect = bmp.width.toFloat() / bmp.height.toFloat()
        val w = if (aspect >= 1f) longEdge else longEdge * aspect
        val h = if (aspect >= 1f) longEdge / aspect else longEdge
        val bw = blk.width.coerceAtLeast(1f)
        val bh = blk.height.coerceAtLeast(0f)
        // ---- 块内局部偏移（未旋转块系，px）----
        val lx = field.imageX * bw
        // 纵向分段语义：
        // - 0..1  = 块内，按**块高**归一（0.5 = 块正中）
        // - <0    = 块上方，按**图片高**归一（-0.5 = 图片底边正好压在块顶沿，任何块高都成立）
        // - >1    = 块下方，按图片高归一（1.5 = 图片顶边贴块底沿）
        val ly = when {
            field.imageY in 0f..1f -> field.imageY * bh
            field.imageY < 0f -> field.imageY * h
            else -> bh + (field.imageY - 1f) * h
        }
        val dx = lx - bw / 2f
        val dy = ly - bh / 2f
        // ---- 只按**块旋转角**把偏移转到画布系（图片自转不参与，否则图片会绕块中心公转）----
        val bRad = Math.toRadians(blk.rotationDeg.toDouble())
        val bc = cos(bRad).toFloat()
        val bs = sin(bRad).toFloat()
        val cx = blk.centerX + (dx * bc - dy * bs)
        val cy = blk.centerY + (dx * bs + dy * bc)
        // ⚠ 不按画布钳位（见 KDoc）：位置是**相对主水印块**的，按画布钳会让
        // 取景器（高）与编辑器预览（扁）算出不同的相对位置。超出的图片本体由
        // 预览层 clipToBounds 裁掉；「基点不许移出取景框」由拖动手势钳手指落点保证。
        return Placement(cx, cy, w, h, blk.rotationDeg + field.imageRotation)
    }

    /** 图片的「左上角」在画布未旋转坐标系里的位置（拉杆旋转/缩放的不动点） */
    fun topLeftOf(p: Placement): PointF {
        val rad = Math.toRadians(p.rotation.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dx = -p.w / 2f
        val dy = -p.h / 2f
        return PointF(p.cx + dx * c - dy * s, p.cy + dx * s + dy * c)
    }

    /**
     * 反解：已知图片**中心**在画布里的位置，算出块内归一化偏移（拖动图片本体用）。
     *
     * 每帧从「手势钳位后的中心」反解，而不是按手指位移累加存储值——中心被钳在取景框内，
     * 累加会让存储值跑出画面，用户往回拖得先"消耗"这段虚位才动（贴边死区）。
     * 钳位发生在**手势**里（[com.engcamera.watermark.ImageWatermarkLayer]），渲染不再钳位。
     */
    fun fieldFromCenter(
        field: WatermarkField,
        block: BlockBox?,
        canvasW: Int,
        canvasH: Int,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        rotDeg: Float,
        sizeBasis: Float = minOf(canvasW, canvasH).toFloat(),
    ): WatermarkField {
        val blk = effectiveBlock(block, canvasW, canvasH)
        val basis = sizeBasis.coerceAtLeast(1f)
        val bw = blk.width.coerceAtLeast(1f)
        val bh = blk.height.coerceAtLeast(0f)
        // 画布系 → 块内未旋转系：先减块中心，再按**块旋转角**逆旋（偏移只用块角）
        val dxc = cx - blk.centerX
        val dyc = cy - blk.centerY
        val bRad = Math.toRadians(-blk.rotationDeg.toDouble())
        val bc = cos(bRad).toFloat()
        val bs = sin(bRad).toFloat()
        val lx = dxc * bc - dyc * bs + bw / 2f
        val ly = dxc * bs + dyc * bc + bh / 2f
        val hSafe = h.coerceAtLeast(1f)
        val imageY = when {
            bh > 1f && ly in 0f..bh -> ly / bh
            ly < 0f -> ly / hSafe
            else -> 1f + (ly - bh) / hSafe
        }
        return field.copy(
            imageX = lx / bw,
            imageY = imageY,
            imageSize = (maxOf(w, h) / basis).coerceIn(MIN_SIZE, MAX_SIZE),
            imageRotation = rotDeg - blk.rotationDeg,
        )
    }

    /**
     * 反解：已知「左上角固定 + 目标宽高 + 目标旋转角」，算出字段（右下角拉杆用）。
     *
     * 用户要求：「不管怎么拉拉杆，图片左上角的 X 应该钉死在原位不动，右下角的拉杆
     * 跟随手指去旋转、缩放」。绕**左上角**做，不绕中心（绕中心时四个角同时跑，无法预测）。
     */
    fun fieldFromTopLeft(
        field: WatermarkField,
        block: BlockBox?,
        canvasW: Int,
        canvasH: Int,
        anchor: PointF,
        w: Float,
        h: Float,
        rotDeg: Float,
        sizeBasis: Float = minOf(canvasW, canvasH).toFloat(),
    ): WatermarkField {
        val basis = sizeBasis.coerceAtLeast(1f)
        // 先按合法区间把尺寸**整体**等比夹住（不动左上角）。夹在最后一步会让
        // imageSize 被 coerce 后左上角跟着漂，拉到极限时图片突然平移一段。
        val longEdgeRaw = maxOf(w, h).coerceAtLeast(0.5f)
        val longEdgeClamped = longEdgeRaw.coerceIn(MIN_SIZE * basis, MAX_SIZE * basis)
        val k = longEdgeClamped / longEdgeRaw
        val ww = w * k
        val hh = h * k
        // 左上角 + R(rot)·(w/2, h/2) = 中心（rot 含自转角，与 topLeftOf 互逆）
        val rad = Math.toRadians(rotDeg.toDouble())
        val cR = cos(rad).toFloat()
        val sR = sin(rad).toFloat()
        val cx = anchor.x + (ww / 2f) * cR - (hh / 2f) * sR
        val cy = anchor.y + (ww / 2f) * sR + (hh / 2f) * cR
        // 复用中心反解（尺寸已夹好，不会再触发二次缩放）
        return fieldFromCenter(
            field = field,
            block = block,
            canvasW = canvasW,
            canvasH = canvasH,
            cx = cx,
            cy = cy,
            w = ww,
            h = hh,
            rotDeg = rotDeg,
            sizeBasis = sizeBasis,
        ).copy(imageSize = longEdgeClamped / basis)
    }

    /**
     * 主水印块**平移**时的图片补偿（用户 2026-12-08 定版要求）。
     *
     * 用户原话：「就不能主水印拖动时单独动，主水印重力旋转时再绑定吗?」
     * —— 两条要求必须同时成立：
     * - **重力旋转**：图片严格绑定块（块转多少图片转多少，相对位置逐像素不变）
     * - **拖动块**：图片在屏幕上**不动**（只有块自己动）
     *
     * 实现：图片位置仍存**块内偏移**（这样旋转天然绑定、横竖屏不漂），
     * 但块平移时把偏移**反向补偿**掉，让图片在世界坐标里保持原位。
     * 补偿量 = 块中心位移在**块坐标系**里的分量（按块旋转角逆旋）。
     *
     * @param shiftX/shiftY 块中心在**画布系**里的位移（px），即新位置减旧位置
     * @param blockRotationDeg 当前块旋转角（逆旋用）
     * @return 补偿后的字段（imageX/imageY 已减去块系里的位移）
     */
    fun compensateBlockShift(
        field: WatermarkField,
        block: BlockBox,
        shiftX: Float,
        shiftY: Float,
    ): WatermarkField {
        if (shiftX == 0f && shiftY == 0f) return field
        val bw = block.width.coerceAtLeast(1f)
        val bh = block.height
        // 画布系位移 → 块未旋转系（逆旋）
        val rad = Math.toRadians(-block.rotationDeg.toDouble())
        val bc = cos(rad).toFloat()
        val bs = sin(rad).toFloat()
        val ldx = shiftX * bc - shiftY * bs
        val ldy = shiftX * bs + shiftY * bc
        // 纵向单位与 placement 的分段语义一致（块内按块高，块外按图片高）。
        // 这里拿不到图片高，用 imageSize 反算：长边 = imageSize × 取景器短边，
        // 图片高 ≤ 长边，所以用长边当单位是**保守**的（补偿略小，不会过冲）
        val unitY = when {
            field.imageY in 0f..1f && bh > 1f -> bh
            // 块外：用长边近似（图片高；正方形时相等，竖图时偏大一点）
            else -> (field.imageSize * minOf(block.width, block.height)).coerceAtLeast(1f)
        }
        return field.copy(
            imageX = field.imageX - ldx / bw,
            imageY = field.imageY - ldy / unitY,
        )
    }

    /** 图片在画布里的绝对中心 + 尺寸（+ 最终旋转角，拖动主水印时冻结渲染用） */
    class AbsCenter(
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float,
        /** 冻结那一刻的最终旋转角（= 块角 + 自转角）；重挂不读它，只用于冻结渲染 */
        val rotation: Float = 0f,
    )

    /**
     * 把图片**重挂**到新的水印块上（拖动主水印结束时用，用户 2026-12-08）。
     *
     * 用户要求：「主水印拖动时单独动，主水印重力旋转时再绑定」。
     *
     * 拖动期间图片**完全冻结**（渲染时用拖动开始那一刻的绝对几何，与手指无关），
     * 松手时调用本函数：把图片当前所在的**画布绝对位置**换算成新块下的块内偏移。
     * 这样图片在屏幕上不移动，而存储值又回到了「相对新块」的正确语义 ——
     * 之后再转手机，图片就跟着新位置的水印块一起转。
     *
     * ⚠ 图片自转角必须**保留**：`fieldFromCenter` 会把 `imageRotation` 重算成
     * `rotDeg - 块角`，所以这里要传「块角 + 自转角」；直接传块角等于把用户在拉杆上
     * 转过的角度清零（每次拖主水印图片都自己转回正立）。
     *
     * @param abs 图片当前的画布绝对几何（拖动开始时算出的 Placement 的 cx/cy/w/h）
     * @param newBlock 松手后的水印块几何
     */
    fun reattach(
        field: WatermarkField,
        abs: AbsCenter,
        newBlock: BlockBox?,
        canvasW: Int,
        canvasH: Int,
        sizeBasis: Float = minOf(canvasW, canvasH).toFloat(),
    ): WatermarkField = fieldFromCenter(
        field = field,
        block = newBlock,
        canvasW = canvasW,
        canvasH = canvasH,
        cx = abs.cx,
        cy = abs.cy,
        w = abs.w,
        h = abs.h,
        rotDeg = (newBlock?.rotationDeg ?: 0f) + field.imageRotation,
        sizeBasis = sizeBasis,
    )

    /**
     * 一次性重挂多张图片。**预览层（本地乐观渲染）与仓库（落盘）必须走同一个函数**，
     * 否则两边算出的偏移哪怕差 0.1px，松手那一帧也会看到图片轻微跳动。
     */
    fun reattachAll(
        fields: List<WatermarkField>,
        abs: Map<String, AbsCenter>,
        newBlock: BlockBox?,
        canvasW: Int,
        canvasH: Int,
        sizeBasis: Float = minOf(canvasW, canvasH).toFloat(),
    ): List<WatermarkField> = fields.map { f ->
        val a = abs[f.id] ?: return@map f
        reattach(f, a, newBlock, canvasW, canvasH, sizeBasis)
    }

    /** 画一张图片水印（含透明度与旋转） */
    fun draw(canvas: Canvas, p: Placement, bmp: Bitmap, opacityPct: Int) {
        if (bmp.isRecycled) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (opacityPct.coerceIn(0, 100) * 255 / 100)
        }
        canvas.save()
        canvas.rotate(p.rotation, p.cx, p.cy)
        canvas.drawBitmap(
            bmp, null,
            RectF(p.cx - p.w / 2f, p.cy - p.h / 2f, p.cx + p.w / 2f, p.cy + p.h / 2f),
            paint,
        )
        canvas.restore()
    }

    /**
     * 画指定层级的所有图片水印。
     *
     * @param block 水印块落位（母体）；null = 没有文字水印，退回画面正中虚拟块
     * @param above true=核心水印之上那一张（字段下标 0 的图片）；false=其余（核心水印之下）
     */
    fun drawLayer(
        canvas: Canvas,
        canvasW: Int,
        canvasH: Int,
        state: WatermarkState,
        block: BlockBox?,
        above: Boolean,
        sizeBasis: Float = minOf(canvasW, canvasH).toFloat(),
    ) {
        val items = imageFields(state)
        val list = if (above) items.filter { it.first == 0 } else items.filter { it.first != 0 }
        // 图片之间按字段顺序叠：越靠上越靠前 → 先画靠下的（列表逆序）
        list.asReversed().forEach { (_, f) ->
            val bmp = com.engcamera.util.WatermarkImageStore.current(f.imageFile) ?: return@forEach
            val p = placement(f, bmp, block, canvasW, canvasH, sizeBasis) ?: return@forEach
            draw(canvas, p, bmp, f.imageOpacity)
        }
    }

    /** 所有「启用 + 已选图」的图片字段，带字段下标（下标用于层级判定） */
    fun imageFields(state: WatermarkState): List<Pair<Int, WatermarkField>> =
        state.fields.withIndex()
            .filter { it.value.enabled && it.value.type == FieldType.IMAGE && it.value.imageFile.isNotBlank() }
            .map { it.index to it.value }

    /**
     * 选图后的默认大小：长边 < 取景器短边 20% → 放大到 20%；> 40% → 缩到 40%；其余保持。
     *
     * @return 图片长边占**取景器短边**的比例（= [WatermarkField.imageSize] 的语义）
     */
    /**
     * 选图后的默认大小：长边 < 取景器短边 20% → 放大到 20%；> 40% → 缩到 40%；其余保持。
     *
     * @return 图片长边占**画布宽**的比例（= [WatermarkField.imageSize] 的语义，
     *         与 `placement(sizeBasis = scaleBasis)` 同一基准）
     */
    fun autoSizeRatio(imageLongEdgePx: Int, viewfinderShortPx: Int): Float {
        if (imageLongEdgePx <= 0 || viewfinderShortPx <= 0) return DEFAULT_SIZE
        return (imageLongEdgePx.toFloat() / viewfinderShortPx).coerceIn(0.20f, 0.40f)
    }

    /**
     * 默认位置：**块上沿外紧贴**（用户原话「贴着蓝线上方放一张图片」）。
     *
     * 纵向语义是分段的（见 [placement]）：0..1 按块高归一，<0 按**图片高**归一，
     * 所以 y = -0.5 恒等于「图片底边压在块顶沿上」——水印块是高是扁都成立。
     * 与 9 宫格「上」格同值，打开对话框时「上」格高亮，用户一眼看得出它挂在哪。
     */
    const val DEFAULT_X = 0.5f
    const val DEFAULT_Y = -0.5f

    /** 默认大小：长边占**主水印块宽** 35%（≈ 取景器短边的 20%） */
    const val DEFAULT_SIZE = 0.35f
}
