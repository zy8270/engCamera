package com.engcamera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** 只定制外观。拖动、点按、键盘和读屏继续由 Material 处理，触控高度保留 48dp。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DotSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    thumbColor: Color = MaterialTheme.colorScheme.primary,
    colorTrack: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val span = valueRange.endInclusive - valueRange.start
    if (span <= 0f) return
    val clamped = value.coerceIn(valueRange)
    val progress = (clamped - valueRange.start) / span
    val fill = if (enabled) thumbColor else colors.onSurface.copy(alpha = .38f)
    Slider(
        value = clamped,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        valueRange = valueRange,
        modifier = modifier.heightIn(min = 48.dp),
        thumb = {
            // Material 的可拖动节点按 thumb/track 中较高的那个测量，单独加外边距无法扩大触控区。
            Box(Modifier.size(width = 20.dp, height = 48.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(20.dp).background(fill, CircleShape)
                    .border(2.dp, colors.surfaceContainerLowest, CircleShape)
                    .border(1.dp, colors.outline.copy(alpha = .3f), CircleShape))
            }
        },
        track = {
            Box(Modifier.fillMaxWidth().height(if (colorTrack != null) 8.dp else 5.dp).clip(CircleShape)
                .background(if (enabled) colors.outlineVariant else colors.onSurface.copy(alpha = .12f))) {
                if (colorTrack != null) colorTrack()
                else Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(fill))
            }
        },
    )
}

/** 预留稳定的读数列，拖动中位数变化不会推动轨道。窄容器或放大字体时上下排布。 */
@Composable
internal fun ValueSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 232.dp || LocalDensity.current.fontScale > 1.35f
        val slider = @Composable { modifier: Modifier ->
            DotSlider(
                value, onValueChange, range,
                modifier.semantics { contentDescription = label; stateDescription = valueText },
                enabled = enabled, onValueChangeFinished = onValueChangeFinished,
            )
        }
        val readout = @Composable {
            Text(valueText, Modifier.widthIn(min = 54.dp), textAlign = TextAlign.End,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary)
        }
        if (stacked) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    readout()
                }
                slider(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.fillMaxWidth(.30f).padding(end = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                slider(Modifier.weight(1f))
                readout()
            }
        }
    }
}
