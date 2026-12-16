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
private val MD_LINK_RE = Regex("""\[([^\]\n]*)\]\((https?://[^\s)]+)\)""", RegexOption.IGNORE_CASE)

fun parseCollectedText(raw: String): ParsedCollectedText {
    val match = URL_RE.find(raw) ?: return ParsedCollectedText(
        type = InboxItem.TYPE_NOTE,
        title = firstLineTitle(raw),
        text = raw,
    )
    // md 链接先剥壳再判定：贪婪 `\S+` 会把 `[u1](u2)` 的链接体 `u1](u2` 连体吞进 match，
    // 全局删 URL 后只剩括号残渣混进标题（真机实录：三行 [url](url) → 标题成 `[`）。
    // 链接令牌归一为「text url」纯文（text 为空或本身是 URL 时丢弃 text 位），
    // URL 命中与标题素材都取自剥壳后的纯文；text 字段仍存原文不动。
    val plain = raw.replace(MD_LINK_RE) { m ->
        val text = m.groupValues[1].trim()
        val u = m.groupValues[2]
        if (text.isEmpty() || URL_RE.matches(text)) " $u " else " $text $u "
    }
    val url = URL_RE.find(plain)!!.value
    val around = plain.replaceFirst(url, "").trim()
    val isPureUrl = around.isEmpty() && plain.trim() == url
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
