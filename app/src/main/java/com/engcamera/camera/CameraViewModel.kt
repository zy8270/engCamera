package com.engcamera.camera

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaActionSound
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import android.os.SystemClock
import android.util.Log
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.engcamera.EngCameraApp
import com.engcamera.data.DynamicValues
import com.engcamera.data.FieldType
import com.engcamera.data.navigationStamp
import com.engcamera.data.hasVisibleFields
import com.engcamera.data.FrameRatio
import com.engcamera.data.ThemeMode
import com.engcamera.data.WatermarkState
import com.engcamera.scan.BarcodeAnalyzer
import com.engcamera.plugin.QrPluginManager
import com.engcamera.plugin.QrStatus
import kotlinx.coroutines.flow.distinctUntilChanged
import com.engcamera.sensor.GravitySensor
import com.engcamera.util.MediaSaver
import com.engcamera.util.AntiCounterfeit
import com.engcamera.watermark.NavigationQrRenderer
import com.engcamera.watermark.TemplateFonts
import com.engcamera.util.VideoWatermarker
import com.engcamera.watermark.CollageRenderer
import com.engcamera.watermark.WatermarkRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import com.engcamera.i18n.I18n

data class CameraUiState(
    /** 0 关 / 1 开 / 2 自动 */
    val flashIndex: Int = 0,
    val frontCamera: Boolean = false,
    val videoMode: Boolean = false,
    val frameRatio: FrameRatio = FrameRatio.STANDARD,
    val recording: Boolean = false,
    val recordingSeconds: Int = 0,
    /**
     * 录像屏保（v0.6.39，用户需求 2026-11-22）：录像满 1 分钟无触摸后整屏变黑，
     * 只留一行「红录像机 录像中：hh:mm:ss」，任意触摸退出。
     */
    val screenSaver: Boolean = false,
    val bubble: String? = null,
    val capturing: Boolean = false,
    val toast: String? = null,
    /** 拍照成功计数：预览层据此触发一次快门闪黑反馈（文件已写入临时文件时递增） */
    val shutterTick: Int = 0,
    val lensLabels: List<String> = emptyList(),
    val lensIndex: Int = 0,
    val latestMedia: MediaSaver.MediaEntry? = null,
    /** 相机 UI 控件旋转角（重力 90° 量化）：0 / 90 / -90 / 180 */
    val uiRotation: Int = 0,
    /** 可选画质列表与当前选中 */
    val videoQualities: List<CameraEngine.VideoQuality> = emptyList(),
    val videoQualityIndex: Int = 0,
    /** 可选照片画质与当前选中（拍照模式显示） */
    val photoQualities: List<CameraEngine.PhotoQuality> = emptyList(),
    val photoQualityIndex: Int = 0,
    /** 画质选择菜单展开 */
    val showQualityMenu: Boolean = false,
    /** 电子变焦倍数（zoomState 回流）与当前镜头支持范围 */
    val zoomRatio: Float = 1f,
    val zoomMin: Float = 1f,
    val zoomMax: Float = 8f,
    /** 添加水印模式（给相册已有图片加水印）：待处理队列（uri + 宽高比）与当前索引 */
    val annotating: Boolean = false,
    val annotateQueue: List<AnnotateItem> = emptyList(),
    val annotateIndex: Int = 0,
    /** 正在烧录保存当前图片（防重复点击快门） */
    val annotateWorking: Boolean = false,
    /** 视频合成进度 0f..1f（v0.6.49：视频转码慢，需要圆环进度；照片走原图即时保存不显示） */
    val annotateProgress: Float = 0f,
    // ---------- 拍照后确认（v193，用户拍板 2026-10-16） ----------
    /** 确认预览态：照片拍完先进预览框（绿描边+标注工具），手动点保存才落盘 */
    val confirming: Boolean = false,
    val confirmBitmap: Bitmap? = null,
    val annotations: List<PhotoAnnotation> = emptyList(),
    /** 0=箭头 1=矩形 2=笔刷 3=文字 */
    val annotationTool: Int = 0,
    val annotationColor: Long = 0xFFFF5252L, // 默认红
    /** 文字标注元素（归一化中心坐标 + 缩放/旋转，v195） */
    val textItems: List<TextItem> = emptyList(),
    /** 当前选中的文字元素（点按/拖动即选中；改颜色立即作用其上，v200） */
    val selectedTextId: Long? = null,
    /** 确认态冻结的水印状态与时间（按下快门定格，预览与保存共用；水印位置不再变） */
    val confirmWatermark: WatermarkState? = null,
    val confirmDynamic: DynamicValues? = null,
    /** 快门时刻的重力角（确认态水印锚点锁定用，转动手机不再变） */
    val confirmRoll: Int = 0,
    /** 快门时刻的屏幕系→成片系换算角（确认态水印块旋转补偿=与烧录同构，v210） */
    val confirmFrameRotation: Int = 0,
    /** 确认标注期间进过水印编辑器（v0.6.15 用户需求 2026-11-03）：返回后预览与
     *  保存经 mergeEditedWatermark 合并编辑结果（内容/样式/模板跟仓库走） */
    val confirmEditWatermark: Boolean = false,
    // ---------- 拼图模式（v0.6.19，用户需求 2026-11-09） ----------
    /** 拼图模式开启（入口进入；退出清空连拍缓存） */
    val collageMode: Boolean = false,
    /** 已连拍照片（按用户排序；内存态，进程重启即丢） */
    val collageItems: List<com.engcamera.data.CollageItem> = emptyList(),
    /** 连拍预览覆盖层展开（展开期间暂停相机） */
    val collagePreviewOpen: Boolean = false,
    /** 正在拍/处理当前这张（防重复点击快门） */
    val collageCapturing: Boolean = false,
    /** 正在合成保存拼图 */
    val collageSaving: Boolean = false,
    /** 合成进度文字（"正在处理 3/4"），null=无 */
    val collageProgress: String? = null,
    /** 合成进度 0f..1f（进度弹窗的圆环与百分比） */
    val collageProgressFraction: Float = 0f,
) {
    val canChangeFrameRatio: Boolean
        get() = !recording && !capturing && !confirming && !annotating &&
            !collageCapturing && !collageSaving && !collagePreviewOpen

    /** 添加水印模式的一个待处理项（照片或视频） */
    data class AnnotateItem(
        val uri: android.net.Uri,
        val aspect: Float,
        /** 是否视频（v0.6.49）：视频走 VideoWatermarker 转码烧录，不支持标注 */
        val isVideo: Boolean = false,
        /** 视频时长（毫秒），照片为 0 */
        val durationMs: Long = 0L,
        /** 相册照片可读的 EXIF 坐标。绝不把编辑手机当前的位置当作原照片的位置。 */
        val navigationFix: Pair<Double, Double>? = null,
    )

    /** 文字标注元素 */
    data class TextItem(
        val id: Long,
        val text: String,
        val x: Float, // 归一化（照片显示区）
        val y: Float,
        val scale: Float = 1f,
        val rotation: Float = 0f,
        val color: Long,
        /** 文字背景模板 id（v0.6.43，见 TextTemplate）；默认 none=旧行为 */
        val templateId: String = "none",
        /** 模板背景/描边颜色（ARGB） */
        val bgColor: Long = 0xF2FFFFFFL,
        /** 标记点颜色（v0.6.44，只有 DOT_TAG 用） */
        val markerColor: Long = 0xFFFFC107L,
    )

    /** 一笔标注：点位归一化（0..1，相对照片显示区），保存时按全分辨率缩放绘制；
     * strokeScale=落笔时的预览缩放倍数——放大时画的笔画更细（精细标注），
     * 显示与烧录都按它除宽，笔画粗细定格在落笔瞬间（v204） */
    data class PhotoAnnotation(
        val tool: Int,
        val color: Long,
        val points: List<androidx.compose.ui.geometry.Offset>,
        val strokeScale: Float = 1f,
    )
}

class CameraViewModel(app: Application) : AndroidViewModel(app),
    com.engcamera.projectgroup.ProjectGroupHandler {

    private val container = (app as EngCameraApp).container
    private val context = app

    /** 每日检查 GitHub Release 的结果（非空 = 有新版本，设置页展示更新提示 + 红点） */
    private val _updateInfo = MutableStateFlow<com.engcamera.update.UpdateInfo?>(null)
    val updateInfo: StateFlow<com.engcamera.update.UpdateInfo?> = _updateInfo.asStateFlow()

    val watermark: StateFlow<WatermarkState> = container.repository.state

    private val _dynamic = MutableStateFlow(DynamicValues())
    val dynamic: StateFlow<DynamicValues> = _dynamic.asStateFlow()

    val gravitySensor = GravitySensor(app)
    val locationSource = container.locationSource

    /** 定位总开关关闭 / 定位权限缺失：相机页据此显示可点击跳系统设置的提示条 */
    val locationServiceDisabled: StateFlow<Boolean> = locationSource.serviceDisabled
    val locationPermissionDenied: StateFlow<Boolean> = locationSource.permissionDenied

    /** 用户关掉定位提示条：状态在 LocationSource 里，必须走它才不会下一轮巡检又亮 */
    fun dismissLocationHint() = locationSource.dismissLocationHint()

    /**
     * 确认/标注页左下角「编辑水印」按钮的引导气泡（v0.6.56，用户需求 2026-12-05）：
     * 默认显示 3 秒后自动消失；用户点「不再提示」后永久不弹（DataStore 持久化）。
     */
    val editHintDismissed: StateFlow<Boolean> = container.repository.editHintDismissed

    fun dismissEditHintForever() = container.repository.dismissEditHint()

    /**
     * 图片水印右下角「旋转缩放」拉杆的引导气泡（v0.6.62，用户需求 2026-12-09）：
     * 每次启动只显示 3 秒，点「不再提示」后永久不弹（DataStore 持久化）。
     */
    val imageHandleHintDismissed: StateFlow<Boolean> = container.repository.imageHandleHintDismissed

    fun dismissImageHandleHintForever() = container.repository.dismissImageHandleHint()

    private val quantizedRoll = MutableStateFlow(0)

    /**
     * 连续滚转角（v0.6.48，用户需求 2026-11-27）：水平仪用，与量化角同符号。
     * 水平仪关闭时不挂传感器回调（见 setLevelGauge），这里保留最后值无妨。
     */
    private val _levelRoll = MutableStateFlow(0f)
    val levelRoll: StateFlow<Float> = _levelRoll.asStateFlow()

    /**
     * 实际生效的水印状态（预览与成片共用）：
     * 重力跟随开启时旋转角取量化重力角。锚点为重力参照系（「下方」=物理重力方向）：
     * 预览层负责转到屏幕系显示，成片显示系=重力系直接落位——九宫格选「下方」，
     * 竖屏横屏倒置都稳定烧在成片的物理下方（用户拍板 2026-10-16）。
     */
    val effectiveWatermark: StateFlow<WatermarkState> =
        combine(watermark, quantizedRoll) { w, roll ->
            if (w.followGravity) w.copy(rotationDeg = roll.toFloat()) else w
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), watermark.value)

    private val _ui = MutableStateFlow(CameraUiState())
    val ui: StateFlow<CameraUiState> = _ui.asStateFlow()

    /** 设置页「画质设置」用：只暴露画质列表与选中项。整份 ui 每秒随录像计时变化，
     *  直接收集会让设置抽屉整页重组（v0.6.18）。 */
    data class QualityUi(
        val photoQualities: List<CameraEngine.PhotoQuality> = emptyList(),
        val photoQualityIndex: Int = 0,
        val videoQualities: List<CameraEngine.VideoQuality> = emptyList(),
        val videoQualityIndex: Int = 0,
    )

    private val _qualityUi = MutableStateFlow(QualityUi())
    val qualityUi: StateFlow<QualityUi> = _qualityUi.asStateFlow()

    private val _mediaVersion = MutableStateFlow(0)
    val mediaVersion: StateFlow<Int> = _mediaVersion.asStateFlow()

    var engine: CameraEngine? = null
    var rebind: (() -> Unit)? = null

    /** 带强制重绑的恢复通道（bindKey 未变时普通 rebind 会被去重跳过，标注态返回拍摄用） */
    var rebindForce: (() -> Unit)? = null

    /**
     * 相机临时挂起（拍照确认标注 / 添加水印模式，用户需求 2026-10-17）：这两种
     * 界面都不需要相机，挂着既耗电又让「常亮」闪光灯一直亮——unbindAll 后用例
     * 全部解绑、相机设备关闭，torch 随之熄灭（本页此刻是唯一绑定方，无跨页互抢，
     * 安全）。挂起标志必须让 bind 路径拒绑：从编辑器返回时 annotating 仍为 true，
     * 新引擎 init 回调/生命周期恢复若照常重绑会把相机重新打开。
     */
    var cameraPaused = false
        private set

    fun pauseCameraForAnnotation() {
        cameraPaused = true
        // 记住挂起前的倍率（v0.6.50）：unbind→rebind 是新相机会话，倍率必然回 1.0×。
        // 确认标注/添加水印/拼图预览只是"临时不用相机"，回来必须还是原来那一档。
        zoomBeforePause = _ui.value.zoomRatio
        engine?.unbind()
    }

    /** 返回拍摄（保存/丢弃/退出标注模式）：清挂起并强制重绑，onEngineBound 的
     *  setFlashMode 会按 flashIndex 重新点亮常亮闪光灯 */
    fun resumeCameraForShooting() {
        cameraPaused = false
        // 恢复挂起前的倍率（v0.6.50）：走与"进页恢复"同一条 pending 通道，
        // 等 zoomState 真回流后再下发（此时范围还是初始 1×，直接设会被夹掉）
        zoomBeforePause?.let {
            pendingZoomTarget = it
            pendingStartupZoom = true
        }
        zoomBeforePause = null
        rebindForce?.invoke()
    }

    /** 临时挂起相机前的倍率（确认标注/添加水印/拼图预览进出用） */
    private var zoomBeforePause: Float? = null

    internal val qrPlugin = QrPluginManager(context, viewModelScope, ::onBarcode)
    private var analysisBound = false
    fun barcodeAnalyzer(): BarcodeAnalyzer? = qrPlugin.analyzer.takeIf { analysisBound && !ui.value.videoMode }

    init {
        // 下载每次刷新都不应重绑相机。录像、拍照和标注期间暂缓调整 CameraX 用例。
        viewModelScope.launch {
            combine(qrPlugin.state, ui) { plugin, camera ->
                val wanted = plugin.status == QrStatus.INSTALLED && plugin.enabled &&
                    !plugin.connectionFailed && !camera.videoMode
                wanted to camera.canChangeFrameRatio
            }.distinctUntilChanged().collect { (wanted, safe) ->
                if (!wanted) clearBarcode()
                if (safe && analysisBound != wanted) {
                    analysisBound = wanted
                    rebind?.invoke()
                }
            }
        }
    }

    private var activeRecording: Recording? = null

    /** 确认态持有的临时照片文件与其成片换算角（保存/丢弃时消费） */
    private var confirmTempFile: File? = null
    private var confirmFrameRotation: Int = 0
    private var textIdGen = 0L
    private var pendingVideoFile: File? = null
    private var timerJob: Job? = null
    private var zoomCollectJobs: List<Job> = emptyList()

    // ---------- 录像屏保（v0.6.39，用户需求 2026-11-22） ----------
    /** 最近一次用户触摸时刻（elapsedRealtime），屏保空闲计时基准 */
    private var lastInteractionAt = SystemClock.elapsedRealtime()
    private var screenSaverJob: Job? = null

    /**
     * 记录一次用户触摸：既用于屏保计时重置，也用于把屏保收起（任意触摸即唤醒）。
     * UI 层在相机页根节点统一调用，避免每个控件各接一遍。
     */
    fun notifyUserInteraction() {
        lastInteractionAt = SystemClock.elapsedRealtime()
        if (_ui.value.screenSaver) _ui.update { it.copy(screenSaver = false) }
    }

    /**
     * 录像屏保巡检：录像中每 0.5s 查一次空闲时长，超过 [SCREEN_SAVER_IDLE_MS]
     * 就把整屏压黑（防烧屏 + 省电）。只在录像期间跑，非录像态不进入屏保。
     */
    private fun startScreenSaverWatch() {
        screenSaverJob?.cancel()
        screenSaverJob = viewModelScope.launch {
            while (isActive) {
                delay(500)
                val st = _ui.value
                if (!st.recording) break
                val idle = SystemClock.elapsedRealtime() - lastInteractionAt
                val want = idle >= SCREEN_SAVER_IDLE_MS
                if (want != st.screenSaver) _ui.update { it.copy(screenSaver = want) }
            }
        }
    }

    private fun stopScreenSaverWatch() {
        screenSaverJob?.cancel()
        screenSaverJob = null
        if (_ui.value.screenSaver) _ui.update { it.copy(screenSaver = false) }
    }

    /**
     * 录像开始瞬间的水印快照 + 成片坐标系换算角 + 开始时刻 + 重力时间线（合成时使用，
     * 所见即所得）：startEpochMs 用于水印时间随录像实际时间流动（帧时间戳换算回墙钟）；
     * rollTimeline 记录录像期间的重力方向变化（epochMs → 量化 roll），烧录时按
     * 「当时 roll − 开录 roll」把锚点/文字角度旋回视频系——视频帧方向固定为开录时刻，
     * 预览水印随重力动，成片同步跟随（用户拍板 2026-10-16）
     */
    private class VideoSnapshot(
        val state: WatermarkState,
        val dynamic: DynamicValues,
        val frameRotation: Int,
        val startEpochMs: Long,
        val rollTimeline: List<Pair<Long, Int>>,
    )

    private var videoWatermarkSnapshot: VideoSnapshot? = null
    private var rollTimelineJob: Job? = null

    var frameRatioReady = false
        private set

    init {
        // 与相机初始化并行。两者都就绪后才首次绑定，避免首张拍成默认比例。
        viewModelScope.launch {
            val ratio = container.repository.readFrameRatio()
            frameRatioReady = true
            _ui.update { it.copy(frameRatio = ratio) }
            engine?.frameRatio = ratio
            rebind?.invoke()
        }
        // 启动时每天核对一次 GitHub Release 最新版本（用户需求 2026-10-22）：
        // 当天已查过直接用 DataStore 缓存，联网失败下次启动重试
        viewModelScope.launch {
            val current = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull() ?: ""
            _updateInfo.value = com.engcamera.update.UpdateChecker.checkIfNeeded(context, current)
        }
        // 动态时间/位置每秒刷新（位置用于【位置】标签值为空时的拍照瞬间自动填充）
        viewModelScope.launch {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
            while (isActive) {
                _dynamic.value = _dynamic.value.copy(
                    time = fmt.format(Date()),
                    location = locationSource.text.value,
                    weather = locationSource.weather.value,
                    addressParts = locationSource.addressParts.value,
                    navigationFix = locationSource.currentNavigationFix(),
                )
                delay(1000)
            }
        }
        viewModelScope.launch {
            locationSource.weather.collect { w ->
                _dynamic.value = _dynamic.value.copy(weather = w)
            }
        }
        // 结构化地址一到就立即同步（每秒轮询最长有 1 秒延迟，拍照瞬间可能拿到旧值）
        viewModelScope.launch {
            locationSource.addressParts.collect { p ->
                _dynamic.value = _dynamic.value.copy(addressParts = p)
            }
        }

        gravitySensor.onQuantizedRoll = { deg ->
            quantizedRoll.value = deg
            // 成片方向跟随持机（对齐系统相机）：逆时针横屏(+90)→ROTATION_90，
            // 顺时针横屏(-90)→ROTATION_270，倒置(180)→ROTATION_180（用户四方向实测推导）。
            // 锚点不再随重力重置：水印位置由"水印位置"9 宫格选项/拖动决定（用户拍板 2026-10-16）
            engine?.setTargetRotation(
                when (deg) {
                    90 -> android.view.Surface.ROTATION_90
                    -90 -> android.view.Surface.ROTATION_270
                    180, -180 -> android.view.Surface.ROTATION_180
                    else -> android.view.Surface.ROTATION_0
                },
            )
        }
        viewModelScope.launch {
            quantizedRoll.collect { deg -> _ui.update { it.copy(uiRotation = deg) } }
        }
        // 水平仪（v0.6.48，用户需求 2026-11-27）：只在开关打开时挂连续角回调，
        // 关闭时摘掉——辅助线默认关，不该为它多算一路角度
        val rawRollListener: (Float) -> Unit = { deg -> _levelRoll.value = deg }
        viewModelScope.launch {
            container.repository.levelGauge.collect { on ->
                gravitySensor.onRawRoll = if (on) rawRollListener else null
                if (!on) _levelRoll.value = 0f
            }
        }
        // 拍照/录像后刷新缩略图
        viewModelScope.launch {
            _mediaVersion.collect { refreshLatest() }
        }
        // 拼图连拍缓存不跨进程（用户需求 2026-11-09）：启动即清上次残留
        viewModelScope.launch(Dispatchers.IO) { clearCollageDir() }
        // 画质子流：只在画质相关字段变化时更新（设置抽屉订阅它而不是整份 ui）
        viewModelScope.launch {
            _ui.collect { s ->
                val next = QualityUi(
                    photoQualities = s.photoQualities,
                    photoQualityIndex = s.photoQualityIndex,
                    videoQualities = s.videoQualities,
                    videoQualityIndex = s.videoQualityIndex,
                )
                if (next != _qualityUi.value) _qualityUi.value = next
            }
        }
    }

    fun attachEngine(e: CameraEngine) {
        engine = e
        e.frameRatio = _ui.value.frameRatio
        // 画质记忆（v0.6.26，用户反馈 2026-11-15「每次启动拍照画质都变最高」）：
        // 引擎的 photoQuality 默认 null = 不限制 = 挑 4:3 最大档，所以进程重启/离开
        // 相机页回来都会回到最高档。这里挂上待恢复标志，等 onEngineBound（相机 info
        // 已就绪、画质列表非空）时真正套用——在 attachEngine 里直接恢复会踩到
        // provider 尚未 init、getSupportedPhotoQualities() 返回空表的窗口
        qualityChosenSinceAttach = false
        pendingQualityRestore = true
        // 倍率（用户需求 2026-11-09；v0.6.50 修「从相册/编辑器返回变回 1.0×」）：
        // 离开相机页时引擎被 release，回来是**新引擎、新相机会话**，倍率必然回到 1.0×，
        // 所以每次进页都得重新下发。旧实现用 startupZoomConsumed 把恢复限制在「本进程
        // 第一次进页」，返回后既不恢复设置倍率、也不恢复离开前的倍率，就停在 1.0×
        // （用户实测 2026-11-29）。
        // 目标值分两种：冷启动按设置（恢复上次倍率 / 默认倍率）；从相册/编辑器返回
        // 沿用离开前的倍率——返回不是"启动"，拿默认值覆盖用户手动设的 2.0× 同样像坏了。
        // 返回分支此刻 _ui.zoomRatio 还是离开前的值（新引擎的收集器在 onEngineBound
        // 才挂上，之后才会把它刷成 1.0×），所以必须在这里快照；
        // 冷启动给 null = 等 DataStore 首读完成后再算（否则读到还没加载的默认 1.0）
        pendingZoomTarget = if (everAttached) _ui.value.zoomRatio else null
        everAttached = true
        pendingStartupZoom = true
    }

    /** 本次进程是否已进过相机页：区分「冷启动」与「从相册/编辑器返回」 */
    private var everAttached = false

    /** 绑定后要下发的倍率（返回=离开前倍率；null=冷启动，按设置值算） */
    private var pendingZoomTarget: Float? = null

    /** 本次 attach 后用户是否已手动改过画质（挡住迟到的 DataStore 恢复覆盖用户操作） */
    private var qualityChosenSinceAttach = false

    /** 待套用的画质恢复（attachEngine 置真，onEngineBound 消费） */
    private var pendingQualityRestore = false

    /**
     * 画质列表是否已就绪：**分别**判断需要恢复的那一项是否非空。
     *
     * 不能写成 `photoQs.isNotEmpty() || videoQs.isNotEmpty()`——`getSupportedVideoQualities()`
     * 有 `defaultQualities()` 兜底，provider 未就绪时也永远非空，于是「或」条件第一次
     * 就成立、轮询立刻退出，而照片列表此时还是空的，恢复被跳过（实机 logcat 实锤：
     * `waited=0 photoQs=[] savedPhoto='1600×1200'`）。
     *
     * 只等真正需要恢复的那一项：没存过照片画质就不必等照片列表。
     */
    private fun qualityListsReady(e: CameraEngine): Boolean {
        if (!container.repository.loaded.value) return false
        val needPhoto = container.repository.photoQualityLabel.value.isNotBlank()
        val needVideo = container.repository.videoQualityLabel.value.isNotBlank()
        if (!needPhoto && !needVideo) return true
        if (needPhoto && e.getSupportedPhotoQualities().isEmpty()) return false
        if (needVideo && e.getSupportedVideoQualities().isEmpty()) return false
        return true
    }

    /**
     * 套用 DataStore 里记住的照片/录像画质（v0.6.26）。
     *
     * 只在本次 attach 后用户尚未手动选档时生效。改完必须重绑——ImageCapture 的
     * ResolutionSelector 是绑定期定下的，改字段不会自动生效。
     *
     * **不消费 pending 的三种情况**（否则恢复被永久放弃，用户看到的就是「又变最高」）：
     * - DataStore 首读未完成
     * - 该镜头画质列表为空（provider 未 init 时 selectedLensCameraInfo() 返回 null，
     *   首次 bind 后立刻调 onEngineBound 正好撞上这个窗口）
     *
     * @return true 表示画质被改动（调用方需重绑）
     */
    private fun applyPendingQualityRestore(e: CameraEngine): Boolean {
        if (!pendingQualityRestore || qualityChosenSinceAttach) return false
        if (!container.repository.loaded.value) return false
        // 先取列表，列表为空说明相机 info 还没就绪——此时消费 pending 会永久丢掉恢复机会
        val photoQs = e.getSupportedPhotoQualities()
        val videoQs = e.getSupportedVideoQualities()
        if (photoQs.isEmpty() && videoQs.isEmpty()) return false
        pendingQualityRestore = false
        var changed = false
        val photoLabel = container.repository.photoQualityLabel.value
        if (photoLabel.isNotBlank() && photoQs.isNotEmpty()) {
            val idx = photoQs.indexOfFirst { it.preferenceKey == photoLabel }
            // idx<0 = 该档在当前镜头不存在（切了镜头/换了设备），保持引擎默认
            if (idx >= 0 && photoQs[idx].preferenceKey != e.photoQuality?.preferenceKey) {
                e.photoQuality = photoQs[idx]
                changed = true
            }
        }
        val videoLabel = container.repository.videoQualityLabel.value
        if (videoLabel.isNotBlank() && videoQs.isNotEmpty()) {
            val idx = videoQs.indexOfFirst { it.matchesPreference(videoLabel) }
            if (idx >= 0 && videoQs[idx].quality != e.videoQuality.quality) {
                e.videoQuality = videoQs[idx]
                changed = true
            }
        }
        return changed
    }

    fun detachEngine() {
        // 记住退出前的倍率，供「恢复上次倍率」下次启动使用
        container.repository.rememberLastZoom(_ui.value.zoomRatio)
        pendingStartupZoom = false
        // 挂起标志随引擎一起作废（v0.6.61）：水印编辑器停留挂起相机后用户直接切去
        // 相册/离开本页，标志会留在 true，回来后 rebindWithWatchdog 一律拒绑——相机
        // 再也打不开。回来时若仍在确认/标注，previewIdle 那条通道会重新挂起
        cameraPaused = false
        zoomBeforePause = null
        // 画质恢复协程随引擎一起收掉（它持有旧引擎引用，留着只会在下一轮空转）
        qualityRestoreJob?.cancel()
        qualityRestoreJob = null
        // 引擎释放后旧 StateFlow 不再有意义，收集器一并停掉（下次进页重新挂）
        zoomCollectJobs.forEach { it.cancel() }
        zoomCollectJobs = emptyList()
        engine?.release()
        engine = null
    }

    /** 待应用的启动倍率（attachEngine 置真，用户手动变焦/离开相机页清掉） */
    private var pendingStartupZoom = false

    /** 画质恢复协程（同一时刻只允许一条，避免每次重绑都新起一条） */
    private var qualityRestoreJob: Job? = null

    fun onEngineBound() {
        val e = engine ?: return
        // 画质记忆（v0.6.26）：把上次选的档位套回引擎，再强制重绑一次
        // （ImageCapture 的 ResolutionSelector 是 bind() 里定下的，只改字段成片分辨率不变）。
        // 恢复要等两个条件同时成立：DataStore 首读完成 + 该镜头的画质列表非空
        // （provider 未 init 时 getSupportedPhotoQualities() 返回空表）。上一版只等
        // loaded、且列表为空时就把 pending 消费掉了，于是恢复被永久放弃——用户看到的
        // 就是「设了画质重启还是最高」。这里改成有界轮询，两条都满足才动手。
        if (pendingQualityRestore && !qualityChosenSinceAttach && qualityRestoreJob?.isActive != true) {
            qualityRestoreJob = viewModelScope.launch {
                var waited = 0
                // 最多等 5s（50 × 100ms）：正常 1~2 帧内就绪
                while (waited < 50) {
                    if (engine !== e || qualityChosenSinceAttach) return@launch
                    if (qualityListsReady(e)) break
                    delay(100)
                    waited++
                }
                if (engine !== e || qualityChosenSinceAttach) return@launch
                if (applyPendingQualityRestore(e)) {
                    // 必须 force：bindKey 里的画质 label 变了才会重建 ImageCapture，
                    // 但若恰好等于旧值（比如镜头不支持该档而回落）普通 rebind 会被去重
                    rebindForce?.invoke()
                }
            }
        }
        val qualities = e.getSupportedVideoQualities()
        val currentIdx = qualities.indexOfFirst { it.quality == e.videoQuality.quality }.coerceAtLeast(0)
        // 切镜头后所选画质可能不被新镜头支持（如前摄无 4K）：落到该镜头支持的最高档
        if (qualities.isNotEmpty()) e.videoQuality = qualities[currentIdx]
        // 照片画质：按新镜头重算；之前选中的档位在新列表中存在则保持，否则落最高档。
        // **列表为空时不要动字段**：provider 未 init 时 getSupportedPhotoQualities()
        // 返回空表，此时若照旧赋 null，会把待恢复的档位抹掉（上一版"重启还是最高"的帮凶）
        val photoQs = e.getSupportedPhotoQualities()
        val photoIdx = photoQs.indexOfFirst { it.preferenceKey == e.photoQuality?.preferenceKey }
            .let { if (it < 0) 0 else it }
        if (photoQs.isNotEmpty()) e.photoQuality = photoQs.getOrNull(photoIdx)
        // 电子变焦：收集 zoomState 回流（重绑换相机实例时重挂收集）。
        // 三个流必须各自持 Job：共用一个变量时后两个会覆盖第一个，前两个收集器
        // 永不取消，每次重绑（切镜头/换画质/进出编辑器）都泄漏两条协程
        zoomCollectJobs.forEach { it.cancel() }
        zoomCollectJobs = listOf(
            viewModelScope.launch { e.zoomRatio.collect { z -> _ui.update { it.copy(zoomRatio = z) } } },
            viewModelScope.launch { e.zoomMin.collect { m -> _ui.update { it.copy(zoomMin = m) } } },
            viewModelScope.launch { e.zoomMax.collect { m -> _ui.update { it.copy(zoomMax = m) } } },
        )
        _ui.update { s ->
            s.copy(
                lensLabels = e.backLenses.map { it.label },
                lensIndex = e.backLenses.indexOfFirst { it.cameraId == e.selectedLensId }.coerceAtLeast(0),
                frontCamera = e.frontCamera,
                videoQualities = qualities,
                videoQualityIndex = currentIdx,
                photoQualities = photoQs,
                photoQualityIndex = photoIdx,
            )
        }
        setFlashMode(_ui.value.flashIndex)
        applyStartupZoom(e)
    }

    /** 应用待下发的倍率（用户需求 2026-11-09；目标值由 [attachEngine] 定，见 pendingZoomTarget）。
     *
     *  等 DataStore 首读完成（否则默认值还没加载，会把 1.0 当作用户设置）+ 等 zoomState
     *  真回流（bind 完成前范围是初始 1×，此时 setZoomRatio 会被夹到 1×），再下发。
     *  用户一旦手动变焦即停用，之后的重绑（切镜头/换画质）不再覆盖当前倍率。 */
    private fun applyStartupZoom(e: CameraEngine) {
        if (!pendingStartupZoom) return
        viewModelScope.launch {
            var waited = 0
            while (!container.repository.loaded.value && waited < 30) {
                delay(100)
                waited++
            }
            val target = pendingZoomTarget ?: startupZoom()
            waited = 0
            while (!e.zoomReady.value && waited < 30) {
                delay(100)
                waited++
            }
            // 设备本身不支持变焦（min=max=1）时无需下发
            if (!pendingStartupZoom) return@launch
            if (e.zoomMax.value <= 1f && e.zoomMin.value >= 1f) return@launch
            // 1× 也要登记（v0.6.51）：用户手动回到 1× 后切后台再回来，不该被引擎补成旧值
            e.rememberDesiredZoom(target)
            if (target == 1f) return@launch
            e.setZoomRatio(target)
        }
    }

    fun selectFrameRatio(ratio: FrameRatio) {
        val st = _ui.value
        if (!frameRatioReady || !st.canChangeFrameRatio || ratio == st.frameRatio) return
        engine?.frameRatio = ratio
        _ui.update { it.copy(frameRatio = ratio, showQualityMenu = false) }
        container.repository.rememberFrameRatio(ratio)
        rebind?.invoke()
    }

    /** 选择录像画质并重绑 */
    fun selectVideoQuality(index: Int) {
        val e = engine ?: return
        val qualities = _ui.value.videoQualities
        if (index !in qualities.indices) return
        e.videoQuality = qualities[index]
        // 持久化用户选择（v0.6.26）：下次启动/回相机页沿用，不再被重置
        qualityChosenSinceAttach = true
        pendingQualityRestore = false
        qualityRestoreJob?.cancel()
        container.repository.rememberVideoQuality(qualities[index].preferenceKey)
        _ui.update { it.copy(videoQualityIndex = index, showQualityMenu = false) }
        rebind?.invoke()
    }

    /** 选择照片画质并重绑（ImageCapture 按分辨率策略就近匹配） */
    fun selectPhotoQuality(index: Int) {
        val e = engine ?: return
        val qualities = _ui.value.photoQualities
        if (index !in qualities.indices) return
        e.photoQuality = qualities[index]
        // 持久化用户选择（v0.6.26）：根治"每次启动拍照画质都变最高"
        qualityChosenSinceAttach = true
        pendingQualityRestore = false
        qualityRestoreJob?.cancel()
        container.repository.rememberPhotoQuality(qualities[index].preferenceKey)
        _ui.update { it.copy(photoQualityIndex = index, showQualityMenu = false) }
        rebind?.invoke()
    }

    fun toggleQualityMenu() {
        _ui.update { it.copy(showQualityMenu = !it.showQualityMenu) }
    }

    /** 上次"缩小跨镜头"时刻：一次捏合手势会连发多帧增量，去抖 600ms 防止连跳多级镜头 */
    private var lastWiderSwitchAt = 0L

    /** 双指捏合电子变焦：factor 为本次手势增量，目标值夹取到镜头支持范围（数字不再低于 1×）。
     *  已在当前镜头最广端仍继续缩小：自动切到更广一级镜头（如 1×→0.6× 超广角，用户拍板 2026-10-13）；
     *  放大方向不跨镜头（长焦切换点易抖动，用户未要求）。
     *  **镜头锁定开启时不跨镜头**（v0.6.39，Issue #3 用户需求 2026-11-22）：用户在
     *  倍率胶囊右段把镜头固定到某一档后，捏合只在该镜头内做数码变焦，缩到最广端就停住。 */
    fun onPinchZoom(factor: Float) {
        val e = engine
        val locked = container.repository.lensLocked.value
        if (!locked && e != null && factor < 1f &&
            _ui.value.zoomRatio <= _ui.value.zoomMin + 0.01f && !e.frontCamera
        ) {
            val idx = e.backLenses.indexOfFirst { it.cameraId == e.selectedLensId }
            val now = android.os.SystemClock.elapsedRealtime()
            if (idx > 0 && now - lastWiderSwitchAt > 600) {
                lastWiderSwitchAt = now
                selectLens(idx - 1)
                return
            }
        }
        val target = (_ui.value.zoomRatio * factor)
            .coerceIn(_ui.value.zoomMin, _ui.value.zoomMax)
        pendingStartupZoom = false // 用户手动变焦：不再用启动倍率覆盖
        engine?.setZoomRatio(target)
        _ui.update { it.copy(zoomRatio = target) }
    }

    /** 变焦徽标点击：1× 与 2× 之间快速切换（同样夹取范围） */
    fun toggleZoom() {
        val target = if (_ui.value.zoomRatio > 1.5f) 1f else 2f
        pendingStartupZoom = false // 用户手动变焦：不再用启动倍率覆盖
        engine?.setZoomRatio(target)
        _ui.update { it.copy(zoomRatio = target) }
    }

    /** 自定义文件保存目录（null = 默认 DCIM/Camera） */
    val saveTree: StateFlow<Pair<Uri, String>?> = container.repository.saveTree

    fun setSaveTree(uri: Uri?, name: String?) = container.repository.setSaveTree(uri, name)

    /** 保存调用统一走这里取自定义目录 */
    private suspend fun saveTreeUri(): Uri? = container.repository.saveTree.value?.first

    /** 点击对焦测光（预览区像素坐标），返回是否已下发 */
    fun focusAt(x: Float, y: Float): Boolean = engine?.focusMeter(x, y) ?: false

    // ---------- 工程组（相机页快捷切换） ----------
    override val projects: StateFlow<com.engcamera.data.ProjectGroups> = container.repository.projects

    /** 当前工程组名称：嵌入成片文件名（engCamera_工程组_时间），方便按工程区分 */
    private fun currentProjectName(): String? =
        container.repository.projects.value.let { g ->
            g.projects.firstOrNull { it.id == g.current }?.name
        }

    override fun selectProject(id: String) = container.repository.selectProject(id)

    override fun reorderProjects(ids: List<String>) = container.repository.reorderProjects(ids)

    override fun createProject(name: String, nameEdited: Boolean) = container.repository.createProject(name, nameEdited)

    override fun deleteProjects(ids: Set<String>) = container.repository.deleteProjects(ids)

    override fun renameProject(id: String, name: String) = container.repository.renameProject(id, name)

    override fun resetProjects(ids: Set<String>) = container.repository.resetProjects(ids)

    // ---------- 设置抽屉 ----------
    val saveOriginal: StateFlow<Boolean> = container.repository.saveOriginal

    /** 新建工程标题联动：新建工程组输入的工程名自动写入该工程水印标题（默认开） */
    val createTitleFromName: StateFlow<Boolean> = container.repository.createTitleFromName

    fun setCreateTitleFromName(value: Boolean) = container.repository.setCreateTitleFromName(value)

    /** 取景器截帧作编辑器预览背景（默认开） */
    val editorBackdrop: StateFlow<Boolean> = container.repository.editorBackdrop

    /** 缩放倍率（用户需求 2026-11-09）：默认倍率与「恢复上次倍率」开关 */
    val defaultZoom: StateFlow<Float> = container.repository.defaultZoom
    val restoreLastZoom: StateFlow<Boolean> = container.repository.restoreLastZoom

    fun setDefaultZoom(value: Float) = container.repository.setDefaultZoom(value)

    fun setRestoreLastZoom(value: Boolean) = container.repository.setRestoreLastZoom(value)

    /** 镜头锁定（v0.6.39，Issue #3）：开=捏合只在当前镜头内数码变焦，不自动切镜头 */
    val lensLocked: StateFlow<Boolean> = container.repository.lensLocked

    fun setLensLocked(value: Boolean) {
        container.repository.setLensLocked(value)
        // 锁定瞬间当前倍率可能低于本镜头最广端（切镜后遗留），夹回范围避免一直显示越界数字
        if (value) {
            val e = engine ?: return
            val st = _ui.value
            val clamped = st.zoomRatio.coerceIn(st.zoomMin, st.zoomMax)
            if (clamped != st.zoomRatio) {
                e.setZoomRatio(clamped)
                _ui.update { it.copy(zoomRatio = clamped) }
            }
        }
    }

    /** 启动倍率：恢复上次倍率开启时用上次退出前的倍率，否则用默认倍率 */
    private fun startupZoom(): Float =
        if (container.repository.restoreLastZoom.value) {
            container.repository.lastZoom.value
        } else {
            container.repository.defaultZoom.value
        }

    /** 拍照后确认（默认开）：拍摄后先预览标注，手动保存 */
    val photoConfirm: StateFlow<Boolean> = container.repository.photoConfirm

    fun setPhotoConfirm(value: Boolean) = container.repository.setPhotoConfirm(value)

    // ---------- 拼图设置（v0.6.19） ----------
    val collageSettings: StateFlow<com.engcamera.data.CollageSettings> = container.repository.collage

    fun setCollageSettings(settings: com.engcamera.data.CollageSettings) =
        container.repository.setCollage(settings)

    /** 界面语言 */
    val languageMode: StateFlow<com.engcamera.i18n.AppLanguageMode> = container.repository.languageMode

    fun setLanguageMode(mode: com.engcamera.i18n.AppLanguageMode) =
        container.repository.setLanguageMode(mode)

    fun setEditorBackdrop(value: Boolean) = container.repository.setEditorBackdrop(value)

    private var shutterPlayer: MediaActionSound? = null

    val shutterSound: StateFlow<Boolean> = container.repository.shutterSound

    fun setShutterSound(value: Boolean) = container.repository.setShutterSound(value)

    val volumeShutter: StateFlow<Boolean> = container.repository.volumeShutter

    fun setVolumeShutter(value: Boolean) = container.repository.setVolumeShutter(value)

    /** 延时拍照秒数（v0.6.47）：0=不延时；倒计时本身是纯 UI 计时，放在相机页 */
    val delaySeconds: StateFlow<Int> = container.repository.delaySeconds

    fun setDelaySeconds(value: Int) = container.repository.setDelaySeconds(value)

    /** 构图线（v0.6.48，用户需求 2026-11-27）：取景框九宫格，默认关、带记忆 */
    val gridLines: StateFlow<Boolean> = container.repository.gridLines

    fun setGridLines(value: Boolean) = container.repository.setGridLines(value)

    /** 水平仪（v0.6.48，用户需求 2026-11-27）：取景框水平参考线，默认关、带记忆 */
    val levelGauge: StateFlow<Boolean> = container.repository.levelGauge

    fun setLevelGauge(value: Boolean) = container.repository.setLevelGauge(value)

    /** 全屏水印（v0.6.55，用户需求 2026-12-04）：整幅平铺的斜向底纹文字，默认关 */
    val fullScreenWatermark: StateFlow<com.engcamera.data.FullScreenWatermark> =
        container.repository.fullScreenWatermark

    fun setFullScreenWatermark(value: com.engcamera.data.FullScreenWatermark) =
        container.repository.setFullScreenWatermark(value)

    /**
     * 前摄镜像（v0.6.52，用户需求 2026-12-03；v0.6.53 按用户直觉纠正语义）。
     *
     * 语义基准是**手机系统相机的自拍习惯**：关（默认）= 与系统相机自拍完全一致
     * （取景器镜像、成片也镜像）；开 = 左右取反（取景器与成片都不镜像）。
     */
    val frontMirror: StateFlow<Boolean> = container.repository.frontMirror

    fun setFrontMirror(value: Boolean) {
        container.repository.setFrontMirror(value)
        // 取景器的翻转是 View 级属性（见 CameraScreen 的 previewFlip），组合会立即跟随；
        // 成片方向在拍照时读开关，不需要重绑
    }

    /** 后摄镜像（v0.6.52）：关（默认）=不镜像；开=取景器与成片一起左右翻 */
    val backMirror: StateFlow<Boolean> = container.repository.backMirror

    fun setBackMirror(value: Boolean) = container.repository.setBackMirror(value)

    /**
     * 这张成片是否要水平翻转（v0.6.53）。
     *
     * 取景器侧：前摄由 CameraX 天然镜像、后摄不镜像，`previewFlip` 只翻「偏离原生」的那半。
     * 成片侧：ImageCapture 一律不镜像，所以要在这里补成「与取景器所见一致」——
     * 前摄默认镜像（开关关）时成片要翻，开关开时不翻；后摄与开关同向。
     */
    fun mirrorFor(front: Boolean): Boolean =
        if (front) {
            !container.repository.frontMirror.value
        } else {
            container.repository.backMirror.value
        }

    /** 外观主题：跟随系统 / 日间 / 夜间 */
    val themeMode: StateFlow<ThemeMode> = container.repository.themeMode

    fun setThemeMode(mode: ThemeMode) = container.repository.setThemeMode(mode)

    /** 播放系统快门音：仅设置开启时（用户实测 MIUI 上 mustPlayShutterSound 恒真，强制逻辑已移除） */
    private fun playShutterIfNeeded() {
        if (!container.repository.shutterSound.value) return
        runCatching {
            (shutterPlayer ?: MediaActionSound().also { shutterPlayer = it })
                .play(MediaActionSound.SHUTTER_CLICK)
        }
    }

    fun setSaveOriginal(value: Boolean) = container.repository.setSaveOriginal(value)

    fun setFollowGravity(enabled: Boolean) =
        container.repository.update { it.copy(followGravity = enabled) }

    fun setRotationDeg(deg: Float) =
        container.repository.update { it.copy(rotationDeg = deg) }

    // ---------- 添加水印模式（给相册已有图片加水印） ----------

    /** 进入/退出添加水印模式；录像或拍照处理中不允许进入。
     *  v225：进出都清标注（选图后进标注态，标注随保存烧录，见 confirmAnnotate） */
    fun toggleAnnotate() {
        val st = _ui.value
        if (st.annotating) {
            _ui.update {
                it.copy(
                    annotating = false, annotateQueue = emptyList(), annotateIndex = 0,
                    annotations = emptyList(), textItems = emptyList(), selectedTextId = null,
                )
            }
            return
        }
        if (st.recording || st.capturing) return
        _ui.update {
            it.copy(
                annotating = true, annotateQueue = emptyList(), annotateIndex = 0,
                annotations = emptyList(), textItems = emptyList(), selectedTextId = null,
            )
        }
    }

    /** 标注态点 X：清空当前选择回到「+」选图态（仍在添加水印模式，相机保持关闭） */
    fun clearAnnotateSelection() {
        _ui.update {
            it.copy(
                annotateQueue = emptyList(), annotateIndex = 0,
                annotations = emptyList(), textItems = emptyList(), selectedTextId = null,
            )
        }
    }

    /** 图片/视频选择完成：读宽高比（照片含 EXIF 旋转换算，视频含 rotation 元数据）入队 */
    fun onAnnotatePicked(uris: List<Uri>) {
        if (!_ui.value.annotating || uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val items = uris.mapNotNull { u ->
                val isVideo = isVideoUri(u)
                if (isVideo) annotateVideoItem(u) else annotatePhotoItem(u)
            }
            if (items.isEmpty()) {
                _ui.update { it.copy(toast = I18n.t("图片读取失败")) }
                return@launch
            }
            _ui.update { it.copy(annotateQueue = items, annotateIndex = 0) }
        }
    }

    /** 选择项是否为视频（按 MIME 判，个别 provider 不给类型时退回扩展名） */
    private fun isVideoUri(uri: Uri): Boolean {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()?.lowercase(Locale.US)
            ?: ""
        if (mime.startsWith("video/")) return true
        if (mime.startsWith("image/")) return false
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.lowercase(Locale.US) ?: ""
        return VIDEO_EXTS.any { name.endsWith(it) }
    }

    /** 读取视频转正后的宽高比与时长 */
    private fun annotateVideoItem(uri: Uri): CameraUiState.AnnotateItem? = runCatching {
        val retriever = android.media.MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            var w = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            var h = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(
                android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
            )?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(
                android.media.MediaMetadataRetriever.METADATA_KEY_DURATION,
            )?.toLongOrNull() ?: 0L
            if (w <= 0 || h <= 0) return@runCatching null
            if (rotation == 90 || rotation == 270) {
                val t = w
                w = h
                h = t
            }
            CameraUiState.AnnotateItem(uri, w.toFloat() / h, isVideo = true, durationMs = durationMs)
        } finally {
            retriever.release()
        }
    }.getOrNull()

    /** 确认当前项：烧录水印(+标注)保存到相册，多张时切下一张，全部完成后回到空选择状态。
     *  v225：标注（笔画+文字）随保存烧录（层级与拍照确认一致：标注盖水印），提交即清 UI
     *  v0.6.49：视频走离线转码（VideoWatermarker），保留源分辨率/帧率，标注层整段常驻 */
    fun confirmAnnotate() {
        val st = _ui.value
        if (!st.annotating || st.annotateWorking) return
        val item = st.annotateQueue.getOrNull(st.annotateIndex) ?: return
        val anns = st.annotations
        val texts = st.textItems
        _ui.update {
            it.copy(
                annotateWorking = true, annotateProgress = 0f,
                annotations = emptyList(), textItems = emptyList(), selectedTextId = null,
            )
        }
        annotateJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                if (item.isVideo) burnVideoAndSave(item.uri, anns, texts)
                else burnAnnotateAndSave(item.uri, item.navigationFix, anns, texts)
                val nextIdx = st.annotateIndex + 1
                _ui.update { s ->
                    if (nextIdx >= s.annotateQueue.size) {
                        s.copy(
                            annotateQueue = emptyList(),
                            annotateIndex = 0,
                            annotateWorking = false,
                            annotateProgress = 0f,
                            toast = I18n.t("已保存 {n} 项").replace("{n}", "$nextIdx"),
                        )
                    } else {
                        s.copy(annotateIndex = nextIdx, annotateWorking = false, annotateProgress = 0f)
                    }
                }
                _mediaVersion.value += 1
            } catch (c: kotlinx.coroutines.CancellationException) {
                // 用户点了取消：不报错、不留半成品（burnVideoAndSave 内部已清理）
                _ui.update { it.copy(annotateWorking = false, annotateProgress = 0f, toast = I18n.t("已取消保存")) }
                throw c
            } catch (t: Throwable) {
                t.printStackTrace()
                _ui.update {
                    it.copy(
                        annotateWorking = false,
                        annotateProgress = 0f,
                        toast = I18n.t("保存失败：{msg}").replace("{msg}", t.message ?: I18n.t("未知错误")),
                    )
                }
            } finally {
                annotateJob = null
            }
        }
    }

    /** 取消正在进行的视频合成（v0.6.49）：Transformer 转码很慢，必须给用户退路 */
    fun cancelAnnotate() {
        annotateJob?.cancel()
        annotateJob = null
        _ui.update { it.copy(annotateWorking = false, annotateProgress = 0f) }
    }

    private var annotateJob: kotlinx.coroutines.Job? = null

    /**
     * 给相册视频加水印（v0.6.49）：离线转码，分辨率/帧率/时长/音轨尽量原样保留，
     * 只叠水印（+标注）层。标注先按视频显示尺寸烧成一张透明层，整段常驻。
     * 合成失败降级为保存原片（不静默丢用户文件）。
     */
    private suspend fun burnVideoAndSave(
        uri: Uri,
        annotations: List<CameraUiState.PhotoAnnotation>,
        textItems: List<CameraUiState.TextItem>,
    ) = withContext(Dispatchers.IO) {
        val effective = watermark.value
        val dyn = dynamic.value.copy(navigationFix = null)
        // 标注层：按视频显示尺寸画（与照片保存同一套归一化坐标与线宽比例）
        val (vw, vh) = annotateQueueSize(uri) ?: error(I18n.t("无法读取视频尺寸"))
        val layer = if (annotations.isEmpty() && textItems.isEmpty()) {
            null
        } else {
            val bmp = Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            // 复用照片的标注绘制（含文字模板），坐标×视频显示宽高
            drawAnnotationsOn(canvas, vw.toFloat(), vh.toFloat(), annotations, textItems)
            bmp
        }
        try {
            val burned = VideoWatermarker.burnImported(
                context = context,
                input = uri,
                state = effective,
                dynamic = dyn,
                annotationLayer = layer,
                onProgress = { p -> _ui.update { it.copy(annotateProgress = p) } },
            )
            val ok = runCatching {
                MediaSaver.saveVideoFile(
                    context, burned,
                    takenAtMs = System.currentTimeMillis(),
                    treeUri = saveTreeUri(),
                    projectName = currentProjectName(),
                )
            }.getOrNull()
            if (ok == null) error(I18n.t("水印视频保存失败"))
        } finally {
            layer?.recycle()
        }
    }

    /** 视频显示尺寸（已按 rotation 元数据交换宽高），失败返回 null */
    private fun annotateQueueSize(uri: Uri): Pair<Int, Int>? = runCatching {
        val retriever = android.media.MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            var w = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            var h = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(
                android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
            )?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                val t = w
                w = h
                h = t
            }
            if (w <= 0 || h <= 0) null else w to h
        } finally {
            retriever.release()
        }
    }.getOrNull()

    /** EXIF 坐标可能被系统隐去，缺失时只允许手选地点生成导航码。 */
    private fun annotatePhotoItem(uri: Uri): CameraUiState.AnnotateItem? = runCatching {
        val exif = context.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
        val deg = exif?.rotationDegrees ?: 0
        val point = runCatching { exif?.latLong?.let { it[0] to it[1] } }.getOrNull()
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return@runCatching null
        val aspect = if (deg == 90 || deg == 270) opts.outHeight.toFloat() / opts.outWidth
        else opts.outWidth.toFloat() / opts.outHeight
        CameraUiState.AnnotateItem(uri, aspect, navigationFix = point)
    }.getOrNull()

    /** 给相册图片烧录水印+标注：解码（按上限采样）→ EXIF 转正 → 烧录 → 存 DCIM/Camera。
     *  标注归一化坐标×成片宽高与预览照片盒同构（v225，与 confirmSave 一致：标注盖水印） */
    private suspend fun burnAnnotateAndSave(
        uri: Uri,
        navigationFix: Pair<Double, Double>?,
        annotations: List<CameraUiState.PhotoAnnotation> = emptyList(),
        textItems: List<CameraUiState.TextItem> = emptyList(),
    ) = withContext(Dispatchers.IO) {
        val deg = runCatching {
            context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        }.getOrDefault(0)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIDE || bounds.outHeight / (sample * 2) >= MAX_SIDE) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val src = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: error(I18n.t("图片解码失败"))
        val upright = if (deg != 0) {
            val m = Matrix().apply { postRotate(deg.toFloat()) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also {
                if (it != src) src.recycle()
            }
        } else {
            src
        }
        val out = Bitmap.createBitmap(upright.width, upright.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(upright, 0f, 0f, null)
        // 添加水印模式锁定纵向（v226）：用原始状态（rotationDeg 不随量化重力角
        // 替换），与该模式预览一致——横持手机保存也不会把水印转 90°
        val effective = watermark.value
        // 防伪码（v0.6.16）：对未加水印/未批注的 upright 算指纹，再随水印一起烧录
        val importedValues = dynamic.value.copy(navigationFix = navigationFix)
        val antiFakeCode = antiFakeCodeFor(effective, upright, importedValues)
        WatermarkRenderer.drawOnCanvas(
            canvas, upright.width, upright.height,
            effective, importedValues, effective.rotationDeg, 0,
            backdrop = upright,
            gravityAnchor = true, // 待标注图片本身摆正显示，图片系=重力系，锚点直接落位
            antiFakeCode = antiFakeCode,
        )
        upright.recycle()
        // 标注最后画（盖在水印上，与预览层级一致）；无标注时返回原件不拷贝
        val final = drawAnnotations(out, annotations, textItems)
        MediaSaver.saveBitmap(context, final, treeUri = saveTreeUri(), projectName = currentProjectName())
        if (final !== out) final.recycle()
        out.recycle()
    }

    fun refreshLatest() {
        viewModelScope.launch(Dispatchers.IO) {
            val latest = MediaSaver.queryOwnMedia(context).firstOrNull()
            _ui.update { it.copy(latestMedia = latest) }
        }
    }

    fun startSensors() {
        gravitySensor.start()
        // 会话化（v0.6.33）：编辑器也要定位，切页期间谁都不许把对方拆掉
        locationSource.start(com.engcamera.location.LocationSource.OWNER_CAMERA)
    }

    fun stopEverything() {
        qrPlugin.pause()
        clearBarcode()
        // 记住当前倍率（「恢复上次倍率」用）：ON_PAUSE（按 Home/切后台）也会走到这里，
        // 比 detachEngine 更可靠——退出页面走 detachEngine 时同样会记一次
        container.repository.rememberLastZoom(_ui.value.zoomRatio)
        // 拖动防抖未落盘的锚点在此兜底写入
        if (anchorPersistJob?.isActive == true) {
            anchorPersistJob = null
            viewModelScope.launch { container.repository.persistStateToDisk() }
        }
        // 暂停时只停录像与传感器；相机用例交给生命周期自动停启，
        // 主动 unbind 会导致恢复时需要整体重绑（白屏诱因之一）
        if (_ui.value.recording) stopRecording()
        stopScreenSaverWatch()
        gravitySensor.stop()
        locationSource.stop(com.engcamera.location.LocationSource.OWNER_CAMERA)
    }

    /** 拖动落盘防抖：拖动期间只改内存，停手 400ms 后写一次盘 */
    private var anchorPersistJob: kotlinx.coroutines.Job? = null

    // ---------- 水印拖动（任何方向下均生效；锚点为重力参照系） ----------
    fun onDragWatermark(dx: Float, dy: Float) {
        // 浮层传来的是屏幕系归一化增量，先转到重力系再写锚点（S→G = R(−roll)）：
        // 手指往物理下方拖，锚点就往「下方」方向走，任何持机方向都跟手
        val rad = Math.toRadians(-quantizedRoll.value.toDouble())
        val cos = kotlin.math.cos(rad).toFloat()
        val sin = kotlin.math.sin(rad).toFloat()
        val gx = dx * cos - dy * sin
        val gy = dx * sin + dy * cos
        // 每帧只改内存（update persist=false），停手 400ms 后落盘一次——逐帧写盘是拖动卡顿根源
        container.repository.update(persist = false) { st ->
            st.copy(
                anchorX = (st.anchorX + gx).coerceIn(0f, 1f),
                anchorY = (st.anchorY + gy).coerceIn(0f, 1f),
            )
        }
        anchorPersistJob?.cancel()
        anchorPersistJob = viewModelScope.launch {
            delay(400)
            container.repository.persistStateToDisk()
        }
    }

    /**
     * 主水印拖动结束：把图片**重挂**到新块几何上（用户 2026-12-08 定版）。
     *
     * 用户要求：「主水印拖动时单独动，主水印重力旋转时再绑定」。
     * 拖动期间图片在 overlay 里被**冻结**（渲染用起始块几何，所以屏幕上一动不动），
     * 松手时用本函数把「图片当前绝对位置」反解成新块下的块内偏移 ——
     * 图片屏幕上不跳，存储值又回到「相对新块」语义，之后转手机就跟着新位置的水印转。
     *
     * ⚠ 不能改成「每帧按手指增量补偿」：块实际位移会被 positionBlock 的边距钳位
     * 与锚点 0..1 钳位削减，与手指增量不等，逐帧补偿会乱飘（v0.6.70 首版就是这么错的）。
     */
    fun reattachImages(
        abs: Map<String, com.engcamera.watermark.ImageWatermark.AbsCenter>,
        finalBlock: com.engcamera.watermark.ImageWatermark.BlockBox?,
        canvasW: Int,
        canvasH: Int,
        sizeBasis: Float,
    ) {
        if (abs.isEmpty() || canvasW <= 0 || canvasH <= 0) return
        container.repository.update(persist = false) { st ->
            st.copy(
                // 与预览层的本地乐观渲染走**同一个函数**（ImageWatermark.reattachAll），
                // 两边算出的偏移逐位相同，松手那一帧才不会有一像素的跳动
                fields = com.engcamera.watermark.ImageWatermark.reattachAll(
                    fields = st.fields,
                    abs = abs,
                    newBlock = finalBlock,
                    canvasW = canvasW,
                    canvasH = canvasH,
                    // 必须与渲染/冻结时同一个基准，否则反解出的 imageSize 会错
                    sizeBasis = sizeBasis,
                ),
            )
        }
        anchorPersistJob?.cancel()
        anchorPersistJob = viewModelScope.launch {
            delay(400)
            container.repository.persistStateToDisk()
        }
    }

    /** 添加水印模式专用拖动（v226）：该模式锁定纵向、不受重力影响，屏幕增量
     *  直接落锚（不走 S→G 的 −roll 旋转，横持手机拖动方向也跟手） */
    fun onDragWatermarkLocked(dx: Float, dy: Float) {
        container.repository.update(persist = false) { st ->
            st.copy(
                anchorX = (st.anchorX + dx).coerceIn(0f, 1f),
                anchorY = (st.anchorY + dy).coerceIn(0f, 1f),
            )
        }
        anchorPersistJob?.cancel()
        anchorPersistJob = viewModelScope.launch {
            delay(400)
            container.repository.persistStateToDisk()
        }
    }

    /** 拍照确认页长按拖水印（v232）：改的是快门瞬间冻结的 confirmWatermark——
     *  保存正是用它烧录，返回拍摄/下一张后全局锚点不受影响（不动仓库状态）。
     *  增量为照片盒归一化；确认页照片正立（图片系=重力系），直落锚 */
    fun onDragConfirmWatermark(dx: Float, dy: Float) {
        _ui.update { st ->
            val cur = st.confirmWatermark ?: return@update st
            st.copy(
                confirmWatermark = cur.copy(
                    anchorX = (cur.anchorX + dx).coerceIn(0f, 1f),
                    anchorY = (cur.anchorY + dy).coerceIn(0f, 1f),
                ),
            )
        }
    }

    /**
     * 确认标注期间进过编辑器后，把冻结快照与编辑后的仓库状态合并（v0.6.15）：
     * 字段内容/开关/样式/模板全部跟编辑后的仓库走（用户要能在标注时改内容与时间），
     * 只有锚点与旋转保持快门定格（标注期间在照片上拖过的位置不能被 9 宫格覆盖）；
     * 冻结的 confirmDynamic 不动——留空的 时间/位置/天气 仍用快门时刻的值，不跟着
     * 编辑器预览"现在"的时间回跳
     */
    fun mergeEditedWatermark(frozen: WatermarkState, edited: WatermarkState): WatermarkState =
        frozen.copy(
            fields = edited.fields,
            style = edited.style,
            templateId = edited.templateId,
        )

    // ---------- 图片水印（v0.6.63，用户需求 2026-12-08） ----------

    /** 拖动/缩放/旋转中的图片字段：每帧只写内存（persist=false），停手 400ms 落盘一次 */
    fun updateImageField(field: com.engcamera.data.WatermarkField) {
        container.repository.update(persist = false) { st ->
            st.copy(fields = st.fields.map { if (it.id == field.id) field else it })
        }
        anchorPersistJob?.cancel()
        anchorPersistJob = viewModelScope.launch {
            delay(400)
            container.repository.persistStateToDisk()
        }
    }

    /** 图片手势结束：立即落盘 */
    fun commitImageField() {
        anchorPersistJob?.cancel()
        anchorPersistJob = null
        viewModelScope.launch { container.repository.persistStateToDisk() }
    }

    /** 删除图片字段（取景器里图片左上角 X，二次确认后调；确认由 UI 负责） */
    fun removeImageField(id: String) {
        container.repository.update { st ->
            st.copy(fields = st.fields.filterNot { it.id == id && it.type == FieldType.IMAGE })
        }
    }

    /**
     * 确认标注期间进水印编辑器（用户需求 2026-11-03）：置编辑标志。编辑器保存=仓库
     * WatermarkState 更新，返回后 ConfirmArea 显示与 confirmSave 烧录经
     * mergeEditedWatermark 合并（内容/样式/模板跟仓库走，位置/旋转/动态值保持快门
     * 定格）。不在这里冻结——编辑发生在进入之后，此刻拷贝拿不到编辑结果
     */
    fun onEnterEditWatermarkFromConfirm() {
        _ui.update { if (it.confirming) it.copy(confirmEditWatermark = true) else it }
    }

    // ---------- 闪光灯 ----------
    fun cycleFlash() {
        val next = (_ui.value.flashIndex + 1) % 3
        _ui.update { it.copy(flashIndex = next) }
        setFlashMode(next)
    }

    private fun setFlashMode(index: Int) {
        val mode = when (index) {
            1 -> androidx.camera.core.ImageCapture.FLASH_MODE_ON
            2 -> androidx.camera.core.ImageCapture.FLASH_MODE_AUTO
            else -> androidx.camera.core.ImageCapture.FLASH_MODE_OFF
        }
        engine?.setFlashMode(mode)
    }

    // ---------- 前后摄 ----------
    fun flipCamera() {
        val e = engine ?: return
        e.frontCamera = !e.frontCamera
        e.selectLens(null)
        _ui.update { it.copy(frontCamera = e.frontCamera) }
        rebind?.invoke()
    }

    // ---------- 焦段 ----------
    fun selectLens(index: Int) {
        val e = engine ?: return
        if (index !in e.backLenses.indices) return
        e.selectLens(e.backLenses[index].cameraId)
        _ui.update { it.copy(lensIndex = index) }
        rebind?.invoke()
    }

    // ---------- 模式（切换会重绑用例） ----------
    fun setVideoMode(video: Boolean) {
        val st = _ui.value
        if (st.recording || st.capturing || st.collageCapturing) return
        // 拼图模式不支持录像（用户需求 2026-11-09）：模式胶囊已被替换，这里兜底拦死
        if (video && st.collageMode) return
        // 点拍照/录像按钮同时退出添加水印模式（用户用它们切回相机）
        if (st.videoMode == video && !st.annotating) return
        _ui.update {
            it.copy(
                videoMode = video,
                annotating = false,
                annotateQueue = emptyList(),
                annotateIndex = 0,
            )
        }
        rebind?.invoke()
    }

    // ---------- 扫码气泡（仅拍照模式） ----------
    private var lastBubbleContent: String? = null
    private var lastBubbleAt = 0L
    private var bubbleHideJob: Job? = null

    private fun clearBarcode() {
        bubbleHideJob?.cancel()
        lastBubbleContent = null
        if (_ui.value.bubble != null) _ui.update { it.copy(bubble = null) }
    }

    private fun onBarcode(content: String) {
        if (!analysisBound || cameraPaused || ui.value.videoMode || !ui.value.canChangeFrameRatio) return
        val now = SystemClock.elapsedRealtime()
        if (content == lastBubbleContent && now - lastBubbleAt < COOLDOWN_MS) return
        lastBubbleContent = content
        lastBubbleAt = now
        _ui.update { it.copy(bubble = content) }
        bubbleHideJob?.cancel()
        bubbleHideJob = viewModelScope.launch {
            delay(BUBBLE_AUTO_HIDE_MS)
            if (_ui.value.bubble == content) _ui.update { it.copy(bubble = null) }
        }
    }

    fun copyBubble(text: String) {
        // 前一条结果淡出期间不能把后一条结果写入剪贴板。
        if (_ui.value.bubble != text) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("qrcode", text))
        _ui.update { it.copy(bubble = null, toast = I18n.t("已复制")) }
    }

    /**
     * 持机方向 → 烧录坐标系换算角（屏幕系→成片系；与 targetRotation 互补，由四方向实测推导）。
     * 锚点改重力参照系后不再用于旋转锚点，只用于水印块旋转补偿（rotationDeg + 角 ≡ 摆正）。
     */
    private fun frameRotationFor(deg: Int): Int = when (deg) {
        90 -> 270
        -90 -> 90
        180, -180 -> 180
        else -> 0
    }

    // ---------- 拍照 ----------
    fun takePhoto() {
        val st = _ui.value
        // 拼图模式（v0.6.19）：走连拍链路，跳过确认页与标注（用户拍板）
        if (st.collageMode) {
            takeCollagePhoto()
            return
        }
        if (st.capturing || st.recording) return
        val e = engine
        if (e == null || st.videoMode) {
            _ui.update { it.copy(toast = if (st.videoMode) I18n.t("录像模式下请录像或切回拍照") else I18n.t("相机未就绪")) }
            return
        }
        _ui.update { it.copy(capturing = true) }
        // 普通模式补一次高精度取点。自动导航模式已有持续请求，无须等待定位再拍照。
        locationSource.requestFreshFix()
        playShutterIfNeeded()
        val frameRotation = frameRotationFor(quantizedRoll.value)
        // 成片镜像（v0.6.52）：按快门瞬间的镜头与开关定格，之后改设置不影响这张
        val mirror = mirrorFor(e.frontCamera)
        val file = File(context.cacheDir, "photo_${System.currentTimeMillis()}.jpg")
        e.takePhoto(file) { ok ->
            if (!ok) {
                file.delete()
                _ui.update { it.copy(capturing = false, toast = I18n.t("拍照失败")) }
                return@takePhoto
            }
            // JPEG 已采集，立即定格。后台解码、确认、标注和另存都共用同一地点。
            val capturedState = effectiveWatermark.value
            val capturedValues = dynamic.value.copy(navigationFix = locationSource.captureNavigationFix())
            if (capturedState.fields.any { it.type == FieldType.NAV_QR && it.enabled } &&
                capturedState.navigationStamp(capturedValues) == null
            ) {
                _ui.update { it.copy(toast = I18n.t("无有效坐标，本张照片未生成导航二维码")) }
            }
            if (container.repository.photoConfirm.value) {
                // 拍照后确认（用户拍板 2026-10-16）：不闪黑、不落盘——解码转正进预览框，
                // 手动点保存（快门变下载图标）才写相册；X 丢弃
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        val upright = decodeUpright(file, mirror = mirror)
                        confirmTempFile = file
                        confirmFrameRotation = frameRotation
                        // 按下快门定格：水印状态/时间/位置冻结（用户拍板 2026-10-16），
                        // 工具跨照片记忆不重置
                        _ui.update {
                            it.copy(
                                confirming = true,
                                confirmBitmap = upright,
                                annotations = emptyList(),
                                textItems = emptyList(),
                                annotationColor = 0xFFFF5252L,
                                confirmWatermark = capturedState,
                                confirmDynamic = capturedValues,
                                confirmRoll = quantizedRoll.value,
                                confirmFrameRotation = frameRotation,
                                confirmEditWatermark = false,
                                capturing = false,
                            )
                        }
                    }.onFailure { t ->
                        t.printStackTrace()
                        file.delete()
                        _ui.update { it.copy(capturing = false, toast = I18n.t("照片解码失败")) }
                    }
                }
                return@takePhoto
            }
            // 文件已写入：递增闪黑计数，预览层播一次机械快门式反馈（纯 UI 动画不阻塞保存）
            _ui.update { it.copy(shutterTick = it.shutterTick + 1) }
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    burnAndSave(file, frameRotation, mirror, capturedState, capturedValues)
                    incrementCount()
                    _ui.update { it.copy(capturing = false) }
                    _mediaVersion.value += 1
                } catch (t: Throwable) {
                    t.printStackTrace()
                    file.delete()
                    _ui.update { it.copy(capturing = false, toast = I18n.t("保存失败：{msg}").replace("{msg}", t.message ?: "")) }
                }
            }
        }
    }

    /**
     * 解码临时照片并按 EXIF 转正（上限采样防 OOM），burnAndSave 与确认态共用。
     *
     * `mirror`（v0.6.52，用户需求 2026-12-03）= 是否水平翻转成片，由拍照瞬间的镜头
     * 与「前摄镜像/后摄镜像」开关决定——取景器在 View 层翻，成片必须同样翻，
     * 两边方向才一致（CameraX 的 ImageCapture 不支持镜像，只能在这里做）。
     */
    private fun decodeUpright(tempFile: File, mirror: Boolean = false): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIDE || bounds.outHeight / (sample * 2) >= MAX_SIDE) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val src = BitmapFactory.decodeFile(tempFile.absolutePath, opts)
            ?: error(I18n.t("照片解码失败"))
        val deg = MediaSaver.exifDegrees(tempFile.absolutePath)
        // 旋转与镜像合成一个矩阵：先按 EXIF 转正，再水平翻转（顺序不影响结果——
        // 镜像与旋转可交换，但写在同一个矩阵里省一次全图拷贝）
        if (deg == 0 && !mirror) return src
        val m = Matrix().apply {
            if (deg != 0) postRotate(deg.toFloat())
            if (mirror) postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also {
            if (it != src) src.recycle()
        }
    }

    // ---------- 拍照后确认：标注与保存 ----------

    /** 添加一笔标注（点位为照片显示区归一化坐标，UI 层手势结束时调用） */
    fun addAnnotation(
        tool: Int,
        color: Long,
        points: List<androidx.compose.ui.geometry.Offset>,
        strokeScale: Float = 1f,
    ) {
        if (points.isEmpty()) return
        _ui.update {
            it.copy(annotations = it.annotations + CameraUiState.PhotoAnnotation(tool, color, points, strokeScale))
        }
    }

    // ---------- 文字标注（v195） ----------
    private fun nextTextId() = System.currentTimeMillis().also { textIdGen = it }

    /** 标注文字模板记忆（v0.6.43，用户需求 2026-11-23）：下次加字默认用这套模板/配色 */
    val textTemplate: StateFlow<com.engcamera.data.TextTemplateStyle> =
        container.repository.textTemplate

    fun setTextTemplate(style: com.engcamera.data.TextTemplateStyle) {
        container.repository.setTextTemplate(style)
    }

    /**
     * 新增文字元素（v0.6.43）：模板/配色取当前记忆，文字色=传入色（或记忆里的文字色）。
     * 已有元素不受模板记忆影响——每条元素自己带一份模板快照。
     */
    fun addTextItem(
        text: String,
        x: Float,
        y: Float,
        color: Long,
        templateId: String = textTemplate.value.templateId,
        bgColor: Long = textTemplate.value.bgColor,
        markerColor: Long = textTemplate.value.markerColor,
    ) {
        if (text.isBlank()) return
        val id = textIdGen++
        _ui.update {
            it.copy(
                textItems = it.textItems + CameraUiState.TextItem(
                    id, text, x, y, 1f, 0f, color,
                    templateId = templateId,
                    bgColor = bgColor,
                    markerColor = markerColor,
                ),
                selectedTextId = id, // 新增即选中：随后改色立即生效（用户拍板 2026-10-16）
            )
        }
    }

    /** 选中文字元素（点按/拖动触发）：同步把当前颜色设为该元素颜色（取色圆点跟随） */
    fun selectTextItem(id: Long) = _ui.update { st ->
        val item = st.textItems.firstOrNull { it.id == id } ?: return@update st
        st.copy(selectedTextId = id, annotationColor = item.color)
    }

    fun updateTextItem(item: CameraUiState.TextItem) = _ui.update {
        it.copy(textItems = it.textItems.map { t -> if (t.id == item.id) item else t })
    }

    fun removeTextItem(id: Long) = _ui.update {
        it.copy(textItems = it.textItems.filterNot { t -> t.id == id })
    }

    /** 撤销最近一笔标注（逐笔，用户拍板 2026-10-16） */
    fun annotationUndo() = _ui.update { if (it.annotations.isEmpty()) it else it.copy(annotations = it.annotations.dropLast(1)) }

    fun setAnnotationTool(tool: Int) {
        _ui.update { it.copy(annotationTool = tool) }
        container.repository.setAnnotationTool(tool)
    }

    fun setAnnotationColor(color: Long) = _ui.update {
        // 有选中的文字元素：立即改它的颜色；同时更新默认色（新文字用）
        val sel = it.selectedTextId
        it.copy(
            annotationColor = color,
            textItems = if (sel != null) {
                it.textItems.map { t -> if (t.id == sel) t.copy(color = color) else t }
            } else {
                it.textItems
            },
        )
    }

    /** 改文字模板记忆（v0.6.43）：只写记忆，不动已有元素（元素各自的模板在
     *  输入框确定时显式写回，避免"改新文字的模板却把上一张已选元素也改了"） */
    fun updateTextTemplate(style: com.engcamera.data.TextTemplateStyle) {
        setTextTemplate(style)
    }

    /** 丢弃确认态照片：删临时文件回拍摄模式（不计数） */
    fun confirmDiscard() {
        val bmp = _ui.value.confirmBitmap
        _ui.update {
            it.copy(
                confirming = false, confirmBitmap = null, annotations = emptyList(),
                textItems = emptyList(), confirmWatermark = null, confirmDynamic = null,
                confirmEditWatermark = false,
            )
        }
        bmp?.recycle()
        confirmTempFile?.delete()
        confirmTempFile = null
    }

    /** 确认保存：标注画上照片 → 标注+水印一张、水印一张、（可选）原图一张（用户拍板语义） */
    fun confirmSave() {
        val st = _ui.value
        if (!st.confirming || st.capturing) return
        val photo = st.confirmBitmap ?: return
        val file = confirmTempFile ?: return
        val frameRotation = confirmFrameRotation
        confirmTempFile = null
        _ui.update {
            it.copy(
                confirming = false, confirmBitmap = null, annotations = emptyList(),
                textItems = emptyList(), confirmWatermark = null, confirmDynamic = null,
                confirmEditWatermark = false,
                capturing = true,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            var annotated: Bitmap = photo
            try {
                annotated = drawAnnotations(photo, st.annotations, st.textItems)
                // 标注期间进过编辑器：烧录用编辑后的水印（合并冻结态），否则用
                // 快门瞬间冻结的原状态（v0.6.15）
                val wm = if (st.confirmEditWatermark && st.confirmWatermark != null) {
                    mergeEditedWatermark(st.confirmWatermark, container.repository.state.value)
                } else {
                    st.confirmWatermark ?: effectiveWatermark.value
                }
                saveConfirmed(
                    file, photo, annotated, frameRotation,
                    wm,
                    st.confirmDynamic ?: dynamic.value,
                    st.annotations, st.textItems,
                )
                incrementCount()
                _ui.update { it.copy(capturing = false) }
                _mediaVersion.value += 1
            } catch (t: Throwable) {
                t.printStackTrace()
                file.delete()
                _ui.update { it.copy(capturing = false, toast = I18n.t("保存失败：{msg}").replace("{msg}", t.message ?: "")) }
            } finally {
                if (annotated !== photo) annotated.recycle()
                photo.recycle()
            }
        }
    }

    /** 把标注（笔画+文字元素）按全分辨率绘制到照片副本上（无标注返回原件不拷贝） */
    private fun drawAnnotations(
        photo: Bitmap,
        annotations: List<CameraUiState.PhotoAnnotation>,
        textItems: List<CameraUiState.TextItem> = emptyList(),
    ): Bitmap {
        if (annotations.isEmpty() && textItems.isEmpty()) return photo
        val out = photo.copy(Bitmap.Config.ARGB_8888, true)
        drawAnnotationsOn(Canvas(out), out.width.toFloat(), out.height.toFloat(), annotations, textItems)
        return out
    }

    /** 把标注画到给定画布上（尺寸由调用方定）：照片保存与视频标注层共用同一套几何 */
    private fun drawAnnotationsOn(
        canvas: Canvas,
        w: Float,
        h: Float,
        annotations: List<CameraUiState.PhotoAnnotation>,
        textItems: List<CameraUiState.TextItem>,
    ) {
        val strokeW = w * 0.008f
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
        annotations.forEach { ann ->
            // 每笔自己的线宽：放大时画的更细（strokeScale=落笔时缩放），箭头头随线宽
            val sw = strokeW / ann.strokeScale.coerceAtLeast(1f)
            paint.strokeWidth = sw
            paint.color = ann.color.toInt()
            val pts = ann.points.map { androidx.compose.ui.geometry.Offset(it.x * w, it.y * h) }
            when (ann.tool) {
                0 -> { // 箭头：起点→终点直线 + 终点箭头两翼
                    if (pts.size < 2) return@forEach
                    val a = pts.first()
                    val b = pts.last()
                    canvas.drawLine(a.x, a.y, b.x, b.y, paint)
                    val angle = kotlin.math.atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
                    val head = sw * 4f
                    for (da in listOf(Math.PI / 6, -Math.PI / 6)) {
                        val ax = (b.x - head * kotlin.math.cos(angle + da)).toFloat()
                        val ay = (b.y - head * kotlin.math.sin(angle + da)).toFloat()
                        canvas.drawLine(b.x, b.y, ax, ay, paint)
                    }
                }
                1 -> { // 矩形框
                    if (pts.size < 2) return@forEach
                    val a = pts.first()
                    val b = pts.last()
                    canvas.drawRect(
                        minOf(a.x, b.x), minOf(a.y, b.y),
                        maxOf(a.x, b.x), maxOf(a.y, b.y),
                        paint,
                    )
                }
                else -> { // 笔刷：路径连线
                    if (pts.size < 2) return@forEach
                    val path = android.graphics.Path()
                    path.moveTo(pts.first().x, pts.first().y)
                    pts.drop(1).forEach { path.lineTo(it.x, it.y) }
                    canvas.drawPath(path, paint)
                }
            }
        }
        // 文字元素（v0.6.43）：走 TextAnnotationRenderer——与预览同一套几何/模板，
        // 锚点=背景盒左上角、绕锚点旋转缩放，多行逐行绘制
        textItems.forEach { t ->
            com.engcamera.watermark.TextAnnotationRenderer.draw(
                canvas = canvas,
                text = t.text,
                x = t.x * w,
                y = t.y * h,
                scale = t.scale,
                rotation = t.rotation,
                textSize = w * com.engcamera.watermark.TextAnnotationRenderer.TEXT_SIZE_RATIO,
                template = com.engcamera.watermark.TextTemplate.of(t.templateId),
                textColor = t.color.toInt(),
                bgColor = t.bgColor.toInt(),
                markerColor = t.markerColor.toInt(),
            )
        }
    }

    /**
     * 确认保存落盘（用户拍板语义）：标注+水印一张、水印一张；「保存原图」开着再加原图
     * 共 2~3 张。时间序：原图 ≤ 水印 ≤ 标注+水印（标注版最新=相册最前）。
     */
    private suspend fun saveConfirmed(
        tempFile: File,
        photo: Bitmap,
        annotated: Bitmap,
        frameRotation: Int,
        wmState: WatermarkState,
        dyn: DynamicValues,
        anns: List<CameraUiState.PhotoAnnotation>,
        texts: List<CameraUiState.TextItem>,
    ) {
        // v0.6.63：图片水印也算水印（只剩图片字段时必须烧录）
        val noWatermark = !wmState.hasVisibleFields(wmState.navigationStamp(dyn))
        val takenAt = System.currentTimeMillis()
        // 防伪码（v0.6.16）：photo 是未经水印/批注的原始画面——忽略水印、无视批注都由
        // 这一点保证；防伪码本身在 drawOnCanvas 里画到右下角。手动码优先。
        val antiFakeCode = antiFakeCodeFor(wmState, photo, dyn)
        // 全屏水印的"保留一张无水印照片"（v0.6.62，用户需求 2026-12-08）
        val fs = container.repository.fullScreenWatermark.value
        val keepClean = fs.enabled && fs.keepCleanCopy
        fun burn(src: Bitmap, withFullScreen: Boolean = true): Bitmap {
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawBitmap(src, 0f, 0f, null)
            WatermarkRenderer.drawOnCanvas(
                canvas, src.width, src.height,
                wmState, dyn, wmState.rotationDeg, frameRotation,
                backdrop = src,
                gravityAnchor = true,
                antiFakeCode = antiFakeCode,
                // 显式传：false 时跳过全屏平铺（其余水印/角标照画）
                fullScreenWatermark = if (withFullScreen) fs else fs.copy(enabled = false),
            )
            return out
        }
        val saveOriginal = container.repository.saveOriginal.value
        val pName = currentProjectName()
        if (saveOriginal) {
            runCatching { MediaSaver.saveBitmap(context, photo, takenAt, treeUri = saveTreeUri(), projectName = pName) }
        }
        if (noWatermark && antiFakeCode == null && !(wmState.marksEnabled && wmState.brandBadge) &&
            !fs.enabled
        ) {
            // 水印全关且防伪码/品牌角标都关：成片=画面本身；存标注版一张（+可选原图）
            MediaSaver.saveBitmap(context, annotated, takenAt + 1000, treeUri = saveTreeUri(), projectName = pName)
            tempFile.delete()
            return
        }
        val wmOnPhoto = burn(photo)
        MediaSaver.saveBitmap(context, wmOnPhoto, takenAt + 1000, treeUri = saveTreeUri(), projectName = pName)
        wmOnPhoto.recycle()
        // 标注+水印版：先烧水印，再在**水印之上**画标注（与确认预览层级一致，用户拍板 2026-10-16）
        val hasAnnotations = anns.isNotEmpty() || texts.isNotEmpty()
        if (hasAnnotations) {
            val wmBase = burn(photo)
            val overlay = drawAnnotations(wmBase, anns, texts)
            MediaSaver.saveBitmap(context, overlay, takenAt + 2000, treeUri = saveTreeUri(), projectName = pName)
            overlay.recycle()
            if (wmBase !== overlay) wmBase.recycle()
        }
        // 多存一张「没有全屏水印」的成片（v0.6.62）：内容与主成片一致（有标注就连标注一起），
        // 只少那层平铺底纹；时间戳取中间值，相册里排在主成片之后、原图之前。
        // 语义按用户拍板「只要开了这个开关就保留两张」——不做"两张是否相同"的判断。
        if (keepClean) {
            val cleanBase = burn(photo, withFullScreen = false)
            val clean = if (hasAnnotations) drawAnnotations(cleanBase, anns, texts) else cleanBase
            MediaSaver.saveBitmap(context, clean, takenAt + 500, treeUri = saveTreeUri(), projectName = pName)
            if (clean !== cleanBase) clean.recycle()
            cleanBase.recycle()
        }
        tempFile.delete()
    }

    /**
     * 拍照合成流程（计划书 5.1）：采样解码 -> EXIF 转正 -> 烧录水印 -> 存 MediaStore -> 删临时。
     * frameRotation 为屏幕系→成片系的换算角（只由持机方向决定，不能用 EXIF——EXIF 含传感器基准角）。
     * mirror（v0.6.52）= 成片是否水平翻转，与取景器的翻转保持一致。
     */
    private suspend fun burnAndSave(
        tempFile: File,
        frameRotation: Int,
        mirror: Boolean,
        effective: WatermarkState,
        capturedValues: DynamicValues,
    ) {
        val upright = decodeUpright(tempFile, mirror = mirror)
        // 水印全关时成片=原图：只保存一张（即使"保存原图"开着也不重复存两张）；
        // 但防伪码或品牌角标开着时仍须走烧录路径（右下角要印东西）。
        // v0.6.63：图片水印也是水印——只剩图片字段时同样必须烧录
        val noWatermark = !effective.hasVisibleFields(effective.navigationStamp(capturedValues))
        // 右下角总开关（v0.6.57，用户需求 2026-12-05）：关掉后防伪码/角标都不画，守卫里也不能算它们
        val marksOn = effective.marksEnabled
        val antiFakeOn = marksOn && effective.antiFake
        // 品牌角标（v0.6.31）：默认开，必须算进守卫，否则全字段关闭时角标被跳过
        val badgeOn = marksOn && effective.brandBadge
        // 全屏水印（v0.6.55）：开着也要走烧录路径，否则全字段关闭时它会被跳过
        val fullScreenOn = container.repository.fullScreenWatermark.value.enabled
        if (noWatermark && !antiFakeOn && !badgeOn && !fullScreenOn) {
            MediaSaver.saveBitmap(context, upright, System.currentTimeMillis(), treeUri = saveTreeUri(), projectName = currentProjectName())
            upright.recycle()
            tempFile.delete()
            return
        }
        // 水印版先存（占主文件名），开启"保存原图"时原图后存（同秒插入自动得 (1) 后缀），
        // 保证系统相册与 app 相册里水印版都排在原图前（用户确认 2026-10-11）
        val out = Bitmap.createBitmap(upright.width, upright.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(upright, 0f, 0f, null)
        // 防伪码（v0.6.16）：upright 未经水印/批注——忽略水印、无视批注都由此保证
        val antiFakeCode = antiFakeCodeFor(effective, upright, capturedValues)
        WatermarkRenderer.drawOnCanvas(
            canvas, upright.width, upright.height,
            effective, capturedValues, effective.rotationDeg, frameRotation,
            backdrop = upright,
            // 锚点为重力参照系：成片按方向元数据显示出来即重力系，直接落位不旋转
            // （九宫格「下方」=成片物理下方，与持机方向无关）；水印块旋转仍按 frameRotation 补偿
            gravityAnchor = true,
            antiFakeCode = antiFakeCode,
        )
        // 双张保存（用户确认 2026-10-11 最终语义：水印图=最新=相册第一张，原图第二张）：
        // ① 原图先插入占主文件名（系统相册实测把 (1) 排最前，维持该行为）
        // ② 水印版 DATE_TAKEN 晚 1 秒（MIUI 未覆盖时间时按时间排也是水印在前）
        val takenAt = System.currentTimeMillis()
        val pName = currentProjectName()
        if (container.repository.saveOriginal.value) {
            runCatching { MediaSaver.saveBitmap(context, upright, takenAt, treeUri = saveTreeUri(), projectName = pName) }
        }
        MediaSaver.saveBitmap(context, out, takenAt + 1000, treeUri = saveTreeUri(), projectName = pName)
        out.recycle()
        // 多存一张「没有全屏水印」的成片（v0.6.62，用户需求 2026-12-08）：普通水印、
        // 防伪码、品牌角标照画，只跳过全屏平铺那一层。时间戳取中间值 → 相册里排在
        // 主成片**之前**、原图之后（带全屏水印的那张仍是这一组里最新的）
        val fs = container.repository.fullScreenWatermark.value
        if (fs.enabled && fs.keepCleanCopy) {
            val clean = Bitmap.createBitmap(upright.width, upright.height, Bitmap.Config.ARGB_8888)
            val cleanCanvas = Canvas(clean)
            cleanCanvas.drawBitmap(upright, 0f, 0f, null)
            WatermarkRenderer.drawOnCanvas(
                cleanCanvas, upright.width, upright.height,
                effective, capturedValues, effective.rotationDeg, frameRotation,
                backdrop = upright,
                gravityAnchor = true,
                antiFakeCode = antiFakeCode,
                fullScreenWatermark = fs.copy(enabled = false),
            )
            MediaSaver.saveBitmap(context, clean, takenAt + 500, treeUri = saveTreeUri(), projectName = pName)
            clean.recycle()
        }
        upright.recycle()
        tempFile.delete()
    }

    /** 原图算指纹；导航码可能覆盖上部采样区，仅把码块合入取样，不修改原图和手动码。 */
    private fun antiFakeCodeFor(state: WatermarkState, pristine: Bitmap, values: DynamicValues): String? {
        if (!state.marksEnabled || !state.antiFake) return null
        val manual = state.antiFakeCode.trim()
        if (manual.length == AntiCounterfeit.LENGTH) return manual
        return runCatching {
            val stamp = state.navigationStamp(values) ?: return@runCatching AntiCounterfeit.compute(pristine)
            val w = pristine.width
            val h = pristine.height
            // 右下格避让品牌与防伪行。用空画布量出高度，其他八格不必测量。
            val inset = if (stamp.position == 8) {
                WatermarkRenderer.drawFrameMarks(Canvas(), w, h, state, AntiCounterfeit.PLACEHOLDER, null)
            } else 0f
            val patch = NavigationQrRenderer.fingerprintOverlay(
                pristine, stamp.url, stamp.position, inset, stamp.style,
                fixedFonts = TemplateFonts.enabled(state.style.layout),
            )
            try {
                AntiCounterfeit.compute(pristine, patch)
            } finally {
                patch?.bitmap?.recycle()
            }
        }.getOrNull()
    }

    /** 拍照保存成功后计数 +1（本次成片显示拍照时的值，下一次拍摄递增） */    private fun incrementCount() = container.repository.update { st ->
        st.copy(
            fields = st.fields.map { f ->
                if (f.type == FieldType.COUNT && f.enabled) {
                    f.copy(value = ((f.value.filter { it.isDigit() }.toIntOrNull() ?: 0) + 1).toString())
                } else {
                    f
                }
            },
        )
    }

    // ---------- 录像 ----------
    /**
     * 开始录像。拍照模式下长按快捷录像会先切到录像模式并重绑，再启动录制。
     */
    fun startRecording(withAudio: Boolean, quick: Boolean) {
        val st = _ui.value
        if (!st.canChangeFrameRatio || st.collageMode || cameraPaused) return
        val e = engine
        if (e == null) {
            _ui.update { it.copy(toast = I18n.t("相机未就绪")) }
            return
        }
        if (quick && !st.videoMode) {
            setVideoMode(true)
        }
        // 当前镜头可能不支持录像，绑定失败时已经切回拍照。
        if (!_ui.value.videoMode) return
        val file = File(context.cacheDir, "video_${System.currentTimeMillis()}.mp4")
        pendingVideoFile = file
        val startAt = System.currentTimeMillis()
        val timeline = mutableListOf(startAt to quantizedRoll.value)
        videoWatermarkSnapshot = VideoSnapshot(
            effectiveWatermark.value,
            dynamic.value.copy(navigationFix = locationSource.captureNavigationFix()),
            frameRotationFor(quantizedRoll.value),
            startAt,
            timeline,
        )
        // 录像期间记录重力方向变化（量化跳变才追加），供烧录时与预览同步
        rollTimelineJob?.cancel()
        rollTimelineJob = viewModelScope.launch {
            quantizedRoll.collect { roll ->
                if (roll != timeline.last().second) timeline.add(System.currentTimeMillis() to roll)
            }
        }
        _ui.update { it.copy(capturing = true) }
        val rec = e.startRecording(file, withAudio) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    // 屏保计时从真正开录算起（用户需求：开始录像超 1 分钟没人操作）
                    lastInteractionAt = SystemClock.elapsedRealtime()
                    _ui.update { it.copy(recording = true) }
                    startTimer()
                    startScreenSaverWatch()
                }

                is VideoRecordEvent.Finalize -> {
                    stopTimer()
                    stopScreenSaverWatch()
                    rollTimelineJob?.cancel()
                    _ui.update { it.copy(recording = false, capturing = false) }
                    val f = pendingVideoFile
                    pendingVideoFile = null
                    activeRecording = null
                    viewModelScope.launch(Dispatchers.IO) {
                        if (event.hasError()) {
                            f?.delete()
                            _ui.update { it.copy(toast = I18n.t("录像失败（错误码 {code}）").replace("{code}", "${event.error}")) }
                        } else if (f != null) {
                            saveVideoWithWatermark(f)
                        }
                    }
                }

                else -> Unit
            }
        }
        if (rec == null) {
            pendingVideoFile = null
            _ui.update { it.copy(capturing = false, toast = I18n.t("录像启动失败")) }
        } else {
            activeRecording = rec
        }
    }

    fun stopRecording() {
        activeRecording?.stop()
    }

    /**
     * 录像落盘：优先离线转码烧入水印（与预览同一渲染引擎），合成失败降级保存无水印原片。
     */
    private suspend fun saveVideoWithWatermark(source: File) {
        val snapshot = videoWatermarkSnapshot
        videoWatermarkSnapshot = null
        val hasWatermark = snapshot?.state?.fields?.any { it.enabled } == true
        var saved: android.net.Uri? = null
        var watermarked = false

        if (hasWatermark && snapshot != null) {
            _ui.update { it.copy(toast = I18n.t("正在为视频合成水印…")) }
            val burned = runCatching {
                VideoWatermarker.burn(
                    context, source, snapshot.state, snapshot.dynamic,
                    snapshot.frameRotation, snapshot.startEpochMs, snapshot.rollTimeline,
                )
            }.onFailure { t -> Log.w("CameraVM", "watermark burn failed", t) }
                .getOrNull()
            if (burned != null) {
                val takenAt = System.currentTimeMillis()
                val pName = currentProjectName()
                // 原图先存（主文件名）；水印版 DATE_TAKEN 晚 1 秒（水印=最新，与照片语义一致）
                var originalSaved = false
                if (container.repository.saveOriginal.value) {
                    originalSaved = runCatching {
                        MediaSaver.saveVideoFile(context, source, takenAt, treeUri = saveTreeUri(), projectName = pName)
                    }.isSuccess
                }
                saved = runCatching { MediaSaver.saveVideoFile(context, burned, takenAt + 1000, treeUri = saveTreeUri(), projectName = pName) }.getOrNull()
                watermarked = saved != null
                if (saved == null && originalSaved) {
                    _ui.update { it.copy(toast = I18n.t("水印视频保存失败，已保留原片")) }
                }
            }
            if (saved == null) {
                _ui.update { it.copy(toast = I18n.t("水印合成失败，已保存无水印视频")) }
            }
        }
        if (saved == null) {
            saved = runCatching { MediaSaver.saveVideoFile(context, source, treeUri = saveTreeUri(), projectName = currentProjectName()) }.getOrNull()
        }

        if (saved != null) {
            _mediaVersion.value += 1
            if (watermarked) {
                _ui.update { it.copy(toast = I18n.t("水印视频已保存")) }
            }
        } else {
            _ui.update { it.copy(toast = I18n.t("保存失败")) }
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        _ui.update { it.copy(recordingSeconds = 0) }
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000)
                _ui.update { it.copy(recordingSeconds = it.recordingSeconds + 1) }
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    fun consumeToast() {
        _ui.update { it.copy(toast = null) }
    }

    fun showToast(message: String?) {
        _ui.update { it.copy(toast = message) }
    }

    // ==================== 拼图模式（v0.6.19，用户需求 2026-11-09） ====================

    /** 连拍原始 JPEG 目录：不跨进程，启动/退出/保存后清空 */
    private val collageDir: File by lazy {
        File(context.cacheDir, "collage").apply { mkdirs() }
    }

    /** 连拍序号（文件名用，避免同毫秒碰撞） */
    private var collageSeq = 0L

    /** 正在进行的拼图保存任务（取消按钮 cancel 它） */
    private var collageSaveJob: kotlinx.coroutines.Job? = null

    private fun clearCollageDir() {
        runCatching {
            collageDir.listFiles()?.forEach { it.delete() }
        }
    }

    /** 进入拼图模式：强制拍照模式（不录像），清空上次残留 */
    fun enterCollage() {
        val st = _ui.value
        if (st.recording || st.capturing || st.collageCapturing) return
        viewModelScope.launch(Dispatchers.IO) { clearCollageDir() }
        collageSeq = 0L
        setVideoMode(false)
        _ui.update {
            it.copy(
                collageMode = true,
                collageItems = emptyList(),
                collagePreviewOpen = false,
                collageCapturing = false,
                collageSaving = false,
                collageProgress = null,
            )
        }
    }

    /** 退出拼图模式（丢弃连拍缓存）。UI 侧负责二次确认（有照片时） */
    fun exitCollage() {
        _ui.update {
            it.copy(
                collageMode = false,
                collageItems = emptyList(),
                collagePreviewOpen = false,
                collageCapturing = false,
                collageSaving = false,
                collageProgress = null,
            )
        }
        viewModelScope.launch(Dispatchers.IO) { clearCollageDir() }
    }

    fun setCollagePreviewOpen(open: Boolean) {
        _ui.update { it.copy(collagePreviewOpen = open) }
    }

    /**
     * 拼图模式快门（用户拍板 B 语义）：原始 JPEG 落 cacheDir/collage/，
     * 并**冻结拍摄瞬间的水印状态与动态值**——中途改水印只影响之后的照片，
     * 预览弹窗提供「同步当前水印」手动统一。
     *
     * 此处不烧水印：烧了就要再编码一次 JPEG，保存时又得解码 = 多一代损失。
     * 冻结的是"用哪份设置"，不是"何时编码"。
     */
    fun takeCollagePhoto() {
        val st = _ui.value
        if (!st.collageMode || st.collageCapturing || st.collageSaving) return
        val e = engine ?: run {
            _ui.update { it.copy(toast = I18n.t("相机未就绪")) }
            return
        }
        _ui.update { it.copy(collageCapturing = true) }
        playShutterIfNeeded()
        val frameRotation = frameRotationFor(quantizedRoll.value)
        val roll = quantizedRoll.value
        // 先落 cacheDir 根，成功后再移进 collage 目录（避免失败留脏文件）
        val temp = File(context.cacheDir, "collage_${System.currentTimeMillis()}_${collageSeq}.jpg")
        // 快门瞬间冻结（与拍照确认页同款语义）
        val frozenWatermark = effectiveWatermark.value
        val frozenDynamic = dynamic.value.copy(navigationFix = locationSource.captureNavigationFix())
        // 成片镜像（v0.6.52）：同样在快门瞬间定格，逐张随当时的镜头/开关
        val frozenMirror = mirrorFor(e.frontCamera)
        e.takePhoto(temp) { ok ->
            if (!ok) {
                temp.delete()
                _ui.update { it.copy(collageCapturing = false, toast = I18n.t("拍照失败")) }
                return@takePhoto
            }
            _ui.update { it.copy(shutterTick = it.shutterTick + 1) }
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val seq = ++collageSeq
                    val dest = File(collageDir, String.format(Locale.US, "%04d.jpg", seq))
                    if (dest.exists()) dest.delete()
                    if (!temp.renameTo(dest)) {
                        temp.copyTo(dest, overwrite = true)
                        temp.delete()
                    }
                    // 只读 bounds + EXIF，不解码像素（布局用）
                    val (w, h) = uprightSizeOf(dest)
                    val item = com.engcamera.data.CollageItem(
                        id = System.currentTimeMillis() * 1000 + seq,
                        file = dest,
                        watermark = frozenWatermark,
                        dynamic = frozenDynamic,
                        frameRotation = frameRotation,
                        rotationDeg = roll.toFloat(),
                        uprightWidth = w,
                        uprightHeight = h,
                        mirror = frozenMirror,
                    )
                    _ui.update {
                        it.copy(collageItems = it.collageItems + item, collageCapturing = false)
                    }
                } catch (t: Throwable) {
                    t.printStackTrace()
                    temp.delete()
                    _ui.update {
                        it.copy(
                            collageCapturing = false,
                            toast = I18n.t("拍照失败：{msg}").replace("{msg}", t.message ?: ""),
                        )
                    }
                }
            }
        }
    }

    /** 读取转正后的像素尺寸（inJustDecodeBounds + EXIF，不解码像素） */
    private fun uprightSizeOf(file: File): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        val w = opts.outWidth.coerceAtLeast(1)
        val h = opts.outHeight.coerceAtLeast(1)
        val deg = runCatching { MediaSaver.exifDegrees(file.absolutePath) }.getOrDefault(0)
        return if (deg == 90 || deg == 270) h to w else w to h
    }

    /**
     * 从相册选图加入拼图（v0.6.32，用户需求 2026-11-15）：可以边拍边加边拼。
     *
     * 相册图**不烧水印**（用户明确要求：相册里什么样拼图里就什么样），
     * 所以只把文件拷进 collage 缓存目录 + 读尺寸，watermark/dynamic 存当前值占位。
     */
    fun onCollagePicked(uris: List<Uri>) {
        val st = _ui.value
        if (!st.collageMode || st.collageSaving || uris.isEmpty()) return
        _ui.update {
            it.copy(
                toast = I18n.t("正在导入 {n} 张图片…").replace("{n}", "${uris.size}"),
            )
        }
        // 占位值：相册图不渲染水印，但 CollageItem 字段非空，存一份当前状态即可
        val placeholderWatermark = effectiveWatermark.value
        val placeholderDynamic = dynamic.value
        viewModelScope.launch(Dispatchers.IO) {
            val added = mutableListOf<com.engcamera.data.CollageItem>()
            var failed = 0
            uris.forEach { uri ->
                runCatching {
                    val seq = ++collageSeq
                    val dest = File(collageDir, String.format(Locale.US, "g_%04d.%s", seq, extOf(uri)))
                    context.contentResolver.openInputStream(uri)?.use { ins ->
                        dest.outputStream().use { outs -> ins.copyTo(outs) }
                    } ?: error("open failed")
                    val (w, h) = uprightSizeOf(dest)
                    if (w <= 1 || h <= 1) {
                        dest.delete()
                        error("decode failed")
                    }
                    com.engcamera.data.CollageItem(
                        id = System.currentTimeMillis() * 1000 + seq,
                        file = dest,
                        watermark = placeholderWatermark,
                        dynamic = placeholderDynamic,
                        frameRotation = 0,
                        rotationDeg = 0f,
                        uprightWidth = w,
                        uprightHeight = h,
                        fromGallery = true,
                    )
                }.onSuccess { added += it }.onFailure {
                    it.printStackTrace()
                    failed++
                }
            }
            if (added.isEmpty()) {
                _ui.update { it.copy(toast = I18n.t("图片读取失败")) }
                return@launch
            }
            _ui.update { s ->
                s.copy(
                    collageItems = s.collageItems + added,
                    toast = if (failed > 0) {
                        I18n.t("已添加 {n} 张，{f} 张读取失败")
                            .replace("{n}", "${added.size}")
                            .replace("{f}", "$failed")
                    } else {
                        I18n.t("已添加 {n} 张图片").replace("{n}", "${added.size}")
                    },
                )
            }
        }
    }

    /** 相册 URI 的落盘扩展名（按 MIME 猜，解码按内容不按扩展名） */
    private fun extOf(uri: Uri): String {
        val mime = runCatching {
            context.contentResolver.getType(uri)
        }.getOrNull()?.lowercase(Locale.US) ?: ""
        return when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("heic") || mime.contains("heif") -> "heic"
            else -> "jpg"
        }
    }

    /** 删除一张连拍（UI 侧二次确认由调用方负责） */
    fun deleteCollageItem(id: Long) {
        val target = _ui.value.collageItems.firstOrNull { it.id == id } ?: return
        _ui.update { s -> s.copy(collageItems = s.collageItems.filterNot { it.id == id }) }
        viewModelScope.launch(Dispatchers.IO) { runCatching { target.file.delete() } }
    }

    /** 拖动换位 */
    fun moveCollageItem(from: Int, to: Int) {
        _ui.update { s ->
            val list = s.collageItems.toMutableList()
            if (from !in list.indices || to !in list.indices || from == to) return@update s
            val item = list.removeAt(from)
            list.add(to, item)
            s.copy(collageItems = list)
        }
    }

    /**
     * 同步当前水印（用户拍板：手动触发，二次确认）：把已拍照片冻结的状态
     * 全部换成仓库当前状态。B 语义的逃生口——改完水印发现前几张还是旧内容时用。
     */
    fun syncCollageWatermark() {
        val cur = effectiveWatermark.value
        _ui.update { s ->
            // 相册导入的图本来就不烧水印，跳过它们（改了也没用）
            s.copy(collageItems = s.collageItems.map { if (it.fromGallery) it else it.copy(watermark = cur) })
        }
        _ui.update { it.copy(toast = I18n.t("已同步水印")) }
    }

    /**
     * 合成保存拼图（用户需求 2026-11-09）。
     *
     * 内存策略：只读 bounds 算版式 → 若总像素超预算整体等比缩 → 建画布 →
     * **逐张**解码/烧水印/贴图/回收，峰值 = 画布 + 单张。全程只编码一次（q98）。
     *
     * 可取消（用户需求 2026-11-10）：张数多时合成耗时很长，进度弹窗提供取消按钮。
     * 取消后丢弃画布、保留连拍缓存（用户可以重来），回到拼图模式。
     */
    fun saveCollage() {
        val st = _ui.value
        if (!st.collageMode || st.collageSaving) return
        val items = st.collageItems
        if (items.isEmpty()) {
            // 没拍照就点确认 = 退出拼图模式（用户需求）
            exitCollage()
            return
        }
        val settings = container.repository.collage.value
        _ui.update {
            it.copy(
                collageSaving = true,
                collageProgress = I18n.t("正在生成拼图…"),
                collageProgressFraction = 0f,
            )
        }
        collageSaveJob = viewModelScope.launch(Dispatchers.IO) {
            var page: Bitmap? = null
            try {
                // 预算 = 堆上限 × 50%，并封顶 72MP。
                // 实测（imgcache/_analysis/collage_math2.py）：这个档位下最常见的
                // 「2 列 4 张」（71.4MP）与「1 列 4 张」（55.9MP）都保持原生分辨率零缩放；
                // 画布 272MB + 单张解码 ≈ 320MB，512MB 堆留 190MB 给编码缓冲，安全
                val maxPixels = minOf(
                    (Runtime.getRuntime().maxMemory() * 0.50).toLong(),
                    72_000_000L,
                )
                val layout = CollageRenderer.layout(items, settings.columns, settings, maxPixels)
                ensureActive()
                page = Bitmap.createBitmap(layout.pageW, layout.pageH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(page)
                canvas.drawColor(android.graphics.Color.WHITE)

                // 页眉（红头带/分隔线/信息行）
                CollageRenderer.drawHeader(canvas, layout, settings.template)

                // 逐格：解码 → 转正 → 烧该张冻结的水印 → 贴图 → 回收
                items.forEachIndexed { idx, item ->
                    // 每张开始前检查取消：单张解码+烧水印可能耗时数秒，
                    // 检查粒度放在张级足够，且不引入逐像素开销
                    ensureActive()
                    _ui.update {
                        it.copy(
                            collageProgress = I18n.t("正在处理 {a}/{b}")
                                .replace("{a}", "${idx + 1}")
                                .replace("{b}", "${items.size}"),
                            // 前 85% 给逐张合成，后 15% 给编码落盘
                            collageProgressFraction = (idx.toFloat() / items.size) * 0.85f,
                        )
                    }
                    val rect = layout.cellRect(idx)
                    val bmp = decodeForCell(item, rect.width(), rect.height()) ?: return@forEachIndexed
                    // 模糊底必须用**未烧水印的干净原图**生成（用户反馈 2026-11-15：
                    // 之前用烧过水印的位图做模糊，背景里会出现一份重复的水印文字）。
                    // 所以在 drawOnCanvas 之前先取模糊副本，画完再由 finally 统一回收
                    val blurBg = if (layout.fixedGrid && layout.fill == com.engcamera.data.CellFill.BLUR) {
                        runCatching { blurForFill(bmp) }.getOrNull()
                    } else {
                        null
                    }
                    try {
                        // 烧水印：用该张冻结的 state/dynamic（B 语义），几何与 burnAndSave 一致。
                        // 直接在照片位图上画（bmp 内容即照片本体，无需再拷一层）。
                        // 相册导入的图**不烧水印**（用户需求 2026-11-15：相册里什么样就是什么样）
                        if (!item.fromGallery) {
                            val antiFake = antiFakeCodeFor(item.watermark, bmp, item.dynamic)
                            WatermarkRenderer.drawOnCanvas(
                                Canvas(bmp),
                                bmp.width, bmp.height,
                                item.watermark, item.dynamic,
                                item.rotationDeg, item.frameRotation,
                                backdrop = bmp,
                                gravityAnchor = true,
                                antiFakeCode = antiFake,
                            )
                        }
                        if (layout.fixedGrid) {
                            // 新版固定 3:4 等格：先铺格子留白填充（干净原图的模糊底），
                            // 再等比内嵌**已烧水印**的照片
                            drawCellFill(canvas, rect, blurBg, layout.fill)
                            val dst = fitInside(bmp.width, bmp.height, rect)
                            canvas.drawBitmap(bmp, null, dst, Paint().apply {
                                isFilterBitmap = true
                                isAntiAlias = true
                            })
                        } else {
                            // 旧版原尺寸并排：格子已按该张宽高比算好，fitCenter 落位，
                            // 偏差在 1~2px 内，视觉上等于无白边
                            val dst = fitCenter(bmp.width, bmp.height, rect)
                            canvas.drawBitmap(bmp, null, dst, Paint().apply {
                                isFilterBitmap = true
                                isAntiAlias = true
                            })
                        }
                    } finally {
                        blurBg?.recycle()
                        bmp.recycle()
                    }
                }

                // 页脚（备注折行 + 落款）
                CollageRenderer.drawFooter(canvas, layout, settings.template)
                ensureActive()

                _ui.update {
                    it.copy(
                        collageProgress = I18n.t("正在保存…"),
                        collageProgressFraction = 0.9f,
                    )
                }
                MediaSaver.saveBitmap(
                    context, page, treeUri = saveTreeUri(),
                    projectName = currentProjectName(), quality = 98,
                )
                page.recycle()
                page = null

                // 保存成功：清空缓存、张数归零、留在拼图模式（"从零开始"）
                clearCollageDir()
                collageSeq = 0L
                _mediaVersion.value += 1
                _ui.update {
                    it.copy(
                        collageItems = emptyList(),
                        collagePreviewOpen = false,
                        collageSaving = false,
                        collageProgress = null,
                        collageProgressFraction = 0f,
                        toast = if (layout.clamped) {
                            I18n.t("拼图已保存（{w}×{h}）")
                                .replace("{w}", "${layout.pageW}")
                                .replace("{h}", "${layout.pageH}")
                        } else {
                            I18n.t("拼图已保存")
                        },
                    )
                }
            } catch (c: kotlinx.coroutines.CancellationException) {
                // 用户取消：丢弃画布、保留连拍缓存让他重来（不清缓存！）
                page?.recycle()
                _ui.update {
                    it.copy(
                        collageSaving = false,
                        collageProgress = null,
                        collageProgressFraction = 0f,
                        toast = I18n.t("已取消保存"),
                    )
                }
                throw c
            } catch (t: Throwable) {
                t.printStackTrace()
                page?.recycle()
                _ui.update {
                    it.copy(
                        collageSaving = false,
                        collageProgress = null,
                        collageProgressFraction = 0f,
                        toast = I18n.t("保存失败：{msg}").replace("{msg}", t.message ?: I18n.t("未知错误")),
                    )
                }
            } finally {
                collageSaveJob = null
            }
        }
    }

    /** 取消拼图保存（进度弹窗的取消按钮）。丢弃画布、保留连拍缓存 */
    fun cancelCollageSave() {
        collageSaveJob?.cancel()
        collageSaveJob = null
    }

    /**
     * 解码一张连拍到接近目标尺寸（采样降载），并按 EXIF 转正。
     * 注意：烧水印需要"未加水印"的原始位图，所以这里返回的是转正后的纯照片。
     */
    private fun decodeForCell(item: com.engcamera.data.CollageItem, targetW: Int, targetH: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(item.file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            // 目标尺寸按转正后算，采样时用原始尺寸比较即可（采样是 2 的幂，误差可接受）
            while (bounds.outWidth / (sample * 2) >= targetW &&
                bounds.outHeight / (sample * 2) >= targetH
            ) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                // 必须可变：水印直接烧在这张位图上（BitmapFactory 默认给不可变位图，
                // Canvas(immutable) 会抛 IllegalStateException）。inMutable 省掉
                // 一次全分辨率拷贝——拼图逐格处理，拷贝次数直接决定峰值内存
                inMutable = true
            }
            val src = BitmapFactory.decodeFile(item.file.absolutePath, opts) ?: return@runCatching null
            val deg = runCatching { MediaSaver.exifDegrees(item.file.absolutePath) }.getOrDefault(0)
            // 成片镜像（v0.6.52）：与取景器同一个开关，按快门瞬间定格在 item.mirror 上
            if (deg == 0 && !item.mirror) {
                // inMutable 在个别解码器上仍可能返回不可变位图，兜底拷一份可变的
                if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true).also { src.recycle() }
            } else {
                val m = Matrix().apply {
                    if (deg != 0) postRotate(deg.toFloat())
                    if (item.mirror) postScale(-1f, 1f)
                }
                Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also {
                    if (it !== src) src.recycle()
                }
            }
        }.getOrNull()
    }

    /** 等比放进目标矩形并居中（不裁切、不放大超出） */
    private fun fitCenter(srcW: Int, srcH: Int, dst: android.graphics.Rect): android.graphics.RectF {
        if (srcW <= 0 || srcH <= 0) return android.graphics.RectF(dst)
        val sc = minOf(dst.width().toFloat() / srcW, dst.height().toFloat() / srcH)
        val w = srcW * sc
        val h = srcH * sc
        val left = dst.left + (dst.width() - w) / 2f
        val top = dst.top + (dst.height() - h) / 2f
        return android.graphics.RectF(left, top, left + w, top + h)
    }

    /**
     * 新版固定等格的「等比内嵌」落位（v0.6.26）：**不放大**，只缩小。
     *
     * 与 fitCenter 的区别：格子是 3:4 固定比例，横图内嵌后上下留白、竖图正好填满；
     * 但解码位图可能比格子大（inSampleSize 只到 2 的幂），也可能略小。这里统一按
     * 「只缩不放」——参考图里照片宽度恒等于格子宽度（内嵌即贴左右边），所以
     * 优先按宽度对齐，高度居中。
     */
    private fun fitInside(srcW: Int, srcH: Int, dst: android.graphics.Rect): android.graphics.RectF {
        if (srcW <= 0 || srcH <= 0) return android.graphics.RectF(dst)
        val sc = minOf(dst.width().toFloat() / srcW, dst.height().toFloat() / srcH)
        val w = srcW * sc
        val h = srcH * sc
        val left = dst.left + (dst.width() - w) / 2f
        val top = dst.top + (dst.height() - h) / 2f
        return android.graphics.RectF(left, top, left + w, top + h)
    }

    /**
     * 铺格子留白（v0.6.26，按模板选择）：
     * - [CellFill.GRAY]：浅灰实色 #F0F0F0（今日系参考图，实测 RGB 240,240,240）
     * - [CellFill.BLUR]：**干净原图**的模糊副本放大铺满（马克系参考图）
     * - 其余：不铺（旧版布局走不到这里）
     *
     * [blurBg] 由调用方在**烧水印之前**生成（用未烧水印的原图），本函数只负责贴图。
     * 早期版本在这里直接拿烧过水印的位图做模糊，导致背景里出现一份重复的水印文字
     * （用户反馈 2026-11-15）。传 null 表示模糊失败，退回灰底。
     */
    private fun drawCellFill(
        canvas: Canvas,
        rect: android.graphics.Rect,
        blurBg: Bitmap?,
        fill: com.engcamera.data.CellFill,
    ) {
        when (fill) {
            com.engcamera.data.CellFill.GRAY -> {
                canvas.drawRect(
                    rect.left.toFloat(), rect.top.toFloat(),
                    rect.right.toFloat(), rect.bottom.toFloat(),
                    Paint().apply { color = CollageRenderer.FILL_GRAY },
                )
            }

            com.engcamera.data.CellFill.BLUR -> {
                // 模糊底只在**本格内**铺：cover 语义会把图放大到溢出格子边界，
                // 不裁剪就会盖到相邻照片上（用户实测反馈 2026-11-15）
                canvas.save()
                canvas.clipRect(
                    rect.left.toFloat(), rect.top.toFloat(),
                    rect.right.toFloat(), rect.bottom.toFloat(),
                )
                if (blurBg != null) {
                    val cover = coverRect(blurBg.width, blurBg.height, rect)
                    canvas.drawBitmap(blurBg, null, cover, Paint().apply {
                        isFilterBitmap = true
                        isAntiAlias = true
                    })
                } else {
                    // 模糊失败退回灰底（保证不出现白边）
                    canvas.drawRect(
                        rect.left.toFloat(), rect.top.toFloat(),
                        rect.right.toFloat(), rect.bottom.toFloat(),
                        Paint().apply { color = CollageRenderer.FILL_GRAY },
                    )
                }
                canvas.restore()
            }

            com.engcamera.data.CellFill.NONE -> Unit
        }
    }

    /**
     * 生成一张模糊副本（格子留白 BLUR 填充的采样源；调用方负责回收）。
     *
     * 做法：先缩到长边 ~160px，再在这么小的图上做两趟盒式模糊（横/纵各一遍），
     * 最后靠绘制时的双线性放大补足平滑度。全程 O(小图面积)，与照片原生分辨率无关。
     *
     * 强度（用户两轮反馈 2026-11-15「拉太糊了不好看」→「再调小一点」）：
     * 48px+r2（只剩色块）→ 110px+r1 → 现在 **160px+r1**，背景仍明显虚化但保留
     * 场景结构，看得出是同一张照片。
     */
    private fun blurForFill(photo: Bitmap): Bitmap? {
        val maxDim = 160
        val sc = maxDim.toFloat() / maxOf(photo.width, photo.height)
        val tw = (photo.width * sc).roundToInt().coerceAtLeast(2)
        val th = (photo.height * sc).roundToInt().coerceAtLeast(2)
        val scaled = Bitmap.createScaledBitmap(photo, tw, th, true)
        // 尺寸恰好相同时 createScaledBitmap 会原样返回入参——绝不能把调用方的照片位图
        // 当模糊副本交回去（调用方会 recycle 它，随后的照片贴图就读到已回收的位图），
        // 这里拷一份独立可变副本
        val small = if (scaled === photo) {
            photo.copy(Bitmap.Config.ARGB_8888, true) ?: return null
        } else {
            scaled
        }
        if (!small.isMutable) {
            val copy = small.copy(Bitmap.Config.ARGB_8888, true) ?: return null
            if (small !== scaled) small.recycle() else scaled.recycle()
            return blurInPlace(copy)
        }
        return blurInPlace(small)
    }

    /** 对一张小图原地做两趟盒式模糊（横 + 纵），返回同一实例 */
    private fun blurInPlace(small: Bitmap): Bitmap {
        val w = small.width
        val h = small.height
        val src = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
        val tmp = IntArray(w * h)
        boxBlurPass(src, tmp, w, h, radius = 1, horizontal = true)
        boxBlurPass(tmp, src, w, h, radius = 1, horizontal = false)
        small.setPixels(src, 0, w, 0, 0, w, h)
        return small
    }

    /** 一趟盒式模糊（horizontal=true 横方向，否则纵方向） */
    private fun boxBlurPass(
        input: IntArray,
        output: IntArray,
        w: Int,
        h: Int,
        radius: Int,
        horizontal: Boolean,
    ) {
        val outer = if (horizontal) h else w
        val inner = if (horizontal) w else h
        for (o in 0 until outer) {
            for (i in 0 until inner) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                for (d in -radius..radius) {
                    val j = (i + d).coerceIn(0, inner - 1)
                    val idx = if (horizontal) o * w + j else j * w + o
                    val px = input[idx]
                    a += (px ushr 24) and 0xFF
                    r += (px shr 16) and 0xFF
                    g += (px shr 8) and 0xFF
                    b += px and 0xFF
                    n++
                }
                val outIdx = if (horizontal) o * w + i else i * w + o
                output[outIdx] = ((a / n) shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
    }

    /** cover 语义：铺满目标矩形（放大裁切，不改变宽高比） */
    private fun coverRect(srcW: Int, srcH: Int, dst: android.graphics.Rect): android.graphics.RectF {
        if (srcW <= 0 || srcH <= 0) return android.graphics.RectF(dst)
        val sc = maxOf(dst.width().toFloat() / srcW, dst.height().toFloat() / srcH)
        val w = srcW * sc
        val h = srcH * sc
        val left = dst.left + (dst.width() - w) / 2f
        val top = dst.top + (dst.height() - h) / 2f
        return android.graphics.RectF(left, top, left + w, top + h)
    }

    override fun onCleared() {
        if (anchorPersistJob?.isActive == true) {
            runCatching {
                kotlinx.coroutines.runBlocking { container.repository.persistStateToDisk() }
            }
        }
        qrPlugin.release()
        runCatching { shutterPlayer?.release() }
        shutterPlayer = null
        super.onCleared()
    }

    private companion object {
        /** 限制成片最大边长，防 OOM（计划书 9） */
        const val MAX_SIDE = 4096
        const val COOLDOWN_MS = 3_000L
        const val BUBBLE_AUTO_HIDE_MS = 8_000L
        /** 录像屏保触发空闲时长（用户需求 2026-11-22：开始录像超 1 分钟没人操作） */
        const val SCREEN_SAVER_IDLE_MS = 60_000L
        /** 视频扩展名（个别 provider 不给 MIME 时的兜底判定） */
        val VIDEO_EXTS = listOf(".mp4", ".mov", ".m4v", ".3gp", ".mkv", ".webm", ".avi", ".ts")
    }
}
