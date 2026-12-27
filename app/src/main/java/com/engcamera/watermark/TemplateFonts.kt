package com.engcamera.watermark

import android.content.res.AssetManager
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Build
import androidx.annotation.RequiresApi

/** 共用图层必须逐次检查 layout，不能把当前模板的字体留给下一张照片。 */
internal object TemplateFonts {
    fun enabled(layout: String): Boolean = when (layout) {
        "TODAY_CARD", "TODAY_CLOCK", "TODAY_CLOCK1", "TODAY_CLOCK2", "TODAY_CLOCK3", "WATER_CLOCK",
        "MARK_CARD", "MARK_CARD_LIGHT", "MARK_CLOCK", "PATROL" -> true
        else -> false
    }

    private class Faces(
        val body: Typeface,
        val emphasis: Typeface,
        val title: Typeface,
        val clock: Typeface,
        val patrol: Typeface,
        val latin: Typeface,
    )

    @Volatile private var faces: Faces? = null

    val body get() = faces?.body ?: Typeface.DEFAULT
    val emphasis get() = faces?.emphasis ?: Typeface.DEFAULT_BOLD
    val title get() = faces?.title ?: Typeface.DEFAULT_BOLD
    val latin get() = faces?.latin ?: body
    val clock get() = faces?.clock ?: emphasis

    // 两个数字字体均为子集。手填时间含中文时不能交给只有数字的字体。
    fun time(text: String, patrol: Boolean = false): Typeface {
        if (text.any { it !in '0'..'9' && it != ':' }) return emphasis
        return if (patrol) faces?.patrol ?: emphasis else clock
    }

    @Synchronized
    fun load(assets: AssetManager) {
        if (faces != null) return
        fun asset(name: String) = runCatching { Typeface.createFromAsset(assets, "fonts/$name.ttf") }.getOrNull()
        val medium = asset("noto_sc_medium") ?: asset("noto_sc_semibold") ?: Typeface.DEFAULT
        // Android 10 以上把大字库接在原有粗体子集后面，繁体、地名和 ℃ 也优先用本地字形。
        val pair = if (Build.VERSION.SDK_INT >= 29) runCatching { extendedFaces(assets) }.getOrNull() else null
        val semi = pair?.first ?: asset("noto_sc_semibold") ?: medium
        val bold = pair?.second ?: asset("noto_sc_badge") ?: semi
        faces = Faces(
            medium, semi, bold,
            asset("eng_clock") ?: semi,
            asset("bahnschrift_semi") ?: semi,
            asset("noto_latin_medium") ?: medium,
        )
    }

    @RequiresApi(29)
    private fun extendedFaces(assets: AssetManager): Pair<Typeface, Typeface> {
        fun font(name: String) = Font.Builder(assets, "fonts/$name.ttf").build()
        val extra = FontFamily.Builder(font("noto_sc_medium")).build()
        fun withFallback(name: String): Typeface {
            val main = font(name)
            return Typeface.CustomFallbackBuilder(FontFamily.Builder(main).build())
                .addCustomFallback(extra)
                .setStyle(main.style)
                .build()
        }
        return withFallback("noto_sc_semibold") to withFallback("noto_sc_badge")
    }
}
