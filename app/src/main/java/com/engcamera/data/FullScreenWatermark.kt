package com.engcamera.data

import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 全屏水印（v0.6.55，用户需求 2026-12-04）：铺满整张画面的斜向平铺文字。
 *
 * 语义上是「防截图/防挪用」的底纹，与拍摄水印（[WatermarkState]）是两个东西：
 * - 层级：**原图之上、拍摄水印之下**（用户明确要求"不能压在我们拍摄的水印上面"）
 * - 归属：全局一份（不分工程组）——它描述的是"这台设备拍出来的东西属于谁"，
 *   与具体工程的标题/位置无关
 *
 * 参数全部是相对画面短边的比例，预览（任意尺寸的框）与成片（任意分辨率）等比一致。
 */
@Serializable
data class FullScreenWatermark(
    /** 开关（默认关：不能凭空给用户照片加东西） */
    val enabled: Boolean = false,
    /** 平铺文字（默认「工程水印相机」） */
    val text: String = "工程水印相机",
    /** 文字颜色（ARGB，默认灰色半透明） */
    val color: Long = 0x66B0B0B0L,
    /** 字号 = 画面短边 × 此比例（v0.6.56 用户定 3.0%） */
    val fontSizeRatio: Float = 0.030f,
    /**
     * 密度：每行铺多少列（1~8）。列宽取 max(画面宽/密度, 文字宽×(1+词间距))——
     * 文字太长时列数会被动减少，不会互相压字。
     */
    val density: Int = 3,
    /** 行间距 = 文字高 × 此倍数（1~4） */
    val rowSpacing: Float = 1.8f,
    /** 词间距 = 文字宽 × 此倍数（0~3，列与列之间的空隙） */
    val wordSpacing: Float = 0.35f,
    /**
     * 倾斜角（度）：正数 = 从左下往右上斜（用户要求的默认观感），范围 -90~90。
     * 绘制时 Android 的 canvas.rotate 是顺时针为正，所以实际按 -angle 旋转。
     */
    val angle: Float = 30f,
    /**
     * 整体不透明度百分比（v0.6.58，用户需求 2026-12-05）：在 [color] 自带 alpha 之上
     * 再乘一层，0~100。默认 100 = 不额外衰减（老观感不变）。
     */
    val opacity: Int = 100,
    /**
     * 同时保留一张「没有全屏水印」的成片（v0.6.62，用户需求 2026-12-08）。
     *
     * 全屏平铺水印是防挪用用的底纹，压在照片上就不可逆——用户拍完可能还要拿这张图
     * 去别处用。开启后每张照片多存一张：**只有拍摄水印、没有全屏平铺水印**。
     * 语义与「标注后保存两张」一致（一张带标注、一张不带）。
     *
     * 默认 true（用户明确要求"加这选项默认开"）；只有全屏水印本身开着才有意义。
     */
    val keepCleanCopy: Boolean = true,
) {
    companion object {
        val DEFAULTS = FullScreenWatermark()
    }
}

/**
 * 全屏水印的进程内单一真相源（v0.6.55）。
 *
 * 渲染侧（[com.engcamera.util.FullScreenWatermarkRenderer]）在烧录线程被调用、
 * 拿不到 Context/ViewModel，因此需要一份可同步读取的当前值——与
 * [com.engcamera.util.BrandBadgeImage]、[com.engcamera.util.BrandLogo] 同款做法。
 * 预览侧（WatermarkOverlay）收集 [state] 订阅变化。
 */
object FullScreenWatermarkStore {
    private val _state = MutableStateFlow(FullScreenWatermark())
    val state: StateFlow<FullScreenWatermark> = _state.asStateFlow()

    /** 同步读取（烧录路径用，不订阅） */
    val current: FullScreenWatermark get() = _state.value

    fun set(value: FullScreenWatermark) {
        _state.value = value
    }
}
