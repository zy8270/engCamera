package com.engcamera.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.engcamera.i18n.I18n
import com.engcamera.util.PlaceSearch
import kotlinx.coroutines.launch

/**
 * 位置搜索弹窗（v0.6.55；v0.6.56 按用户反馈重做，2026-12-05）。
 *
 * 三种内容态（按用户明确要求）：
 * 1. **刚打开**：展示「当前位置附近」推荐地点——不是历史（用户："只点搜索按钮弹出来的
 *    弹窗应该展示推荐位置"）
 * 2. **输入框获得焦点且没输入**：展示搜索历史（每行右侧圆形 X 可删）
 * 3. **搜索后**：结果按城市分组、本地在前（见 [PlaceSearch]）；点击一条写入位置 input
 */
@Composable
fun LocationSearchDialog(
    onDismiss: () -> Unit,
    // v0.6.57：回传整条 Result（不只是文本）——编辑器要用它的结构化 parts 重拼层级
    onPick: (PlaceSearch.Result) -> Unit,
) {
    val vm: EditorViewModel = viewModel()
    val history by vm.placeSearchHistory.collectAsState()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PlaceSearch.Result>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    // 推荐列表（打开弹窗即拉一次）
    var nearby by remember { mutableStateOf<List<PlaceSearch.Result>>(emptyList()) }
    var loadingNearby by remember { mutableStateOf(true) }
    // 输入框是否已获得焦点：焦点+空输入 = 展示历史；未聚焦 = 展示推荐
    var fieldFocused by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    // 打开即拉附近推荐（用户要求：弹窗默认展示推荐位置而不是历史）
    LaunchedEffect(Unit) {
        loadingNearby = true
        nearby = runCatching { vm.nearbyPlaces() }.getOrDefault(emptyList())
        loadingNearby = false
    }

    fun runSearch() {
        val q = query.trim()
        if (q.isEmpty()) return
        keyboard?.hide()
        searching = true
        scope.launch {
            val r = runCatching { vm.searchPlace(q) }.getOrDefault(emptyList())
            results = r
            searching = false
            searched = true
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.t("搜索位置")) },
        text = {
            Column {
                // 搜索框 + 搜索按钮（同一行）
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            // 清空输入 = 退出搜索结果态，回到"推荐/历史"按焦点决定
                            if (it.isBlank()) {
                                results = emptyList()
                                searched = false
                            }
                        },
                        placeholder = { Text(I18n.t("输入要查找的位置")) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { fieldFocused = it.isFocused },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { runSearch() },
                        enabled = query.isNotBlank() && !searching,
                    ) {
                        if (searching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(I18n.t("搜索"))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))

                when {
                    // 搜索中
                    searching -> CenterBox { CircularProgressIndicator() }

                    // 搜过了但没有结果
                    searched && results.isEmpty() -> CenterBox {
                        Text(
                            I18n.t("没有找到相关地点"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // 搜索结果：按城市分组展示
                    results.isNotEmpty() -> {
                        ResultList(results) { r ->
                            vm.rememberPlaceSearch(r.text)
                            onPick(r)
                        }
                    }

                    // 未搜索 + 输入框聚焦（或已有输入）：搜索历史
                    (fieldFocused || query.isNotBlank()) && history.isNotEmpty() -> {
                        SectionLabel(I18n.t("搜索历史"))
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(history, key = { it }) { h ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            vm.rememberPlaceSearch(h)
                                            // 历史只存了展示文本、没有结构化 parts：
                                            // 用一个空 parts 的 Result 回传（编辑器据此清掉
                                            // 之前选中的地点，层级开关回到实时定位）
                                            onPick(
                                                PlaceSearch.Result(
                                                    text = h,
                                                    city = "",
                                                    lat = 0.0,
                                                    lon = 0.0,
                                                    distanceMeters = -1.0,
                                                ),
                                            )
                                        }
                                        .padding(start = 6.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Default.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        h,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    // 圆形 X：逐条删除历史（用户明确要求）
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable { vm.removePlaceSearch(h) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = I18n.t("删除这条历史"),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 刚打开：附近推荐
                    loadingNearby -> CenterBox { CircularProgressIndicator() }

                    nearby.isNotEmpty() -> {
                        SectionLabel(I18n.t("附近推荐"), icon = true)
                        ResultList(nearby) { r ->
                            vm.rememberPlaceSearch(r.text)
                            onPick(r)
                        }
                    }

                    // 附近也拿不到（无定位/无网络）
                    else -> CenterBox {
                        Text(
                            I18n.t("暂无附近推荐，可输入关键词搜索"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(I18n.t("取消")) }
        },
    )
}

/** 结果列表：城市分组标题 + 每行地址与距离 */
@Composable
private fun ResultList(
    results: List<PlaceSearch.Result>,
    onPick: (PlaceSearch.Result) -> Unit,
) {
    LazyColumn(Modifier.heightIn(max = 320.dp)) {
        var lastCity = "\u0000"
        results.forEach { r ->
            if (r.city != lastCity) {
                lastCity = r.city
                item(key = "hdr_${r.city}_${r.text}") {
                    Text(
                        r.city.ifBlank { I18n.t("其他") },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                    )
                }
            }
            item(key = r.text + r.lat + r.lon) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onPick(r) }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                ) {
                    Text(
                        r.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (r.distanceMeters >= 0) {
                        Text(
                            formatDistance(r.distanceMeters),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, icon: Boolean = false) {
    Row(
        Modifier.padding(start = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon) {
            Icon(
                Icons.Default.NearMe,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CenterBox(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(120.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** 距离文案：<1km 显示米，否则一位小数的公里 */
private fun formatDistance(meters: Double): String = when {
    meters < 1000 -> I18n.t("{n} 米").replace("{n}", "${meters.toInt()}")
    meters < 100_000 -> String.format(java.util.Locale.US, "%.1f km", meters / 1000)
    else -> I18n.t("较远")
}
