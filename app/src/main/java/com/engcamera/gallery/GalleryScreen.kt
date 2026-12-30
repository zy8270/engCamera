package com.engcamera.gallery

import com.engcamera.ui.ScrollingTextField
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.engcamera.i18n.I18n
import com.engcamera.ui.theme.LocalAppDarkTheme
import com.engcamera.util.MediaSaver
import com.engcamera.util.MediaSaver.MediaEntry
import kotlinx.coroutines.*

@Composable
fun GalleryScreen(onBack: () -> Unit, onEdit: (List<Uri>, Boolean) -> Boolean) {
    val vm: GalleryViewModel = viewModel()
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var access by remember { mutableStateOf(galleryAccess(context)) }
    fun reload(force: Boolean = false) {
        access = galleryAccess(context)
        vm.refresh(access, force)
    }
    var showPermissionSettings by remember { mutableStateOf(false) }
    val read =
        rememberLauncherForActivityResult(RequestMultiplePermissions()) {
            val old = access
            reload(true)
            if (old == access && !access.full && !access.partial) showPermissionSettings = true
        }
    if (showPermissionSettings) {
        AlertDialog(
            onDismissRequest = { showPermissionSettings = false },
            title = { Text(I18n.t("管理权限")) },
            text = { Text(I18n.t("选择允许访问的照片和视频")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPermissionSettings = false
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            )
                        )
                    }
                ) {
                    Text(I18n.t("打开系统设置"))
                }
            },
            dismissButton = {
                TextButton({ showPermissionSettings = false }) { Text(I18n.t("取消")) }
            },
        )
    }
    DisposableEffect(owner, vm) {
        val handler = Handler(Looper.getMainLooper())
        val refresh = Runnable { reload() }
        val observer =
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    handler.removeCallbacks(refresh)
                    handler.postDelayed(refresh, 350)
                }
            }
        val lifecycle = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) reload()
        }
        owner.lifecycle.addObserver(lifecycle)
        val resolver = context.contentResolver
        listOf(false, true).forEach {
            runCatching {
                resolver.registerContentObserver(MediaSaver.mediaUri(it), true, observer)
            }
        }
        onDispose {
            owner.lifecycle.removeObserver(lifecycle)
            resolver.unregisterContentObserver(observer)
            handler.removeCallbacks(refresh)
        }
    }
    GalleryContent(vm, access, onBack, onEdit, onGrant = { read.launch(galleryPermissions()) })
}

internal enum class GalleryAction(val title: String, val icon: ImageVector) {
    SHARE("分享", Icons.Default.Share),
    MARK("加水印", Icons.Default.Edit),
    COLLAGE("拼图", Icons.Default.GridView),
    RENAME("重命名", Icons.Default.DriveFileRenameOutline),
    DELETE("删除", Icons.Default.DeleteOutline),
    MORE("更多", Icons.Default.MoreHoriz),
    EXPORT("按工程和日期导出", Icons.Default.DriveFolderUpload),
    DETAILS("文件信息", Icons.Default.Info),
    OPEN("在系统图库中打开", Icons.AutoMirrored.Filled.OpenInNew),
}

internal fun editError(items: List<MediaEntry>, collage: Boolean): String? =
    when {
        collage && items.any { it.isVideo } -> "拼图仅支持照片，请取消选择视频"
        collage && items.size > 50 -> "每次最多添加 50 张照片"
        !collage && items.size > 30 -> "每次最多添加 30 项"
        else -> null
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GalleryContent(
    vm: GalleryViewModel,
    access: GalleryAccess,
    onBack: () -> Unit,
    onEdit: (List<Uri>, Boolean) -> Boolean,
    onGrant: () -> Unit,
) {
    val state by vm.state.collectAsState()
    val page = state.album
    val context = LocalContext.current
    val cache = remember(context) { Thumbnails(context.applicationContext) }
    val grid = rememberLazyGridState()
    var gridBounds by remember { mutableStateOf(Rect.Zero) }
    var viewer by remember { mutableStateOf<Uri?>(null) }
    var projects by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<MediaEntry?>(null) }
    var more by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var renameItems by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingWrite by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingExport by remember { mutableStateOf<List<MediaEntry>>(emptyList()) }
    val dark = LocalAppDarkTheme.current || viewer != null
    DisposableEffect(context, dark) {
        val style = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        (context as? ComponentActivity)?.enableEdgeToEdge(
            statusBarStyle = style,
            navigationBarStyle = style,
        )
        onDispose {}
    }
    LaunchedEffect(state.toast) {
        state.toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.message(null)
        }
    }
    LaunchedEffect(page) {
        if (viewer != null && page.entry(viewer) == null) viewer = null
        if (details != null && page.entry(details?.uri) == null) details = null
        if (more.any { it.uri !in page.positions }) more = emptyList()
    }
    LaunchedEffect(page.filter) { if (page.cells > 0) grid.scrollToItem(0) }
    val mediaGrant = rememberLauncherForActivityResult(StartIntentSenderForResult()) {
        vm.resumeMediaWrite(it.resultCode == Activity.RESULT_OK)
    }
    val mediaLegacy = rememberLauncherForActivityResult(RequestPermission()) { vm.resumeMediaWrite(it) }
    LaunchedEffect(state.mediaWritePermission) {
        val request = state.mediaWritePermission ?: return@LaunchedEffect
        vm.permissionLaunched()
        try {
            if (request.sender != null)
                mediaGrant.launch(IntentSenderRequest.Builder(request.sender).build())
            else mediaLegacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } catch (_: Exception) {
            vm.resumeMediaWrite(false)
        }
    }
    val deleteLauncher =
        rememberLauncherForActivityResult(StartIntentSenderForResult()) {
            // 取消时保留当前筛选、大图和勾选结果。
            if (it.resultCode == Activity.RESULT_OK) {
                vm.clearSelection()
                viewer = null
                vm.refresh(galleryAccess(context), force = true)
            }
        }
    val writeLauncher =
        rememberLauncherForActivityResult(RequestPermission()) {
            if (it) vm.deleteDirect(pendingWrite)
            pendingWrite = emptyList()
        }
    val exportLauncher =
        rememberLauncherForActivityResult(OpenDocumentTree()) { tree ->
            if (tree != null) vm.export(tree, pendingExport)
            pendingExport = emptyList()
        }
    fun act(action: GalleryAction, items: List<MediaEntry>) {
        if (items.isEmpty()) return
        val uris = items.map { it.uri }
        try {
            when (action) {
                GalleryAction.RENAME -> renameItems = items
                GalleryAction.MORE -> more = items
                GalleryAction.DETAILS -> details = items.single()
                GalleryAction.OPEN -> openSystem(context, items.single())
                GalleryAction.SHARE ->
                    context.startActivity(Intent.createChooser(shareIntent(items), I18n.t("分享")))
                GalleryAction.EXPORT -> {
                    pendingExport = items
                    exportLauncher.launch(null)
                }
                GalleryAction.MARK,
                GalleryAction.COLLAGE -> {
                    val collage = action == GalleryAction.COLLAGE
                    val invalid = editError(items, collage)
                    if (invalid != null) vm.message(I18n.t(invalid))
                    else if (!onEdit(uris, collage)) vm.message(I18n.t("请先完成相机页正在进行的操作"))
                }
                GalleryAction.DELETE -> {
                    if (Build.VERSION.SDK_INT >= 30) {
                        if (uris.size > 2000) return vm.message(I18n.t("请分批删除，每次最多 2000 项"))
                        val request = MediaStore.createDeleteRequest(context.contentResolver, uris)
                        deleteLauncher.launch(
                            IntentSenderRequest.Builder(request.intentSender).build()
                        )
                    } else confirmDelete = uris
                }
            }
        } catch (_: Exception) {
            vm.message(
                I18n.t(
                    when (action) {
                        GalleryAction.OPEN -> "未找到可以打开的系统图库应用"
                        GalleryAction.SHARE -> "无法分享，请减少所选项目后重试"
                        else -> "无法完成操作，请检查访问权限"
                    }
                )
            )
        }
    }
    val back: () -> Unit = { if (state.selecting) vm.clearSelection() else onBack() }
    BackHandler(enabled = state.selecting) { vm.clearSelection() }
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(back) {
                        Icon(
                            if (state.selecting) Icons.Default.Close
                            else Icons.AutoMirrored.Filled.ArrowBack,
                            I18n.t(if (state.selecting) "取消多选" else "返回"),
                        )
                    }
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (state.selecting)
                                I18n.t("已选 {n} 项").replace("{n}", state.selected.size.toString())
                            else I18n.t("相册"),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!state.selecting && page.total > 0)
                            Text(
                                page.items.size.toString(),
                                Modifier.padding(start = 8.dp)
                                    .background(
                                        MaterialTheme.colorScheme.surfaceContainerHigh,
                                        CircleShape,
                                    )
                                    .padding(horizontal = 9.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                    }
                    if (page.items.isNotEmpty()) {
                        val all = state.selected.size == page.items.size
                        TextButton({
                            if (state.selecting) vm.toggleGroup(page.items) else vm.beginSelection()
                        }) {
                            Text(
                                I18n.t(if (!state.selecting) "选择" else if (all) "取消全选" else "全选"),
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (!access.full && (page.total > 0 || access.granted)) {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 3.dp)
                            .background(
                                MaterialTheme.colorScheme.secondaryContainer,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable(onClick = onGrant)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Lock, null, Modifier.size(15.dp))
                        Text(
                            I18n.t("仅显示可访问的媒体"),
                            Modifier.weight(1f).padding(start = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            I18n.t("管理权限"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (page.total > 0 || page.filter != Filters()) {
                    FilterRow(page, !state.selecting, { vm.showFilter(it) }, { projects = true })
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .48f)
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    when {
                        state.loading -> CircularProgressIndicator()
                        page.items.isNotEmpty() ->
                            GalleryGrid(
                                vm,
                                state,
                                grid,
                                cache,
                                { gridBounds = it },
                                { viewer = it.uri },
                            )
                        else -> {
                            val needRead = !access.full && page.total == 0
                            Column(
                                Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    if (needRead) Icons.Default.PhotoLibrary
                                    else Icons.Default.ImageSearch,
                                    null,
                                    Modifier.size(50.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    I18n.t(
                                        when {
                                            state.error -> "相册读取失败"
                                            needRead -> "选择允许访问的照片和视频"
                                            page.total != 0 -> "没有符合筛选条件的媒体"
                                            else -> "相册里还没有照片"
                                        }
                                    ),
                                    Modifier.padding(vertical = 16.dp),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                when {
                                    needRead -> {
                                        Button(onGrant) { Text(I18n.t("授予权限")) }
                                        TextButton({
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.parse("package:${context.packageName}"),
                                                )
                                            )
                                        }) {
                                            Text(I18n.t("打开系统设置"))
                                        }
                                    }
                                    state.error ->
                                        Button({ vm.refresh(access, true) }) { Text(I18n.t("重试")) }
                                    page.total != 0 ->
                                        Button({ vm.showFilter(Filters()) }) {
                                            Text(I18n.t("清除筛选"))
                                        }
                                    else -> Button(onBack) { Text(I18n.t("去拍照")) }
                                }
                            }
                        }
                    }
                    if (state.selecting)
                        GalleryActions(
                            Modifier.align(Alignment.BottomCenter),
                            state.selected.isNotEmpty(),
                        ) {
                            act(it, state.selection())
                        }
                }
            }
            val open = page.entry(viewer)
            if (open != null)
                GalleryViewer(
                    page,
                    open,
                    grid,
                    gridBounds,
                    cache,
                    onPage = { viewer = it.uri },
                    onDismiss = { viewer = null },
                    onAction = { a, item -> act(a, listOf(item)) },
                )
        }
    }
    if (projects)
        ProjectPicker(page, { projects = false }) {
            projects = false
            vm.showFilter(page.filter.copy(project = it))
        }
    if (more.isNotEmpty())
        ModalBottomSheet(onDismissRequest = { more = emptyList() }) {
            val actions =
                if (more.size == 1)
                    listOf(GalleryAction.DETAILS, GalleryAction.OPEN, GalleryAction.EXPORT)
                else listOf(GalleryAction.EXPORT)
            for (action in actions) ListItem(
                headlineContent = { Text(I18n.t(action.title)) },
                leadingContent = { Icon(action.icon, null) },
                modifier =
                    Modifier.clickable {
                        val picked = more
                        more = emptyList()
                        act(action, picked)
                    },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            Spacer(Modifier.height(12.dp))
        }
    details?.let { item ->
        val fields by
            produceState<List<Pair<String, String>>?>(null, item) {
                value = withContext(Dispatchers.IO) { readDetails(context, item) }
            }
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text(I18n.t("文件信息")) },
            text = {
                if (fields == null) CircularProgressIndicator()
                else
                    SelectionContainer {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            fields?.forEach { (key, value) ->
                                Column {
                                    Text(
                                        I18n.t(key),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(value, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
            },
            confirmButton = { TextButton({ details = null }) { Text(I18n.t("完成")) } },
        )
    }
    if (renameItems.isNotEmpty())
        RenameDialog(renameItems, { renameItems = emptyList() }) { files, options ->
            vm.rename(files, options, renameItems.size)
            renameItems = emptyList()
        }
    if (confirmDelete.isNotEmpty())
        AlertDialog(
            onDismissRequest = { confirmDelete = emptyList() },
            title = { Text(I18n.t("删除这 {n} 项？").replace("{n}", confirmDelete.size.toString())) },
            text = { Text(I18n.t("将从设备删除所选文件，此操作无法撤销。")) },
            confirmButton = {
                TextButton({
                    val items = confirmDelete
                    confirmDelete = emptyList()
                    if (
                        Build.VERSION.SDK_INT < 29 &&
                            context.checkSelfPermission(
                                Manifest.permission.WRITE_EXTERNAL_STORAGE
                            ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        pendingWrite = items
                        writeLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    } else vm.deleteDirect(items)
                }) {
                    Text(I18n.t("删除"), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmDelete = emptyList() }) { Text(I18n.t("取消")) } },
        )
    state.copying?.let { (done, total) ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(I18n.t("正在导出") + "  $done / $total") },
            text = {
                LinearProgressIndicator(
                    progress = { done.toFloat() / total },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = { TextButton(vm::cancelExport) { Text(I18n.t("停止导出")) } },
        )
    }
}

@Composable
private fun FilterRow(
    page: Album,
    enabled: Boolean,
    onFilter: (Filters) -> Unit,
    projects: () -> Unit,
) {
    val filter = page.filter
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 360.dp
        Row(
            Modifier.fillMaxWidth()
                .padding(
                    start = if (compact) 6.dp else 12.dp,
                    end = if (compact) 6.dp else 10.dp,
                    bottom = 9.dp,
                    top = 1.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (type in MediaFilter.entries) {
                    val active = type == filter.kind
                    Box(
                        Modifier.clip(CircleShape)
                            .background(if (active) colors.primary else Color.Transparent)
                            .clickable(enabled = enabled, role = Role.Tab) {
                                onFilter(filter.copy(kind = type))
                            }
                            .heightIn(min = 35.dp)
                            .padding(horizontal = if (compact) 5.dp else 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            I18n.t(type.label),
                            style = MaterialTheme.typography.labelLarge,
                            fontSize = 13.sp,
                            color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                        )
                    }
                }
            }
            val label =
                page.projects.firstOrNull { it.key == filter.project }?.label
                    ?: filter.project
                    ?: I18n.t("工程组")
            val active = filter.project != null
            Row(
                Modifier.widthIn(max = if (compact) 88.dp else 112.dp)
                    .clip(CircleShape)
                    .background(
                        if (active) colors.primaryContainer else colors.surfaceContainerHigh
                    )
                    .clickable(enabled = enabled, role = Role.Button, onClick = projects)
                    .padding(start = 10.dp, end = 6.dp)
                    .heightIn(min = 35.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp,
                    color = if (active) colors.primary else colors.onSurface,
                )
                Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(17.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProjectPicker(page: Album, close: () -> Unit, choose: (String?) -> Unit) {
    var search by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = close) {
        Text(
            I18n.t("工程组"),
            Modifier.padding(horizontal = 20.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            I18n.t("按保存时的工程名称归类"),
            Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (page.projects.size > 6)
            ScrollingTextField(
                search,
                { search = it },
                singleLine = true,
                placeholder = { Text(I18n.t("搜索工程")) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
            )
        val options = page.projects.filter { it.label.contains(search.trim(), ignoreCase = true) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).navigationBarsPadding()) {
            item {
                ProjectRow(I18n.t("全部工程"), page.total, page.filter.project == null) { choose(null) }
            }
            items(options, key = { it.key }) { p ->
                ProjectRow(p.label, p.count, page.filter.project == p.key) { choose(p.key) }
            }
            if (options.isEmpty()) item { Text(I18n.t("未找到工程照片"), Modifier.padding(20.dp)) }
        }
    }
}

@Composable
private fun ProjectRow(name: String, count: Int, active: Boolean, choose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = choose)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color =
                if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (active)
            Icon(
                Icons.Default.Check,
                null,
                Modifier.padding(start = 10.dp).size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
    }
}

@Composable
internal fun GalleryActions(
    modifier: Modifier,
    enabled: Boolean,
    dark: Boolean = false,
    action: (GalleryAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.then(modifier).fillMaxWidth(),
        color = if (dark) Color(0xDC101418) else colors.surfaceContainerLow,
        shadowElevation = if (dark) 0.dp else 5.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            for (item in
                listOf(
                    GalleryAction.SHARE,
                    GalleryAction.MARK,
                    GalleryAction.COLLAGE,
                    GalleryAction.RENAME,
                    GalleryAction.DELETE,
                    GalleryAction.MORE,
                )) {
                val tint =
                    when {
                        !enabled -> colors.onSurface.copy(alpha = .36f)
                        item == GalleryAction.DELETE ->
                            if (dark) Color(0xffff9993) else colors.error
                        dark -> Color.White
                        else -> colors.onSurface
                    }
                Column(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = enabled, role = Role.Button) { action(item) }
                        .padding(vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(item.icon, null, Modifier.size(22.dp), tint = tint)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        I18n.t(item.title),
                        color = tint,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
