package com.engcamera.editor

import com.engcamera.ui.ScrollingTextField
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.engcamera.i18n.I18n

/** 重置与提交分开。保持“确定”回编辑器，“确定并保存”回拍摄页。 */
@Composable
internal fun FieldActions(
    onDismiss: () -> Unit,
    onPrimary: () -> Unit,
    onApply: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null,
    primary: String = I18n.t("确定并保存"),
    enabled: Boolean = true,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 270.dp || LocalDensity.current.fontScale > 1.2f
        val reset = @Composable {
            if (onReset != null) {
                if (narrow) {
                    IconButton(onClick = onReset) {
                        Icon(Icons.Default.Refresh, I18n.t("重置"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Text(I18n.t("重置"), Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onReset)
                        .padding(horizontal = 6.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val submit = @Composable {
            Button(onClick = onPrimary, enabled = enabled,
                contentPadding = PaddingValues(horizontal = if (narrow) 10.dp else 14.dp)) {
                Text(primary)
            }
        }
        if (maxWidth < 218.dp || LocalDensity.current.fontScale > 1.55f) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    reset()
                    Spacer(Modifier.weight(1f))
                    DialogActionText(I18n.t("取消"), onDismiss)
                    if (onApply != null && enabled) DialogActionText(I18n.t("确定"), onApply)
                }
                submit()
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                reset()
                Spacer(Modifier.weight(1f))
                DialogActionText(I18n.t("取消"), onDismiss)
                if (onApply != null && enabled) DialogActionText(I18n.t("确定"), onApply)
                Spacer(Modifier.width(4.dp))
                submit()
            }
        }
    }
}

/** 两种布局显示相同的历史记录。收起时横向浏览，展开后查看完整内容。 */
@Composable
internal fun FieldHistory(items: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember(items) { mutableStateOf(false) }
    val recentScroll = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val entry = @Composable { value: String, modifier: Modifier ->
        Text(value, modifier.clip(shape).background(colors.surfaceContainerLowest)
            .clickable(role = Role.Button) { onSelect(value) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
            maxLines = if (expanded) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().clip(shape).clickable(role = Role.Button) { expanded = !expanded }
            .heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.History, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(I18n.t("最近使用"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant)
            Text(if (expanded) I18n.t("收起") else I18n.t("全部") + " " + items.size,
                color = colors.primary, style = MaterialTheme.typography.labelMedium)
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                null, Modifier.size(18.dp), tint = colors.primary)
        }
        if (expanded) {
            items.forEach { entry(it, Modifier.fillMaxWidth()) }
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                state = recentScroll,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(items) { entry(it, Modifier.widthIn(max = 180.dp)) }
            }
        }
    }
}

/** 把辅助操作放在标签右侧，正文使用完整行宽。 */
@Composable
internal fun FieldLabelInput(label: String, change: (String) -> Unit, modifier: Modifier = Modifier) {
    ScrollingTextField(
        value = label, onValueChange = change, label = { Text(I18n.t("标签")) },
        singleLine = true, modifier = modifier, shape = RoundedCornerShape(12.dp),
        textStyle = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
internal fun FieldHeader(title: String, status: String? = null, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (status != null) {
                Spacer(Modifier.width(8.dp))
                Text(status, Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        action()
    }
}

/** 弹窗有独立窗口，焦点与输入法控制器要从弹窗内获取。 */
@Composable
internal fun dialogStopEditing(): () -> Unit {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    return {
        focus.clearFocus()
        keyboard?.hide()
    }
}

@Composable
internal fun FieldSwitch(label: String, detail: String, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(enabled, onCheckedChange = onToggle, modifier = Modifier.semantics { contentDescription = label })
    }
}
