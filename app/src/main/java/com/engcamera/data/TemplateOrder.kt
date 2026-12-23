package com.engcamera.data

/** 保留已保存的相对顺序。新增的打卡3跟随打卡2，其余未排序模板仍追加到末尾。 */
internal fun templatesInSavedOrder(
    available: List<WatermarkTemplate>,
    savedIds: List<String>,
): List<WatermarkTemplate> {
    val remaining = linkedMapOf<String, WatermarkTemplate>()
    available.forEach { remaining.putIfAbsent(it.id, it) }
    return buildList {
        val insertClock3 = "today_clock3" !in savedIds
        for (id in savedIds) {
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
