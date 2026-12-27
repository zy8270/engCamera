package com.engcamera.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

/** Keep a little text visible past the moving caret, without undoing manual swipes. */
@Composable
internal fun ScrollingTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    maxLines: Int = 1,
    isError: Boolean = false,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    textStyle: TextStyle = LocalTextStyle.current,
    shape: Shape = OutlinedTextFieldDefaults.shape,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    filter: ((String) -> String)? = null,
) {
    if (!singleLine) {
        OutlinedTextField(value, onValueChange, modifier, label = label, placeholder = placeholder,
            maxLines = maxLines, shape = shape, textStyle = textStyle)
        return
    }
    val field = remember { TextFieldState(value) }
    val scroll = rememberScrollState()
    val margin = with(LocalDensity.current) { 28.dp.roundToPx() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val currentValue by rememberUpdatedState(value)
    val notify by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        if (field.text.toString() != value) field.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { text ->
            if (text != currentValue) notify(text)
        }
    }
    LaunchedEffect(field, margin) {
        snapshotFlow {
            val result = layout
            val offset = field.selection.end
            if (result == null || offset > result.layoutInput.text.length) null
            else result.getCursorRect(offset).left.toInt() to scroll.viewportSize
        }.collect { position ->
            val (x, width) = position ?: return@collect
            if (width <= 0) return@collect
            val target = caretScrollTarget(scroll.value, x, width, margin)
            if (target != scroll.value) scroll.scrollTo(target)
        }
    }
    OutlinedTextField(
        state = field, modifier = modifier, enabled = enabled, isError = isError,
        lineLimits = TextFieldLineLimits.SingleLine, scrollState = scroll,
        onTextLayout = { layout = it() },
        inputTransformation = filter?.let { clean ->
            InputTransformation {
                val raw = asCharSequence().toString()
                val next = clean(raw)
                if (raw != next) replace(0, length, next)
            }
        },
        label = label?.let { content -> { content() } }, placeholder = placeholder,
        leadingIcon = leadingIcon, trailingIcon = trailingIcon, suffix = suffix,
        textStyle = textStyle, shape = shape, keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
    )
}

internal fun caretScrollTarget(current: Int, x: Int, width: Int, margin: Int): Int {
    val inset = minOf(margin, width / 4)
    return current.coerceIn(x - width + inset, x - inset).coerceAtLeast(0)
}
