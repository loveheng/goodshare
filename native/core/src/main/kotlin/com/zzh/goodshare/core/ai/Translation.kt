package com.zzh.goodshare.core.ai

/** 端侧文本翻译层（2026-09-28，lib/ai/translation.dart 同步化移植，设计 asr-subtitle.md §8）。
 *  作用域是**文本层**——拿到 cue 文本或条目正文之后才介入，与 ASR / OCR 完全解耦。
 *  骨架期引擎实现只有 Noop（MlKit 实现随 T2.7 设备面落地）；真离线自托管模型按同一接口插拔。
 *  缓办注记：TranslationStore（documents/translations 文件导出）为 path_provider 平台面，E4 落位。 */

/** 端侧翻译引擎接口（设计 §8 契约）。 */
interface TranslationEngine {
    /** 实现名（日志 / 设置页展示）。 */
    val name: String

    /** 平台与前置门禁：平台是否支持、GMS 是否可用、**语言包是否已下载**。 */
    val isAvailable: Boolean

    /** 不可用时给人类看的原因（设置页小字）；可用时为 null。 */
    val unavailableReason: String?

    /** 支持的目标语言集合（BCP-47）；引擎在 isAvailable=false 时可以返回空集。 */
    fun supportedTargets(): Set<String>

    /** 翻译单句。返回 null = **未产出译文**（不可用 / 无需翻译），调用方保留原文，不视为错误。 */
    fun translate(text: String, from: String, to: String): String?
}

/** 兜底实现：恒不产出译文，调用方保留原文。
 *  存在的意义是「翻译永不卡死队列」——产物退化为原文而非死信（与 §8 降级条款一致）。 */
class NoopTranslationEngine : TranslationEngine {
    override val name = "未启用翻译"
    override val isAvailable = true
    override val unavailableReason = "当前无可用的端侧翻译引擎，产物保留原文"
    override fun supportedTargets(): Set<String> = K_TARGET_LANGUAGES.toSet()
    override fun translate(text: String, from: String, to: String): String? = null
}

private val SENTENCE_TERMINATORS = setOf("。", "！", "？", ".", "!", "?", "；", ";", "…")

/** 句子级切分：MT API 均有输入长度上限，须按中英标点拆句逐句翻译，再按序回填，不得整段直灌（§8 必处理项）。
 *  切分保留终结符与换行归属各自句子；[maxChars] 为硬切上限（Dart String.length = UTF-16 code units 口径）。 */
fun splitSentences(text: String, maxChars: Int = 500): List<String> {
    val out = mutableListOf<String>()
    val buf = StringBuilder()
    fun flush() {
        val s = buf.toString()
        buf.clear()
        if (s.trim().isNotEmpty()) out.add(s)
    }
    for (ch in text) {
        buf.append(ch)
        if (ch == '\n' || ch.toString() in SENTENCE_TERMINATORS || buf.length >= maxChars) flush()
    }
    flush()
    return out
}

/** 源语言判定（BCP-47）。
 *  DEGRADE: [2026-11-23] 未接 ML Kit Language ID（Play 动态下发，国内不可达，asr-subtitle §8 拍板不引入）——
 *  字符分布启发式判源语：判错时译文质量下降，但**不会卡死或产生死信**。接语言识别能力后替换本函数。 */
fun detectSourceLanguage(text: String): String {
    var latin = 0
    var cjk = 0
    var kana = 0
    var hangul = 0
    var cyrillic = 0
    for (ch in text) {
        val c = ch.code
        when (c) {
            in 0x3040..0x30FF -> kana++
            in 0xAC00..0xD7AF -> hangul++
            in 0x4E00..0x9FFF -> cjk++
            in 0x0400..0x04FF -> cyrillic++
            in 0x41..0x5A, in 0x61..0x7A -> latin++
        }
    }
    // 假名优先于汉字：含假名即判日语（日语文本必然夹带假名，中文不会）
    if (kana > 0 && kana >= cjk / 4) return "ja"
    if (hangul > 0) return "ko"
    if (cyrillic > 0 && cyrillic >= latin) return "ru"
    if (cjk > 0 && cjk >= latin) return "zh"
    return "en"
}

/** 整段翻译：逐句翻译后按原顺序以换行回填。
 *  单句失败或引擎无产出 → **该句保留原文**（不抛、不重入队），整篇退化为原文产物。 */
fun translateParagraph(engine: TranslationEngine, text: String, from: String, to: String): String {
    val sentences = splitSentences(text)
    if (sentences.isEmpty()) return text
    val out = mutableListOf<String>()
    for (s in sentences) {
        val t = s.trim()
        if (t.isEmpty()) {
            out.add(s)
            continue
        }
        val r = try {
            engine.translate(t, from = from, to = to)
        } catch (e: Exception) {
            // DEGRADE: 单句失败保留原文——翻译是增强层，不该让一句拖垮整篇（R1 留日志）。
            println("[Translation] sentence translate failed, kept original: $e")
            null
        }
        out.add(if (r.isNullOrEmpty() || r.trim().isEmpty()) t else r.trim())
    }
    return out.joinToString("\n")
}

/** 运行期路由：按可用性取第一个可用实现，全不可用则落 Noop（设计 §8 流程图）。 */
class TranslationRouter(private val engines: List<TranslationEngine>) {
    private var resolved: TranslationEngine? = null

    /** 解析当前可用引擎；首次解析后复用同一实例，语言包下载状态变化时由调用方 [reset] 后重新解析。 */
    fun resolve(): TranslationEngine {
        resolved?.let { return it }
        for (e in engines) {
            if (e.isAvailable) {
                resolved = e
                return e
            }
        }
        resolved = NoopTranslationEngine()
        return resolved!!
    }

    /** 语言包下载 / 目标语言变更后丢弃缓存结果。 */
    fun reset() {
        resolved = null
    }

    /** 当前不可用原因（设置页小字）；可用时为 null。 */
    fun unavailableReason(): String? {
        val e = resolve()
        return (e as? NoopTranslationEngine)?.unavailableReason
    }

    fun translate(text: String, from: String, to: String): String? {
        val engine = resolve()
        val r = engine.translate(text, from = from, to = to)
        return if (r.isNullOrEmpty() || r.trim().isEmpty()) null else r.trim()
    }
}

/** 翻译层对外服务：把「路由 + 设置」绑成一个入口，供字幕管线与文本条目管线共用。
 *  三条口径：关闭/不可用 → 返回原文产物（null 译文），**永不置死信**；源语言 == 目标语言 →
 *  视为无需翻译（返回 null）；单句失败保留原文，整篇失败退化为原文（不重入队）。 */
class TranslationService(
    private val router: TranslationRouter,
    /** 翻译开关（设置项）；null = 恒允许。 */
    private val isEnabled: (() -> Boolean)? = null,
    /** 当前目标语言（BCP-47）。公开：块翻译/条目翻译的 target 缺省取值需读设置（T4.2b2）。 */
    val targetLang: () -> String,
) {
    /** 翻译一段文本。返回 null 表示「没有译文」，调用方保留原文。
     *  [target] 为任务级目标语言覆盖（MCP / UI 单次指定）；为空则用设置项目标语言。 */
    fun translateText(text: String, target: String? = null): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (isEnabled?.invoke() == false) return null
        val to = target ?: targetLang()
        if (!isSupportedTarget(to)) return null
        val from = detectSourceLanguage(t)
        if (from == to) return null
        val engine = router.resolve()
        // T4.2b2 镜像逮语义漂移修对齐（2026-11-23）：引擎级不可用（Noop 兜底）→ 返回 null 让调用方
        // 给「无可用引擎」note——此前 translateParagraph 单句保原文使全失败也返回原文串，被调用方
        // 当译文落库（translated_md=原文），R1 可观测丢失；Flutter 侧 engine.translate null→null 同口径。
        // 句级失败仍保原文拼接（翻译增强层不因一句拖垮整篇），两者分层不冲突。
        if (engine is NoopTranslationEngine) return null
        return translateParagraph(engine, t, from = from, to = to)
    }

    /** 逐条 cue 翻译：返回带 translation 的新列表。任一条失败不影响其它条；整体不可用时返回原文。
     *  [target] 为任务级目标语言覆盖（转写动作串携带，MCP 单次指定）。 */
    fun translateCues(cues: List<AsrCue>, target: String? = null): List<AsrCue> {
        if (cues.isEmpty() || isEnabled?.invoke() == false) return cues
        val to = target?.trim()?.takeIf { it.isNotEmpty() } ?: targetLang()
        if (!isSupportedTarget(to)) return cues
        val engine = router.resolve()
        val out = mutableListOf<AsrCue>()
        for (c in cues) {
            val t = c.text.trim()
            if (t.isEmpty()) {
                out.add(c)
                continue
            }
            val from = detectSourceLanguage(t)
            if (from == to) {
                out.add(c)
                continue
            }
            val tr = try {
                engine.translate(t, from = from, to = to)
            } catch (e: Exception) {
                // DEGRADE: 单条失败保留原文。至少留日志（R1：有动作无结果不应无声）。
                println("[Translation] cue translate failed, kept original: $e")
                null
            }
            out.add(
                AsrCue(
                    start = c.start, duration = c.duration, text = c.text,
                    translation = tr?.trim()?.takeIf { it.isNotEmpty() },
                ),
            )
        }
        return out
    }
}
