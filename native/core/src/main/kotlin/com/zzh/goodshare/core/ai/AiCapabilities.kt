package com.zzh.goodshare.core.ai

/** KV 偏好存储端口（Dart shared_preferences 对位；C5 设置键位契约冻结——键名逐字）。
 *  平台实现（SharedPreferences/DataStore）随平台层落位，:core 测试用内存 fake。 */
interface PreferencesPort {
    fun getBool(key: String): Boolean?
    fun setBool(key: String, value: Boolean)
    fun getString(key: String): String?
    fun setString(key: String, value: String)
}

/** AI 能力开关与本机能力检测（2026-09-27 决策：设置页开关 + 首次检测持久化；lib/ai/capabilities.dart 同步化移植）。
 *
 *  - 开关（图片 OCR）：默认开启，用户可关；
 *  - 能力检测：**首次触发后结果持久化，此后不再检测**（用户拍板）；
 *  - 无能力时设置页小字提示，开关置灰；有能力则默认开启。
 *
 *  翻译（2026-09-28）**不走一次性持久化**：可用性取决于语言包下载状态，每次进入设置页实时查询。
 *  通知面：Dart ChangeNotifier 对位 = [listeners]（平台层订阅刷新设置页）。 */
class AiCapabilities(private val prefs: PreferencesPort) {

    // ── 键位（C5 冻结契约：与 Dart 侧逐字一致，勿改）──
    private val prefOcrEnabled = "ai_ocr_enabled"
    private val prefUrlFetchEnabled = "ai_url_fetch_enabled"
    private val prefAsrEnabled = "ai_asr_enabled"
    private val prefDetected = "ai_capability_detected"
    private val prefOcrAvailable = "ai_ocr_available"
    private val prefTranslationEnabled = "ai_translation_enabled"
    private val prefTargetLang = "ai_translation_target"
    private val prefSubtitleMode = "ai_subtitle_mode"
    private val prefOnDeviceAsyncEnabled = "ai_on_device_async_enabled"

    val listeners = mutableListOf<() -> Unit>()

    private fun notifyListeners() {
        for (l in listeners) l()
    }

    var ocrEnabled: Boolean = true // 用户开关
        private set
    var urlFetchEnabled: Boolean = true // 链接离线抓取网页正文（无设备能力依赖，不需要检测）
        private set
    // R1/R2 开关已删（2026-10-09 二次收敛）：自动摘要随模型在位自动生效；打码硬编码生效。
    var asrEnabled: Boolean = true // 录音/音频端侧转写（Sherpa 离线，无 GMS 依赖）
        private set
    var ocrAvailable: Boolean? = null // 本机检测结果（null = 尚未检测）
        private set

    // ───────── 翻译（2026-09-28） ─────────
    var translationEnabled: Boolean = true // 用户开关（引擎不可用时设置页置灰并说明原因）
        private set
    var targetLang: String = "zh" // 目标语言（BCP-47）
        private set
    var subtitleMode: SubtitleMode = SubtitleMode.bilingual // 字幕译文模式
        private set
    var translationAvailable: Boolean? = null // 实时查询结果（null = 尚未查询）
        private set

    // ───────── 端侧异步模式（W6-a，2026-11-07） ─────────
    /** 「端侧异步模式」开关（默认关 = 存量语义零变化）：开启后即时摘要走宿主端侧算力。 */
    var onDeviceAsyncEnabled: Boolean = false
        private set

    /** 翻译引擎路由（装配注入）；null = 未接入翻译层。 */
    var router: TranslationRouter? = null

    /** ML Kit 引擎实例（语言包下载/查询入口）；null = 无该引擎（T2.7 设备面落地）。 */
    var engine: MlKitTranslationEngine? = null

    private var _detected = false

    /** 是否已完成过首次检测（含从持久化恢复）。 */
    val detected: Boolean get() = _detected

    fun load() {
        ocrEnabled = prefs.getBool(prefOcrEnabled) ?: true
        urlFetchEnabled = prefs.getBool(prefUrlFetchEnabled) ?: true
        asrEnabled = prefs.getBool(prefAsrEnabled) ?: true
        onDeviceAsyncEnabled = prefs.getBool(prefOnDeviceAsyncEnabled) ?: false
        translationEnabled = prefs.getBool(prefTranslationEnabled) ?: true
        targetLang = prefs.getString(prefTargetLang) ?: "zh"
        if (!isSupportedTarget(targetLang)) targetLang = "zh" // 历史脏值兜底
        subtitleMode = SubtitleMode.entries.firstOrNull { m -> m.name == prefs.getString(prefSubtitleMode) }
            ?: SubtitleMode.bilingual
        _detected = prefs.getBool(prefDetected) ?: false
        if (_detected) {
            // OCR 已切换为 bundled 离线库，本机恒可用（不再依赖 GMS）。
            // 忽略旧持久化结果，避免早期在无 GMS 设备误判的 false 永久锁死开关。
            ocrAvailable = true
        }
        notifyListeners()
    }

    /** 首次调用执行检测并持久化；之后调用直接返回（幂等）。 */
    fun ensureDetected() {
        if (_detected) return
        detect()
    }

    /** 执行本机能力检测并持久化结果。 */
    fun detect() {
        detectOcr()
        prefs.setBool(prefDetected, true)
        prefs.setBool(prefOcrAvailable, ocrAvailable ?: false)
        _detected = true
        notifyListeners()
    }

    private fun detectOcr() {
        // 已切换为 bundled 中文识别库（com.google.mlkit:text-recognition-chinese），模型随 APK 打包，
        // 不依赖 GMS / Play 动态下载，故本机恒可用（含国内无 GMS 设备）。
        ocrAvailable = true
    }

    fun setOcrEnabled(v: Boolean) {
        ocrEnabled = v
        prefs.setBool(prefOcrEnabled, v)
        notifyListeners()
    }

    fun setUrlFetchEnabled(v: Boolean) {
        urlFetchEnabled = v
        prefs.setBool(prefUrlFetchEnabled, v)
        notifyListeners()
    }

    fun setAsrEnabled(v: Boolean) {
        asrEnabled = v
        prefs.setBool(prefAsrEnabled, v)
        notifyListeners()
    }

    fun setOnDeviceAsyncEnabled(v: Boolean) {
        onDeviceAsyncEnabled = v
        prefs.setBool(prefOnDeviceAsyncEnabled, v)
        notifyListeners()
    }

    // ───────── 翻译设置 ─────────

    /** 实时查询翻译引擎可用性（语言包就绪才算可用，见 MlKitTranslationEngine）。 */
    fun checkTranslationAvailable(): Boolean {
        val r = router
        if (r == null) {
            translationAvailable = false
            notifyListeners()
            return false
        }
        val e = r.resolve()
        translationAvailable = e !is NoopTranslationEngine
        notifyListeners()
        return translationAvailable!!
    }

    /** 不可用原因（设置页小字）；可用时为 null。 */
    fun translationUnavailableReason(): String? {
        val r = router ?: return "翻译层未接入"
        return r.unavailableReason()
    }

    /** 下载目标语言包（设置页入口）。完成后丢弃路由缓存，让新状态立即生效。 */
    fun downloadLanguagePack(lang: String? = null): Boolean {
        val eng = engine ?: return false
        val ok = eng.downloadLanguage(lang ?: targetLang)
        router?.reset()
        checkTranslationAvailable()
        return ok
    }

    fun setTranslationEnabled(v: Boolean) {
        translationEnabled = v
        prefs.setBool(prefTranslationEnabled, v)
        notifyListeners()
    }

    fun setTargetLang(v: String) {
        if (!isSupportedTarget(v)) return
        targetLang = v
        router?.reset() // 语言包就绪状态随语言变化，缓存结果作废
        prefs.setString(prefTargetLang, v)
        checkTranslationAvailable()
    }

    fun setSubtitleMode(v: SubtitleMode) {
        subtitleMode = v
        prefs.setString(prefSubtitleMode, v.name)
        notifyListeners()
    }
}

/** ML Kit 翻译引擎端口（T2.7 设备面实现；:core 仅接口，语言包下载/查询入口）。 */
interface MlKitTranslationEngine {
    fun downloadLanguage(lang: String): Boolean
}
