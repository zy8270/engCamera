package com.engcamera.gallery

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.engcamera.i18n.I18n.t
import java.io.Serializable

internal data class BatchOptions(
    val advanced: Boolean = false,
    val prefix: String = "",
    val suffix: String = "",
    val separator: String = "_",
    val first: Boolean = false,
    val time: Boolean = false,
    val template: String? = null,
    val start: String = "1",
    val step: String = "1",
    val digits: Int = 0,
) : Serializable {
    val simple get() = buildList {
        if (first) add("{num}")
        if (time) add("{time}")
        if (prefix.isNotBlank()) add(prefix.trim())
        if (!first) add("{num}")
        if (suffix.isNotBlank()) add(suffix.trim())
    }.joinToString(separator)
    val raw get() = if (advanced) template ?: simple else simple
    val numbered get() = "{num}" in raw || !RenamePattern.variable.containsMatchIn(raw)
    val validTemplate get() = raw.isNotBlank() &&
        (if (advanced) RenamePattern.variable.replace(raw, "") else prefix + suffix).none { it == '{' || it == '}' }

    fun withStart(input: String) = copy(
        start = input,
        digits = if (input.length > 1 && input.startsWith('0')) input.length else digits,
    )

    fun sequence(size: Int): RenameSequence? {
        if (!numbered) return RenameSequence(1, 1, size, 0)
        val n = start.toLongOrNull() ?: return null
        val delta = step.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return RenameSequence(n, delta, size, digits)
    }

    fun save(context: Context, size: Int) {
        val edit = prefs(context).edit().putBoolean("advanced", advanced)
            .putString("prefix", prefix).putString("suffix", suffix).putString("separator", separator)
            .putBoolean("first", first).putBoolean("time", time).putString("template", template)
            .putString("step", step).putInt("digits", digits)
        if (numbered) edit.putLong("next", sequence(size)!!.number(size))
        edit.apply()
    }

    companion object {
        fun prefs(context: Context) = context.getSharedPreferences("gallery_rename", Context.MODE_PRIVATE)
        fun load(context: Context) = with(prefs(context)) {
            BatchOptions(getBoolean("advanced", false), getString("prefix", "").orEmpty(),
                getString("suffix", "").orEmpty(), getString("separator", "_").orEmpty(),
                getBoolean("first", false), getBoolean("time", false), getString("template", null),
                step = getString("step", "1")!!, digits = getInt("digits", 0))
        }
    }
}

@Composable
private fun SegmentRow(labels: List<String>, selected: Int, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(11.dp)).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { index, text ->
            val active = selected == index
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .background(if (active) colors.surfaceContainerLowest else Color.Transparent)
                .selectable(active, role = Role.Tab) { select(index) }
                .heightIn(min = 34.dp).padding(horizontal = 2.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center) {
                Text(text, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) colors.primary else colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun InlineField(label: String, value: String, modifier: Modifier = Modifier,
                        alignLeft: Boolean = false, limit: Int? = null, change: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(value, {
        if (limit == null || (it.length <= limit && it.all { c -> c in '0'..'9' })) change(it)
    }, modifier.semantics { contentDescription = label }, singleLine = true, interactionSource = interaction,
        keyboardOptions = KeyboardOptions(keyboardType = if (limit == null) KeyboardType.Text else KeyboardType.Number),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface,
            fontWeight = FontWeight.Medium, textAlign = if (alignLeft) TextAlign.Left else TextAlign.End),
        cursorBrush = SolidColor(colors.primary),
        decorationBox = { editor ->
            Row(Modifier.heightIn(min = 42.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodySmall,
                    color = if (focused) colors.primary else colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(start = if (alignLeft && limit == null) 14.dp else 6.dp),
                    contentAlignment = if (alignLeft) Alignment.CenterStart else Alignment.CenterEnd) {
                    if (value.isEmpty() && !focused) Text("—", color = colors.outline)
                    editor()
                }
            }
        })
}

@Composable
private fun ActionLabel(text: String, click: () -> Unit) {
    Text(text, Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = click).padding(6.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BatchForm(o: BatchOptions, size: Int, next: Long?, change: (BatchOptions) -> Unit) {
    var more by rememberSaveable { mutableStateOf(false) }
    var custom by rememberSaveable { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    SegmentRow(listOf(t("普通模式"), t("高级模板")), if (o.advanced) 1 else 0) {
        change(o.copy(advanced = it == 1))
    }
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLowest, RoundedCornerShape(12.dp))) {
        if (o.advanced) {
            var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
                mutableStateOf(TextFieldValue(o.raw, TextRange(o.raw.length)))
            }
            fun update(value: TextFieldValue) {
                field = value
                change(o.copy(template = value.text))
            }
            BasicTextField(field, ::update, Modifier.fillMaxWidth().semantics { contentDescription = t("文件名模板") }
                .padding(horizontal = 12.dp, vertical = 11.dp), singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary), decorationBox = { editor ->
                    Box {
                        if (field.text.isEmpty()) Text(t("文件名模板"), color = colors.outline)
                        editor()
                    }
                })
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                for ((label, token) in listOf("序号" to "{num}", "日期" to "{date}", "拍摄时间" to "{time}", "原名" to "{name}")) {
                    ActionLabel("＋" + t(label)) {
                        val sel = field.selection
                        update(TextFieldValue(field.text.replaceRange(sel.min, sel.max, token), TextRange(sel.min + token.length)))
                    }
                }
            }
            if (o.numbered && "{num}" !in o.raw) Text(t("自动在末尾添加序号"), Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
        } else {
            InlineField(t("文件名前缀"), o.prefix, Modifier.fillMaxWidth(), alignLeft = true) { change(o.copy(prefix = it)) }
        }
        if (o.numbered) {
            HorizontalDivider(Modifier.padding(horizontal = 10.dp), color = colors.outlineVariant.copy(alpha = .5f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                InlineField(t("起始编号"), o.start, Modifier.weight(1.25f), alignLeft = true, limit = 12) {
                    change(o.withStart(it))
                }
                VerticalDivider(Modifier.height(18.dp))
                InlineField(t("步长"), o.step, Modifier.weight(1f), alignLeft = true, limit = 6) {
                    change(o.copy(step = it))
                }
            }
        }
    }
    if (o.numbered) {
        SegmentRow(listOf(t("自动补0"), t("不补0"), if (o.digits > 0) t("自定义位数") + " · ${o.digits}" else t("自定义位数")),
            when (o.digits) { 0 -> 0; -1 -> 1; else -> 2 }) {
            when (it) {
                0 -> change(o.copy(digits = 0))
                1 -> change(o.copy(digits = -1))
                else -> custom = (o.digits.takeIf { it > 0 } ?: o.sequence(size)?.width ?: 3).toString()
            }
        }
        val width = o.sequence(size)?.width
        if (width == null) Text(t("请填写起始编号，步长至少为 1"), color = colors.error)
        else if (o.digits > 0 && width > o.digits)
            Text(t("本批次统一为 {n} 位").replace("{n}", width.toString()), style = MaterialTheme.typography.bodySmall)
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (!o.advanced) ActionLabel(t("更多选项") + if (more) " ▴" else " ▾") { more = !more }
        if (o.numbered && next != null && next in 0..999999999999L)
            ActionLabel(t("接续上次编号") + " · $next") { change(o.copy(start = next.toString())) }
    }
    if (!o.advanced && more) {
        val separators = listOf("_", "-", " ", "")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t("分隔符"), Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodySmall)
            SegmentRow(listOf("_", "-", t("空格"), t("无")), separators.indexOf(o.separator)) {
                change(o.copy(separator = separators[it]))
            }
        }
        InlineField(t("文件名后缀"), o.suffix,
            Modifier.fillMaxWidth().background(colors.surfaceContainerLowest, RoundedCornerShape(10.dp))) {
            change(o.copy(suffix = it))
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for ((label, checked) in listOf("编号在前" to o.first, "添加拍摄时间" to o.time)) {
                Row(Modifier.clickable {
                    change(if (label == "编号在前") o.copy(first = !checked) else o.copy(time = !checked))
                }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, null)
                    Text(t(label), Modifier.padding(start = 5.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    custom?.let { input ->
        val n = input.toIntOrNull()
        AlertDialog(onDismissRequest = { custom = null }, title = { Text(t("自定义位数")) },
            text = {
                NumberStepper(t("最少位数（1–255）"), input, 1L..255L) { custom = it }
            },
            confirmButton = { TextButton({
                change(o.copy(digits = n!!))
                custom = null
            }, enabled = n != null && n in 1..255) { Text(t("确定")) } },
            dismissButton = { TextButton({ custom = null }) { Text(t("取消")) } })
    }
}

@Composable
private fun NumberStepper(label: String, value: String, range: LongRange, change: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val n = value.toLongOrNull()
    Row(Modifier.fillMaxWidth().background(colors.surfaceContainerLowest, RoundedCornerShape(10.dp))
        .padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(.85f), style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
        IconButton(onClick = { change(((n ?: range.first) - 1).coerceIn(range).toString()) },
            enabled = n != null && n > range.first,
            modifier = Modifier.semantics { contentDescription = "− $label" }) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        BasicTextField(value, { input ->
            if (input.length <= range.last.toString().length && input.all { it in '0'..'9' }) change(input)
        }, Modifier.weight(1.45f).semantics { contentDescription = label },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center,
                fontWeight = FontWeight.Medium,
                color = if (n != null && n !in range) colors.error else colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { editor -> Box(Modifier.heightIn(min = 44.dp),
                contentAlignment = Alignment.Center) { editor() } })
        IconButton(onClick = { change((n?.plus(1) ?: range.first).coerceIn(range).toString()) },
            enabled = n == null || n < range.last,
            modifier = Modifier.semantics { contentDescription = "+ $label" }) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}
