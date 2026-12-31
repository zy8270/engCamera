package com.engcamera.camera

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp

/** Observe touches outside the zoom transform. The existing annotation tools own the gestures. */
@Composable
internal fun Modifier.annotationMagnifier(): Modifier {
    val scene = rememberGraphicsLayer()
    var finger by remember { mutableStateOf<Offset?>(null) }
    var frameTop by remember { mutableFloatStateOf(0f) }
    return onGloballyPositioned { frameTop = it.positionInWindow().y }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            try {
                finger = down.position
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // Suppress the lens for the remainder of a pinch, even after one finger lifts.
                    val touch = event.changes.singleOrNull() ?: break
                    if (!touch.pressed || touch.id != down.id) break
                    finger = touch.position
                }
            } finally {
                finger = null
            }
        }
    }.drawWithContent {
        val point = finger
        if (point == null || point.x !in 0f..size.width || point.y !in 0f..size.height) {
            drawContent()
            return@drawWithContent
        }
        // Replay the same photo, watermark and live strokes twice without a bitmap readback.
        scene.record { this@drawWithContent.drawContent() }
        drawLayer(scene)
        val lens = lensBounds(size, point, density, frameTop) ?: return@drawWithContent
        val origin = lens.topLeft
        val left = lens.left
        val top = lens.top
        val side = lens.width
        val square = Size(side, side)
        val center = origin + Offset(side / 2, side / 2)
        drawRect(Color.Black, origin, square)
        clipRect(left, top, left + side, top + side) {
            translate(center.x - point.x, center.y - point.y) {
                scale(2f, pivot = point) { drawLayer(scene) }
            }
        }
        drawRect(Color.Black.copy(alpha = .6f), origin, square, style = Stroke(4.dp.toPx()))
        drawRect(Color.White, origin, square, style = Stroke(2.dp.toPx()))
        drawCircle(Color.Black, 5.dp.toPx(), center, style = Stroke(2.dp.toPx()))
        drawCircle(Color.White, 5.dp.toPx(), center, style = Stroke(1.dp.toPx()))
    }
}

internal fun lensBounds(frame: Size, point: Offset, density: Float, frameTop: Float): Rect? {
    val pad = 6f * density
    // 只在接近窗口顶部时缩小镜框，始终留在指尖上方。
    val room = frameTop + point.y - pad
    val gap = (room - 108f * density).coerceIn(24f * density, 38f * density)
    val side = minOf(108f * density, frame.width - 2 * pad, maxOf(32f * density, room - gap))
    if (side <= 0f) return null
    val left = (point.x - side / 2).coerceIn(pad, maxOf(pad, frame.width - pad - side))
    val top = point.y - side - gap
    return Rect(left, top, left + side, top + side)
}
