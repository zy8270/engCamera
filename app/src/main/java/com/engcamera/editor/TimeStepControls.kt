package com.engcamera.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.engcamera.data.TimeStep
import com.engcamera.i18n.I18n
import com.engcamera.util.TimeFormat
import java.util.Date

internal data class StepDraft(
    val random: Boolean = false,
    val backwards: Boolean = false,
    val low: String = "1",
    val high: String = "5",
    val unit: Int = 60,
) {
    constructor(rule: TimeStep) : this(rule.minimum != rule.maximum, rule.backwards,
        rule.minimum.toString(), rule.maximum.toString(), rule.unitSeconds)

    fun rule(): TimeStep? {
        val min = low.toIntOrNull() ?: return null
        val max = if (random) high.toIntOrNull()?.takeIf { it > min } ?: return null else min
        return TimeStep(min, max, unit, backwards).takeIf { it.valid }
    }
}

@Composable
internal fun TimeStepControls(draft: StepDraft, start: Date?, change: (StepDraft) -> Unit) {
    val units = listOf(1, 60, 3600)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceBar(listOf(I18n.t("递增"), I18n.t("递减")), if (draft.backwards) 1 else 0, Modifier.weight(1f)) {
            change(draft.copy(backwards = it == 1))
        }
        ChoiceBar(listOf(I18n.t("固定"), I18n.t("随机")), if (draft.random) 1 else 0, Modifier.weight(1f)) {
            change(draft.copy(random = it == 1))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun Amount(label: String, value: String, update: (String) -> Unit) {
            OutlinedTextField(value, { update(it.filter(Char::isDigit).take(4)) },
                Modifier.weight(1f), singleLine = true, label = { Text(I18n.t(label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        Amount(if (draft.random) "最小间隔" else "每张间隔", draft.low) { change(draft.copy(low = it)) }
        if (draft.random) Amount("最大间隔", draft.high) { change(draft.copy(high = it)) }
    }
    ChoiceBar(listOf(I18n.t("秒"), I18n.t("分钟"), I18n.t("小时")), units.indexOf(draft.unit)) {
        change(draft.copy(unit = units[it]))
    }
    val rule = draft.rule()
    val hint = when {
        start == null -> I18n.t("请用日历选择有效的起始时间")
        rule == null -> I18n.t(if (draft.random) "间隔须为正整数，最大值须大于最小值" else "请输入大于零的间隔")
        else -> {
            val range = rule.secondsRange
            val times = listOf(range.first, range.last).distinct().map { rule.offsetSeconds(start, it) }.sorted()
            I18n.t("保存后，下一张为") + " " + times.joinToString(" ～ ") {
                if (it.take(10) == TimeFormat.format("yyyy-MM-dd", start)) it.drop(11) else it
            }
        }
    }
    Text(hint, style = MaterialTheme.typography.bodySmall,
        color = if (rule == null || start == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    if (draft.random && draft.unit != 1 && rule != null && start != null) {
        Text(I18n.t("每张在范围内随机取值，精确到秒"), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
