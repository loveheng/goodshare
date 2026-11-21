package com.zzh.goodshare.core.doc

/** 纯文本 / Markdown → Markdown 子集（lib/doc/plain_to_md.dart 逐字移植）。
 *  两种输入：已是 Markdown（含块级标记）→ **直通**（仅长度门控）；
 *  纯文本（txt / OCR 产出 / ASR 转写）→ 按空行分段为段落块。
 *  纯文本无层级结构可言，不强造标题——铁律是「宁可样式平，不可吞内容」。 */

/** 纯文本 → 段落块载体（txt / OCR 产出 / ASR 转写）。 */
class PlainTextNormalizer : DocumentNormalizer() {
    override val extensions = listOf("txt", "text", "log", "csv")
    override fun normalize(content: String, maxChars: Int): NormalizedDoc =
        plainToMarkdown(content, maxChars)
}

/** 直通：输入本身就是 Markdown 子集载体。 */
class MarkdownNormalizer : DocumentNormalizer() {
    override val extensions = listOf("md", "markdown")
    override fun normalize(content: String, maxChars: Int): NormalizedDoc =
        markdownPassthrough(content, maxChars)
}

/** 块级标记探测：命中任一即认为已是 Markdown，不再分段。 */
private val MD_BLOCK_MARK = Regex("^\\s*(#{1,6}\\s|[-*+]\\s|\\d+\\.\\s|>\\s|```)", RegexOption.MULTILINE)

/** Markdown 直通（只做长度门控与空白规整）。 */
fun markdownPassthrough(text: String, maxChars: Int = K_NORMALIZE_MAX_CHARS): NormalizedDoc {
    var s = text.replace(Regex("\r\n?"), "\n").trim()
    var truncated = false
    if (s.length > maxChars) {
        s = s.substring(0, maxChars)
        truncated = true
    }
    return NormalizedDoc(markdown = s, meta = NormalizeMeta(chars = s.length, truncated = truncated))
}

/** 纯文本 → 段落块（空行分段，不强造标题）。 */
fun plainToMarkdown(text: String, maxChars: Int = K_NORMALIZE_MAX_CHARS): NormalizedDoc {
    if (MD_BLOCK_MARK.containsMatchIn(text)) {
        return markdownPassthrough(text, maxChars)
    }
    val paras = text.split(Regex("\\n\\s*\\n"))
        .map { p -> p.trim() }
        .filter { p -> p.isNotEmpty() }
    return markdownPassthrough(paras.joinToString("\n\n"), maxChars)
}
