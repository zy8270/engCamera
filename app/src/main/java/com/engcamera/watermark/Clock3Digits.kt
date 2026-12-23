package com.engcamera.watermark

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.PathParser

/** 打卡3专用数字。以 1260px 照片为坐标系，平顶数字高 101，圆弧上下各多 2px。 */
internal object Clock3Digits {
    private class Digit(val advance: Float, data: String) {
        val path = PathParser.createPathFromPathData(data).apply { fillType = Path.FillType.EVEN_ODD }
        val centerX = RectF().also { path.computeBounds(it, true) }.centerX()
    }

    // 字形左边缘为 x=0。1 保留较窄的字宽，冒号两边分别排版。
    private val digits = arrayOf(
        Digit(88f, "M38.5 0 C63 0 77 20 77 52.5 S63 105 38.5 105 S0 85 0 52.5 S14 0 38.5 0Z " +
            "M38.5 13 C53 13 61.5 28 61.5 52.5 S53 92 38.5 92 S15.5 77 15.5 52.5 S24 13 38.5 13Z"),
        Digit(68f, "M0 20 L26 2 H42 V103 H26.5 V17 L0 36Z"),
        Digit(86f, "M0 32 C0 13 14 0 35 0 C55 0 68 12 68 29 C68 43 60 51 47 64 " +
            "L21 90 H70 V103 H1 V92 L37 56 C48 45 53 39 53 30 C53 20 45 13 34 13 C23 13 15 21 15 32Z"),
        Digit(86f, "M1 29 C2 11 16 0 36 0 C56 0 69 11 69 27 Q69 44 51 50 V51 " +
            "C64 53 72 62 72 76 C72 93 57 105 36 105 C15 105 1 94 0 76 H15 " +
            "C16 86 24 92 36 92 C48 92 56 85 56 75 Q56 57 33 57 H23 V45 H33 " +
            "Q54 45 54 28 C54 19 47 13 36 13 C25 13 17 19 16 29Z"),
        Digit(88f, "M0 70 L46 2 H66 V69 H80 V82 H66 V103 H51 V82 H0Z M16 69 H51 V17Z"),
        Digit(86f, "M6 2 H66 V15 H18 L15 45 C20 39 28 36 38 36 C57 36 71 50 71 70 " +
            "C71 91 56 105 35 105 C15 105 1 93 0 76 H15 C17 86 24 92 35 92 " +
            "C47 92 56 83 56 70 C56 57 47 48 35 48 Q22 48 16 58 H2Z"),
        Digit(88f, "M74 27 H59 Q55 13 40 13 C24 13 15 28 15 53 C20 43 30 37 43 37 " +
            "C62 37 76 51 76 70 C76 90 60 105 39 105 C14 105 0 86 0 54 " +
            "C0 20 15 0 40 0 Q69 0 74 27Z M17 71 C17 83 26 92 39 92 S61 83 61 71 " +
            "S52 49 39 49 S17 59 17 71Z"),
        Digit(84f, "M0 2 H70 V15 L26 103 H9 L54 16 H0Z"),
        Digit(88f, "M38 0 C58 0 72 11 72 27 Q72 43 54 49 V50 Q76 56 76 76 " +
            "C76 94 60 105 38 105 S0 94 0 76 Q0 56 22 50 V49 Q4 43 4 27 C4 11 18 0 38 0Z " +
            "M38 12 C49 12 57 19 57 28 S49 44 38 44 S19 37 19 28 S27 12 38 12Z " +
            "M38 56 C51 56 60.5 63 60.5 74.5 S51 93 38 93 S15.5 86 15.5 74.5 S25 56 38 56Z"),
    )

    fun draw(canvas: Canvas, hm: String, cx: Float, top: Float, unit: Float, paint: Paint, accent: Int) {
        canvas.save()
        canvas.translate(cx, top)
        canvas.scale(unit, unit)
        fun drawDigit(c: Char, edge: Float, direction: Float): Float {
            val digit = digits[if (c == '9') 6 else c - '0']
            val next = edge + direction * digit.advance
            canvas.save()
            // 1 的重心偏向右侧竖笔，向左补偿，避免与下一位过近。
            val opticalShift = if (c == '1') -4.5f else 0f
            canvas.translate((edge + next) / 2 + opticalShift, 52.5f)
            if (c == '9') canvas.rotate(180f)
            canvas.translate(-digit.centerX, -52.5f)
            canvas.drawPath(digit.path, paint)
            canvas.restore()
            return next
        }
        val left = drawDigit(hm[1], -23f, -1f)
        drawDigit(hm[0], left, -1f)
        val right = drawDigit(hm[3], 23f, 1f)
        drawDigit(hm[4], right, 1f)
        paint.color = accent
        canvas.drawCircle(0f, 37f, 8.5f, paint)
        canvas.drawCircle(0f, 87f, 8.5f, paint)
        canvas.restore()
    }
}
