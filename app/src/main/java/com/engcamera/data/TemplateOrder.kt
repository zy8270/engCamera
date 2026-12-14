package com.engcamera.data

/** 恢复时按 ID 匹配。删掉的模板和重复 ID 跳过，版本新增或新导入的模板依次排到末尾。 */
internal fun templatesInSavedOrder(
    available: List<WatermarkTemplate>,
    savedIds: List<String>,
): List<WatermarkTemplate> {
    val remaining = linkedMapOf<String, WatermarkTemplate>()
    available.forEach { remaining.putIfAbsent(it.id, it) }
    return buildList {
        savedIds.forEach { id -> remaining.remove(id)?.let { add(it) } }
        addAll(remaining.values)
    }
}

/** 拖动期间若有增删，整次过期操作作废，不能把新模板挤掉或恢复已删除的模板。 */
internal fun List<WatermarkTemplate>.reorderedTemplates(ids: List<String>): List<WatermarkTemplate> {
    if (ids.size != size || ids.indices.all { ids[it] == this[it].id }) return this
    val remaining = associateByTo(mutableMapOf()) { it.id }
    return ids.map { remaining.remove(it) ?: return this }
}
