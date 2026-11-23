package com.zzh.goodshare.core.share

import com.zzh.goodshare.core.markdown.RichTextNative
import com.zzh.goodshare.core.model.InboxItem

/**
 * 文本/链接归一（lib/share/text_parse.dart 逐字移植；摄入共用——ShareIntake 与
 * TextCollector 均走此函数；behavior/e4-capture.md §3）：
 * - 纯 URL → url
 * - 「标题\nURL」→ url，首行作标题
 * - 其余 → note
 */
data class ParsedCollectedText(
    val type: String,
    val title: String?,
    val text: String,
)

private val URL_RE = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

fun parseCollectedText(raw: String): ParsedCollectedText {
    val match = URL_RE.find(raw) ?: return ParsedCollectedText(
        type = InboxItem.TYPE_NOTE,
        title = firstLineTitle(raw),
        text = raw,
    )
    val url = match.value
    val around = raw.replaceFirst(url, "").trim()
    val isPureUrl = around.isEmpty() && raw.trim() == url
    return ParsedCollectedText(
        type = InboxItem.TYPE_URL,
        // 「标题\nURL」首行可能是 md 行（如 `# 标题`）→ 剥壳落纯文本标题
        title = if (isPureUrl) {
            null
        } else {
            around.takeIf { it.isNotEmpty() }
                ?.let { firstLineTitle(it.split("\n").first().trim()) }
        },
        text = raw,
    )
}

/** 原文首行 → 纯文本标题（剥行内标记与行首 `#`；剥完为空按无标题处理；>80 截断）。 */
private fun firstLineTitle(s: String): String? {
    val line = RichTextNative.titleToPlain(s.trim().split("\n").first().trim())
    if (line.isEmpty()) return null
    return if (line.length > 80) "${line.substring(0, 80)}…" else line
}
