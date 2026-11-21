package com.zzh.goodshare.core.doc

import java.io.File

/** 文档归一化：把各种来源格式统一转成 app 的富文本载体（Markdown 子集）。
 *  SSOT：docs/design/content-pipeline.md §4；lib/doc/normalizer.dart 同步化移植。
 *  与 AiReconstructor Registry 同构——新增格式 = 实现 [DocumentNormalizer] + 注册。
 *  归一化是**有损**的：每次产出都带 [NormalizeMeta]，UI 据此明示覆盖率与降级（R1 降级必须被感知）。 */

/** 归一化产出长度上限（≈6700 万字符，实际不触发截断——极端兜底，2026-09-30 Phase 0 已放开全量存储）。 */
const val K_NORMALIZE_MAX_CHARS = 1 shl 26

/** 归一化覆盖率与降级信息。 */
data class NormalizeMeta(
    /** 产出富文本字数。 */
    val chars: Int,
    /** 降级为纯文本的块数（如表格、无法表达的复杂结构）。 */
    val degradedBlocks: Int = 0,
    /** 是否触发长度截断。 */
    val truncated: Boolean = false,
    /** 失败 / 降级原因（原样展示，不自行编造兜底文案）。 */
    val note: String? = null,
) {
    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>(
            "chars" to chars,
            "degraded_blocks" to degradedBlocks,
            "truncated" to truncated,
        )
        if (note != null) m["note"] = note
        return m
    }
}

/** 归一化产物：富文本 + 覆盖率元信息。 */
data class NormalizedDoc(val markdown: String, val meta: NormalizeMeta) {
    val isEmpty: Boolean get() = markdown.trim().isEmpty()
}

/** 文档归一化器。 */
abstract class DocumentNormalizer {
    /** 支持的扩展名（小写，不含点）。 */
    abstract val extensions: List<String>

    /** 归一化已读取的文本内容 → Markdown 子集。 */
    abstract fun normalize(content: String, maxChars: Int = K_NORMALIZE_MAX_CHARS): NormalizedDoc

    /** 从文件路径归一化。默认实现：读文本后调 [normalize]；二进制格式（pdf）重写此默认以专用读取器。 */
    open fun normalizePath(path: String, maxChars: Int = K_NORMALIZE_MAX_CHARS): NormalizedDoc {
        val content = File(path).readText()
        return normalize(content, maxChars)
    }
}

/** 归一化器注册表：按扩展名分派。注册序对齐 Dart 侧 [markdown, html, plain, pdf]。 */
object DocumentNormalizers {
    private val all: List<DocumentNormalizer> = listOf(
        MarkdownNormalizer(),
        HtmlNormalizer(),
        PlainTextNormalizer(),
        PdfNormalizer(),
    )

    /** 取路径扩展名（小写，不含点）；无扩展名返回空串。 */
    fun extOf(path: String): String {
        val name = path.substringAfterLast('/')
        val i = name.lastIndexOf('.')
        if (i <= 0 || i == name.length - 1) return ""
        return name.substring(i + 1).lowercase(java.util.Locale.ROOT)
    }

    /** 按扩展名解析归一化器；无匹配返回 null（调用方据此给「不支持」提示）。 */
    fun resolveFor(path: String): DocumentNormalizer? {
        val ext = extOf(path)
        if (ext.isEmpty()) return null
        return all.firstOrNull { ext in it.extensions }
    }

    /** 读文件并归一化。无匹配归一化器 / 读取失败返回 null（不抛异常逃逸）。
     *  二进制格式（pdf）由归一化器自行读取路径，不在此读文本。 */
    fun normalizeFile(path: String, maxChars: Int = K_NORMALIZE_MAX_CHARS): NormalizedDoc? {
        val n = resolveFor(path) ?: return null
        return try {
            n.normalizePath(path, maxChars)
        } catch (e: Exception) {
            NormalizedDoc(markdown = "", meta = NormalizeMeta(chars = 0, note = "读取失败：$e"))
        }
    }
}
