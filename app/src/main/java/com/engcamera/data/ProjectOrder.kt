package com.engcamera.data

/** to 是拖放后的最终下标，跨行移动时其余卡片依次让位。 */
internal fun <T> List<T>.moveGridItem(from: Int, to: Int): List<T> {
    if (from == to || from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** 只接受现有工程 ID 的完整排列。取当前条目而非拖动开始时的快照，保留期间的编辑。 */
internal fun ProjectGroups.reorderedProjects(ids: List<String>): ProjectGroups {
    if (ids.size != projects.size || ids.indices.all { ids[it] == projects[it].id }) return this
    val byId = projects.associateByTo(HashMap<String, ProjectGroupEntry>()) { it.id }
    // 每个 ID 仅可取一次。重复项、陌生 ID、拖动期间的增删都使整次排序作废。
    val reordered = ids.map { byId.remove(it) ?: return this }
    return copy(projects = reordered)
}
