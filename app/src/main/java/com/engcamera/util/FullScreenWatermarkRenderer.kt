package com.engcamera.util

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.engcamera.data.FullScreenWatermark
import kotlin.math.hypot

/**
 * 全屏水印绘制（v0.6.55，用户需求 2026-12-04）。
 *
 * 一个函数同时服务预览（Compose Canvas 的 nativeCanvas）与烧录（Bitmap 的 Canvas）——
 * 与项目里其它水印一样，所见即所得靠"同一段绘制代码"，不靠两套参数对齐。
 *
 * 绘制几何：
 * 1. 把画布绕中心转 -angle（用户说的"从左下往右上斜"在 Android 坐标系里是逆时针，
 *    而 canvas.rotate 顺时针为正，所以要取负）
 * 2. 在旋转后的坐标系里按网格平铺文字，网格范围覆盖整个对角线外接方（转完仍然铺满）
 * 3. 奇数行横向错开半格——错缝铺法比对齐网格更像"防伪底纹"，也不会出现明显竖沟
 *
 * 所有尺寸都以**画面短边**为基准（与拍摄水印同口径），所以竖图、横图、任意分辨率
 * 的观感一致。
 */
object FullScreenWatermarkRenderer {

    /** 烧录/预览共用：把全屏水印铺满整张画布。enabled=false 或文字为空直接返回
     *
     *  @param basisOverride 字号基准（短边）覆盖值。设置面板的预览框是扁的（宽 >> 高），
     *         按短边算出来的字会远小于取景器里的实际观感（v0.6.58 用户反馈）——
     *         那里传预览框宽度，和 3:4 取景器的短边同口径，字号才一致。
     */
    fun drawOnCanvas(
        canvas: Canvas,
        w: Int,
        h: Int,
        fs: FullScreenWatermark,
        basisOverride: Float? = null,
    ) {
        if (!fs.enabled || w <= 0 || h <= 0) return
        val text = fs.text.trim()
        if (text.isEmpty()) return

        val basis = basisOverride?.takeIf { it > 0f } ?: minOf(w, h).toFloat()
        // 透明度（v0.6.58）：在颜色自带 alpha 的基础上再乘一个百分比，
        // 这样"灰半透明"的默认观感不被破坏，用户还能整体调淡
        val alphaScale = fs.opacity.coerceIn(0, 100) / 100f
        val baseAlpha = (fs.color ushr 24 and 0xFF) * alphaScale
        val color = (fs.color.toInt() and 0x00FFFFFF) or (baseAlpha.toInt().coerceIn(0, 255) shl 24)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = (basis * fs.fontSizeRatio).coerceAtLeast(4f)
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

        // 文字墨迹尺寸：宽用 measureText，高用 fontMetrics（行距按"文字高"算，
        // 用墨迹 getTextBounds 会让行距偏小、行与行贴在一起）
        val tw = paint.measureText(text).coerceAtLeast(1f)
        val fm = paint.fontMetrics
        val th = (fm.descent - fm.ascent).coerceAtLeast(1f)
        // 基线到墨迹中心的偏移（把 y 当作"这一行文字的中心"来排）
        val baselineOffset = (fm.ascent + fm.descent) / 2f

        // 列步进：密度是"想要每行几列"，但绝不允许小于文字宽（否则字叠字）
        val stepX = maxOf(w.toFloat() / fs.density.coerceIn(1, 8), tw * (1f + fs.wordSpacing.coerceAtLeast(0f)))
        // 行步进：文字高 × 行间距倍数
        val stepY = th * fs.rowSpacing.coerceAtLeast(1f)

        // 旋转后要盖满原画布：外接半径取对角线一半，再加一格余量
        val half = hypot(w.toFloat(), h.toFloat()) / 2f + maxOf(stepX, stepY)

        canvas.save()
        canvas.rotate(-fs.angle, w / 2f, h / 2f)
        val cx = w / 2f
        val cy = h / 2f
        var row = 0
        var y = cy - half
        while (y <= cy + half) {
            // 错缝：奇数行右移半格，避免整齐的竖列
            val offset = if (row % 2 == 0) 0f else stepX / 2f
            var x = cx - half + offset
            while (x <= cx + half) {
                canvas.drawText(text, x, y - baselineOffset, paint)
                x += stepX
            }
            y += stepY
            row++
        }
        canvas.restore()
    }
}
