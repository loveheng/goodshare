package com.zzh.goodshare.core.doc

import com.zzh.goodshare.core.ai.decodeEntities

/** HTML → Markdown 子集（**保结构**；lib/doc/html_to_md.dart 逐字移植）。
 *  背景：url_extract.extractReadableText 把标签全剥成纯文本，结构全丢——本转换器保留结构。
 *  降级纪律（铁律：宁可样式平，不可吞内容）：表格 → 纯文本计数进 degradedBlocks；
 *  图片 → `[图片：alt]` 文本占位；有序列表 → 统一 `- `（有序性不保留，已知降级）；
 *  其余不认识的标签 → 剥为纯文本。 */

private val NOISE_RE =
    Regex("<(script|style|head|noscript|svg|iframe)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val COMMENT_RE = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))
private val TABLE_TAG_RE = Regex("<table", RegexOption.IGNORE_CASE)
private val TABLE_STRIP_RE = Regex("</?(table|thead|tbody|tfoot|tr|td|th)[^>]*>", RegexOption.IGNORE_CASE)
private val HEADING_RE =
    Regex("<h([1-6])[^>]*>(.*?)</h\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val BLOCKQUOTE_RE = Regex("<blockquote[^>]*>(.*?)</blockquote>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val PRE_RE = Regex("<pre[^>]*>(.*?)</pre>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val LI_RE = Regex("<li[^>]*>(.*?)</li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val STRONG_RE = Regex("<(strong|b)[^>]*>(.*?)</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val EM_RE = Regex("<(em|i)[^>]*>(.*?)</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val CODE_RE = Regex("<code[^>]*>(.*?)</code>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val LINK_RE = Regex("<a\\s[^>]*href=\"([^\"]*)\"[^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val IMG_ALT_RE = Regex("<img[^>]*?alt=\"([^\"]*)\"[^>]*>", RegexOption.IGNORE_CASE)
private val IMG_RE = Regex("<img[^>]*>", RegexOption.IGNORE_CASE)
private val BR_RE = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val BLOCK_CLOSE_RE =
    Regex("</(p|div|tr|h[1-6]|ul|ol|blockquote|pre|section|article)>", RegexOption.IGNORE_CASE)
private val ANY_TAG_RE = Regex("<[^>]+>")
private val SPACES_RE = Regex("[ \\t\\r\\f]+")
private val BLANK_LINES_RE = Regex("\\n[ \\t]*\\n(?:\\s*\\n)+")

class HtmlNormalizer : DocumentNormalizer() {
    override val extensions = listOf("html", "htm", "xhtml")
    override fun normalize(content: String, maxChars: Int): NormalizedDoc =
        htmlToMarkdown(content, maxChars)
}

/** HTML → Markdown 纯函数（可单测，无平台依赖）。 */
fun htmlToMarkdown(html: String, maxChars: Int = K_NORMALIZE_MAX_CHARS): NormalizedDoc {
    var s = html
    var degraded = 0

    // 1. 去噪：脚本 / 样式 / 注释
    s = NOISE_RE.replace(s, " ")
    s = COMMENT_RE.replace(s, " ")

    // 2. 表格：降级为纯文本并计数（不静默吞掉）
    degraded += TABLE_TAG_RE.findAll(s).count()
    s = TABLE_STRIP_RE.replace(s, " ")

    // 3. 块级结构（必须先于剩余标签剥离处理）
    s = HEADING_RE.replace(s) { m -> "\n\n" + "#".repeat(m.groupValues[1].toInt()) + " " + text(m.groupValues[2]) + "\n\n" }
    s = BLOCKQUOTE_RE.replace(s) { m ->
        val body = text(m.groupValues[1]).trim()
        if (body.isEmpty()) "" else "\n\n" + body.split("\n").joinToString("\n") { l -> "> ${l.trim()}" } + "\n\n"
    }
    s = PRE_RE.replace(s) { m ->
        val body = text(m.groupValues[1]).trim()
        if (body.isEmpty()) "" else "\n\n```\n$body\n```\n\n"
    }
    s = LI_RE.replace(s) { m -> "\n- ${text(m.groupValues[1])}" }

    // 4. 行内样式
    s = STRONG_RE.replace(s) { m -> "**${text(m.groupValues[2])}**" }
    s = EM_RE.replace(s) { m -> "*${text(m.groupValues[2])}*" }
    s = CODE_RE.replace(s) { m -> "`${text(m.groupValues[1])}`" }
    s = LINK_RE.replace(s) { m -> "[${text(m.groupValues[2])}](${m.groupValues[1]})" }

    // 5. 图片：降级为文本占位（载体不支持内联图片）
    s = IMG_ALT_RE.replace(s) { m -> "[图片：${m.groupValues[1].trim()}]" }
    s = IMG_RE.replace(s, "")

    // 6. 换行与段落边界
    s = BR_RE.replace(s, "\n")
    s = BLOCK_CLOSE_RE.replace(s, "\n\n")

    // 7. 剩余标签一律剥为纯文本；实体在最后统一解码
    s = ANY_TAG_RE.replace(s, " ")
    s = decodeEntities(s)

    // 8. 空白压缩
    s = SPACES_RE.replace(s, " ")
    s = BLANK_LINES_RE.replace(s, "\n\n")
    s = s.trim()

    // 9. 长度门控
    var truncated = false
    if (s.length > maxChars) {
        s = s.substring(0, maxChars)
        truncated = true
    }

    return NormalizedDoc(
        markdown = s,
        meta = NormalizeMeta(chars = s.length, degradedBlocks = degraded, truncated = truncated),
    )
}

/** 剥掉片段内所有标签（**不解码实体**——实体留到最后统一解码，避免 `&lt;` 变 `<` 后被误判为标签）。 */
private fun text(s: String): String = ANY_TAG_RE.replace(s, "").trim()
