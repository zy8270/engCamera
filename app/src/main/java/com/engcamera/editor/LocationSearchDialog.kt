package com.engcamera.editor

import com.engcamera.ui.ScrollingTextField
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.engcamera.i18n.I18n
import com.engcamera.util.CATEGORY_RADIUS_M
import com.engcamera.util.PlaceSearch
import com.engcamera.util.samePlaceAs
import com.engcamera.util.validCoordinates
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import java.io.IOException
import java.util.Locale

private sealed interface SearchState {
    data object Waiting : SearchState
    data object Loading : SearchState
    data object Unavailable : SearchState
    data class Ready(val places: List<PlaceSearch.Result>, val updating: Boolean = false) : SearchState
}

/** 打开先推荐附近；空输入聚焦时展示历史；输入后自动搜索，键盘和按钮可跳过等待。 */
@Composable
fun LocationSearchDialog(
    onDismiss: () -> Unit,
    onPick: (PlaceSearch.Result) -> Unit,
) {
    val vm: EditorViewModel = viewModel()
    val history by vm.placeSearchHistory.collectAsState()
    val coordinates by vm.placeCoordinates.collectAsState()
    val address by vm.placeAddress.collectAsState()
    val denied by vm.locationPermissionDenied.collectAsState()
    val disabled by vm.locationServiceDisabled.collectAsState()
    val near = remember(coordinates, denied, disabled) { vm.currentCoords() }
    val hasNear = validCoordinates(near.first, near.second)
    val current = remember(address, near) {
        PlaceSearch.currentPlace(near, address)
    }
    var input by remember { mutableStateOf("") }
    val query = input.trim()
    var focused by remember { mutableStateOf(false) }
    val showHistory = query.isEmpty() && (focused || !hasNear) && history.isNotEmpty()
    // 仅用户主动选择时扩大范围。清空重搜、重新获得定位后恢复附近搜索。
    var expanded by remember(hasNear, query.isEmpty()) { mutableStateOf(false) }
    val localOnly = hasNear && !expanded
    val category = query.isNotEmpty() && PlaceSearch.isCategory(query)
    val radiusKm = if (query.isEmpty()) (CATEGORY_RADIUS_M / 1_000).toInt() else PlaceSearch.localRadiusKm(query)
    var submission by remember(query, showHistory) { mutableIntStateOf(0) }
    // 类别和附近推荐对距离敏感，使用较细的定位网格，避免 GPS 抖动打断搜索。
    val origin = if (query.isEmpty() || category) {
        kotlin.math.round(near.first * 1_000) to kotlin.math.round(near.second * 1_000)
    } else {
        PlaceSearch.biasFor(near)
    }
    // 请求变动后立即换一份状态，上一轮的结果无法短暂露出或覆盖新列表。
    var state by remember(query, localOnly, showHistory, submission, origin) {
        mutableStateOf<SearchState>(SearchState.Waiting)
    }
    LaunchedEffect(query, localOnly, showHistory, submission, origin) {
        if (showHistory || (query.isEmpty() && !hasNear)) return@LaunchedEffect
        if (query.isNotEmpty() && submission == 0) delay(450)
        state = SearchState.Loading
        try {
            val places = if (query.isEmpty()) {
                vm.nearbyPlaces()
            } else {
                vm.searchPlace(query, localOnly) { matches ->
                    if (isActive && matches.isNotEmpty()) {
                        state = SearchState.Ready(matches, updating = true)
                    }
                }
            }
            ensureActive()
            state = SearchState.Ready(places)
        } catch (_: IOException) {
            ensureActive()
            state = (state as? SearchState.Ready)?.copy(updating = false) ?: SearchState.Unavailable
        }
    }

    // 系统反查可能晚于附近请求完成，甚至仅在离线时命中。始终展示最新定位并去掉重复行。
    val here = current.takeIf { query.isEmpty() && !showHistory }
    val visiblePlaces = remember(state, here, near, localOnly, radiusKm) {
        val results = (state as? SearchState.Ready)?.places.orEmpty()
        // 同一网格内移动不重发网络请求，仍按最新坐标重算距离和可见范围。
        val visible = results.mapNotNull { PlaceSearch.resultFor(it.parts, near) }
            .filter { !localOnly || it.distanceMeters in 0.0..(radiusKm * 1_000.0) }
            .filterNot { here?.samePlaceAs(it) == true }
        if (hasNear && (category || query.isEmpty())) visible.sortedBy { it.distanceMeters } else visible
    }
    val updating = (state as? SearchState.Ready)?.updating == true

    fun pick(result: PlaceSearch.Result) {
        vm.rememberPlaceSearch(result)
        onPick(result)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        fun submit() {
            keyboard?.hide()
            if (query.isNotEmpty() && state != SearchState.Loading && !updating) submission++
        }
        fun changeScope(allAreas: Boolean) {
            if (expanded == allAreas) return
            keyboard?.hide()
            expanded = allAreas
            submission++
        }

        Surface(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(12.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .fillMaxHeight(0.95f),
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (hasNear && query.isNotEmpty()) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = localOnly,
                                onClick = { changeScope(false) },
                                label = { Text(I18n.t("附近 {n} 公里").replace("{n}", "$radiusKm")) },
                                leadingIcon = {
                                    Icon(Icons.Default.NearMe, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                            )
                            FilterChip(
                                selected = expanded,
                                onClick = { changeScope(true) },
                                label = { Text(I18n.t("不限地区")) },
                            )
                        }
                    } else {
                        Text(
                            if (hasNear) I18n.t("搜索位置") else I18n.t("未定位 · 不限地区"),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = I18n.t("取消"))
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ScrollingTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            Text(
                                I18n.t("地点、道路或门牌号"),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingIcon = if (input.isNotEmpty()) {{
                            IconButton(onClick = { input = "" }) {
                                Icon(Icons.Default.Close, contentDescription = I18n.t("清空搜索"))
                            }
                        }} else null,
                        singleLine = true,
                        modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        onKeyboardAction = { submit() },
                    )
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(onClick = { submit() }, enabled = query.isNotEmpty()) {
                        Icon(Icons.Default.Search, contentDescription = I18n.t("搜索"))
                    }
                }
                if (query.isNotEmpty()) {
                    TextButton(
                        onClick = { pick(manualPlace(query)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            I18n.t("直接使用「{q}」").replace("{q}", query),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                showHistory -> I18n.t("搜索历史")
                                hasNear -> I18n.t("附近推荐")
                                else -> I18n.t("输入关键词搜索地点")
                            },
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (showHistory && hasNear) {
                            TextButton(onClick = { focus.clearFocus() }) { Text(I18n.t("附近推荐")) }
                        }
                    }
                }

                // 新关键词回到列表顶部，不用含歧义的简称、相同城市名作唯一键。
                key(query, localOnly, showHistory, origin) {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        if (hasNear && query.isEmpty() && !showHistory) item {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PlaceSearch.categorySuggestions.forEach { categoryName ->
                                    val name = I18n.t(categoryName)
                                    SuggestionChip(
                                        onClick = {
                                            focus.clearFocus()
                                            input = name
                                        },
                                        label = { Text(name) },
                                    )
                                }
                            }
                        }
                        if (here != null) item {
                            PlaceRow(here, onClick = { pick(here) })
                        }
                        when {
                            showHistory -> items(history) { entry ->
                                val result = remember(entry, near) {
                                    entry.parts?.let { PlaceSearch.resultFor(it, near) }
                                        ?: manualPlace(entry.text)
                                }
                                PlaceRow(
                                    result = result,
                                    onClick = { pick(result) },
                                    onDelete = { vm.removePlaceSearch(entry) },
                                )
                            }
                            query.isEmpty() && !hasNear -> item {
                                Message { Text(I18n.t("暂未定位，可直接搜索其他地区")) }
                            }
                            else -> when (state) {
                                SearchState.Waiting, SearchState.Loading -> item {
                                    Message { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp) }
                                }
                                SearchState.Unavailable -> item {
                                    Message {
                                        Text(I18n.t("搜索服务暂时不可用，请检查网络后重试"))
                                        TextButton(onClick = { submission++ }) { Text(I18n.t("重试")) }
                                    }
                                }
                                is SearchState.Ready -> {
                                    if (!updating && visiblePlaces.isEmpty() && here == null) item {
                                        Message {
                                            Text(
                                                when {
                                                    query.isEmpty() -> I18n.t("暂无附近推荐，可输入关键词搜索")
                                                    localOnly -> I18n.t("附近没有找到相关地点")
                                                    else -> I18n.t("没有找到相关地点")
                                                },
                                            )
                                            if (localOnly && query.isNotEmpty()) {
                                                TextButton(onClick = { changeScope(true) }) {
                                                    Text(I18n.t("扩大搜索范围"))
                                                }
                                            }
                                        }
                                    }
                                    visiblePlaces.forEachIndexed { index, result ->
                                        if (result.city != visiblePlaces.getOrNull(index - 1)?.city) {
                                            item {
                                                Text(
                                                    result.city.ifBlank { I18n.t("其他") },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                                )
                                            }
                                        }
                                        item {
                                            // 第二路结果可能重排列表，避免按下和抬起之间选中了另一个地点。
                                            key(result.parts) { PlaceRow(result, onClick = { pick(result) }) }
                                        }
                                    }
                                    if (updating) item {
                                        Message { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun manualPlace(text: String) =
    PlaceSearch.Result(text = text, city = "", lat = 0.0, lon = 0.0, distanceMeters = -1.0)

/** 搜索、推荐和历史显示完整资料，长店名与门牌号自然换行。 */
@Composable
private fun PlaceRow(
    result: PlaceSearch.Result,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onDelete != null) {
            Icon(
                Icons.Default.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    result.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (result.distanceMeters >= 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatDistance(result.distanceMeters),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (result.addressLine.isNotBlank()) {
                Text(
                    result.addressLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (result.coordinates.isNotBlank()) {
                Text(
                    result.coordinates,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Close, contentDescription = I18n.t("删除这条历史"), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun Message(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

private fun formatDistance(meters: Double): String = when {
    meters < 1000 -> I18n.t("{n} 米").replace("{n}", meters.toInt().toString())
    meters < 100_000 -> String.format(Locale.US, "%.1f km", meters / 1000)
    else -> String.format(Locale.US, "%.0f km", meters / 1000)
}
