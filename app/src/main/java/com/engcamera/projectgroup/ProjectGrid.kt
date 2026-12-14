package com.engcamera.projectgroup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.engcamera.data.DynamicValues
import com.engcamera.data.ProjectGroupEntry
import com.engcamera.data.ProjectGroups
import com.engcamera.i18n.I18n
import com.engcamera.ui.ReorderableGrid

@Composable
internal fun ProjectGrid(
    groups: ProjectGroups,
    dynamic: DynamicValues,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    onMove: (List<String>) -> Unit,
    onSelect: (ProjectGroupEntry) -> Unit,
    onLongPress: (ProjectGroupEntry) -> Unit,
    onRename: (ProjectGroupEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    ReorderableGrid(
        entries = groups.projects,
        key = { it.id },
        columns = 2,
        spacing = 10.dp,
        onMove = onMove,
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        reorderEnabled = !selectionMode,
        onLongPress = onLongPress,
    ) { entry, movement, lifted ->
        val checked = entry.id in selectedIds
        val current = entry.id == groups.current
        val marked = if (selectionMode) checked else current
        val colors = MaterialTheme.colorScheme
        val shape = RoundedCornerShape(16.dp)
        Column(
            modifier = movement
                .clip(shape)
                .background(if (marked) colors.primaryContainer else colors.surface)
                .then(if (marked || lifted) Modifier.border(2.dp, colors.primary, shape) else Modifier)
                .semantics { selected = marked }
                .clickable { if (!lifted) onSelect(entry) }
                .padding(start = 5.dp, end = 5.dp, top = 5.dp),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.5f).clip(RoundedCornerShape(12.dp))) {
                ProjectWatermarkPreview(entry.state, dynamic, Modifier.fillMaxSize())
            }
            Row(
                Modifier.fillMaxWidth().height(48.dp).padding(start = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (current && !selectionMode) {
                    Icon(
                        Icons.Default.CheckCircle, I18n.t("当前"), tint = colors.primary,
                        modifier = Modifier.padding(end = 4.dp).size(16.dp),
                    )
                }
                Text(
                    entry.name,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (marked) FontWeight.Bold else FontWeight.Medium,
                    color = if (marked) colors.onPrimaryContainer else colors.onSurface,
                )
                if (selectionMode) {
                    Checkbox(checked, onCheckedChange = null, modifier = Modifier.size(36.dp))
                } else {
                    IconButton(
                        onClick = { if (!lifted) onRename(entry) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Default.Edit, I18n.t("重命名") + entry.name,
                            tint = if (marked) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}
