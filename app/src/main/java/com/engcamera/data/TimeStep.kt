package com.engcamera.data

import com.engcamera.util.TimeFormat
import java.util.Date
import kotlin.random.Random
import kotlinx.serialization.Serializable

/** 时间字段的 value 保存下一张照片要用的完整时间，显示格式独立。 */
@Serializable
data class TimeStep(
    val minimum: Int,
    val maximum: Int,
    val unitSeconds: Int,
    val backwards: Boolean,
) {
    val valid: Boolean get() = minimum in 1..9999 && maximum in minimum..9999 &&
        unitSeconds in listOf(1, 60, 3600)

    // 先换算上下限再抽样，分钟和小时范围内也能抽到任意整秒。
    val secondsRange: IntRange get() = (minimum * unitSeconds)..(maximum * unitSeconds)

    fun offsetSeconds(start: Date, seconds: Int): String {
        val delta = seconds * 1000L
        return TimeFormat.format(TimeFormat.DEFAULT, Date(start.time + if (backwards) -delta else delta))
    }
}

internal fun WatermarkState.advancePhotoTime(saved: WatermarkState, random: Random = Random.Default): WatermarkState {
    val original = saved.fields.firstOrNull { it.type == FieldType.DATETIME && it.enabled } ?: return this
    val rule = original.timeStep?.takeIf { it.valid } ?: return this
    // 保存期间如果重新设置了时间，保留新设置。
    val current = fields.firstOrNull { it.id == original.id && it.enabled && it.type == FieldType.DATETIME }
        ?: return this
    if (current.timeStep != rule || current.value != original.value) return this
    val start = TimeFormat.parseToDate(current.value) ?: return this
    val next = rule.offsetSeconds(start, rule.secondsRange.random(random))
    return copy(fields = fields.map { if (it === current) it.copy(value = next) else it })
}
