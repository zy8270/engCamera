package com.engcamera.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.engcamera.ui.DotSlider
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.engcamera.i18n.I18n

/**
 * 自由取色对话框（可视化）：色相条 + 饱和度/明度二维窗口 + 透明度拉杆 + 颜色代码输入，
 * 棋盘格预览直观展示半透明。项目内所有取色入口共用。
 */
@Composable
fun ColorPickerDialog(
    title: String,
    initial: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
    allowAlpha: Boolean = true,
) {
    // HSV + Alpha 状态（hue 0..360，sat/val/alpha 0..1）
    val initHsv = remember(initial) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toInt(), it) }
    }
    var hue by remember { mutableFloatStateOf(initHsv[0]) }
    var sat by remember { mutableFloatStateOf(initHsv[1]) }
    var value by remember { mutableFloatStateOf(initHsv[2]) }
    var alpha by remember { mutableFloatStateOf(((initial ushr 24) and 0xFF) / 255f) }
    fun hex(c: Long) = if (allowAlpha) formatHex(c) else "#" + formatHex(c).takeLast(6)
    var hexText by remember { mutableStateOf(hex(initial)) }

    fun currentColor(): Color = Color.hsv(hue, sat, value, if (allowAlpha) alpha else 1f)
    fun syncHex() {
        val argb = currentColor().toArgb()
        hexText = hex(argb.toLong() and 0xFFFFFFFFL)
    }

    EditorDialog(
        compact = true,
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 饱和度/明度二维窗口（背景 = 当前色相从白到黑的全谱）
                SvWindow(
                    hue = hue,
                    sat = sat,
                    value = value,
                    onChange = { s, v ->
                        sat = s
                        value = v
                        syncHex()
                    },
                )
                Column {
                    val rainbow = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                    GradientSlider(I18n.t("色相"), "${hue.roundToInt()}°", hue, 0f..360f,
                        Color.hsv(hue, 1f, 1f), rainbow, false) {
                        hue = it
                        syncHex()
                    }
                    if (allowAlpha) {
                        val tint = Color.hsv(hue, sat, value)
                        GradientSlider(I18n.t("不透明度"), "${(alpha * 100).roundToInt()}%", alpha, 0f..1f,
                            currentColor(), listOf(tint.copy(alpha = 0f), tint), true) {
                            alpha = it
                            syncHex()
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.padding(top = 6.dp).size(52.dp).clip(RoundedCornerShape(12.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))) {
                        Checkerboard(Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(currentColor()))
                    }
                    OutlinedTextField(
                        value = hexText,
                        onValueChange = { s ->
                            hexText = s.take(if (allowAlpha) 9 else 7)
                            parseHex(hexText)?.let { argb ->
                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(argb.toInt(), hsv)
                                hue = hsv[0]
                                sat = hsv[1]
                                value = hsv[2]
                                alpha = ((argb ushr 24) and 0xFF) / 255f
                            }
                        },
                        label = { Text(if (allowAlpha) "#AARRGGBB" else "#RRGGBB") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text(I18n.t("取消")) }
                TextButton(onClick = {
                    onConfirm(currentColor().toArgb().toLong() and 0xFFFFFFFFL)
                }) { Text(I18n.t("确定")) }
            }
        },
    )
}

private fun formatHex(c: Long): String = "#" + (c and 0xFFFFFFFFL).toString(16).padStart(8, '0').uppercase()

private fun parseHex(s: String): Long? {
    val v = s.trim().removePrefix("#")
    if (v.isEmpty() || v.length > 8) return null
    if (!v.all { it.isDigit() || it in 'A'..'F' || it in 'a'..'f' }) return null
    val n = v.toLongOrNull(16) ?: return null
    return if (v.length == 6) 0xFF000000L or n else if (v.length == 8) n else null
}

/** 棋盘格（透明底视觉参照） */
@Composable
private fun Checkerboard(modifier: Modifier) {
    Canvas(modifier) {
        val cell = 5.dp.toPx()
        val nx = (size.width / cell).toInt() + 1
        val ny = (size.height / cell).toInt() + 1
        for (y in 0..ny) {
            for (x in 0..nx) {
                drawRect(
                    color = if ((x + y) % 2 == 0) Color(0xFFD8D8DC) else Color(0xFFF4F4F6),
                    topLeft = Offset(x * cell, y * cell),
                    size = Size(cell, cell),
                )
            }
        }
    }
}

/** 饱和度/明度二维窗口：背景 = 当前色相的白→纯色→黑全谱，圆圈光标 */
@Composable
private fun SvWindow(
    hue: Float,
    sat: Float,
    value: Float,
    onChange: (s: Float, v: Float) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(140.dp)
            .clip(RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun update(pos: Offset) {
                        if (size.width <= 0) return
                        val s = (pos.x / size.width).coerceIn(0f, 1f)
                        val v = 1f - (pos.y / size.height).coerceIn(0f, 1f)
                        onChange(s, v)
                    }
                    update(down.position)
                    down.consume()
                    drag(down.id) { change ->
                        update(change.position)
                        change.consume()
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val pure = Color.hsv(hue, 1f, 1f)
            drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        }
        // 光标：白圈+黑描边
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width * sat
            val cy = size.height * (1f - value)
            drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(cx, cy))
            drawCircle(Color.Black, radius = 7.dp.toPx(), center = Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx()))
        }
    }
}

/** 色谱和透明度底纹仍显示实际颜色，滑块和点击范围与其他调节项一致。 */
@Composable
private fun GradientSlider(
    label: String, description: String, value: Float, range: ClosedFloatingPointRange<Float>,
    thumb: Color, stops: List<Color>, checker: Boolean, onChange: (Float) -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    DotSlider(
        value, onChange, range,
        Modifier.fillMaxWidth().semantics { contentDescription = label; stateDescription = description },
        thumbColor = thumb,
        colorTrack = {
            if (checker) Checkerboard(Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(if (rtl) stops.reversed() else stops)))
        },
    )
}
