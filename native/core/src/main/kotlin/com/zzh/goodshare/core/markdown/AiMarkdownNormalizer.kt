package com.zzh.goodshare.core.markdown

import java.util.Locale

/** AI 写入归一结果（rich_text.dart AiNormalizeResult 逐字移植）：markdown + R1 note 载体。 */
data class AiNormalizeResult(val markdown: String, val notes: List<String>)

/** AI 写入归一层（rich-text-gfm.md §2 层2，markdown_subset.dart normalizeAiMarkdown 逐字移植；
 *  纯字符串处理无解析器依赖）：对**全集外**语法做语义映射并 R1 note 告知，全集内原样透传。
 *
 *  当前全集外映射：
 *  1. 脚注 `[^id]` + 定义 `[^id]: text`（含后续缩进续行）→ 括号注 `（text）`，定义行剥离；
 *  2. 子集外结构（行内 HTML 标签等）检测命中 → R1 note 告知「已降级为段落」。
 *  未定义脚注留字面 + note（禁止静默丢格式）。 */
fun normalizeAiMarkdown(markdown: String): AiNormalizeResult {
    val notes = mutableListOf<String>()

    // 脚注定义收集（行首 `^\[\^id\]: text`，含后续缩进续行）
    val defRe = Regex("^\\s*\\[\\^([^\\]]+)\\]:\\s*(.*)$")
    val defs = LinkedHashMap<String, String>()
    val removed = mutableSetOf<Int>()
    val lines = markdown.split("\n")
    var i = 0
    while (i < lines.size) {
        val m = defRe.find(lines[i]) ?: run { i++; continue }
        val id = m.groupValues[1].lowercase(Locale.ROOT)
        val buf = mutableListOf(m.groupValues[2].trim())
        removed.add(i)
        // 续行：后续以空白缩进的行并入同一脚注正文（GFM 脚注续行约定）
        var j = i + 1
        while (j < lines.size && Regex("^[ \\t]+\\S").containsMatchIn(lines[j])) {
            buf.add(lines[j].trim())
            removed.add(j)
            j++
        }
        defs[id] = buf.joinToString(" ")
        i = j // 跳过已消费续行
    }

    // 剥离定义行 + 续行；行尾换行保留为空行，解析器忽略空行，不丢相邻内容
    val outLines = lines.filterIndexed { idx, _ -> idx !in removed }
    var out = outLines.joinToString("\n")

    // 内联 `[^id]` → `（text）`；未定义则留字面并记 orphan（禁止静默丢格式）
    var orphan = false
    out = Regex("\\[\\^([^\\]]+)\\]").replace(out) { m ->
        val text = defs[m.groupValues[1].lowercase(Locale.ROOT)]
        if (text == null) {
            orphan = true
            m.value
        } else {
            "（$text）"
        }
    }

    // 子集外结构降级告知（R1）
    if (hasUnsupportedGfm(out)) {
        notes.add(
            "检测到未支持的 GFM 语法（如 HTML 标签），已降级为普通段落；" +
                "建议改用纯文本、表格或列表等已支持格式"
        )
    }

    if (defs.isNotEmpty()) notes.add("脚注已转为括号注")
    if (orphan) notes.add("存在未定义脚注标记，已保留原样")
    return AiNormalizeResult(out, notes)
}

/** 检测子集外、会被解析器降级为段落的 GFM 语法（仅取低误报信号）：
 *  行内 HTML 标签 `<…>`（跳过敏感代码围栏）。命中 = 有内容会被「降级」而非「丢字」。 */
private fun hasUnsupportedGfm(markdown: String): Boolean {
    var inFence = false
    for (line in markdown.split("\n")) {
        val t = line.trim()
        if (t.startsWith("```") || t.startsWith("~~~")) {
            inFence = !inFence
            continue
        }
        if (inFence) continue
        // 排除 GFM 角括号自动链接 <https://…>/<mailto:…>，避免误报为不支持 HTML
        if (Regex("<(?!https?://|mailto:)[a-zA-Z/!][^>\\n]*>").containsMatchIn(line)) {
            return true
        }
    }
    return false
}
