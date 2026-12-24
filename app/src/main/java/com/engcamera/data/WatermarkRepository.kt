package com.engcamera.data

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 全 app 共享的 DataStore（LocationSource 缓存也用它，避免多实例冲突） */
internal val Context.appDataStore by preferencesDataStore(name = "eng_camera")

/**
 * 水印模板持久化：字段、样式、位置、旋转角、重力开关；外加相册列数记忆。
 * 修改即时保存（对应 4.5 保存模板：点击保存或退出编辑器时自动保存）。
 */
class WatermarkRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // v2 键：v0.1.0 的旧默认（顶部居中、重力关闭）与新版语义不同，直接启用新默认
    private val stateKey = stringPreferencesKey("watermark_state_v2")
    private val columnsKey = intPreferencesKey("gallery_columns_v2") // v2：默认 4 列，弃用旧的 3 列默认
    private val historyKey = stringPreferencesKey("field_history")
    private val saveOriginalKey = booleanPreferencesKey("save_original")
    private val projectsKey = stringPreferencesKey("projects_v1")
    private val shutterSoundKey = booleanPreferencesKey("shutter_sound")
    private val volumeShutterKey = booleanPreferencesKey("volume_shutter")
    private val delaySecondsKey = intPreferencesKey("delay_seconds")
    // 取景器辅助（v0.6.48，用户需求 2026-11-27）：构图线 / 水平仪，默认关、带记忆
    private val gridLinesKey = booleanPreferencesKey("grid_lines")
    private val levelGaugeKey = booleanPreferencesKey("level_gauge")
    // 前后摄镜像（v0.6.52，用户需求 2026-12-03）：取景器与成片一起水平翻转，默认关
    private val frontMirrorKey = booleanPreferencesKey("front_mirror")
    private val backMirrorKey = booleanPreferencesKey("back_mirror")
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val templatesKey = stringPreferencesKey("templates_v1") // 用户导入的水印模板
    private val templateOrderKey = stringPreferencesKey("template_order_v1")
    private val deletableMigratedKey = booleanPreferencesKey("deletable_migrated_v1")
    /** v0.6.68：图片水印位置从「相对水印块」改为「画面绝对坐标」的一次性迁移 */
    private val imageAbsPosMigratedKey = booleanPreferencesKey("image_abs_pos_migrated_v1")
    private val createTitleFromNameKey = booleanPreferencesKey("create_title_from_name")
    private val editorBackdropKey = booleanPreferencesKey("editor_backdrop")
    private val languageKey = stringPreferencesKey("app_language")
    private val photoConfirmKey = booleanPreferencesKey("photo_confirm")
    private val annotationToolKey = intPreferencesKey("annotation_tool")
    // 标注文字模板记忆（v0.6.43，用户需求 2026-11-23）：模板 + 文字色 + 背景色
    private val textTemplateKey = stringPreferencesKey("annotation_text_template")
    private val saveTreeUriKey = stringPreferencesKey("save_tree_uri")
    private val saveTreeNameKey = stringPreferencesKey("save_tree_name")
    private val defaultZoomKey = floatPreferencesKey("default_zoom_ratio")
    private val restoreLastZoomKey = booleanPreferencesKey("restore_last_zoom")
    private val lastZoomKey = floatPreferencesKey("last_zoom_ratio")
    // 镜头锁定（v0.6.39，Issue #3 用户需求 2026-11-22）：固定物理镜头，捏合只在
    // 当前镜头内电子变焦，不再自动切到更广镜头
    private val lensLockKey = booleanPreferencesKey("lens_locked")
    private val collageKey = stringPreferencesKey("collage_v1") // 拼图设置（v0.6.19）
    // 画质记忆（v0.6.26，用户反馈 2026-11-15「每次启动拍照画质都被重置成最高」）：
    // 照片存传感器尺寸，录像存档位（兼容原分辨率字符串），切换画面比例不改变用户选档。
    private val frameRatioKey = stringPreferencesKey("capture_frame_ratio")
    private val photoQualityKey = stringPreferencesKey("photo_quality_label")
    private val videoQualityKey = stringPreferencesKey("video_quality_label")
    // 全屏水印（v0.6.55，用户需求 2026-12-04）：全局一份、不分工程组
    private val fullScreenWatermarkKey = stringPreferencesKey("full_screen_watermark_v1")
    // v1 只保存文本，首次增删时迁移为带结构化地址的 v2。
    private val legacyPlaceHistoryKey = stringPreferencesKey("place_search_history_v1")
    private val placeSearchHistoryKey = stringPreferencesKey("place_search_history_v2")
    // 确认页水印编辑引导气泡「不再提示」（v0.6.56，用户需求 2026-12-05）
    private val editHintDismissedKey = booleanPreferencesKey("confirm_edit_hint_dismissed")
    // 图片水印「旋转缩放」拉杆的引导气泡「不再提示」（v0.6.62，用户需求 2026-12-09）
    private val imageHandleHintDismissedKey = booleanPreferencesKey("image_handle_hint_dismissed")

    private val _state = MutableStateFlow(WatermarkState())
    val state: StateFlow<WatermarkState> = _state.asStateFlow()

    private val _galleryColumns = MutableStateFlow(4)
    val galleryColumns: StateFlow<Int> = _galleryColumns.asStateFlow()

    /** 字段填写历史：标签 -> 最近填过的值（新在后，最多 50 条），用于编辑器快速填充 */
    private val _fieldHistory = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val fieldHistory: StateFlow<Map<String, List<String>>> = _fieldHistory.asStateFlow()

    /** 保存原图原视频：开启后拍照/录像同时保存无水印原片与水印成片（默认关） */
    private val _saveOriginal = MutableStateFlow(false)
    val saveOriginal: StateFlow<Boolean> = _saveOriginal.asStateFlow()

    /** 新建工程标题联动：新建工程组输入的工程名自动写入该工程水印标题（默认开） */
    private val _createTitleFromName = MutableStateFlow(true)
    val createTitleFromName: StateFlow<Boolean> = _createTitleFromName.asStateFlow()

    /** 取景器截帧作编辑器预览背景（默认开，用户拍板 2026-10-16） */
    private val _editorBackdrop = MutableStateFlow(true)
    val editorBackdrop: StateFlow<Boolean> = _editorBackdrop.asStateFlow()

    /** 拍照后确认（v193：默认开，拍摄后先预览标注再保存，用户拍板 2026-10-16） */
    private val _photoConfirm = MutableStateFlow(true)
    val photoConfirm: StateFlow<Boolean> = _photoConfirm.asStateFlow()

    /** 上次使用的标注工具（v195：跨照片/重启记忆，用户拍板 2026-10-16） */
    private val _annotationTool = MutableStateFlow(0)
    val annotationTool: StateFlow<Int> = _annotationTool.asStateFlow()

    /** 标注文字模板记忆（v0.6.43，用户需求 2026-11-23）：下次加字默认用这套模板/配色 */
    private val _textTemplate = MutableStateFlow(TextTemplateStyle())
    val textTemplate: StateFlow<TextTemplateStyle> = _textTemplate.asStateFlow()

    /** 拼图设置（v0.6.19：列数/模板/标题/字段，用户需求 2026-11-09 带记忆） */
    private val _collage = MutableStateFlow(CollageSettings())
    val collage: StateFlow<CollageSettings> = _collage.asStateFlow()

    /** 界面语言（v191：跟随系统/中文/English，用户拍板全量中英） */
    private val _languageMode = MutableStateFlow(com.engcamera.i18n.AppLanguageMode.SYSTEM)
    val languageMode: StateFlow<com.engcamera.i18n.AppLanguageMode> = _languageMode.asStateFlow()

    /** 快门声音：拍照时播放系统快门音（默认关，兼容部分地区法律） */
    private val _shutterSound = MutableStateFlow(false)
    val shutterSound: StateFlow<Boolean> = _shutterSound.asStateFlow()

    /** 音量键拍照：主界面音量键视同快门（默认开） */
    private val _volumeShutter = MutableStateFlow(true)
    val volumeShutter: StateFlow<Boolean> = _volumeShutter.asStateFlow()

    /** 延时拍照秒数（v0.6.47，用户需求 2026-11-27）：0=不延时，范围 0..999 */
    private val _delaySeconds = MutableStateFlow(0)
    val delaySeconds: StateFlow<Int> = _delaySeconds.asStateFlow()

    /** 构图线（v0.6.48，用户需求 2026-11-27）：取景框九宫格辅助线，默认关、带记忆 */
    private val _gridLines = MutableStateFlow(false)
    val gridLines: StateFlow<Boolean> = _gridLines.asStateFlow()

    /** 水平仪（v0.6.48，用户需求 2026-11-27）：取景框水平参考线，默认关、带记忆 */
    private val _levelGauge = MutableStateFlow(false)
    val levelGauge: StateFlow<Boolean> = _levelGauge.asStateFlow()

    /**
     * 前摄镜像（v0.6.52，用户需求 2026-12-03；v0.6.53 按用户直觉纠正语义）。
     *
     * 基准是**手机系统相机的自拍习惯**：关（默认）= 与系统相机自拍完全一致
     * （取景器镜像、成片也镜像）；开 = 左右取反（两者都不镜像）。
     */
    private val _frontMirror = MutableStateFlow(false)
    val frontMirror: StateFlow<Boolean> = _frontMirror.asStateFlow()

    /** 后摄镜像（v0.6.52）：关（默认）=不镜像；开=取景器与成片一起左右翻 */
    private val _backMirror = MutableStateFlow(false)
    val backMirror: StateFlow<Boolean> = _backMirror.asStateFlow()

    /**
     * 全屏水印（v0.6.55，用户需求 2026-12-04）：铺满画面的斜向平铺文字，默认关。
     * 全局一份、不分工程组；渲染侧同步读取 [FullScreenWatermarkStore]。
     */
    private val _fullScreenWatermark = MutableStateFlow(FullScreenWatermark())
    val fullScreenWatermark: StateFlow<FullScreenWatermark> = _fullScreenWatermark.asStateFlow()

    /** 更新全屏水印（每帧调参都写内存 + 同步给渲染侧；落盘由调用方防抖） */
    fun setFullScreenWatermark(value: FullScreenWatermark, persist: Boolean = true) {
        _fullScreenWatermark.value = value
        FullScreenWatermarkStore.set(value)
        if (persist) {
            scope.launch {
                context.appDataStore.edit { it[fullScreenWatermarkKey] = json.encodeToString(value) }
            }
        }
    }

    /** 全屏水印立即落盘（滑杆防抖用） */
    suspend fun persistFullScreenWatermark() {
        context.appDataStore.edit {
            it[fullScreenWatermarkKey] = json.encodeToString(_fullScreenWatermark.value)
        }
    }

    /** 复用历史时按当前的地址层级重新拼装，旧版记录和手输地址保留原文。 */
    private val _placeSearchHistory = MutableStateFlow<List<PlaceHistoryEntry>>(emptyList())
    val placeSearchHistory: StateFlow<List<PlaceHistoryEntry>> = _placeSearchHistory.asStateFlow()

    fun rememberPlaceSearch(entry: PlaceHistoryEntry) {
        if (entry.text.isBlank()) return
        savePlaceHistory(entry.prependTo(_placeSearchHistory.value))
    }

    fun removePlaceSearch(entry: PlaceHistoryEntry) {
        savePlaceHistory(_placeSearchHistory.value - entry)
    }

    private fun savePlaceHistory(entries: List<PlaceHistoryEntry>) {
        _placeSearchHistory.value = entries
        scope.launch {
            context.appDataStore.edit {
                // 快速连续删除时，始终落盘最新列表。
                it[placeSearchHistoryKey] = json.encodeToString(_placeSearchHistory.value)
                it.remove(legacyPlaceHistoryKey)
            }
        }
    }

    /**
     * 确认/标注页左下角编辑按钮的引导气泡是否已被「不再提示」（v0.6.56）。
     * 默认 false = 还没提示过；用户点「不再提示」后置 true，永久不再弹。
     */
    private val _editHintDismissed = MutableStateFlow(false)
    val editHintDismissed: StateFlow<Boolean> = _editHintDismissed.asStateFlow()

    fun dismissEditHint() {
        _editHintDismissed.value = true
        scope.launch {
            context.appDataStore.edit { it[editHintDismissedKey] = true }
        }
    }

    /**
     * 图片水印右下角「旋转缩放」拉杆的引导气泡是否已被「不再提示」
     * （v0.6.62，用户需求 2026-12-09）。默认 false；点过之后永久不再弹。
     */
    private val _imageHandleHintDismissed = MutableStateFlow(false)
    val imageHandleHintDismissed: StateFlow<Boolean> = _imageHandleHintDismissed.asStateFlow()

    fun dismissImageHandleHint() {
        _imageHandleHintDismissed.value = true
        scope.launch {
            context.appDataStore.edit { it[imageHandleHintDismissedKey] = true }
        }
    }

    /** 外观主题：跟随系统 / 日间 / 夜间（默认跟随系统） */
    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    /** 自定义文件保存目录（SAF tree）：null = 默认 DCIM/Camera */
    private val _saveTree = MutableStateFlow<Pair<Uri, String>?>(null)
    val saveTree: StateFlow<Pair<Uri, String>?> = _saveTree.asStateFlow()

    /** 默认缩放倍率（用户需求 2026-11-09）：相机启动时自动缩放到的倍率，默认 1.0× */
    private val _defaultZoom = MutableStateFlow(1f)
    val defaultZoom: StateFlow<Float> = _defaultZoom.asStateFlow()

    /** 恢复上次倍率：开启后启动时用上次退出前的倍率（优先于默认倍率），默认关 */
    private val _restoreLastZoom = MutableStateFlow(false)
    val restoreLastZoom: StateFlow<Boolean> = _restoreLastZoom.asStateFlow()

    /** 上次使用的变焦倍率（相机页退出时写入，供「恢复上次倍率」使用） */
    private val _lastZoom = MutableStateFlow(1f)
    val lastZoom: StateFlow<Float> = _lastZoom.asStateFlow()

    /**
     * 镜头锁定（v0.6.39，Issue #3 用户需求 2026-11-22）：
     * 开启后捏合只在当前物理镜头内电子变焦，缩小到最广端也不再自动切更广镜头。
     * 用户场景：某些机型的某个倍率可跨三颗镜头，用户要固定该倍率只做数码变焦。
     */
    private val _lensLocked = MutableStateFlow(false)
    val lensLocked: StateFlow<Boolean> = _lensLocked.asStateFlow()

    /**
     * 上次选择的照片画质 label（分辨率字符串，如 "4000×3000"）。
     * 空串 = 从未设置过 → 首次启动仍由引擎挑最高档。
     * v0.6.26：用户反馈「每次启动拍照画质都被重置成最高」，根因是引擎的
     * photoQuality 默认 null（=不限制=挑最大），且从未持久化过选择。
     */
    private val _photoQualityLabel = MutableStateFlow("")
    val photoQualityLabel: StateFlow<String> = _photoQualityLabel.asStateFlow()

    /** 上次选择的录像画质 label（同上；空串=未设置过） */
    private val _videoQualityLabel = MutableStateFlow("")
    val videoQualityLabel: StateFlow<String> = _videoQualityLabel.asStateFlow()

    /** DataStore 首读完成（相机绑定可能早于此，启动倍率需等它再决定） */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** 所有工程共用模板顺序，独立于每个工程正在使用的模板。 */
    private val _orderedTemplates = MutableStateFlow(TemplatePresets.all)
    val orderedTemplates: StateFlow<List<WatermarkTemplate>> = _orderedTemplates.asStateFlow()

    /** 工程组：多份水印配置快速切换；current 的 state 始终等于 state 流 */
    private val _projects = MutableStateFlow(ProjectGroups())
    val projects: StateFlow<ProjectGroups> = _projects.asStateFlow()

    init {
        scope.launch {
            val stored = context.appDataStore.data.first()[stateKey]
            if (stored != null) {
                runCatching { json.decodeFromString<WatermarkState>(stored) }
                    .onSuccess {
                    _state.value = enforceUniqueFieldIds(
                        migrateTimeFormat(
                            migrateSoftShadowDefaults(
                                ensureVerifyField(
                                    ensureSubtitleField(
                                        ensureCountField(
                                            ensureWeatherField(
                                                migrateWidth(
                                                    migrateWebScale(
                                                        migrateWebOpacity(
                                                            migrateShadowAlpha(
                                                                migrateLiquidGlass(
                                                                    migrateAddressOrder(migrateFieldOrder(migrateTitleBg(migrateAccentTitle(migrateDefaultTitle(it))))),
                                                                ),
                                                            ),
                                                        ),
                                                    ),
                                                ),
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    )
                    }
            }
            context.appDataStore.data.first()[historyKey]?.let { raw ->
                runCatching { json.decodeFromString<Map<String, List<String>>>(raw) }
                    .onSuccess { _fieldHistory.value = it }
            }
            val cols = context.appDataStore.data.first()[columnsKey] ?: 4
            _galleryColumns.value = cols.coerceIn(3, 6)
            _saveOriginal.value = context.appDataStore.data.first()[saveOriginalKey] ?: false
            _createTitleFromName.value = context.appDataStore.data.first()[createTitleFromNameKey] ?: true
            _editorBackdrop.value = context.appDataStore.data.first()[editorBackdropKey] ?: true
            _photoConfirm.value = context.appDataStore.data.first()[photoConfirmKey] ?: true
            _annotationTool.value = (context.appDataStore.data.first()[annotationToolKey] ?: 0).coerceIn(0, 3)
            context.appDataStore.data.first()[textTemplateKey]?.let { raw ->
                runCatching { json.decodeFromString<TextTemplateStyle>(raw) }
                    .getOrNull()?.let { _textTemplate.value = it }
            }
            context.appDataStore.data.first()[collageKey]?.let { raw ->
                runCatching { json.decodeFromString<CollageSettings>(raw) }
                    .getOrNull()?.let { _collage.value = it.copy(columns = it.columns.coerceIn(1, 4)) }
            }
            runCatching {
                com.engcamera.i18n.AppLanguageMode.valueOf(
                    context.appDataStore.data.first()[languageKey] ?: "SYSTEM",
                )
            }.getOrNull()?.let {
                _languageMode.value = it
                com.engcamera.i18n.I18n.mode = it
            }
            _shutterSound.value = context.appDataStore.data.first()[shutterSoundKey] ?: false
            _volumeShutter.value = context.appDataStore.data.first()[volumeShutterKey] ?: true
            _delaySeconds.value = (context.appDataStore.data.first()[delaySecondsKey] ?: 0).coerceIn(0, 999)
            _gridLines.value = context.appDataStore.data.first()[gridLinesKey] ?: false
            _levelGauge.value = context.appDataStore.data.first()[levelGaugeKey] ?: false
            _frontMirror.value = context.appDataStore.data.first()[frontMirrorKey] ?: false
            _backMirror.value = context.appDataStore.data.first()[backMirrorKey] ?: false
            // 全屏水印（v0.6.55）：读盘后同步给渲染侧（烧录线程同步读 Store）
            context.appDataStore.data.first()[fullScreenWatermarkKey]?.let { raw ->
                runCatching { json.decodeFromString<FullScreenWatermark>(raw) }
                    .getOrNull()?.let {
                        _fullScreenWatermark.value = it
                        FullScreenWatermarkStore.set(it)
                    }
            }
            val placePrefs = context.appDataStore.data.first()
            _placeSearchHistory.value = PlaceHistoryEntry.restore(
                json, placePrefs[placeSearchHistoryKey], placePrefs[legacyPlaceHistoryKey],
            )
            // 确认页编辑引导气泡「不再提示」（v0.6.56）
            _editHintDismissed.value =
                context.appDataStore.data.first()[editHintDismissedKey] ?: false
            _themeMode.value = context.appDataStore.data.first()[themeModeKey]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM
            val savedTreeUri = context.appDataStore.data.first()[saveTreeUriKey]
            if (savedTreeUri != null) {
                _saveTree.value = android.net.Uri.parse(savedTreeUri) to
                    (context.appDataStore.data.first()[saveTreeNameKey] ?: "所选目录")
            }
            _defaultZoom.value = (context.appDataStore.data.first()[defaultZoomKey] ?: 1f).coerceIn(0.5f, 10f)
            _restoreLastZoom.value = context.appDataStore.data.first()[restoreLastZoomKey] ?: false
            _lastZoom.value = (context.appDataStore.data.first()[lastZoomKey] ?: 1f).coerceIn(0.5f, 10f)
            _lensLocked.value = context.appDataStore.data.first()[lensLockKey] ?: false
            _photoQualityLabel.value = context.appDataStore.data.first()[photoQualityKey] ?: ""
            _videoQualityLabel.value = context.appDataStore.data.first()[videoQualityKey] ?: ""
            // 一次性迁移：计数默认关闭（2026-10-11）——已有状态里的计数也关一次，用户可再手动开
            if (context.appDataStore.data.first()[booleanPreferencesKey("count_default_off_migrated")] != true) {
                _state.value = _state.value.copy(
                    fields = _state.value.fields.map {
                        if (it.type == FieldType.COUNT && it.enabled) it.copy(enabled = false) else it
                    },
                )
                scope.launch {
                    context.appDataStore.edit {
                        it[booleanPreferencesKey("count_default_off_migrated")] = true
                        it[stateKey] = json.encodeToString(_state.value)
                    }
                }
            }
            val storedProjects = context.appDataStore.data.first()[projectsKey]
            _projects.value = runCatching { json.decodeFromString<ProjectGroups>(storedProjects!!) }
                .getOrElse {
                    // 首次使用：现有水印状态打包为"默认工程"
                    ProjectGroups(
                        current = "default",
                        projects = listOf(ProjectGroupEntry("default", "默认工程", _state.value)),
                    )
                }
                .let { g ->
                    g.copy(
                        projects = g.projects.map { p ->
                            p.copy(
                                state = enforceUniqueFieldIds(
                                    migrateTimeFormat(
                                        migrateSoftShadowDefaults(
                                            ensureVerifyField(
                                                ensureSubtitleField(
                                                    migrateFieldOrder(
                                                        migrateWebScale(
                                                            migrateWebOpacity(
                                                                migrateShadowAlpha(
                                                                    migrateLiquidGlass(migrateAddressOrder(migrateTitleBg(migrateAccentTitle(migrateDefaultTitle(p.state))))),
                                                                ),
                                                            ),
                                                        ),
                                                    ),
                                                ),
                                            ),
                                        ),
                                    ),
                                ),
                            )
                        },
                    )
                }
            // 一次性迁移：液态玻璃记录点默认关闭（2026-10-16）——v158 预设默认曾把 recDot=true
            // 带进液态玻璃存量状态，用户拍板该模板记录点默认关（可再手动开）
            if (context.appDataStore.data.first()[booleanPreferencesKey("lg_recdot_off_migrated")] != true) {
                fun lgRecDotOff(s: WatermarkState) =
                    if (s.style.layout == "LIQUID_GLASS" && s.style.recDot) s.copy(style = s.style.copy(recDot = false)) else s
                _state.value = lgRecDotOff(_state.value)
                _projects.value = _projects.value.copy(
                    projects = _projects.value.projects.map { p -> p.copy(state = lgRecDotOff(p.state)) },
                )
                scope.launch {
                    context.appDataStore.edit {
                        it[booleanPreferencesKey("lg_recdot_off_migrated")] = true
                        it[stateKey] = json.encodeToString(_state.value)
                        it[projectsKey] = json.encodeToString(_projects.value)
                    }
                }
            }
            // 模板本体仍用原格式，顺序单独读取。升级旧版时沿用原先的内置及导入顺序。
            val templatePrefs = context.appDataStore.data.first()
            val imported = templatePrefs[templatesKey]?.let { raw ->
                runCatching { json.decodeFromString<List<WatermarkTemplate>>(raw) }.getOrNull()
            }.orEmpty()
            val savedOrder = templatePrefs[templateOrderKey]?.let { raw ->
                runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull()
            }.orEmpty()
            _orderedTemplates.value = templatesInSavedOrder(TemplatePresets.all + imported, savedOrder)
            WatermarkTemplates.resolver = { id -> _orderedTemplates.value.firstOrNull { it.id == id } }
            // 一次性迁移：deletable 标志（旧数据按类型规则：仅 NOTE/CUSTOM 可删），覆盖所有工程槽位
            if (context.appDataStore.data.first()[deletableMigratedKey] != true) {
                fun migrate(fields: List<WatermarkField>) = fields.map {
                    it.copy(deletable = it.type == FieldType.NOTE || it.type == FieldType.CUSTOM)
                }
                _state.value = _state.value.copy(fields = migrate(_state.value.fields))
                _projects.value = _projects.value.copy(
                    projects = _projects.value.projects.map { p -> p.copy(state = p.state.copy(fields = migrate(p.state.fields))) },
                )
                scope.launch {
                    context.appDataStore.edit {
                        it[deletableMigratedKey] = true
                        it[stateKey] = json.encodeToString(_state.value)
                        it[projectsKey] = json.encodeToString(_projects.value)
                    }
                }
            }
            // 一次性迁移（v0.6.68 引入、v0.6.69 撤销）：曾经把图片位置改成「画面绝对坐标」，
            // 现已回归「以水印块为母体」的块相对坐标。当时那次迁移会把 imageY<0（贴块上方）
            // 的图片重置到画面默认位置——那些用户现在需要重新摆一次（块几何无法反解）。
            // 这里只清理掉迁移标记，不再做任何坐标改写，避免二次破坏。
            if (context.appDataStore.data.first()[imageAbsPosMigratedKey] == true) {
                scope.launch { context.appDataStore.edit { it.remove(imageAbsPosMigratedKey) } }
            }
            // 当前工程和单独保存的水印可能经历了不同的旧版迁移，首读后统一为相机实际状态。
            syncCurrentProject(_state.value)
            _loaded.value = true
            // 图片水印（v0.6.63）：清理不再被任何工程引用的图片文件。
            // 按引用集合统一清（同一张图可能被多个工程引用：新建工程会复制当前工程）
            runCatching {
                val keep = (_projects.value.projects.flatMap { p -> p.state.fields } + _state.value.fields)
                    .filter { it.type == FieldType.IMAGE && it.imageFile.isNotBlank() }
                    .map { it.imageFile }
                    .toSet()
                com.engcamera.util.WatermarkImageStore.deleteUnused(context, keep)
            }
        }
    }

    /** 存量数据补齐计数字段（不可删除项，缺失时自动补默认值 1） */
    private fun ensureCountField(s: WatermarkState): WatermarkState =
        if (s.fields.none { it.type == FieldType.COUNT }) {
            s.copy(fields = s.fields + WatermarkField("f_count", FieldType.COUNT, "计数", "1"))
        } else {
            s
        }

    /**
     * 存量数据迁移（v0.6.34，用户拍板 2026-11-16）：地址层级默认顺序改为**国家排最前**。
     *
     * 仅当 order 恰好等于旧默认值时替换——用户自己调过顺序的不动；替换后特征消失，幂等。
     * 国家默认仍隐藏（DEFAULT_HIDDEN），所以默认输出与升级前完全一致，
     * 只有用户打开「国家」开关时才会看到它出现在最前面。
     */
    private fun migrateAddressOrder(s: WatermarkState): WatermarkState =
        if (s.style.addressOrder == AddressParts.LEGACY_DEFAULT_ORDER) {
            s.copy(style = s.style.copy(addressOrder = AddressParts.DEFAULT_ORDER))
        } else {
            s
        }

    /** 存量数据迁移：默认标题底色 0xFF1D4E89 → 半透明 0xCC1D4E89（用户拍板 2026-10-13）。
     *  仅恰好等于旧默认值时替换，用户自定义过的颜色不动；替换后特征消失，幂等。 */
    private fun migrateTitleBg(s: WatermarkState): WatermarkState =
        if (s.style.titleBgColor == 0xFF1D4E89L) {
            s.copy(style = s.style.copy(titleBgColor = 0xCC1D4E89L))
        } else {
            s
        }

    /** 存量数据迁移：默认字段顺序统一为 标题/时间/位置/天气/备注/计数（2026-10-22 用户拍板计数移到备注下方）。
     *  仅当字段 id 序列恰好等于某一版旧默认顺序时触发——用户手动调过顺序或加过自定义字段的不动；重排后特征消失，天然幂等。 */
    private fun migrateFieldOrder(s: WatermarkState): WatermarkState {
        val newOrder = listOf("f_project", "f_time", "f_location", "f_weather", "f_note", "f_count")
        val legacyOrders = listOf(
            listOf("f_project", "f_note", "f_time", "f_location", "f_weather", "f_count"), // v0.6.2 前
            listOf("f_project", "f_time", "f_location", "f_weather", "f_count", "f_note"), // v0.6.2 ~ v0.6.11
        )
        if (s.fields.map { it.id } !in legacyOrders) return s
        val byId = s.fields.associateBy { it.id }
        return s.copy(fields = newOrder.map { byId.getValue(it) })
    }

    /** 存量数据补齐天气字段（固定项不可删除，只可关闭） */
    private fun ensureWeatherField(s: WatermarkState): WatermarkState =
        if (s.fields.none { it.type == FieldType.WEATHER }) {
            // 插在备注/计数之前，与默认字段顺序一致
            val idx = s.fields.indexOfFirst { it.type == FieldType.NOTE || it.type == FieldType.COUNT }
                .let { if (it < 0) s.fields.size else it }
            s.copy(fields = s.fields.toMutableList().apply add@{ add(idx, WatermarkField("f_weather", FieldType.WEATHER, "天气", "")) })
        } else {
            s
        }

    /**
     * 存量数据补齐盾牌验证字段（v0.6.42，用户需求 2026-11-23）。
     *
     * 只对三款打卡模板补齐：今日·打卡1 / 马克·打卡 升级前**恒画**这一行，缺字段会变回无盾牌
     * （回归）；今日·打卡 是新加这一行，同样补上。恒追加在末尾——它就该排在防伪码行上面。
     * 其它模板（含用户导入模板）不补：它们本来没有这一行。
     */
    private fun ensureVerifyField(s: WatermarkState): WatermarkState {
        val layouts = setOf("TODAY_CLOCK", "TODAY_CLOCK1", "MARK_CLOCK")
        if (s.style.layout !in layouts) return s
        if (s.fields.any { it.type == FieldType.VERIFY }) return s
        return s.copy(
            fields = s.fields + WatermarkField("f_verify", FieldType.VERIFY, "验证文字", ""),
        )
    }

    /**
     * 存量数据补齐巡逻副标题字段（v0.6.51，用户需求 2026-12-01）。
     *
     * 巡逻模板黄块标题原本写死在渲染器里，升级后改走 SUBTITLE 字段。缺字段时渲染器回落
     * 默认文案「执勤巡逻」不会变样，但用户在编辑器里看不到这个字段、也就改不了，
     * 所以必须补上，且插在最前（黄块在版面最上方，编辑器列表顺序与画面顺序一致）。
     */
    private fun ensureSubtitleField(s: WatermarkState): WatermarkState {
        if (s.style.layout != "PATROL") return s
        if (s.fields.any { it.type == FieldType.SUBTITLE }) return s
        return s.copy(
            fields = listOf(
                // deletable=false 显式写：WatermarkField 默认 true（一次性 deletable 迁移已跑过的
                // 老用户不会再被改写，不写就出现可删除的副标题）
                WatermarkField("f_subtitle", FieldType.SUBTITLE, "副标题", "", deletable = false),
            ) + s.fields,
        )
    }

    /** 存量数据迁移：水印块宽度统一到 0.576（v0.2.7：0.72→0.48 收窄过窄，按用户反馈 ×1.2 加宽） */
    private fun migrateWidth(s: WatermarkState): WatermarkState =
        if (s.style.maxWidthRatio == 0.72f || s.style.maxWidthRatio == 0.48f) {
            s.copy(style = s.style.copy(maxWidthRatio = 0.576f))
        } else {
            s
        }

    /** 存量数据迁移：极简白影/边框卡片标题默认强调色 深蓝 0xFF1D4E89 → 黄 0xFFFFB300（用户拍板 2026-10-14，
     *  深色底深色字可读性差）。仅这两个模板且恰好等于旧默认值时替换，自定义过的不动；替换后特征消失，幂等。 */
    private fun migrateAccentTitle(s: WatermarkState): WatermarkState =
        if (s.templateId in setOf("minimal", "border") && s.style.accentColor == 0xFF1D4E89L) {
            s.copy(style = s.style.copy(accentColor = 0xFFFFB300L))
        } else {
            s
        }

    /** 存量数据迁移：网页模板整体缩放默认 0.8 → 1.5（用户拍板 2026-10-14，默认太小）。
     *  仅恰好等于旧默认值时替换，用户手动调过的不动；替换后特征消失，幂等。 */
    /** 存量迁移：阴影透明度默认改 100%（用户拍板 2026-10-16）——恰好=旧默认 0.71 才替换，幂等 */
    private fun migrateShadowAlpha(s: WatermarkState): WatermarkState =
        if (s.style.shadowAlpha == 0.71f) {
            s.copy(style = s.style.copy(shadowAlpha = 1f))
        } else {
            s
        }

    private fun migrateWebScale(s: WatermarkState): WatermarkState =
        if (s.style.webScale == 0.8f) {
            s.copy(style = s.style.copy(webScale = 1.5f))
        } else {
            s
        }

    /** 存量数据迁移：网页面板不透明度独立化（v156）——旧版网页 {BG_A} 用原生 bgOpacity，
     *  迁到 webBgOpacity 保视觉不变。仅网页后端模板（内置 id 或 u_ 导入）且 webBgOpacity
     *  仍是新字段默认值（从未用新键调过）时执行一次；替换后特征消失，幂等。 */
    private fun migrateWebOpacity(s: WatermarkState): WatermarkState {
        val isWeb = TemplatePresets.find(s.templateId)?.backend == TemplateBackend.WEB ||
            s.templateId.startsWith("u_")
        if (!isWeb || s.style.webBgOpacity != 85) return s
        return s.copy(style = s.style.copy(webBgOpacity = s.style.bgOpacity.coerceIn(0, 100)))
    }

    /** 存量数据迁移：液态玻璃参数体系切换到 AndroidLiquidGlassView 库（v158）——
     *  v156/157 的旧比例参数（glassCornerRadius<1）回库默认值；v159 圆角默认 40→15；
     *  旧 web 模板"玻璃拟态"（glass）已下架，切到液态玻璃（底部居中锚点）。
     *  替换后特征消失，幂等。 */
    private fun migrateLiquidGlass(s: WatermarkState): WatermarkState {
        var st = s
        if (st.templateId == "glass") {
            st = st.copy(
                templateId = "liquid_glass",
                anchorX = 0.5f,
                anchorY = 1f,
                style = st.style.copy(layout = "LIQUID_GLASS"),
            )
        }
        if (st.style.layout != "LIQUID_GLASS") return st
        // v236 圆角单位改百分比(0~100)后：只重置 v156/157 比例残留 (0,1) 开区间——
        // 0%=直角、40%=合法档位，不再当旧默认重置
        if (st.style.glassCornerRadius > 0f && st.style.glassCornerRadius < 1f) {
            st = st.copy(
                style = st.style.copy(
                    glassCornerRadius = 15f,
                    glassRefractionHeight = 20f,
                    glassRefractionOffset = 70f,
                    glassTintAlpha = 0f,
                    glassTintRed = 1f,
                    glassTintGreen = 1f,
                    glassTintBlue = 1f,
                    glassDispersion = 0.5f,
                    glassBlurRadius = 0f,
                ),
            )
        }
        return st
    }

    /** 存量数据迁移：默认标题文字 "XX 工程施工记录" → "工程施工记录"（用户拍板 2026-10-14）。
     *  仅恰好等于旧默认值时替换，用户改过标题的不动；替换后特征消失，幂等。 */
    private fun migrateDefaultTitle(s: WatermarkState): WatermarkState =
        if (s.fields.any { it.type == FieldType.PROJECT_NAME && it.value == "XX 工程施工记录" }) {
            s.copy(
                fields = s.fields.map {
                    if (it.type == FieldType.PROJECT_NAME) it.copy(value = "工程施工记录") else it
                },
            )
        } else {
            s
        }

    /** 记录一次字段填写历史（按标签去重、保留最新 50 条） */
    fun rememberFieldValue(label: String, value: String) {
        if (value.isBlank()) return
        _fieldHistory.value = _fieldHistory.value.toMutableMap().apply {
            val list = (this[label] ?: emptyList()).filter { it != value } + value
            put(label, list.takeLast(50))
        }
        scope.launch {
            context.appDataStore.edit { it[historyKey] = json.encodeToString(_fieldHistory.value) }
        }
    }

    /**
     * 所有修改走这里：同步更新内存，按需落盘。isTitle 唯一性与字段 id 唯一性在这里统一保证。
     * persist=false 用于高频更新（如拖动水印每帧），调用方需自行 debounce 后 persistState()。
     */
    fun update(
        persist: Boolean = true,
        continuousLocation: Boolean? = null,
        transform: (WatermarkState) -> WatermarkState,
    ) {
        val next = enforceTitleUniqueness(enforceUniqueFieldIds(transform(_state.value)))
        _state.value = next
        syncCurrentProject(next, continuousLocation)
        if (persist) {
            scope.launch { persistStateToDisk() }
        }
    }

    /** 立即把当前水印状态与工程组写入 DataStore */
    suspend fun persistStateToDisk() {
        context.appDataStore.edit {
            it[stateKey] = json.encodeToString(_state.value)
            it[projectsKey] = json.encodeToString(_projects.value)
        }
    }

    /** 当前工程的 state 槽位与 state 流保持一致（切换/编辑后都调用） */
    private fun syncCurrentProject(state: WatermarkState, continuousLocation: Boolean? = null) {
        _projects.update { it.withCurrentState(state, continuousLocation) }
    }

    // ---------- 工程组 ----------
    /** 放手时只保存一次排序。排序不切换当前工程，也不重写当前水印。 */
    fun reorderProjects(ids: List<String>) {
        while (true) {
            val before = _projects.value
            val next = before.reorderedProjects(ids)
            if (next === before) return
            if (_projects.compareAndSet(before, next)) break
        }
        scope.launch {
            // 与其他工程操作串行进入 DataStore 后读最新值，避免较旧的写入覆盖后续排序。
            context.appDataStore.edit { it[projectsKey] = json.encodeToString(_projects.value) }
        }
    }

    /** 切换工程：水印内容整体换为目标工程的数据 */
    fun selectProject(id: String) {
        val g = _projects.value
        val entry = g.projects.firstOrNull { it.id == id } ?: return
        syncCurrentProject(_state.value)
        _state.value = entry.state
        _projects.update { it.copy(current = id) }
        scope.launch { persistStateToDisk() }
    }

    /** 新建工程：复制当前工程的水印（新工地通常与旧工地相近，改名微调即用）。
     *  nameEdited=用户改过预填名：且"新建工程标题联动"开时，工程名写入新工程水印的标题字段。 */
    fun createProject(name: String, nameEdited: Boolean = false): String {
        val id = "p_${System.currentTimeMillis()}"
        val finalName = name.ifBlank { "工程${_projects.value.projects.size + 1}" }
        val base = _state.value
        val newState = if (nameEdited && _createTitleFromName.value && finalName.isNotBlank()) {
            base.copy(
                fields = base.fields.map {
                    if (it.type == FieldType.PROJECT_NAME && it.isTitle) it.copy(value = finalName.trim()) else it
                },
            )
        } else {
            base
        }
        _projects.value = _projects.value.let { g ->
            g.copy(projects = g.projects + ProjectGroupEntry(id, finalName, newState))
        }
        scope.launch {
            context.appDataStore.edit { it[projectsKey] = json.encodeToString(_projects.value) }
        }
        return id
    }

    /** 重命名工程 */
    fun renameProject(id: String, name: String) {
        if (name.isBlank()) return
        _projects.value = _projects.value.let { g ->
            g.copy(projects = g.projects.map { if (it.id == id) it.copy(name = name.trim()) else it })
        }
        scope.launch {
            context.appDataStore.edit { it[projectsKey] = json.encodeToString(_projects.value) }
        }
    }

    /** 批量删除工程；删光则重建默认工程；当前工程被删则切到剩余第一个 */
    fun deleteProjects(ids: Set<String>) {
        if (ids.isEmpty()) return
        var g = _projects.value
        var remaining = g.projects.filter { it.id !in ids }
        if (remaining.isEmpty()) {
            remaining = listOf(ProjectGroupEntry("default", "默认工程", WatermarkState()))
        }
        var nextCurrent = g.current
        if (g.current in ids || remaining.none { it.id == g.current }) {
            nextCurrent = remaining.first().id
            _state.value = remaining.first().state
        }
        g = g.copy(current = nextCurrent, projects = remaining)
        _projects.value = g
        scope.launch { persistStateToDisk() }
    }

    /** 成片保存成功后在主线程调用。保存期间如已切组，只递增原目标工程，不能影响新组。 */
    fun onPhotoSaved(projectId: String, saved: WatermarkState, countPhoto: Boolean = true) {
        val groups = _projects.value
        val entry = groups.projects.firstOrNull { it.id == projectId } ?: return
        val timed = entry.state.advancePhotoTime(saved)
        val next = if (countPhoto) timed.incrementPhotoCount() else timed
        if (next === entry.state) return
        if (groups.current == projectId) {
            update { next }
        } else {
            _projects.value = groups.copy(
                projects = groups.projects.map { if (it.id == projectId) it.copy(state = next) else it },
            )
            scope.launch { persistStateToDisk() }
        }
    }

    fun setVolumeShutter(value: Boolean) {
        _volumeShutter.value = value
        scope.launch {
            context.appDataStore.edit { it[volumeShutterKey] = value }
        }
    }

    /** 延时拍照秒数（0=不延时）：UI 侧已限制 0..999，这里再夹一次防脏数据 */
    fun setDelaySeconds(value: Int) {
        val v = value.coerceIn(0, 999)
        _delaySeconds.value = v
        scope.launch {
            context.appDataStore.edit { it[delaySecondsKey] = v }
        }
    }

    /** 构图线（取景框九宫格辅助线，默认关） */
    fun setGridLines(value: Boolean) {
        _gridLines.value = value
        scope.launch {
            context.appDataStore.edit { it[gridLinesKey] = value }
        }
    }

    /** 水平仪（取景框水平参考线，默认关） */
    fun setLevelGauge(value: Boolean) {
        _levelGauge.value = value
        scope.launch {
            context.appDataStore.edit { it[levelGaugeKey] = value }
        }
    }

    /** 前摄镜像：关（默认）=与系统相机自拍一致；开=左右取反 */
    fun setFrontMirror(value: Boolean) {
        _frontMirror.value = value
        scope.launch {
            context.appDataStore.edit { it[frontMirrorKey] = value }
        }
    }

    /** 后摄镜像：关（默认）=不镜像；开=取景器与成片一起左右翻 */
    fun setBackMirror(value: Boolean) {
        _backMirror.value = value
        scope.launch {
            context.appDataStore.edit { it[backMirrorKey] = value }
        }
    }

    /** 新建工程标题联动开关 */
    fun setCreateTitleFromName(value: Boolean) {
        _createTitleFromName.value = value
        scope.launch {
            context.appDataStore.edit { it[createTitleFromNameKey] = value }
        }
    }

    /** 标注工具记忆 */
    fun setAnnotationTool(tool: Int) {
        _annotationTool.value = tool.coerceIn(0, 3)
        scope.launch {
            context.appDataStore.edit { it[annotationToolKey] = tool.coerceIn(0, 3) }
        }
    }

    /** 标注文字模板记忆（v0.6.43）：模板与配色一起存，下次加字沿用 */
    fun setTextTemplate(style: TextTemplateStyle) {
        _textTemplate.value = style
        scope.launch {
            context.appDataStore.edit { it[textTemplateKey] = json.encodeToString(style) }
        }
    }

    /** 拍照后确认开关 */
    fun setPhotoConfirm(value: Boolean) {
        _photoConfirm.value = value
        scope.launch {
            context.appDataStore.edit { it[photoConfirmKey] = value }
        }
    }

    /** 拼图设置（列数/模板/标题/字段，用户需求 2026-11-09 带记忆）：整份写入 */
    fun setCollage(settings: CollageSettings) {
        val normalized = settings.copy(columns = settings.columns.coerceIn(1, 4))
        _collage.value = normalized
        scope.launch {
            // 快速切模板、输入文字时，较早发起的协程可能较晚拿到写锁。
            context.appDataStore.edit { it[collageKey] = json.encodeToString(_collage.value) }
        }
    }

    /** 界面语言设置（即时生效：同步刷 I18n.mode） */
    fun setLanguageMode(mode: com.engcamera.i18n.AppLanguageMode) {
        _languageMode.value = mode
        com.engcamera.i18n.I18n.mode = mode
        scope.launch {
            context.appDataStore.edit { it[languageKey] = mode.name }
        }
    }

    /** 取景器截帧背景开关 */
    fun setEditorBackdrop(value: Boolean) {
        _editorBackdrop.value = value
        scope.launch {
            context.appDataStore.edit { it[editorBackdropKey] = value }
        }
    }

    /** 默认缩放倍率（相机启动时应用） */
    fun setDefaultZoom(value: Float) {
        val v = value.coerceIn(0.5f, 10f)
        _defaultZoom.value = v
        scope.launch {
            context.appDataStore.edit { it[defaultZoomKey] = v }
        }
    }

    /** 恢复上次倍率开关 */
    fun setRestoreLastZoom(value: Boolean) {
        _restoreLastZoom.value = value
        scope.launch {
            context.appDataStore.edit { it[restoreLastZoomKey] = value }
        }
    }

    /** 记录上次使用的倍率（相机页退出/倍率变更时写入） */
    fun rememberLastZoom(value: Float) {
        val v = value.coerceIn(0.5f, 10f)
        if (v == _lastZoom.value) return
        _lastZoom.value = v
        scope.launch {
            context.appDataStore.edit { it[lastZoomKey] = v }
        }
    }

    /** 镜头锁定开关（v0.6.39，Issue #3） */
    fun setLensLocked(value: Boolean) {
        if (value == _lensLocked.value) return
        _lensLocked.value = value
        scope.launch {
            context.appDataStore.edit { it[lensLockKey] = value }
        }
    }

    /** 拍摄比例独立于工程、镜头和画质。旧版本或未知值使用原来的 3:4。 */
    suspend fun readFrameRatio(): FrameRatio {
        val saved = try {
            context.appDataStore.data.first()[frameRatioKey]
        } catch (_: java.io.IOException) {
            null
        }
        return FrameRatio.entries.firstOrNull { it.name == saved } ?: FrameRatio.STANDARD
    }

    fun rememberFrameRatio(ratio: FrameRatio) {
        // 在调用线程顺序入队，避免快速切换时较旧的值最后落盘。
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            context.appDataStore.edit { it[frameRatioKey] = ratio.name }
        }
    }

    /** 记录上次选择的照片画质（label=分辨率字符串；跨重启沿用，v0.6.26） */
    fun rememberPhotoQuality(label: String) {
        if (label == _photoQualityLabel.value) return
        _photoQualityLabel.value = label
        scope.launch {
            context.appDataStore.edit { it[photoQualityKey] = label }
        }
    }

    /** 记录上次选择的录像画质（v0.6.26） */
    fun rememberVideoQuality(label: String) {
        if (label == _videoQualityLabel.value) return
        _videoQualityLabel.value = label
        scope.launch {
            context.appDataStore.edit { it[videoQualityKey] = label }
        }
    }

    // ---------- 水印模板 ----------

    /** 当前工程的模板 id */
    val currentTemplateId: String get() = _state.value.templateId

    /** 应用模板：布局与字段配置随模板走，字段值按类型保留（工程名/备注/计数等不丢），锚点与宽度不动 */
    fun applyTemplate(id: String) {
        val tpl = WatermarkTemplates.find(id) ?: return
        // 全量快照模板（用户导入/带数据导出）：整份状态原样还原（含字段值/样式/位置）
        if (tpl.snapshot != null) {
            update { tpl.snapshot.copy(templateId = tpl.id) }
            return
        }
        val cur = _state.value
        // 同类型多字段（如今日·打卡1 的拍摄人/工作单位都是 CUSTOM）按第 k 个出现位对位继承，
        // 不能都用 firstOrNull（会拿到同一份值/同一个 id）
        val seenCounts = mutableMapOf<FieldType, Int>()
        val newFields = tpl.fields.filterNot { it.type == FieldType.NAV_QR }.map { def ->
            val k = seenCounts.getOrDefault(def.type, 0)
            seenCounts[def.type] = k + 1
            val existing = cur.fields.filter { it.type == def.type }.getOrNull(k)
            WatermarkField(
                // 同类型多字段同一毫秒内生成会撞 id（v245 崩溃根因），带上第 k 位后缀
                id = existing?.id ?: "f_${def.type.name.lowercase()}_${System.currentTimeMillis()}" +
                    (if (k > 0) "_$k" else ""),
                type = def.type,
                label = def.label,
                value = existing?.value.orEmpty(),
                timeStep = existing?.timeStep,
                pickedAddress = existing?.pickedAddress,
                customCoordinates = existing?.customCoordinates,
                // 字段开关跟随用户现状（用户需求 2026-10-17）：切模板不改数据和开关；
                // 目标模板独有的新字段才用模板默认开关；forceEnabled 字段恒用模板默认
                // （如今日·打卡的天气默认关，用户需求 2026-10-31）
                enabled = if (def.forceEnabled) def.enabled else (existing?.enabled ?: def.enabled),
                isTitle = def.isTitle,
                deletable = def.deletable,
                // 字段高亮（v0.6.66）：开关/预设编号/微调全部跟字段走——用户切模板后
                // 「工程模板第 1 个高亮预设」自动对应目标模板的第 1 个预设（用户拍板）
                highlight = existing?.highlight ?: false,
                highlightPreset = existing?.highlightPreset ?: 0,
                highlightScale = existing?.highlightScale ?: -1f,
                highlightGlow = existing?.highlightGlow ?: -1f,
                highlightColor = existing?.highlightColor ?: 0L,
            )
        }
        // 图片水印（v0.6.63，用户拍板 2026-12-08）：**切换模板不清除**，保留在原位。
        // 模板定义里没有 IMAGE，所以上面 map 出来的列表里不会有它——这里按原字段顺序
        // 把图片字段插回它在旧列表里的相对位置。
        //
        // ⚠ 必须**从下往上**插：落点=「旧列表里排在它前面的非图片字段数」，插入会
        // 让后面元素右移；从下往上插时所有落点都还指向未受影响的位置，多张连续图片
        // 的顺序才不会颠倒。
        val imageFields = cur.fields.filter { it.type == FieldType.IMAGE }
        val mergedFields = if (imageFields.isEmpty()) {
            newFields
        } else {
            val result = newFields.toMutableList()
            imageFields.asReversed().forEach { img ->
                val oldIdx = cur.fields.indexOfFirst { it.id == img.id }
                val before = cur.fields.take(oldIdx.coerceAtLeast(0)).count { it.type.isText }
                result.add(before.coerceIn(0, result.size), img)
            }
            result
        }
        update {
            it.copy(
                templateId = tpl.id,
                // 先恢复图片相对文字的位置，再按位置字段重排导航码，保留用户选项。
                fields = mergedFields + cur.fields.filter { it.type == FieldType.NAV_QR },
                // 水印整体透明度是跨模板通用设置（v0.6.17），切模板保留用户当前值；
                // 宽度只在「新旧模板都暴露水印宽度选项」时继承（用户白调不丢），
                // 否则落目标模板设计默认（巡逻 0.33 等固定版式不被别的模板宽度污染，v265）
                style = tpl.style.copy(
                    maxWidthRatio = if (
                        tpl.options.any { it.key == "maxWidthRatio" } &&
                        WatermarkTemplates.find(cur.templateId)
                            ?.options?.any { it.key == "maxWidthRatio" } == true
                    ) {
                        cur.style.maxWidthRatio
                    } else {
                        tpl.style.maxWidthRatio
                    },
                    overallOpacity = cur.style.overallOpacity,
                    // logo 大小（v0.6.40）：已从「模板选项」搬进「工程名称」字段编辑，
                    // 属于用户手工调过的设置——切模板不能悄悄回到 0.18 默认
                    logoSize = cur.style.logoSize,
                    // 地址选项（v0.6.21）：跨模板通用设置——用户要求"此开关同步到所有水印"，
                    // 切模板必须保留，否则每换一次模板就得重设一遍
                    addressOrder = cur.style.addressOrder,
                    addressHidden = cur.style.addressHidden,
                    coordinateStyle = cur.style.coordinateStyle ?: tpl.style.coordinateStyle,
                    photoFooterColor = cur.style.photoFooterColor,
                    showLatLng = if (cur.style.coordinateStyle != null) cur.style.showLatLng else tpl.style.showLatLng,
                    // 时间格式（v0.6.18）：目标模板有专属默认（马克·工程=带星期、
                    // 工程白=点分）就用它，否则沿用用户当前选择（普通模板之间切换不丢设置）
                    timeFormat = com.engcamera.util.TimeFormat.defaultFor(tpl.style.layout)
                        .takeIf { it != com.engcamera.util.TimeFormat.DEFAULT }
                        ?: cur.style.timeFormat,
                    // 备注字号（v0.6.62）：只有今日·打卡2 暴露该选项，切到别的模板保持原值
                    // （不跟随目标模板重置，用户调过的字号不该被悄悄改掉）
                    noteFontSize = cur.style.noteFontSize,
                    // 备注行间距（v0.6.64）：同上，跨模板保留用户调过的值
                    noteGap = cur.style.noteGap,
                    // 水印宽度/换行点（v0.6.65）：同上，跨模板保留
                    wrapWidthRatio = cur.style.wrapWidthRatio,
                    // 地址点分隔（v0.6.62）：纯模板观感（只有今日·打卡2 开），没有独立开关，
                    // 所以跟着目标模板走——切走即恢复常规地址写法
                    addressDotSep = tpl.style.addressDotSep,
                ),
                // 模板自带默认锚点（如液态玻璃=底部居中）则落到该位置，否则保留当前位置
                anchorX = tpl.anchorX ?: it.anchorX,
                anchorY = tpl.anchorY ?: it.anchorY,
            )
        }
    }

    /**
     * 导出当前模板为文本（剪贴板/文件共用）：原生=JSON（含布局/样式/字段/选项全部数据），
     * 网页=HTML 源。返回 (建议文件名, 文本)；无当前模板返回 null。
     */
    fun exportTemplateText(): Pair<String, String>? {
        val tpl = WatermarkTemplates.find(_state.value.templateId) ?: return null
        // 全量导出：模板定义 + 当前完整状态（字段值/颜色样式/宽度/锚点），
        // 另一台设备导入后还原为导出时的样子
        val export = TemplateExport(
            name = tpl.name,
            backend = tpl.backend,
            html = tpl.html,
            options = tpl.options,
            state = _state.value,
        )
        val text = json.encodeToString(export)
        return "${tpl.name}.json" to text
    }

    fun reorderTemplates(ids: List<String>) {
        while (true) {
            val before = _orderedTemplates.value
            val next = before.reorderedTemplates(ids)
            if (next === before) return
            if (_orderedTemplates.compareAndSet(before, next)) break
        }
        persistTemplates(orderOnly = true)
    }

    private fun addUserTemplate(tpl: WatermarkTemplate) {
        _orderedTemplates.update { it + tpl }
        persistTemplates()
    }

    private fun persistTemplates(orderOnly: Boolean = false) {
        scope.launch {
            // 进入串行写入后再读最新值。拖动只写 ID，不重复序列化 HTML 和模板快照。
            context.appDataStore.edit { prefs ->
                val current = _orderedTemplates.value
                prefs[templateOrderKey] = json.encodeToString(current.map { it.id })
                if (!orderOnly) prefs[templatesKey] = json.encodeToString(current.filterNot { it.builtIn })
            }
        }
    }

    /**
     * 导入模板文本，自动识别两种格式：
     * - JSON（原生模板，exportTemplateText 导出的）
     * - 网页 HTML（占位符契约见 TemplateHtml）
     * @return 成功返回模板名，失败返回 null
     */
    fun importTemplateText(text: String, fallbackName: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        // ① 全量导出（v102+：TemplateExport JSON，含字段值/样式/位置）
        if (trimmed.startsWith("{")) {
            val export = runCatching { json.decodeFromString(TemplateExport.serializer(), trimmed) }
                .getOrNull()
            if (export != null && export.state.fields.isNotEmpty()) {
                val id = "u_${System.currentTimeMillis()}"
                addUserTemplate(
                    WatermarkTemplate(
                        id = id,
                        name = export.name.ifBlank { fallbackName },
                        backend = export.backend,
                        html = export.html,
                        options = export.options,
                        snapshot = export.state.copy(templateId = id),
                        builtIn = false,
                    ),
                )
                return export.name.ifBlank { fallbackName }
            }
            // ② 旧版单模板 JSON（v103）：作为快照模板导入
            val tpl = runCatching { json.decodeFromString<WatermarkTemplate>(trimmed) }.getOrNull()
            if (tpl != null && tpl.fields.isNotEmpty()) {
                val id = "u_${System.currentTimeMillis()}"
                addUserTemplate(
                    tpl.copy(
                        id = id,
                        builtIn = false,
                        snapshot = tpl.snapshot ?: WatermarkState(
                            templateId = id,
                            fields = tpl.fields.map {
                                WatermarkField(
                                    id = "f_${it.type.name.lowercase()}",
                                    type = it.type,
                                    label = it.label,
                                    value = "",
                                    enabled = it.enabled,
                                    isTitle = it.isTitle,
                                    deletable = it.deletable,
                                )
                            },
                            style = tpl.style,
                        ),
                    ),
                )
                return tpl.name.ifBlank { fallbackName }
            }
        }
        // 网页 HTML 模板
        val parsed = com.engcamera.watermark.TemplateHtml.parseImport(trimmed, fallbackName) ?: return null
        val (name, defs) = parsed
        addUserTemplate(
            WatermarkTemplate(
                id = "u_${System.currentTimeMillis()}",
                name = name,
                backend = TemplateBackend.WEB,
                html = trimmed,
                fields = defs,
                options = listOf(
                    TemplateOptionDef("webScale", "整体缩放", "slider", 0.5f, 3f),
                    TemplateOptionDef("webBgOpacity", "面板不透明度", "slider", 10f, 100f),
                    TemplateOptionDef("accentColor", "强调色", "color"),
                ),
                builtIn = false,
            ),
        )
        return name
    }

    /** 删除用户导入的模板；当前工程正在用它则先切回经典 */
    fun deleteUserTemplate(id: String) {
        if (_orderedTemplates.value.none { it.id == id && !it.builtIn }) return
        if (_state.value.templateId == id) applyTemplate("classic")
        _orderedTemplates.update { templates -> templates.filterNot { it.id == id } }
        persistTemplates()
    }

    /** 批量重置勾选的工程：模板/样式/宽度/字段值全部回默认（保留各自锚点、旋转角与重力设置） */
    fun resetProjects(ids: Set<String>) {
        if (ids.isEmpty()) return
        fun defaults(old: WatermarkState) = WatermarkState(
            anchorX = old.anchorX,
            anchorY = old.anchorY,
            photoFooter = old.photoFooter,
            rotationDeg = old.rotationDeg,
            followGravity = old.followGravity,
        )
        val currentId = _projects.value.current
        // 勾选项里有当前工程：走 update()（同步内存 state + 工程槽位 + 持久化）
        if (currentId in ids) {
            update(continuousLocation = false) { defaults(it) }
        }
        // 其余勾选工程：直接重置 _projects 里的槽位
        val remaining = ids - currentId
        if (remaining.isNotEmpty()) {
            _projects.value = _projects.value.copy(
                projects = _projects.value.projects.map {
                    if (it.id in remaining) it.copy(state = defaults(it.state), continuousLocation = false) else it
                },
            )
        }
        scope.launch {
            context.appDataStore.edit {
                it[stateKey] = json.encodeToString(_state.value)
                it[projectsKey] = json.encodeToString(_projects.value)
            }
        }
    }

    /**
     * 编辑器顶栏"重置"：回到当前模板初始状态——不切换模板（工程组里的重置才回默认模板，见 resetProjects）。
     * 非快照模板：字段值恢复模板自己的 defaultValue（经典标题="工程施工记录"、
     * 巡逻标题=空→渲染回落显示标签"工作记录"，v266）、
     * 字段结构/样式回模板定义（颜色、滑杆等调整一并还原）；
     * 快照模板（导入含数据）：整份快照还原。位置/旋转/重力等摆放属性两种模板都保留。
     */
    fun resetToTemplate() {
        val cur = _state.value
        val tpl = WatermarkTemplates.find(cur.templateId) ?: return
        // 图片水印（v0.6.63，用户拍板）：重置模板数据**不动**图片字段——它是用户从相册
        // 选进来的图，不是模板数据，清掉等于把图丢了
        val imageFields = cur.fields.filter { it.type == FieldType.IMAGE }
        fun mergeImages(fields: List<WatermarkField>): List<WatermarkField> {
            if (imageFields.isEmpty()) return fields
            val result = fields.toMutableList()
            // 从下往上插（同 applyTemplate 的注释：落点=前面的非图片字段数）
            imageFields.asReversed().forEach { img ->
                val oldIdx = cur.fields.indexOfFirst { it.id == img.id }
                val before = cur.fields.take(oldIdx.coerceAtLeast(0)).count { it.type.isText }
                result.add(before.coerceIn(0, result.size), img)
            }
            return result
        }
        val snap = tpl.snapshot
        if (snap != null) {
            update {
                snap.copy(
                    templateId = tpl.id,
                    anchorX = cur.anchorX,
                    anchorY = cur.anchorY,
                    photoFooter = cur.photoFooter,
                    rotationDeg = cur.rotationDeg,
                    followGravity = cur.followGravity,
                    fields = mergeImages(snap.fields.filter { it.type.isText }) +
                        snap.fields.filter { it.type == FieldType.NAV_QR },
                )
            }
            return
        }
        val seenCounts = mutableMapOf<FieldType, Int>()
        val newFields = tpl.fields.filterNot { it.type == FieldType.NAV_QR }.map { def ->
            val k = seenCounts.getOrDefault(def.type, 0)
            seenCounts[def.type] = k + 1
            val existing = cur.fields.filter { it.type == def.type }.getOrNull(k)
            WatermarkField(
                id = existing?.id ?: "f_${def.type.name.lowercase()}_${System.currentTimeMillis()}" +
                    (if (k > 0) "_$k" else ""),
                type = def.type,
                label = def.label,
                // 重置=恢复模板自己的字段默认值（v266）：经典标题「工程施工记录」走 defaultValue，
                // 巡逻标题默认空→渲染回落显示标签「工作记录」（不再吃全局默认值的「工程施工记录」）
                value = def.defaultValue,
                enabled = def.enabled,
                isTitle = def.isTitle,
                deletable = def.deletable,
            )
        }
        update { it.copy(fields = mergeImages(newFields), style = tpl.style) }
    }

    fun setShutterSound(value: Boolean) {
        _shutterSound.value = value
        scope.launch {
            context.appDataStore.edit { it[shutterSoundKey] = value }
        }
    }

    fun setSaveOriginal(value: Boolean) {
        _saveOriginal.value = value
        scope.launch {
            context.appDataStore.edit { it[saveOriginalKey] = value }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        scope.launch {
            context.appDataStore.edit { it[themeModeKey] = mode.name }
        }
    }

    /** 设置自定义文件保存目录（SAF tree）；uri=null 恢复默认 DCIM/Camera */
    fun setSaveTree(uri: Uri?, name: String?) {
        _saveTree.value = if (uri != null) uri to (name ?: "所选目录") else null
        scope.launch {
            context.appDataStore.edit {
                if (uri != null) {
                    it[saveTreeUriKey] = uri.toString()
                    it[saveTreeNameKey] = name ?: "所选目录"
                } else {
                    it.remove(saveTreeUriKey)
                    it.remove(saveTreeNameKey)
                }
            }
        }
    }

    fun setGalleryColumns(columns: Int) {
        val c = columns.coerceIn(3, 6)
        _galleryColumns.value = c
        scope.launch {
            context.appDataStore.edit { it[columnsKey] = c }
        }
    }

    private fun enforceTitleUniqueness(state: WatermarkState): WatermarkState {
        if (state.fields.count { it.isTitle } <= 1) return state
        var titleSeen = false
        return state.copy(
            fields = state.fields.map { f ->
                if (f.isTitle && !titleSeen) {
                    titleSeen = true
                    f
                } else if (f.isTitle) {
                    f.copy(isTitle = false)
                } else {
                    f
                }
            },
        )
    }

    /** 存量数据迁移：放射阴影默认值 v250→v251（用户拍板 宽高50%/深浅30%/扩散70%）。
     *  仅恰好等于 v250 全套旧默认（0.8/0.8/0.24/0.5，即用户没动过拉杆）时替换；
     *  替换后特征消失，幂等。 */
    private fun migrateSoftShadowDefaults(s: WatermarkState): WatermarkState =
        if (s.style.softShadowW == 0.8f && s.style.softShadowH == 0.8f &&
            s.style.softShadowAlpha == 0.24f && s.style.softShadowSpread == 0.5f
        ) {
            s.copy(
                style = s.style.copy(
                    softShadowW = 0.5f,
                    softShadowH = 0.5f,
                    softShadowAlpha = 0.30f,
                    softShadowSpread = 0.7f,
                ),
            )
        } else {
            s
        }

    /** 存量数据迁移：时间格式默认值（v0.6.18，用户需求 2026-11-09）——
     *  马克·工程/工程白原本把时间固定渲染成「日期+星期+时分」/「点分日期+时分」，
     *  改成可选格式后，存量状态里的 timeFormat 仍是通用默认值，会让这两款显示成
     *  yyyy-MM-dd HH:mm:ss。仅当 timeFormat 仍等于通用默认（用户没调过）时替换成
     *  该模板自己的写法；替换后特征消失，幂等。 */
    private fun migrateTimeFormat(s: WatermarkState): WatermarkState {
        if (s.style.timeFormat != com.engcamera.util.TimeFormat.DEFAULT) return s
        val want = com.engcamera.util.TimeFormat.defaultFor(s.style.layout)
        if (want == com.engcamera.util.TimeFormat.DEFAULT) return s
        return s.copy(style = s.style.copy(timeFormat = want))
    }

    /** 字段 id 去重（v245 修复）：今日·打卡1 的拍摄人/工作单位都是 CUSTOM，applyTemplate 曾在
     *  同一毫秒生成两个相同 id——编辑器字段列表以 id 为 key 直接崩溃。首个保留原 id，
     *  后续重复追加序号后缀；无重复原样返回（幂等）。挂在 update 与启动迁移双链上，
     *  已带脏数据的存量状态在加载时即被修复 */
    private fun enforceUniqueFieldIds(input: WatermarkState): WatermarkState {
        val state = input.withNavigationField()
        if (state.fields.size == state.fields.map { it.id }.distinct().size) return state
        val seen = mutableSetOf<String>()
        return state.copy(
            fields = state.fields.map { f ->
                var id = f.id
                var n = 1
                while (!seen.add(id)) {
                    id = "${f.id}_${n}"
                    n++
                }
                if (id == f.id) f else f.copy(id = id)
            },
        )
    }
}

/** 简单服务定位器，避免引入 DI 框架 */
class AppContainer(context: Context) {
    internal val galleryIndex by lazy { com.engcamera.gallery.GalleryIndex(context.applicationContext) }
    val repository = WatermarkRepository(context)
    val locationSource = com.engcamera.location.LocationSource(context, repository.projects)

    /** 音量键→快门：由相机页组合期间注册、离开时清空（编辑器/相册页不触发） */
    var volumeKeyHandler: (() -> Boolean)? = null
}

/** 同一地点切换显示层级仍算一条，同名异址则分别保留。 */
@Serializable
data class PlaceHistoryEntry(val text: String, val parts: AddressParts? = null) {
    fun prependTo(history: List<PlaceHistoryEntry>): List<PlaceHistoryEntry> =
        (listOf(this) + history.filterNot {
            if (it.parts != null) it.parts == parts else it.text == text
        }).take(20)

    companion object {
        fun restore(json: Json, raw: String?, legacy: String?): List<PlaceHistoryEntry> =
            runCatching {
                when {
                    raw != null -> json.decodeFromString<List<PlaceHistoryEntry>>(raw)
                    legacy != null -> json.decodeFromString<List<String>>(legacy).map { PlaceHistoryEntry(it) }
                    else -> emptyList()
                }.filter { it.text.isNotBlank() }.distinct().take(20)
            }.getOrDefault(emptyList())
    }
}
