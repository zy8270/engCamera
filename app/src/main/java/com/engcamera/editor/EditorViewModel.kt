package com.engcamera.editor

import com.engcamera.data.antiFakeScaleRange
import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.engcamera.EngCameraApp
import com.engcamera.data.DynamicValues
import com.engcamera.data.FieldType
import com.engcamera.data.NavigationQrStyle
import com.engcamera.data.PlaceHistoryEntry
import com.engcamera.data.WatermarkField
import com.engcamera.data.WatermarkState
import com.engcamera.util.PlaceSearch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class EditorViewModel(app: Application) : AndroidViewModel(app),
    com.engcamera.projectgroup.ProjectGroupHandler {

    private val container = (app as EngCameraApp).container
    private val repo = container.repository

    val state: StateFlow<WatermarkState> = repo.state

    /** 取景器截帧背景开关（默认开）：关=编辑器预览用几何图案背景 */
    val editorBackdrop: StateFlow<Boolean> = repo.editorBackdrop

    /** 自动定位文本（相机页共享同一个 LocationSource） */
    val locationText: StateFlow<String> = container.locationSource.text
    /** 自动天气文本（随定位联动获取） */
    val weatherText: StateFlow<String> = container.locationSource.weather
    /** 定位/天气是否正在刷新（v0.6.25）：编辑对话框据此显示转圈，用户才知道真的在请求 */
    val refreshingLocation: StateFlow<Boolean> = container.locationSource.refreshingLocation
    val refreshingWeather: StateFlow<Boolean> = container.locationSource.refreshingWeather

    /** 定位总开关关闭 / 定位权限缺失：位置字段编辑对话框据此换成提示文案 */
    val locationServiceDisabled: StateFlow<Boolean> = container.locationSource.serviceDisabled
    val locationPermissionDenied: StateFlow<Boolean> = container.locationSource.permissionDenied

    /**
     * 定位/天气失败诊断（v0.6.35，用户需求 2026-11-16）：错误码 + 超时原因，
     * 界面直接追加在「自动定位：…」「自动天气：…」后面（红字）。空串 = 无错误。
     */
    val locationError: StateFlow<String> = container.locationSource.locationError
    val weatherError: StateFlow<String> = container.locationSource.weatherError

    /** 手动刷新天气（编辑器"刷新天气"按钮用） */
    fun refreshWeather() = container.locationSource.refreshWeather()

    /**
     * 编辑器内的定位会话（v0.6.33）。
     *
     * 此前编辑器完全没有定位会话：相机页 `onDispose` 会 `stopEverything()` 把定位解绑，
     * 而 NavHost 切页是"新页先组合、旧页后 dispose"，所以进编辑器后 app 不再持有任何
     * 定位注册——用户实测 2026-11-16：编辑器里点刷新，系统定位图标闪一下就灭，
     * 而地图软件能长亮（它一直在跑持续会话）。
     *
     * 由 EditorScreen 的 DisposableEffect 驱动。
     */
    fun startLocationSession() =
        container.locationSource.start(com.engcamera.location.LocationSource.OWNER_EDITOR)

    fun stopLocationSession() =
        container.locationSource.stop(com.engcamera.location.LocationSource.OWNER_EDITOR)

    // ---------- 水印模板 ----------

    val orderedTemplates = repo.orderedTemplates

    fun reorderTemplates(ids: List<String>) = repo.reorderTemplates(ids)

    fun applyTemplate(id: String) = repo.applyTemplate(id)

    fun importTemplateText(text: String, fallbackName: String): String? =
        repo.importTemplateText(text, fallbackName)

    fun exportTemplateText(): Pair<String, String>? = repo.exportTemplateText()

    fun deleteUserTemplate(id: String) = repo.deleteUserTemplate(id)

    override fun resetProjects(ids: Set<String>) = repo.resetProjects(ids)

    /** 编辑器顶栏重置：仅回当前模板初始状态（清数据，不切模板）；工程组重置走 resetProjects */
    fun resetToTemplate() = repo.resetToTemplate()

    /** 模板选项：颜色类（写入 WatermarkStyle 对应键） */
    fun setTemplateColor(key: String, color: Long) = repo.update { s ->
        val st = when (key) {
            "photoFooterColor" -> s.style.copy(photoFooterColor = 0xFF000000L or (color and 0xFFFFFFL))
            "accentColor" -> s.style.copy(accentColor = color)
            "titleBgColor" -> s.style.copy(titleBgColor = color)
            "titleTextColor" -> s.style.copy(titleTextColor = color)
            "bodyBgColor" -> s.style.copy(bodyBgColor = color)
            "bodyTextColor" -> s.style.copy(bodyTextColor = color)
            "borderColor" -> s.style.copy(borderColor = color)
            "recDotColor" -> s.style.copy(recDotColor = color)
            "gradientColor" -> s.style.copy(gradientColor = color)
            "softShadowColor" -> s.style.copy(softShadowColor = color)
            else -> s.style
        }
        s.copy(style = st)
    }

    /** 模板选项：水印位置 9 宫格（写锚点；不再随重力重置） */
    fun setAnchor(ax: Float, ay: Float) = repo.update { it.copy(anchorX = ax, anchorY = ay, photoFooter = false) }

    fun setPhotoFooter() = repo.update { it.copy(photoFooter = true) }

    /** 编辑器相机预览（眼睛）下的水印拖动：编辑器画面即重力系，屏幕增量直接写锚点；
     *  拖动每帧只写内存，停手 400ms 后落盘一次（与相机页同款防抖） */
    private var anchorPersistJob: Job? = null

    fun onDragWatermark(dx: Float, dy: Float) {
        repo.update(persist = false) { st ->
            st.copy(
                anchorX = (st.anchorX + dx).coerceIn(0f, 1f),
                anchorY = (st.anchorY + dy).coerceIn(0f, 1f),
            )
        }
        anchorPersistJob?.cancel()
        anchorPersistJob = viewModelScope.launch {
            kotlinx.coroutines.delay(400)
            repo.persistStateToDisk()
        }
    }

    /** 模板选项：开关类（记录点/天气 emoji/位置经纬度等） */
    fun setTemplateSwitch(key: String, on: Boolean) = repo.update { s ->
        val st = when (key) {
            "recDot" -> s.style.copy(recDot = on)
            "weatherEmoji" -> s.style.copy(weatherEmoji = on)
            "showLatLng" -> s.style.copy(showLatLng = on)
            else -> s.style
        }
        s.copy(style = st)
    }

    /** 时间显示格式（v0.6.18，用户需求 2026-11-09）：仅"时间整串渲染"的模板生效 */
    fun setTimeFormat(pattern: String) = repo.update { s ->
        s.copy(style = s.style.copy(timeFormat = pattern.ifBlank { com.engcamera.util.TimeFormat.DEFAULT }))
    }

    // ---------- v0.6.16 防伪码 ----------

    fun setAntiFakeScale(scale: Float) {
        repo.update(persist = false) { it.copy(antiFakeScale = scale.coerceIn(antiFakeScaleRange)) }
        scheduleScalarPersist()
    }

    fun setAntiFake(on: Boolean) = repo.update { it.copy(antiFake = on) }

    /**
     * 右下角标记总开关（v0.6.57，用户需求 2026-12-05）：关掉后防伪码与品牌角标都不显示。
     * 字段列表里那一行左侧的开关绑它（行内不再直接绑 antiFake）。
     */
    fun setMarksEnabled(on: Boolean) = repo.update { it.copy(marksEnabled = on) }

    /** 手动防伪码（空=回到自动按画面内容计算）；只留字母数字、转大写、截 14 位 */
    fun setAntiFakeCode(code: String) = repo.update {
        it.copy(antiFakeCode = com.engcamera.util.AntiCounterfeit.sanitizeInput(code))
    }

    // ---------- v0.6.16 品牌 logo（4 款工程模板标题栏） ----------

    fun setLogoEnabled(on: Boolean) = repo.update { it.withLogoEnabled(on) }

    /**
     * 选图存盘并启用 logo。一次原子更新完成三件事：换文件、开开关、
     * 关记录点（用户需求「如果用户选择了 logo，模板的记录点就自动关闭」）。
     */
    fun setLogo(uri: android.net.Uri) {
        val ctx = getApplication<Application>()
        val old = repo.state.value.logoFile
        viewModelScope.launch {
            val name = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.engcamera.util.BrandLogo.save(ctx, uri)
            } ?: return@launch
            repo.update {
                it.withLogoEnabled(true, name)
            }
            if (old.isNotBlank() && old != name) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.engcamera.util.BrandLogo.deleteOld(ctx, name)
                }
            }
        }
    }

    /** 重置 logo：回默认 app 图标并关闭开关，支持记录点的模板同步恢复记录点 */
    fun resetLogo() = repo.update {
        it.withLogoEnabled(false, "")
    }

    /** 当前生效 logo 位图（UI 缩略图用） */
    fun logoBitmap(): android.graphics.Bitmap? =
        com.engcamera.util.BrandLogo.current(repo.state.value.logoFile)

    // ---------- v0.6.31 右下角品牌角标（Issue #5） ----------

    /** 品牌角标开关（默认开：内置默认文字角标） */
    fun setOnlineBadge(key: String) {
        if (key in com.engcamera.util.OnlineBadges.current.value) {
            repo.update { it.copy(brandBadgeFile = key, brandBadge = true) }
        }
    }

    fun setBrandBadge(on: Boolean) = repo.update { it.copy(brandBadge = on) }

    /**
     * 选图存盘并替换角标图片。与 [setLogo] 同款：一次原子更新完成换文件 + 开开关，
     * 随后清理旧文件。图片只能外部导入（用户需求：不能把别人的 logo 做进 app 里）。
     */
    fun setBrandBadgeImage(uri: android.net.Uri) {
        val ctx = getApplication<Application>()
        val old = repo.state.value.brandBadgeFile
        viewModelScope.launch {
            val name = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.engcamera.util.BrandBadgeImage.save(ctx, uri)
            } ?: return@launch
            repo.update { it.copy(brandBadgeFile = name, brandBadge = true) }
            if (old.isNotBlank() && old != name) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.engcamera.util.BrandBadgeImage.deleteOld(ctx, name)
                }
            }
        }
    }

    /** 重置角标图片：回内置默认文字角标（保留开关状态，与 logo 重置语义不同） */
    fun resetBrandBadgeImage() = repo.update { it.copy(brandBadgeFile = "") }

    /**
     * 导入图片角标的尺寸倍率（v0.6.40，用户需求 2026-11-22「开关下方要有一个拖动条」）。
     * 只影响图片角标；文字角标尺寸由版面固定，不跟这个值走。
     */
    fun setBrandBadgeScale(scale: Float) {
        repo.update(persist = false) {
            it.copy(brandBadgeScale = scale.coerceIn(0.4f, 2f))
        }
        scheduleScalarPersist()
    }

    /** 角标三行文字自定义（v0.6.31）：空串 = 该行回退默认文案 */
    fun setBrandBadgeLine1(text: String) = repo.update { it.copy(brandBadgeLine1 = text) }
    fun setBrandBadgeLine2(text: String) = repo.update { it.copy(brandBadgeLine2 = text) }
    fun setBrandBadgePill(text: String) = repo.update { it.copy(brandBadgePill = text) }

    /** 重置角标文字：三行一起回默认文案（用户需求「点击重置也」清空自定义文字） */
    fun resetBrandBadgeText() = repo.update {
        it.copy(brandBadgeLine1 = "", brandBadgeLine2 = "", brandBadgePill = "")
    }

    /** 当前生效的角标图片（UI 缩略图用；null = 内置默认文字角标） */
    fun brandBadgeBitmap(): android.graphics.Bitmap? =
        com.engcamera.util.BrandBadgeImage.current(repo.state.value.brandBadgeFile)

    /** 滑杆拖动落盘防抖：拖动每帧只写内存（update persist=false），停手 400ms 后一次性写盘（与锚点拖动同款） */
    private var scalarPersistJob: Job? = null

    /** 模板选项：数值类 */
    fun setTemplateScalar(key: String, value: Float) {
        repo.update(persist = false) { s ->
            val st = when (key) {
                "bgOpacity" -> s.style.copy(bgOpacity = value.toInt().coerceIn(0, 100))
                "cornerRatio" -> s.style.copy(cornerRatio = value)
                // 上限 1.0：渐变底栏拉满整张照片宽度（其他模板滑杆最大 0.9）
                "maxWidthRatio" -> s.style.copy(
                    maxWidthRatio = value.coerceIn(if (s.style.layout == "PATROL") 0.2f else 0.3f, 1f),
                )
                "recDotSize" -> s.style.copy(recDotSize = value)
                "recDotOffset" -> s.style.copy(recDotOffset = value)
                "recGlow" -> s.style.copy(recGlow = value)
                "borderWidth" -> s.style.copy(borderWidth = value)
                // 液态玻璃（AndroidLiquidGlassView 库参数）
                "glassCornerRadius" -> s.style.copy(glassCornerRadius = value.coerceIn(0f, 50f)) // 占短边百分比 0~50
                "glassRefractionHeight" -> s.style.copy(glassRefractionHeight = value.coerceIn(12f, 50f))
                "glassRefractionOffset" -> s.style.copy(glassRefractionOffset = value.coerceIn(20f, 120f))
                "glassTintAlpha" -> s.style.copy(glassTintAlpha = value.coerceIn(0f, 1f))
                "glassTintRed" -> s.style.copy(glassTintRed = value.coerceIn(0f, 1f))
                "glassTintGreen" -> s.style.copy(glassTintGreen = value.coerceIn(0f, 1f))
                "glassTintBlue" -> s.style.copy(glassTintBlue = value.coerceIn(0f, 1f))
                "glassDispersion" -> s.style.copy(glassDispersion = value.coerceIn(0f, 1f))
                "glassBlurRadius" -> s.style.copy(glassBlurRadius = value.coerceIn(0f, 50f))
                "textShadow" -> s.style.copy(textShadow = value.coerceIn(0f, 3f))
                // v171 阴影细分拉杆（液态玻璃）
                "shadowSpread" -> s.style.copy(shadowSpread = value.coerceIn(0f, 3f))
                "shadowAlpha" -> s.style.copy(shadowAlpha = value.coerceIn(0f, 1f))
                "shadowOffsetY" -> s.style.copy(shadowOffsetY = value.coerceIn(0f, 3f))
                // v249 今日·打卡/打卡1 椭圆放射阴影拉杆
                "softShadowW" -> s.style.copy(softShadowW = value.coerceIn(0.3f, 1.5f))
                "softShadowH" -> s.style.copy(softShadowH = value.coerceIn(0.3f, 1.5f))
                "softShadowAlpha" -> s.style.copy(softShadowAlpha = value.coerceIn(0f, 1f))
                "softShadowSpread" -> s.style.copy(softShadowSpread = value.coerceIn(0.2f, 0.9f))
                // v0.6.16 品牌 logo 容器大小（占水印块宽；渲染侧再钳 ≤0.5）
                "logoSize" -> s.style.copy(logoSize = value.coerceIn(0.08f, 0.5f))
                // v0.6.17 水印整体透明度（所有模板通用，10~100%）
                "watermarkScale" -> s.style.copy(watermarkScale = value.toInt().coerceIn(50, 150))
                "overallOpacity" -> s.style.copy(overallOpacity = value.toInt().coerceIn(10, 100))
                // v0.6.62 今日·打卡2 备注字号（占画面宽比例）
                "noteFontSize" -> s.style.copy(noteFontSize = value.coerceIn(0.02f, 0.08f))
                // v0.6.64 今日·打卡2 备注与下方三行的间距（占画面宽比例）
                "noteGap" -> s.style.copy(noteGap = value.coerceIn(0f, 0.2f))
                // v0.6.65 今日·打卡2 水印宽度 / 换行点（占画面宽比例）
                "wrapWidthRatio" -> s.style.copy(wrapWidthRatio = value.coerceIn(0.5f, 1f))
                else -> s.style
            }
            s.copy(style = st)
        }
        scalarPersistJob?.cancel()
        scalarPersistJob = viewModelScope.launch {
            kotlinx.coroutines.delay(400)
            repo.persistStateToDisk()
        }
    }

    /** 滑杆拖动落盘防抖（同 [setTemplateScalar] 尾部）：停手 400ms 后一次性写盘 */
    private fun scheduleScalarPersist() {
        scalarPersistJob?.cancel()
        scalarPersistJob = viewModelScope.launch {
            kotlinx.coroutines.delay(400)
            repo.persistStateToDisk()
        }
    }

    override fun onCleared() {
        // 防抖窗口内退出编辑器：把未落盘的滑杆值/锚点同步写掉（与 CameraViewModel 兜底同款）
        if (scalarPersistJob?.isActive == true || anchorPersistJob?.isActive == true) {
            scalarPersistJob?.cancel()
            anchorPersistJob?.cancel()
            kotlinx.coroutines.runBlocking { repo.persistStateToDisk() }
        }
        super.onCleared()
    }

    private val _dynamic = MutableStateFlow(DynamicValues())
    val dynamic: StateFlow<DynamicValues> = _dynamic.asStateFlow()

    /** 编辑器里的旋转角：预览固定角（重力跟随在编辑器中按 0 展示） */
    val rotationDeg: StateFlow<Float> = combine(state) { s ->
        if (s.first().followGravity) 0f else s.first().rotationDeg
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0f)

    init {
        viewModelScope.launch {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
            while (isActive) {
                // 时间每秒刷新，位置跟随 locationText 实时值（与相机页同一数据源）
                _dynamic.value = _dynamic.value.copy(
                    time = fmt.format(Date()),
                    location = locationText.value,
                    weather = weatherText.value,
                    addressParts = container.locationSource.addressParts.value,
                    navigationFix = container.locationSource.currentNavigationFix(),
                )
                delay(1000)
            }
        }
        viewModelScope.launch {
            weatherText.collect { w ->
                _dynamic.value = _dynamic.value.copy(weather = w)
            }
        }
        viewModelScope.launch {
            locationText.collect { text ->
                // 定位文字变化时立即更新 dynamic（不等下一秒 tick），预览实时同步。
                // 注意：不写字段值——字段只有用户在编辑对话框点"确定"才提交（取消不得产生"自定义"）
                _dynamic.value = _dynamic.value.copy(location = text)
            }
        }
        // 结构化地址（v0.6.21）：地址选项改动后预览要立即反映，不等下一秒 tick
        viewModelScope.launch {
            container.locationSource.addressParts.collect { p ->
                _dynamic.value = _dynamic.value.copy(addressParts = p)
            }
        }
    }

    /** 刷新定位：仅刷新定位数据源（自动值随流更新），不写入字段；提交由对话框"确定"负责 */
    fun refreshLocation() = container.locationSource.refreshNow()

    // ---------- 位置搜索 ----------

    val placeSearchHistory: StateFlow<List<PlaceHistoryEntry>> = repo.placeSearchHistory

    val placeCoordinates = container.locationSource.coordinates
    val placeAddress = container.locationSource.addressParts

    /** 定位关闭或失去权限时，不用上次会话的缓存坐标搜索附近。 */
    fun currentCoords(): Pair<Double, Double> {
        if (locationServiceDisabled.value || locationPermissionDenied.value) return 0.0 to 0.0
        val app = getApplication<Application>()
        fun granted(permission: String) =
            ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
        return if (granted(Manifest.permission.ACCESS_FINE_LOCATION) ||
            granted(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            placeCoordinates.value
        } else {
            0.0 to 0.0
        }
    }

    suspend fun searchPlace(
        query: String,
        localOnly: Boolean,
        onPartial: (List<PlaceSearch.Result>) -> Unit,
    ): List<PlaceSearch.Result> =
        PlaceSearch.search(
            query = query,
            near = currentCoords(),
            context = getApplication<Application>(),
            localOnly = localOnly,
            onPartial = onPartial,
        )

    suspend fun nearbyPlaces(): List<PlaceSearch.Result> =
        PlaceSearch.nearby(near = currentCoords())

    fun rememberPlaceSearch(result: PlaceSearch.Result) = repo.rememberPlaceSearch(
        PlaceHistoryEntry(result.text, result.parts.takeIf { it.hasStructured() || it.hasCoords() }),
    )

    fun removePlaceSearch(entry: PlaceHistoryEntry) = repo.removePlaceSearch(entry)

    fun setEnabled(id: String, enabled: Boolean) = repo.update { s ->
        s.copy(fields = s.fields.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun remove(id: String) = repo.update { s ->
        s.copy(fields = s.fields.filterNot { it.id == id && it.deletable && it.type != FieldType.NAV_QR })
    }

    fun updateNavigationQr(id: String, position: Int, style: NavigationQrStyle) = repo.update { s ->
        s.copy(fields = s.fields.map { field ->
            if (field.id == id && field.type == FieldType.NAV_QR) {
                field.copy(navPosition = position.coerceIn(0, 8), navStyle = style.normalized())
            } else field
        })
    }

    fun addField(type: FieldType, label: String, value: String) {
        val finalLabel = label.ifBlank { if (type == FieldType.NOTE) "备注" else "自定义" }
        repo.update { s ->
            s.copy(
                fields = s.fields + WatermarkField(
                    id = "c_${System.currentTimeMillis()}",
                    type = type,
                    label = finalLabel,
                    value = value,
                ),
            )
        }
        repo.rememberFieldValue(finalLabel, value)
    }

    // ---------- 图片水印（v0.6.63，用户需求 2026-12-08） ----------

    /**
     * 选图存盘并回填（对话框用）。IO 在后台协程，回调在主线程：
     * 返回 (文件名, 建议大小比例)——比例按「长边 < 短边 20% 放大、> 40% 缩小」自动归一。
     * 失败时回调空文件名（对话框据此收起加载态，不能让「正在读取图片…」卡住）。
     */
    fun saveImageForField(uri: android.net.Uri, onSaved: (String, Float) -> Unit) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val name = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.engcamera.util.WatermarkImageStore.save(ctx, uri)
            }
            if (name == null) {
                onSaved("", 0f)
                return@launch
            }
            // 取景器短边 = 屏幕宽（取景框 3:4 铺满屏宽）
            val dm = ctx.resources.displayMetrics
            val shortSide = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
            // ⚠ 必须用**原图**长边：落盘时降采样到 2048，用降采样尺寸会把小图也算成"超大"
            // 而强行夹到 40%（违背"其他情况不变"）
            val realLong = com.engcamera.util.WatermarkImageStore.originalLongEdgeOf(name)
                ?: com.engcamera.util.WatermarkImageStore.current(name)
                    ?.let { maxOf(it.width, it.height) }
                ?: shortSide
            onSaved(name, com.engcamera.watermark.ImageWatermark.autoSizeRatio(realLong, shortSide))
        }
    }

    /** 新增图片字段（字段追加在末尾；层级=只有排到最上才压核心水印，用户拍板） */
    fun addImageField(field: WatermarkField) {
        repo.update { s ->
            s.copy(fields = s.fields + field.copy(id = "c_${System.currentTimeMillis()}"))
        }
    }

    /** 保存图片字段的改动（编辑对话框「确定」） */
    fun updateImageField(field: WatermarkField) {
        repo.update { s ->
            s.copy(fields = s.fields.map { if (it.id == field.id) field else it })
        }
    }

    /**
     * 图片字段「重置」= 删掉图片、切回普通文字字段。
     *
     * v0.6.63 修订（用户需求 2026-12-09）：**恢复原文字内容**。普通文字字段「添加图片」
     * 就地转成图片时，原标签/内容一直缓存在字段上（图片形态下不渲染、列表里也不显示），
     * 所以这里把 type 改回 NOTE、清掉 imageFile 即可——标签与 value 本来就是原值，不动它们。
     *
     * 只有「本来就不是从文字字段转来的」图片（新建时直接选的图，label=「图片水印」、
     * value 为空）才把标签换成「备注」，避免列表里留一个叫「图片水印」的文字行。
     */
    fun resetImageFieldToText(field: WatermarkField) {
        repo.update { s ->
            s.copy(
                fields = s.fields.map {
                    if (it.id == field.id) {
                        it.copy(
                            type = FieldType.NOTE,
                            // 「图片水印」是新建图片字段的默认标签（不是用户写的文字）→ 换成「备注」；
                            // 其余标签都是用户原来那条文字字段的，原样保留
                            label = field.label.takeIf {
                                it.isNotBlank() && it != "图片水印"
                            } ?: "备注",
                            // value 完全不动：缓存的原文字在这里被恢复
                            imageFile = "",
                            imagePosition = com.engcamera.data.ImagePositionMode.BLOCK,
                            imageX = com.engcamera.watermark.ImageWatermark.DEFAULT_X,
                            imageY = com.engcamera.watermark.ImageWatermark.DEFAULT_Y,
                        )
                    } else {
                        it
                    }
                },
            )
        }
    }

    /**
     * 编辑字段内容（用户需求 2026-11-04：主动编辑即自动打开该字段开关）。
     * enable=true 时无条件打开；「重置」传 false 保持原开关状态（清空自动值不算主动编辑）。
     */
    fun updateField(
        id: String,
        label: String,
        value: String,
        isTitle: Boolean,
        enable: Boolean = true,
        // v0.6.59（用户需求 2026-12-06）：位置字段选中的搜索地点要跟着字段一起落盘，
        // 这样"改层级开关作用于选中地址"在下次打开对话框时依然成立
        pickedAddress: com.engcamera.data.AddressParts? = null,
        locationStyle: com.engcamera.data.WatermarkStyle? = null,
        customCoordinates: com.engcamera.data.WatermarkCoordinates? = null,
        continuousLocation: Boolean? = null,
        timeStep: com.engcamera.data.TimeStep? = null,
    ) {
        repo.update(continuousLocation = continuousLocation) { s ->
            s.copy(
                // 位置和显示设置一次提交。取消对话框时不改工程，确定时不覆盖其他样式。
                style = locationStyle?.let {
                    s.style.copy(addressHidden = it.addressHidden, addressOrder = it.addressOrder,
                        showLatLng = it.showLatLng, coordinateStyle = it.coordinateStyle)
                } ?: s.style,
                fields = s.fields.map {
                    if (it.id == id) {
                        it.copy(
                            label = label, value = value, isTitle = isTitle, timeStep = timeStep,
                            enabled = if (enable) true else it.enabled,
                            pickedAddress = pickedAddress,
                            customCoordinates = customCoordinates,
                        )
                    } else {
                        it
                    }
                },
            )
        }
        repo.rememberFieldValue(label, value)
    }

    /** 字段填写历史（按标签，新在后，最多 5 条），编辑对话框快速填充用 */
    val fieldHistory: StateFlow<Map<String, List<String>>> = repo.fieldHistory

    /**
     * 更新字段高亮（v0.6.66，用户需求 2026-12-11）。
     *
     * 立即落盘：面板里调完就能在预览/成片里看到，关掉面板不用再点「确定」。
     * 只改这几个高亮字段，标签/内容/开关原样保留。
     */
    fun setFieldHighlight(
        id: String,
        enabled: Boolean,
        preset: Int,
        scale: Float,
        glow: Float,
        color: Long,
        // 拉杆拖动中传 false（只更内存，面板里实时见效），松手/开关/换预设再落盘
        persist: Boolean = true,
    ) {
        repo.update(persist = persist) { s ->
            s.copy(
                fields = s.fields.map {
                    if (it.id == id) {
                        it.copy(
                            highlight = enabled,
                            highlightPreset = preset,
                            highlightScale = scale,
                            highlightGlow = glow,
                            highlightColor = color,
                        )
                    } else {
                        it
                    }
                },
            )
        }
    }

    /** 工程组 */
    override val projects: StateFlow<com.engcamera.data.ProjectGroups> = repo.projects

    override fun selectProject(id: String) = repo.selectProject(id)

    override fun reorderProjects(ids: List<String>) = repo.reorderProjects(ids)

    override fun createProject(name: String, nameEdited: Boolean) = repo.createProject(name, nameEdited)

    override fun deleteProjects(ids: Set<String>) = repo.deleteProjects(ids)

    override fun renameProject(id: String, name: String) = repo.renameProject(id, name)


    fun move(from: Int, to: Int) = repo.update { s ->
        if (from !in s.fields.indices || to !in s.fields.indices || from == to ||
            s.fields[from].type == FieldType.NAV_QR
        ) {
            s
        } else {
            val list = s.fields.toMutableList()
            val item = list.removeAt(from)
            list.add(to, item)
            s.copy(fields = list)
        }
    }

}

/** 经典工程蓝和今日·工程的记录点与 Logo 共用标题左侧位置。 */
internal fun WatermarkState.withLogoEnabled(on: Boolean, file: String = logoFile): WatermarkState =
    copy(
        logoEnabled = on,
        logoFile = file,
        style = when (style.layout) {
            "CLASSIC", "TODAY_CARD" -> style.copy(recDot = !on)
            else -> style
        },
    )
