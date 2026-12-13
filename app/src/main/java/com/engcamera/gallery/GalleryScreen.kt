package com.engcamera.gallery

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.engcamera.ui.theme.LocalAppDarkTheme
import com.engcamera.util.MediaSaver
import java.util.Locale
import com.engcamera.i18n.I18n

private enum class GalleryPage { PERMISSION, LOADING, EMPTY, GRID }

/**
 * 相册页：
 * - 手机照片与录像，时间倒序
 * - 双指捏合 3-6 列，松手落定并记忆
 * - 长按进入多选，滑动涂抹连续选择/取消，边缘自动滚动
 * - 批量删除走系统确认（Android 11+），单张跳系统查看器
 */
@Composable
fun GalleryScreen(
    onBack: () -> Unit,
    onGoShoot: () -> Unit,
) {
    val vm: GalleryViewModel = viewModel()
    val state by vm.state.collectAsState()
    val context = LocalContext.current

    val darkTheme = LocalAppDarkTheme.current
    DisposableEffect(darkTheme) {
        val style =
            if (darkTheme) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        (context as? ComponentActivity)?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        onDispose { }
    }

    fun readPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    fun hasReadPermission(): Boolean = readPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    var readGranted by remember { mutableStateOf(hasReadPermission()) }
    val readPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val wasGranted = readGranted
        readGranted = hasReadPermission()
        if (!wasGranted && readGranted) vm.refresh()
    }

    val galleryLifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(galleryLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            // 初次订阅也会收到 ON_RESUME，不在 LaunchedEffect 再读一次整个相册。
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                readGranted = hasReadPermission()
                if (readGranted) vm.refresh()
            }
        }
        galleryLifecycle.lifecycle.addObserver(observer)
        onDispose { galleryLifecycle.lifecycle.removeObserver(observer) }
    }

    state.toast?.let { toast ->
        LaunchedEffect(toast) {
            android.widget.Toast.makeText(context, toast, android.widget.Toast.LENGTH_SHORT).show()
            vm.consumeToast()
        }
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.onSystemDeleteFinished() else vm.clearSelection()
    }
    val writePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.deleteDirect(state.selected) else vm.clearSelection()
    }

    fun requestDelete() {
        val uris = state.selected.toList()
        if (uris.isEmpty()) return
        when {
            Build.VERSION.SDK_INT >= 30 -> {
                val pi = MediaStore.createDeleteRequest(context.contentResolver, uris)
                deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            }
            Build.VERSION.SDK_INT == 29 -> vm.deleteDirect(state.selected)
            else -> {
                val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    vm.deleteDirect(state.selected)
                } else {
                    writePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
        }
    }

    BackHandler(enabled = state.mode == SelectionMode.MULTI_SELECT) { vm.clearSelection() }

    val entries = state.items
    val page = when {
        !readGranted -> GalleryPage.PERMISSION
        state.loading -> GalleryPage.LOADING
        entries.isEmpty() -> GalleryPage.EMPTY
        else -> GalleryPage.GRID
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = I18n.t("返回"),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            // 只在进出多选时过渡。涂抹时的计数变化不会重启动画或重排整个网格。
            AnimatedContent(
                targetState = state.mode,
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
                transitionSpec = { ContentTransform(fadeIn(tween(145)), fadeOut(tween(95)), sizeTransform = null) },
                label = "galleryMode",
            ) { mode ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (mode == SelectionMode.MULTI_SELECT) I18n.t("已选 {n} 项").replace("{n}", "${state.selected.size}") else I18n.t("照片与录像"),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (mode == SelectionMode.BROWSE) {
                            Text(
                                I18n.t("共 {n} 项").replace("{n}", "${entries.size}"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (mode == SelectionMode.MULTI_SELECT) {
                        IconButton(onClick = { vm.clearSelection() }, enabled = mode == state.mode) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = I18n.t("取消多选"),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        IconButton(
                            onClick = { requestDelete() },
                            enabled = mode == state.mode && state.selected.isNotEmpty(),
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = I18n.t("删除选中项"),
                                tint = if (state.selected.isEmpty()) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                    }
                }
            }
        }

        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = { ContentTransform(fadeIn(tween(150)), fadeOut(tween(90)), sizeTransform = null) },
            label = "galleryPage",
        ) { current ->
            when (current) {
                GalleryPage.PERMISSION -> {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(bottom = 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            I18n.t("浏览手机相册需要存储权限"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = { readPermLauncher.launch(readPermissions()) },
                            modifier = Modifier.padding(top = 16.dp),
                        ) {
                            Text(I18n.t("授予权限"))
                        }
                    }
                }
                GalleryPage.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                }
                GalleryPage.EMPTY -> {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(bottom = 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            Icons.Default.PhotoCamera,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                        Text(
                            I18n.t("相册里还没有照片\n去拍一张吧"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(onClick = onGoShoot, modifier = Modifier.padding(top = 16.dp)) {
                            Text(I18n.t("去拍照"))
                        }
                    }
                }
                GalleryPage.GRID -> MediaGrid(vm, state)
            }
        }
    }
}

@Composable
private fun MediaGrid(vm: GalleryViewModel, state: GalleryState) {
    val columns by vm.columns.collectAsState()
    val context = LocalContext.current
    val grid = rememberLazyGridState()
    var preview by remember { mutableStateOf<Int?>(null) }
    // 一个动画控制全部可见勾选框，动画中间帧仅读取绘制层，不触发图片重新加载。
    val checks = animateFloatAsState(
        targetValue = if (state.mode == SelectionMode.MULTI_SELECT) 1f else 0f,
        animationSpec = tween(145),
        label = "galleryChecks",
    )
    val showChecks by remember { derivedStateOf { checks.value > 0f } }
    val entries = state.items
    LazyVerticalGrid(
        columns = GridCells.Fixed(preview ?: columns),
        state = grid,
        modifier = Modifier.fillMaxSize().galleryGestures(
            grid, vm,
            onColumnsPreview = { preview = it },
            onOpen = { openViewer(context, it) },
        ),
    ) {
        items(entries.size, key = { entries[it].uri }) { index ->
            val entry = entries[index]
            MediaCell(
                entry = entry,
                checks = if (showChecks) checks else null,
                selected = entry.uri in state.selected,
                modifier = Modifier.animateItem(
                    fadeInSpec = null,
                    fadeOutSpec = null,
                    placementSpec = tween(165),
                ),
            )
        }
    }
}

private fun openViewer(context: android.content.Context, entry: MediaSaver.MediaEntry) {
    val mime = entry.mimeType.ifBlank { if (entry.isVideo) "video/mp4" else "image/jpeg" }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(entry.uri, mime)
        clipData = android.content.ClipData.newRawUri("", entry.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        android.widget.Toast.makeText(context, I18n.t("未找到可以打开的系统图库应用"), android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun MediaCell(
    entry: MediaSaver.MediaEntry,
    checks: State<Float>?,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier.aspectRatio(1f)) {
        AsyncImage(
            model = entry.uri,
            contentDescription = entry.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (entry.isVideo && entry.durationMs > 0) {
            val seconds = entry.durationMs / 1000
            Text(
                String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (checks != null) {
            val circle = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(24.dp)
                .graphicsLayer {
                    alpha = checks.value
                    scaleX = 0.8f + 0.2f * alpha
                    scaleY = scaleX
                }
            if (selected) {
                Box(
                    modifier = circle.background(Color(0xFFFF4444), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = I18n.t("已选中"),
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else {
                Box(circle.shadow(2.dp, CircleShape).border(2.dp, Color.White, CircleShape))
            }
        }
    }
}
