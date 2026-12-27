package com.engcamera.watermark

import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import com.engcamera.data.TODAY_CARD_BLUE
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkStyle

/**
 * 一个「字段高亮」预设（v0.6.66，用户需求 2026-12-11）。
 *
 * 只描述**效果**：字号倍率 / 加粗 / 外发光 / 渐变字 / 字距。
 * 具体颜色不写死在这里——由 [FieldHighlight.palette] 按当前水印模板的配色解出，
 * 这样同一个「第 1 个预设」在工程蓝=浅蓝霓虹、在打卡模板=金黄霓虹，
 * 符合用户要求「每种模板的备注高亮不一样、各有专属模板」。
 */
data class HighlightPreset(
    val name: String,
    /** 字号相对原字号的倍率 */
    val sizeScale: Float,
    val bold: Boolean,
    /** 外发光颜色（ARGB） */
    val glowColor: Long,
    /** 外发光半径占画面宽的比例（0=不发光） */
    val glowRadius: Float,
    /** 外发光中心不透明度 0..255 */
    val glowAlpha: Int,
    /** 渐变字色标（空=纯色） */
    val gradient: List<Long> = emptyList(),
    /** 字距（em，0=不变） */
    val letterSpacing: Float = 0f,
)

/**
 * 「字段高亮」引擎。
 *
 * 只对普通文字字段（备注/自定义，deletable=true）生效，且只在原生模板里生效。
 * 渲染侧只调用 [paint]（行画笔）或 [spans]（单行横排这种整行拼串的布局）。
 */
object FieldHighlight {

    // 已保存的 0..4 保留原含义，背景预设只在界面排序时放在首位。
    const val BACKGROUND = 5
    private val cardLayouts = setOf("CLASSIC", "TODAY_CARD", "MARK_CARD", "MARK_CARD_LIGHT")
    fun supportsBackground(style: WatermarkStyle) = style.layout in cardLayouts

    private fun isUnitLabel(label: String): Boolean {
        val compact = label.filterNot(Char::isWhitespace)
        return "施工单位" in compact || "建设单位" in compact || "监理单位" in compact
    }

    fun background(field: WatermarkField, style: WatermarkStyle, coordinate: Boolean = false): Long? {
        if (!supportsBackground(style)) return null
        if (field.highlight && field.highlightPreset == BACKGROUND) {
            return field.highlightColor.takeUnless { it == 0L } ?: TODAY_CARD_BLUE
        }
        if (style.layout == "TODAY_CARD" && !coordinate && isUnitLabel(field.label)) return TODAY_CARD_BLUE
        return null
    }

    fun displayOrder(style: WatermarkStyle): List<Int> =
        if (supportsBackground(style)) listOf(BACKGROUND) + (0 until BACKGROUND)
        else (0 until BACKGROUND).toList()

    // 浅色背景改用深字，避免白底白字。
    fun foreground(color: Long): Int {
        val r = (color shr 16) and 255
        val g = (color shr 8) and 255
        val b = color and 255
        return if (299 * r + 587 * g + 114 * b >= 150000) 0xFF111111.toInt() else -1
    }

    private val LIGHT_LAYOUTS = setOf("TODAY_CARD", "MARK_CARD_LIGHT", "NOTE_CARD")

    /** 原生布局白名单 */
    private val SUPPORTED_LAYOUTS = setOf(
        "CLASSIC", "MINIMAL", "BORDER_CARD", "SINGLE_LINE", "GRADIENT", "NOTE_CARD",
        "RECORDER", "TODAY_CARD", "TODAY_CLOCK", "TODAY_CLOCK1", "TODAY_CLOCK2", "TODAY_CLOCK3", "WATER_CLOCK",
        "MARK_CARD", "MARK_CARD_LIGHT", "MARK_CLOCK", "PATROL", "LIQUID_GLASS",
    )

    fun isSupported(style: WatermarkStyle): Boolean = style.layout in SUPPORTED_LAYOUTS

    fun isLightBody(style: WatermarkStyle): Boolean = style.layout in LIGHT_LAYOUTS

    /** 预设预览卡的底色：浅底模板画白卡，其余画深灰「模拟照片」 */
    fun previewBackdrop(style: WatermarkStyle): Long =
        if (isLightBody(style)) 0xFFF1F3F5L else 0xFF2C3138L

    /** 某款模板的 5 个专属预设 */
    fun presets(style: WatermarkStyle): List<HighlightPreset> {
        val p = palette(style)
        return listOf(
            // 0 霓虹：主光晕，最克制的一档，适配所有版式
            HighlightPreset(p.names[0], 1.10f, bold = true, p.glow, 0.013f, 150),
            // 1 描金：金色渐变字 + 暖光
            HighlightPreset(
                p.names[1], 1.16f, bold = true, p.gold, 0.008f, 170,
                gradient = listOf(p.gold, p.goldDeep),
            ),
            // 2 白辉/深辉：强外发光，强调「描边感」
            HighlightPreset(p.names[2], 1.05f, bold = true, p.contrast, 0.020f, 195),
            // 3 渐变大字：最大字号 + 主题渐变
            HighlightPreset(
                p.names[3], 1.30f, bold = true, p.glow, 0.004f, 70,
                gradient = listOf(p.glow, p.gradientTo), letterSpacing = 0.01f,
            ),
            // 4 柔光：不放大太多，靠大面积柔光提亮
            HighlightPreset(p.names[4], 1.02f, bold = false, p.glow, 0.026f, 120),
        ) + if (supportsBackground(style)) {
            listOf(HighlightPreset("背景高亮", 1f, false, TODAY_CARD_BLUE, 0f, 0))
        } else emptyList()
    }

    fun preset(style: WatermarkStyle, index: Int): HighlightPreset =
        presets(style).let { it.getOrNull(index) ?: it.first() }

    /** 预设默认字号倍率（面板拉杆的初始位置） */
    fun presetScale(style: WatermarkStyle, index: Int): Float = preset(style, index).sizeScale

    /**
     * 当前模板允许的最大字号倍率（v0.6.66，用户需求 2026-12-11）：统一放到 200%。
     * 固定版式模板行距紧，拉到 200% 可能压行/重叠——但面板顶部的实时预览会把重叠
     * 直接画给用户看，由用户自行往回调，不再由引擎硬性截断（旧上限 1.22 / 1.35 / 1.45）。
     */
    fun maxScale(style: WatermarkStyle): Float = palette(style).maxScale

    /**
     * 给某个字段生成实际绘制的文字画笔（未启用高亮/不支持时原样返回 [base]）。
     *
     * [canvasWidth] 是画面宽（px），发光半径按它等比换算，预览与成片同口径。
     */
    fun paint(
        base: TextPaint,
        field: WatermarkField,
        style: WatermarkStyle,
        canvasWidth: Float,
        text: CharSequence,
    ): TextPaint {
        if (!field.highlight || !isSupported(style) ||
            (field.highlightPreset == BACKGROUND && !supportsBackground(style))) return base
        return apply(
            base = base,
            style = style,
            presetIndex = field.highlightPreset,
            scaleOverride = field.highlightScale,
            glowOverride = field.highlightGlow,
            colorOverride = field.highlightColor,
            glowBase = canvasWidth,
            text = text.toString(),
        )
    }

    /**
     * 单行横排（所有字段拼成一行）这种布局无法按行换画笔，用字符 span 只给高亮字段那一段上效果。
     */
    fun spans(
        field: WatermarkField,
        style: WatermarkStyle,
        canvasWidth: Float,
    ): List<Any> {
        if (!field.highlight || !isSupported(style) ||
            (field.highlightPreset == BACKGROUND && !supportsBackground(style))) return emptyList()
        val p = preset(style, field.highlightPreset)
        val scale = (if (field.highlightScale > 0f) field.highlightScale else p.sizeScale)
            .coerceIn(1f, maxScale(style))
        val out = mutableListOf<Any>()
        if (scale > 1.001f) out += RelativeSizeSpan(scale)
        if (p.bold) out += StyleSpan(Typeface.BOLD)
        val intensity = if (field.highlightGlow >= 0f) {
            field.highlightGlow.coerceIn(0f, 2f)
        } else {
            1f
        }
        if (intensity > 0f && p.glowRadius > 0f) {
            val color = if (field.highlightColor != 0L) field.highlightColor else p.glowColor
            val alpha = (p.glowAlpha * intensity).toInt().coerceIn(0, 255)
            out += GlowSpan(canvasWidth * p.glowRadius * intensity, argb(alpha, color))
        }
        return out
    }

    /** 面板预览用：按当前模板配色画一小段示例文字 */
    fun previewPaint(
        style: WatermarkStyle,
        presetIndex: Int,
        textSizePx: Float,
        glowBase: Float,
        sample: String,
    ): TextPaint {
        val base = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = style.bodyTextColor.toInt()
            if (TemplateFonts.enabled(style.layout)) {
                typeface = when (style.layout) {
                    "TODAY_CLOCK", "TODAY_CLOCK2", "TODAY_CLOCK3" -> TemplateFonts.emphasis
                    else -> TemplateFonts.body
                }
            }
            textSize = textSizePx
        }
        return apply(
            base = base, style = style, presetIndex = presetIndex,
            scaleOverride = -1f, glowOverride = -1f, colorOverride = 0L,
            glowBase = glowBase, text = sample,
        )
    }

    private fun apply(
        base: TextPaint,
        style: WatermarkStyle,
        presetIndex: Int,
        scaleOverride: Float,
        glowOverride: Float,
        colorOverride: Long,
        glowBase: Float,
        text: String,
    ): TextPaint {
        val p = preset(style, presetIndex)
        val out = TextPaint(base)
        val scale = (if (scaleOverride > 0f) scaleOverride else p.sizeScale)
            .coerceIn(1f, maxScale(style))
        out.textSize = base.textSize * scale
        if (presetIndex == BACKGROUND && supportsBackground(style)) {
            out.clearShadowLayer()
            out.color = foreground(if (colorOverride == 0L) TODAY_CARD_BLUE else colorOverride)
            return out
        }
        if (p.letterSpacing != 0f) out.letterSpacing = p.letterSpacing
        if (p.bold) {
            out.typeface = if (TemplateFonts.enabled(style.layout)) {
                TemplateFonts.title
            } else {
                Typeface.create(base.typeface ?: Typeface.DEFAULT, Typeface.BOLD)
            }
        }
        val intensity = if (glowOverride >= 0f) glowOverride.coerceIn(0f, 2f) else 1f
        val glowColor = if (colorOverride != 0L) colorOverride else p.glowColor
        if (intensity > 0f && p.glowRadius > 0f) {
            val alpha = (p.glowAlpha * intensity).toInt().coerceIn(0, 255)
            out.setShadowLayer(glowBase * p.glowRadius * intensity, 0f, 0f, argb(alpha, glowColor))
        }
        if (p.gradient.isNotEmpty()) {
            val colors = if (colorOverride != 0L) {
                listOf(colorOverride, brighten(colorOverride, 0.55f))
            } else {
                p.gradient
            }
            val width = out.measureText(text, 0, text.length).coerceAtLeast(1f)
            out.shader = LinearGradient(
                0f, 0f, width, 0f,
                colors.map { it.toInt() }.toIntArray(),
                null, Shader.TileMode.CLAMP,
            )
        }
        return out
    }

    // ---------------- 模板调色板 ----------------

    private class Palette(
        val names: List<String>,
        val glow: Long,
        val gold: Long,
        val goldDeep: Long,
        val contrast: Long,
        val gradientTo: Long,
        val maxScale: Float,
    )

    private fun palette(style: WatermarkStyle): Palette {
        val onDark = style.layout !in LIGHT_LAYOUTS
        // 模板主题色：巡逻的「黄」在 titleBgColor 上，其余模板以 accentColor 为准
        val seed = when (style.layout) {
            "PATROL" -> style.titleBgColor
            else -> style.accentColor
        }
        val glow = if (onDark) brighten(seed, 0.62f) else darken(seed, 0.30f)
        val names = when (style.layout) {
            "PATROL" -> listOf("黄霓虹", "描金", "白辉", "渐变大字", "柔光")
            "MARK_CLOCK" -> listOf("青霓虹", "描金", "白辉", "渐变大字", "柔光")
            "TODAY_CLOCK", "TODAY_CLOCK1", "TODAY_CLOCK2", "TODAY_CLOCK3" ->
                listOf("金黄霓虹", "描金", "白辉", "渐变大字", "柔光")
            "TODAY_CARD", "MARK_CARD_LIGHT", "NOTE_CARD" ->
                listOf("深蓝霓虹", "描金", "重影", "渐变大字", "柔光")
            "LIQUID_GLASS" -> listOf("彩霓虹", "描金", "白辉", "渐变大字", "柔光")
            else -> listOf("霓虹发光", "描金", "白辉", "渐变大字", "柔光")
        }
        // v0.6.66（用户需求 2026-12-11）：字号上限统一 200%，各模板一视同仁。
        // 放大过头的重叠交给面板顶部的实时预览暴露给用户，不再按版式硬截断。
        val maxScale = 2.0f
        return Palette(
            names = names,
            glow = glow,
            gold = if (onDark) 0xFFFFD54FL else 0xFFC98A00L,
            goldDeep = if (onDark) 0xFFFF8F1FL else 0xFF8A4B00L,
            contrast = if (onDark) 0xFFFFFFFFL else 0xFF16324FL,
            gradientTo = if (onDark) 0xFFFFFFFFL else 0xFF6D28D9L,
            maxScale = maxScale,
        )
    }

    // ---------------- 颜色/span 工具 ----------------

    private fun argb(alpha: Int, rgb: Long): Int =
        (((alpha.toLong() and 0xFF) shl 24) or (rgb and 0x00FFFFFF)).toInt()

    private fun brighten(color: Long, f: Float): Long = blend(color, 0xFFFFFFL, f)

    private fun darken(color: Long, f: Float): Long = blend(color, 0x000000L, f)

    private fun blend(color: Long, target: Long, f: Float): Long {
        val t = f.coerceIn(0f, 1f)
        fun ch(shift: Int): Long {
            val a = (color shr shift) and 0xFF
            val b = (target shr shift) and 0xFF
            return (a + (b - a) * t).toLong().coerceIn(0, 255)
        }
        return (0xFFL shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** 给单行横排用的外发光字符 span（ShadowLayer 走 CharacterStyle，Layout 绘制时生效） */
    private class GlowSpan(
        private val radius: Float,
        private val color: Int,
    ) : CharacterStyle() {
        override fun updateDrawState(tp: TextPaint) {
            tp.setShadowLayer(radius, 0f, 0f, color)
        }
    }
}
