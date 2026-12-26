package com.engcamera.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.engcamera.i18n.I18n
import com.engcamera.util.OnlineBadges

@Composable
internal fun BadgePicker(
    selected: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onLocal: () -> Unit,
) {
    val images by OnlineBadges.current.collectAsState()
    var attempt by remember { mutableIntStateOf(0) }
    var success by remember(attempt) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(attempt) { success = OnlineBadges.refresh() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.t("在线角标")) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (success == null) {
                    CircularProgressIndicator(Modifier.padding(24.dp))
                } else {
                    images.entries.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEach { (key, bmp) ->
                                val shape = RoundedCornerShape(12.dp)
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = I18n.t("在线角标") + " " + key.substringAfter(':'),
                                    modifier = Modifier.weight(1f).height(108.dp).clip(shape)
                                        .background(Color(0xFF323740))
                                        .then(if (key == selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
                                        .clickable { onSelect(key) }.padding(14.dp),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    if (success == false || images.isEmpty()) {
                        Text(I18n.t(if (success == false) "部分或全部角标加载失败" else "暂无在线角标"))
                        TextButton(onClick = { attempt++ }) { Text(I18n.t("重试")) }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onLocal) { Text(I18n.t("选择本地")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(I18n.t("取消")) } },
    )
}
