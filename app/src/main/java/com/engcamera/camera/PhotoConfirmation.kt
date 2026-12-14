package com.engcamera.camera

import com.engcamera.data.DynamicValues
import com.engcamera.data.ProjectGroupEntry
import com.engcamera.data.ProjectGroups
import com.engcamera.data.WatermarkState

/** 单张照片的拍摄信息。工程内容实时读取，拍摄时的时间、地点和手机朝向不再变化。 */
data class PhotoConfirmation(
    val originalProjectId: String,
    val original: WatermarkState,
    val dynamic: DynamicValues,
    val roll: Int,
    val frameRotation: Int,
    private val draggedAnchor: Pair<Float, Float>? = null,
) {
    /** 预览、拖动与保存共用同一份工程快照，避免切换时混用不同工程的字段、角标和名称。 */
    fun resolve(groups: ProjectGroups): ProjectGroupEntry {
        val project = groups.projects.firstOrNull { it.id == groups.current }
            ?: return ProjectGroupEntry(originalProjectId, "", original)
        // 原工程保持快门时的布局，新工程应用自己的位置和方向。手动拖放只对本张优先。
        val pose = if (project.id == originalProjectId) original else project.state
        return project.copy(
            state = project.state.copy(
                anchorX = draggedAnchor?.first ?: pose.anchorX,
                anchorY = draggedAnchor?.second ?: pose.anchorY,
                rotationDeg = if (pose.followGravity) roll.toFloat() else pose.rotationDeg,
                followGravity = pose.followGravity,
            ),
        )
    }

    fun drag(groups: ProjectGroups, dx: Float, dy: Float): PhotoConfirmation {
        val displayed = resolve(groups).state
        return copy(
            draggedAnchor = (displayed.anchorX + dx).coerceIn(0f, 1f) to
                (displayed.anchorY + dy).coerceIn(0f, 1f),
        )
    }
}
