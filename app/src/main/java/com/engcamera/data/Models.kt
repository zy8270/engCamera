package com.engcamera.data

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** 应用主题模式：跟随系统 / 日间 / 夜间（设置抽屉切换，DataStore 持久化） */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** 水印字段类型 */
@Serializable
enum class FieldType {
    PROJECT_NAME, NOTE, DATETIME, LOCATION, CUSTOM, COUNT, WEATHER,
    /**
     * 盾牌验证行文字（v0.6.42，用户需求 2026-11-23）：「[盾牌] 已验证照片真实性」。
     * 只在三款打卡模板（今日·打卡 / 今日·打卡1 / 马克·打卡）出现，不可删除、恒排在最末
     * （编辑器里紧跟其后的就是防伪码行）；值留空 = 显示本地化的默认文案。
     */
    VERIFY,
    /**
     * 巡逻模板黄块标题文字（v0.6.51，用户需求 2026-12-01）：「执勤巡逻」原来写死在渲染器里，
     * 现在改成不可删除的副标题字段——留空 = 显示默认文案「执勤巡逻」。
     * 只在巡逻模板出现（编辑器里排在最前，就是画面左上黄块那一行）。
     */
    SUBTITLE,
    /**
     * 图片水印（v0.6.63，用户需求 2026-12-08）：用户从相册选的一张图，**不进文字块**，
     * 按自己的位置/大小/透明度/角度独立贴在照片上（几何见 WatermarkField 的 image* 属性、
     * 绘制见 com.engcamera.watermark.ImageWatermark）。
     *
     * 取景框定位的图片在主水印之上；相对块定位的旧图维持原有层级。
     */
    IMAGE,
    /** 独立于文字块的导航码，只保存设置，坐标在拍摄时确定。 */
    NAV_QR;

    val isText: Boolean get() = this != IMAGE && this != NAV_QR
}

/** 旧图片跟随文字块，点九宫格后改为取景框定位，手动调整时仅记取景框中心坐标。 */
@Serializable
enum class ImagePositionMode { BLOCK, FRAME_GRID, FRAME_FREE }

/** 单个水印字段（对应计划书 6.1） */
@Serializable
data class WatermarkField(
    val id: String,
    val type: FieldType,
    val label: String,
    val value: String,
    val enabled: Boolean = true,
    val isTitle: Boolean = false,
    /** 是否可删除（模板定义；旧数据按类型规则迁移：仅 NOTE/CUSTOM 可删） */
    val deletable: Boolean = true,
    /**
     * 该字段手动选定的结构化地址（v0.6.59，用户需求 2026-12-06）。
     *
     * 位置字段从「搜索位置」选中一条结果后，把那条结果的 [AddressParts] 存下来——
     * 用户之后调地址层级开关（省/市/区…）时，重拼的是**他选的那个地点**，
     * 而不是实时 GPS 的位置。null/空 = 跟随实时定位（默认）。
     *
     * 为什么必须落在字段上（不能只放对话框本地状态）：用户可能改完层级点确定、
     * 下次再打开继续调；只存本地状态的话第二次打开就又回到真实位置了。
     */
    val pickedAddress: AddressParts? = null,
    // ---- 图片水印（v0.6.63，用户需求 2026-12-08；只有 type=IMAGE 用这些属性）----
    /**
     * 图片文件名（`filesDir/watermark_images/` 下；实际位图经
     * [com.engcamera.util.WatermarkImageStore] 无参取用——渲染器拿不到 Context）。
     * 空串 = 还没选图（编辑器里显示「添加图片」入口）。
     */
    val imageFile: String = "",
    /**
     * BLOCK 为原来的块内偏移，保留默认值以兼容存量项目和导入模板。
     * FRAME_GRID 为取景框的 0/0.5/1 定位点；FRAME_FREE 为图片中心在画面中的实际比例。
     * 两种取景框坐标均按成片的正立方向保存。
     */
    val imageX: Float = 0.5f,
    val imageY: Float = -0.5f,
    /**
     * 图片长边占**取景器短边**的比例。
     *
     * 短边在任何持机方向下都是同一个物理量，所以旋转时图片大小恒定，
     * 不会因为横屏变大变小；也不会因为换模板改了块宽而缩放。
     *
     * 选图时按「长边 < 取景器短边 20% 放大到 20%、> 40% 缩到 40%」自动归一；
     * 用户可再用拉杆微调。
     */
    val imageSize: Float = 0.35f,
    /**
     * ---- 字段高亮（v0.6.66，用户需求 2026-12-11）----
     *
     * 只对**普通文字字段**开放（deletable=true：备注 / 新增的自定义字段）。
     * 效果=在该模板原有字号/字色基础上加粗、放大、外发光等，让这一行在成片里更醒目；
     * 每个水印模板有一套自己的预设（字体/底色不同，发光色与渐变也不同），
     * 见 [com.engcamera.watermark.FieldHighlight]。
     *
     * [highlightPreset] 是**编号**，切水印模板时编号原样带过去（工程模板第 1 个预设
     * → 液态玻璃第 1 个预设），所以每款模板的预设数保持一致。
     */
    val highlight: Boolean = false,
    /** 高亮预设编号（0..PRESET_COUNT-1） */
    val highlightPreset: Int = 0,
    /** 字号倍率微调；-1 = 跟随预设，>0 = 用户拉杆值 */
    val highlightScale: Float = -1f,
    /** 发光强度微调；-1 = 跟随预设，0 = 关闭发光，>0 = 倍率 */
    val highlightGlow: Float = -1f,
    /** 发光/渐变主色覆盖；0 = 跟随预设 */
    val highlightColor: Long = 0L,
    /** 图片不透明度百分比（10~100，默认 100）；只有它在字段面板外面，其余折叠 */
    val imageOpacity: Int = 100,
    /**
     * 相对默认朝向的旋转角（度）。0 = 跟随重力（成片里永远摆正，与核心水印同规则）；
     * 用户用右下角拉杆转过的角度叠加在重力角之上，双击拉杆清零。
     */
    val imageRotation: Float = 0f,
    val imagePosition: ImagePositionMode = ImagePositionMode.BLOCK,
    /** 照片九宫格，从左上到右下 0..8。默认右上，避开左下文字和右下角标。 */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val navPosition: Int = 2,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @Serializable(with = StoredNavigationQrStyle::class)
    val navStyle: NavigationQrStyle = NavigationQrStyle(),
    /** 覆盖位置字段的坐标行和导航终点（WGS-84）。空值跟随地点，不改地址或照片元数据。 */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val customCoordinates: WatermarkCoordinates? = null,
    val timeStep: TimeStep? = null,
)

/** 水印样式（对应计划书 6.2，颜色为 ARGB Long） */
@Serializable
data class WatermarkStyle(
    val titleBgColor: Long = 0xCC1D4E89,      // 半透明深蓝（用户拍板 2026-10-13，原 0xFF1D4E89 不透明）
    val titleTextColor: Long = 0xFFFFFFFF,    // 白色
    val bodyBgColor: Long = 0x99000000,       // 半透明黑（待确认 1 方案 A）
    val bodyTextColor: Long = 0xFFFFFFFF,     // 白色
    val titleFontSizeRatio: Float = 0.038f,   // 相对画面宽度
    val bodyFontSizeRatio: Float = 0.030f,    // 相对画面宽度
    val maxWidthRatio: Float = 0.576f,        // 水印块最大宽度比例（v0.2.7 收窄 2/3 后按用户反馈 ×1.2 加宽）
    val paddingRatio: Float = 0.014f,         // 内边距比例
    val lineSpacingRatio: Float = 0.006f,     // 行距比例
    val cornerRatio: Float = 0.006f,          // 圆角比例
    // ---- 0.6.0 模板系统扩展（各模板按需使用）----
    val layout: String = "CLASSIC",           // 原生布局标识（见 WatermarkRenderer；默认模板=经典工程蓝，v0.6.44）
    val accentColor: Long = 0xFF1D4E89,       // 主题强调色（线条/竖条/角标）
    val borderColor: Long = 0xFFFFFFFF,       // 边框颜色（边框卡片等）
    val bgOpacity: Int = 100,                 // 背景不透明度百分比（0-100）
    val recDot: Boolean = true,               // 记录点（经典模板标题条左侧的录制指示灯，默认开）
    val recDotColor: Long = 0xFFFFC107L,      // 记录点颜色（默认金色）
    val recDotSize: Float = 1.2f,             // 记录点大小倍数（120% 经用户拍板最美观，可调）
    val recGlow: Float = 0f,                  // 光晕大小（0=不画，1=记录点半径）
    val recDotOffset: Float = 0.02f,          // 记录点额外左边距（相对水印块宽度比例，默认 2%）
    val borderWidth: Float = 1f,              // 边框卡片：边框粗细倍数（1=标准线宽）
    val gradientColor: Long = 0xFF000000L,    // 渐变底栏：渐变基色（顶部透明→底部此色）
    val webScale: Float = 1.5f,               // 网页模板整体缩放（1=模板原始大小，默认 1.5=块宽 75% 画面宽，用户拍板 2026-10-14）
    val weatherEmoji: Boolean = true,         // 天气文本首位扁平 emoji（如 ☀️ 晴 26℃），默认开
    // ---- v156 网页透明度独立 ----
    val webBgOpacity: Int = 85,               // 网页模板面板不透明度百分比（0-100；独立于原生 bgOpacity，互不串值）
    // ---- v158 液态玻璃：参数对齐 AndroidLiquidGlassView 库（预览用库视图实时渲染，
    //      成片用同款 AGSL 着色器的 CPU 移植；dp 值按 画面宽/360 等比换算成 px 保证预览/成片一致）----
    val glassCornerRadius: Float = 15f,      // 圆角：占短边百分比 0~50（50%=正半圆封顶，默认 15%；v236 前为 dp 0~99）
    val glassRefractionHeight: Float = 20f,  // 折射高度 dp（库默认 20，12~50）
    val glassRefractionOffset: Float = 70f,  // 折射偏移 dp（库默认 70，20~120，渲染时取负）
    val glassTintAlpha: Float = 0f,          // 着色透明度 0~1（库默认 0）
    val glassTintRed: Float = 1f,            // 着色 RGB（库默认全 1）
    val glassTintGreen: Float = 1f,
    val glassTintBlue: Float = 1f,
    val glassDispersion: Float = 0.5f,       // 色散 0~1（库默认 0.5）
    val glassBlurRadius: Float = 0f,         // 模糊半径（库默认 0.01≈0，0~50）
    val textShadow: Float = 1f,              // 文字阴影强度倍数（液态玻璃，0=无阴影，默认 1）
    // ---- v171 阴影细分（用户拍板默认值 2026-10-16：大小 1.0/扩散 1.0/透明度 100%/偏移 1.0）----
    val shadowSpread: Float = 1f,            // 阴影扩散倍数（只放大模糊半径，1=旧效果）
    val shadowAlpha: Float = 1f,             // 阴影透明度 0~1（默认 100%，用户拍板 2026-10-16）
    val shadowOffsetY: Float = 1f,           // 阴影垂直偏移倍数（1=旧效果）
    // ---- v159 位置字段经纬度开关 ----
    val showLatLng: Boolean = false,         // 显示独立的经纬度行
    // ---- v249 今日·打卡/打卡1 椭圆放射阴影（模板选项拉杆；默认值用户拍板 2026-10-31 v251） ----
    val softShadowW: Float = 0.5f,           // 阴影长轴半径 = 内容长边 × 此倍率
    val softShadowH: Float = 0.5f,           // 阴影短轴半径 = 内容短边 × 此倍率
    val softShadowAlpha: Float = 0.30f,      // 中心深浅（0=全透 1=不透明）
    val softShadowSpread: Float = 0.7f,      // 扩散：中间档停靠位置（越大越向外延展）
    val softShadowColor: Long = 0xFF000000,  // 阴影颜色
    // ---- v0.6.16 品牌 logo（仅 4 款工程模板：经典工程蓝/马克·工程/马克·工程白/今日·工程）----
    /** logo 容器边长 = 水印块宽 × 此比例（渲染侧再钳到 ≤0.5：超半宽标题就没位置了） */
    val logoSize: Float = 0.18f,
    // ---- v0.6.17 水印整体透明度（所有模板的模板选项顶部拉杆，10~100%）----
    /** 水印整体不透明度百分比（10~100，默认 100）；防伪码条不跟随（保持恒清晰） */
    val overallOpacity: Int = 100,
    // ---- v0.6.21 地址选项（Issue #3 用户需求 2026-11-12）----
    /** 地址层级拼装顺序（逗号分隔 key，见 AddressParts.ALL_KEYS） */
    val addressOrder: String = AddressParts.DEFAULT_ORDER,
    /** 隐藏的地址层级（逗号分隔 key）。默认隐藏国家+邮编，与升级前的输出一致 */
    val addressHidden: String = AddressParts.DEFAULT_HIDDEN,
    // ---- v0.6.18 时间格式（水印编辑器时间字段的格式选择器，用户需求 2026-11-09）----
    /**
     * 时间显示格式（SimpleDateFormat 模式串）。仅对"时间整串渲染"的模板生效；
     * 打卡/巡逻等把时间拆成日期行+星期+大号时分的固定版式模板忽略此值
     * （见 TimeFormat.FIXED_LAYOUTS，编辑器对它们不显示选择器）。
     */
    val timeFormat: String = com.engcamera.util.TimeFormat.DEFAULT,
    // ---- v0.6.62 今日·打卡2（用户需求 2026-12-08）----
    /**
     * 备注文字字号 = 画面宽 × 此比例（只有「今日·打卡2」暴露这个模板选项）。
     * 该模板的备注独占最上方一行，用户要求"备注的文字大小要在文字选项内可调"。
     * 默认 4.1%：参考图备注墨迹高 36px / 宽 278px（画面 960px），比三行正文大一档。
     */
    val noteFontSize: Float = 0.041f,
    /**
     * 备注与下方三行之间的间距 = 画面宽 × 此比例（只有「今日·打卡2」暴露这个模板选项，
     * v0.6.64 用户需求 2026-12-08：「备注和下方文字之间的间距也做一个拉杆」）。
     * 默认 4.49%：参考图备注墨迹底 1054 → 首行墨迹顶 1109（960px 画面）。
     */
    val noteGap: Float = 0.0449f,
    /**
     * 「今日·打卡2」的水印宽度 / 换行点 = 画面宽 × 此比例（v0.6.65，用户需求 2026-12-09）。
     *
     * 用户原话：「模板的换行点还是改为默认 4/5 吧，然后做个水印宽度拉杆，以这个拉杆来控制
     * 换行点（默认 80%）」。所以这里一个值同时管两件事：
     * - 地点行整行最多排到这里就折行（换行点）；
     * - 水印块的排版宽度上限（超长的备注也跟着它折行）。
     *
     * 默认 0.8 = 4/5 画面宽。
     */
    val wrapWidthRatio: Float = 0.8f,
    /**
     * 地址层级之间用「 · 」分隔（只有「今日·打卡2」默认开）。
     *
     * 用户需求（2026-12-08）：地点里「区和位置之间」「省和市之间」都要用点隔开，
     * 即 `海南省 · 海口市龙华区 · 滨濂南二里巷`——市与区属于同一个地名组，不插点。
     * 只对全 CJK 地址生效（拉丁地址继续用 ", "）。
     */
    val addressDotSep: Boolean = false,
    /** 空值沿用模板初始样式。手动选定的坐标设置在同一工程的普通模板间继承。 */
    val coordinateStyle: CoordinateStyle? = null,
    /** 仅在照片扩展底栏中使用的底色，保持 JPEG 成片与编辑预览一致。 */
    val photoFooterColor: Long = 0xFF202831L,
)

/**
 * 天气文本 → 扁平 emoji 前缀（系统 Noto Color Emoji 即扁平风格）。
 * 按词匹配，先具体后宽泛（雷阵雨先于雨、阵雨/毛毛雨先于雨、多云先于晴）；
 * 没匹配上（含"未获取天气"）不加。手动编辑的天气值同样生效。
 */
fun weatherEmojiPrefix(text: String): String = when {
    "雷" in text -> "⛈️ "
    "雪" in text || "雹" in text -> "🌨️ "
    "阵雨" in text || "毛毛雨" in text -> "🌦️ "
    "雨" in text -> "🌧️ "
    "雾" in text || "霾" in text || "沙" in text || "尘" in text -> "🌫️ "
    "多云" in text -> "⛅ "
    "阴" in text -> "☁️ "
    "晴" in text -> "☀️ "
    else -> ""
}

/** 拼图标题去除旧式尾部坐标。若原文只有坐标，继续按原先的兜底约定展示。 */
fun stripLatLng(text: String): String = addressWithoutCoordinates(text).ifBlank { text }

/**
 * 动态值占位符本地化：LocationSource 输出的"未获取定位"/"定位中…"是中文原文，
 * 英文模式下直接烧进成片会是中文（v0.6.14）。原生/网页渲染共用。
 */
fun localizeDynamicPlaceholder(text: String): String = when (text) {
    "未获取定位" -> com.engcamera.i18n.I18n.t("未获取定位")
    "未获取天气" -> com.engcamera.i18n.I18n.t("未获取天气")
    "定位中…" -> com.engcamera.i18n.I18n.t("定位中…")
    else -> text
}

/** 水印整体状态（对应计划书 6.3） */
@Serializable
data class WatermarkState(
    val fields: List<WatermarkField> = defaultFields(),
    val style: WatermarkStyle = WatermarkStyle(),
    /**
     * 归一化中心点 0..1；**默认左下角**（v0.6.44，用户需求 2026-11-23：首次安装默认
     * 经典工程蓝 + 左下角）。
     * 参照系为重力（v0.6.4，用户拍板 2026-10-16）：「下方」=物理重力方向（桌面所在侧），
     * 与持机方向无关——竖屏在画面下缘，横屏/倒置仍稳定在物理下方；
     * 预览显示由浮层按量化重力角转到屏幕系，成片显示系=重力系直接落位。
     */
    val anchorX: Float = 0f,
    val anchorY: Float = 1f,
    /** 重力跟随关闭时使用的固定旋转角 */
    val rotationDeg: Float = 0f,
    /** 重力跟随开启后按重力 90° 量化旋转水印文字；位置（锚点）恒为重力参照系 */
    val followGravity: Boolean = true,
    /** 当前水印模板 id（默认=经典工程蓝，v0.6.44；内置见 TemplatePresets，用户导入的存 DataStore） */
    val templateId: String = "classic",
    // ---- v0.6.16 防伪码 ----
    /**
     * 右下角标记总开关（v0.6.57，用户需求 2026-12-05）：「防伪码&品牌」那一行左侧的开关。
     * 关掉 = 防伪码与品牌角标**都不显示**（右下角什么都不印）。
     * 默认 true，与升级前行为一致（老用户不会因为新增这个开关突然丢东西）。
     */
    val marksEnabled: Boolean = true,
    /**
     * 常驻图片右下角的防伪码开关（v0.6.44 默认开，用户需求 2026-11-23：首次安装即显示）。
     * v0.6.57 起是 [marksEnabled] 之下的**分开关**：总开关关掉时它开着也不画。
     */
    val antiFake: Boolean = true,
    /**
     * 手动指定的防伪码（空=按成片画面内容自动计算）。
     * 手动值只决定"画上去的 14 位"，不改变指纹算法——校验脚本会因此判不一致，
     * 属用户主动选择（编辑器对话框里会写明）。
     */
    val antiFakeCode: String = "",
    // ---- v0.6.16 品牌 logo（4 款工程模板标题栏左侧；默认关=不显示）----
    val logoEnabled: Boolean = false,
    /** 自定义 logo 文件名（空=用 app 图标；实际文件在 filesDir/brand_logo/ 下） */
    val logoFile: String = "",
    // ---- v0.6.31 右下角品牌角标（Issue #5 用户需求 2026-11-15）----
    /**
     * 常驻图片右下角的品牌角标开关（**默认开**：内置默认标识，
     * 与防伪码是两个独立开关——防伪码默认关，角标默认开）。
     * 角标画在「防伪 码」行正上方，两者共用同一个重力旋转矩阵。
     */
    val brandBadge: Boolean = true,
    /**
     * 在线角标键 online:编号 或外部导入的角标图片文件名（空 = 内置默认文字角标「工程水印 / 相机 真实可验」，
     * 代码绘制不打包图片；实际文件在 filesDir/brand_badge/ 下）。
     */
    val brandBadgeFile: String = "",
    /**
     * 角标三行文字的自定义值（v0.6.31 用户需求 2026-11-15「文字也加入可以自定义编辑」）。
     * 空 = 用默认文案（工程水印 / 相机 / 真实可验）。
     * 只在「未导入图片」时生效——导入图片后整块由图片替代，文字不再绘制。
     */
    val brandBadgeLine1: String = "",
    val brandBadgeLine2: String = "",
    val brandBadgePill: String = "",
    /**
     * 导入图片角标的尺寸倍率（v0.6.40，用户需求 2026-11-22）：
     * 相对默认上限（0.16W × 0.09H）的倍数，0.4~2.0，默认 1.0。
     * 只在「使用了自定义图片」时由编辑器拉杆控制；文字角标不受影响。
     */
    val brandBadgeScale: Float = 1f,
    /** 照片的第十个位置。保留原锚点给录像及旧版模板，旧工程默认在图内。 */
    val photoFooter: Boolean = false,
)

/**
 * 标注文字模板记忆（v0.6.43，用户需求 2026-11-23）：下次添加文字时默认用这套
 * 模板与配色；每条文字元素自身也带一份（已有元素不受后续改动影响）。
 */
@Serializable
data class TextTemplateStyle(
    /** 模板 id，见 com.engcamera.watermark.TextTemplate */
    val templateId: String = "none",
    /** 文字颜色（ARGB） */
    val textColor: Long = 0xFFFF5252L,
    /** 背景填充色（TAG/DOT_TAG/CARD）或描边色（OUTLINE），ARGB */
    val bgColor: Long = 0xF2FFFFFFL,
    /** 标记点颜色（只有 DOT_TAG 圆点标签用），默认黄（对齐参考图） */
    val markerColor: Long = 0xFFFFC107L,
)

/** 拍照瞬间填充的动态值 */
@Serializable
data class DynamicValues(
    /** yyyy-MM-dd HH:mm:ss */
    val time: String = "",
    /** 位置文本：地址 + 经纬度，或降级后的经纬度/未获取定位 */
    val location: String = "未获取定位",
    /** 天气文本（如"晴 26℃"），跟随定位自动获取 */
    val weather: String = "",
    /**
     * 结构化地址（v0.6.21）：各级可开关/排序的原始数据。
     * 空 = 没有结构化地址，此时位置字段回退 [location] 整串。
     */
    val addressParts: AddressParts = AddressParts(),
    /** 独立于反查地址缓存的 WGS-84 现场坐标（纬度、经度），随照片快照冻结。 */
    val navigationFix: Pair<Double, Double>? = null,
)

/** 默认字段（对应计划书 6.1 + 用户补充：计数；顺序用户拍板 2026-10-13：标题/时间/位置/天气/计数/备注） */
fun defaultFields(): List<WatermarkField> = listOf(
    WatermarkField(
        id = "f_project",
        type = FieldType.PROJECT_NAME,
        label = "工程名称",
        value = "工程施工记录",
        isTitle = true,
        deletable = false,
    ),
    WatermarkField(
        id = "f_time",
        type = FieldType.DATETIME,
        label = "时间",
        value = "",
        deletable = false,
    ),
    WatermarkField(
        id = "f_location",
        type = FieldType.LOCATION,
        label = "位置",
        value = "",
        deletable = false,
    ),
    defaultNavigationField(),
    WatermarkField(
        id = "f_weather",
        type = FieldType.WEATHER,
        label = "天气",
        value = "",
        deletable = false,
    ),
    WatermarkField(
        id = "f_note",
        type = FieldType.NOTE,
        label = "备注",
        value = "三层梁板钢筋绑扎完成",
    ),
    WatermarkField(
        id = "f_count",
        type = FieldType.COUNT,
        label = "计数",
        value = "1",
        enabled = false, // 计数默认关闭（用户确认 2026-10-11）
        deletable = false,
    ),
)

// ================= 水印模板（0.6.0） =================

/** 模板渲染后端：原生 Canvas（内置默认，高性能） / WebView 网页（导入与花哨内置） */
@Serializable
enum class TemplateBackend { NATIVE, WEB }

/** 模板的字段定义：切换模板时生成字段，deletable 覆盖类型默认规则 */
@Serializable
data class TemplateFieldDef(
    val type: FieldType,
    val label: String,
    val enabled: Boolean = true,
    val deletable: Boolean = false,
    val isTitle: Boolean = false,
    /** true=启用状态恒用模板默认、不跟随用户存量（如今日·打卡的天气默认关，用户需求 2026-10-31） */
    val forceEnabled: Boolean = false,
    /** 重置当前工程时恢复的字段值（v266）：经典模板标题=「工程施工记录」；
     *  空串=重置为空、渲染回落显示 label（如巡逻标题回落「工作记录」，用户需求 2026-11-07） */
    val defaultValue: String = "",
)

/** 模板暴露的可调选项（编辑器内编辑；值写入 WatermarkStyle 对应键） */
@Serializable
data class TemplateOptionDef(
    val key: String,          // style 键：accentColor/bodyBgColor/bgOpacity/cornerRatio...
    val label: String,        // 显示名：主题色/底色/不透明度...
    val kind: String,         // "color" | "slider" | "switch"
    val min: Float = 0f,
    val max: Float = 1f,
)

/**
 * 水印模板：布局+默认样式+字段配置+可调选项。
 * NATIVE 用 style.layout 标识布局由 WatermarkRenderer 绘制；
 * WEB 用 html（占位符 {{TYPE|label=..|deletable=..}}，data-name 为模板名）由 WebView 渲染。
 */
@Serializable
data class WatermarkTemplate(
    val id: String,
    val name: String,
    val backend: TemplateBackend = TemplateBackend.NATIVE,
    val html: String? = null,
    val fields: List<TemplateFieldDef> = emptyList(),
    val style: WatermarkStyle = WatermarkStyle(),
    val options: List<TemplateOptionDef> = emptyList(),
    val builtIn: Boolean = true,
    /** 全量状态快照（带数据导出的模板）：非空时应用模板=整份状态原样还原（含字段值） */
    val snapshot: WatermarkState? = null,
    /** 模板自带默认锚点（归一化）：非空时应用模板把水印摆到该位置（如液态玻璃=底部居中 0.5/1.0） */
    val anchorX: Float? = null,
    val anchorY: Float? = null,
)

/** 工程组条目：一个工程 = 一份完整水印状态（字段/样式/位置） */
@Serializable
data class ProjectGroupEntry(
    val id: String,
    val name: String,
    val state: WatermarkState,
    /** 只属于本工程，不随水印模板导入、导出或复制到新工程。 */
    val continuousLocation: Boolean = false,
)

/** 工程组存储：列表 + 当前选中的工程 id */
@Serializable
data class ProjectGroups(
    val current: String = "default",
    val projects: List<ProjectGroupEntry> = listOf(
        ProjectGroupEntry("default", "默认工程", WatermarkState()),
    ),
) {
    val currentEntry: ProjectGroupEntry? get() = projects.firstOrNull { it.id == current }

    internal fun withCurrentState(state: WatermarkState, continuousLocation: Boolean? = null) =
        copy(projects = projects.map {
            if (it.id == current) it.copy(
                state = state,
                continuousLocation = continuousLocation ?: it.continuousLocation,
            ) else it
        })
}


/**
 * 模板导出格式 v2（全量）：模板定义 + 当前完整状态（字段值/样式/锚点）。
 * "导出是什么样的，在另一台设备导入就是什么样的"。
 */
@Serializable
data class TemplateExport(
    val format: Int = 2,
    val name: String,
    val backend: TemplateBackend = TemplateBackend.NATIVE,
    val html: String? = null,
    val options: List<TemplateOptionDef> = emptyList(),
    val state: WatermarkState,
)

/** 未启用计数时保持原值。成片显示保存前的数值，下一张才使用新数值。 */
internal fun WatermarkState.incrementPhotoCount(): WatermarkState {
    if (fields.none { it.type == FieldType.COUNT && it.enabled }) return this
    return copy(fields = fields.map { field ->
        if (field.type == FieldType.COUNT && field.enabled) {
            val value = field.value.filter { it.isDigit() }.toIntOrNull() ?: 0
            field.copy(value = (value + 1).toString())
        } else field
    })
}
