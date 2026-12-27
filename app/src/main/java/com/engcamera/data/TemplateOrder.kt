package com.engcamera.data

/** 387 已经可能保存过旧位置。升级后首次重新排序前，由巡逻的位置决定水印-打卡的位置。 */
internal fun legacyTemplateOrder(ids: List<String>) = ids.filterNot { it == "water_clock" }

internal fun templatesInSavedOrder(
    available: List<WatermarkTemplate>,
    savedIds: List<String>,
): List<WatermarkTemplate> {
    val remaining = linkedMapOf<String, WatermarkTemplate>()
    available.forEach { remaining.putIfAbsent(it.id, it) }
    return buildList {
        val insertClock3 = "today_clock3" !in savedIds
        val insertWaterClock = "water_clock" !in savedIds
        for (id in savedIds) {
            if (id == "patrol" && insertWaterClock && id in remaining) {
                remaining.remove("water_clock")?.let { add(it) }
            }
            add(remaining.remove(id) ?: continue)
            if (id == "today_clock2" && insertClock3) {
                remaining.remove("today_clock3")?.let { add(it) }
            }
        }
        addAll(remaining.values)
    }
}

/** 拖动期间若有增删，整次过期操作作废，不能把新模板挤掉或恢复已删除的模板。 */
internal fun List<WatermarkTemplate>.reorderedTemplates(ids: List<String>): List<WatermarkTemplate> {
    if (ids.size != size || ids.indices.all { ids[it] == this[it].id }) return this
    val remaining = associateByTo(mutableMapOf()) { it.id }
    return ids.map { remaining.remove(it) ?: return this }
}

internal fun WatermarkState.withAvailableTemplate(ids: Set<String>): WatermarkState =
    if (templateId in ids) this else copy(templateId = "classic", style = style.copy(layout = "CLASSIC"))
