package com.zzh.goodshare.core.composer

/** 有序组落盘规整（§2.4 保存路径清洗；quick_note_text_actions.dart normalizeOrderedNumbers
 *  镜像）：连续有序组按出现顺序重编字面序号（1 起递增，非有序行断组）。
 *  ⚠ 实然怪点照录：源实现 replaceFirst 的替换串不含缩进捕获组——缩进有序项落盘后
 *  缩进丢失（与编辑期 [renumberOrderedGroup] 的 replaceFirstMapped 保留缩进不对称）。
 *  编辑期 buffer 不规整（用户字面保留），仅保存路径调用。 */
fun normalizeOrderedNumbers(text: String): String {
    val lines = text.split("\n").toMutableList()
    val orderedRe = Regex("^(\\s*)\\d+[.)]")
    var expect = 0
    for (i in lines.indices) {
        val shape = parseLine(lines[i])
        if (shape.isList && shape.listKind == SpanListKind.ORDERED) {
            expect++
            // 实然怪点照录：源 replaceFirst 替换串不含缩进捕获组——缩进有序项落盘后
            // 缩进丢失（与编辑期 renumberOrderedGroup 保留缩进不对称）。
            val m = orderedRe.find(lines[i])
            if (m != null) lines[i] = "$expect." + lines[i].substring(m.range.last + 1)
        } else if (!lines[i].startsWith("  ") || lines[i].trim().isEmpty()) {
            expect = 0 // 断组（缩进续行不断组——与解析器 _isContinuation 同口径）
        }
    }
    return lines.joinToString("\n")
}

/** [caret] 在 [text] 中的行号（\n 计数）。 */
private fun lineIndexAtOffset(text: String, caret: Int): Int {
    var line = 0
    var i = 0
    val bound = minOf(caret, text.length)
    while (i < bound) {
        if (text[i] == '\n') line++
        i++
    }
    return line
}

private fun isOrderedLine(line: String): Boolean {
    val s = parseLine(line)
    return s.isList && s.listKind == SpanListKind.ORDERED
}

/** 两行是否同属一个连续有序组：皆有序 + 同缩进（嵌套组由此隔离）。 */
private fun sameOrderedGroup(prev: String, cur: String): Boolean {
    if (!isOrderedLine(prev) || !isOrderedLine(cur)) return false
    return indentOf(prev) == indentOf(cur)
}

private fun indentOf(line: String): Int {
    val m = Regex("^(\\s*)").find(line)
    return m?.groupValues?.get(1)?.length ?: 0
}

/** 重编号后把旧光标映射到新文本（前缀宽度变化计入）。 */
private fun remapCaretForRenumber(
    oldText: String,
    oldLines: List<String>,
    newLines: List<String>,
    gStart: Int,
    gEnd: Int,
    caretLine: Int,
    caret: Int,
): Int {
    val lineStarts = mutableListOf(0)
    for (i in oldText.indices) {
        if (oldText[i] == '\n') lineStarts.add(i + 1)
    }
    // caret 之前的重编号行累计宽度差
    var deltaBefore = 0
    var i = gStart
    while (i < caretLine && i <= gEnd) {
        deltaBefore += prefixDelta(oldLines[i], newLines[i])
        i++
    }
    if (caretLine in gStart..gEnd) {
        val ls = lineStarts[caretLine]
        val oldP = parseLine(oldLines[caretLine]).markerEnd
        val newP = parseLine(newLines[caretLine]).markerEnd
        if (caret <= ls + oldP) return ls + newP // 光标在/紧邻前缀：钳到新前缀尾
        return caret + (newP - oldP)
    }
    return caret + deltaBefore
}

private fun prefixDelta(oldLine: String, newLine: String): Int {
    if (!isOrderedLine(oldLine) || !isOrderedLine(newLine)) return 0
    return parseLine(newLine).markerEnd - parseLine(oldLine).markerEnd
}

/** 编辑期·有序组局部重编号（治「编辑期空洞序号」#3；quick_note_text_actions.dart
 *  renumberOrderedGroup 镜像）。沿同缩进连续有序组就地重编字面序号 1..k 写回 [text]。
 *  返回 (新文本, 重映射光标)——前缀宽度变化（如 9→10 跨位）已计入光标偏移，杜绝
 *  「显示序号 / 光标 offset / buffer 字符数」三者错位引发的雪崩。
 *  收口规则：动作层二入口（回车续项/退格出列）+ applyTextEdit 删除型分支（门禁1 IME
 *  绝热 + 门禁2 detectStructuralDeletion 通过后）。buffer 仍存字面（保存 md 恒等）。 */
fun renumberOrderedGroup(text: String, caret: Int): Pair<String, Int> {
    if (caret < 0 || caret > text.length) return text to caret
    val lines = text.split("\n").toMutableList()
    val caretLine = lineIndexAtOffset(text, caret)
    // 锚定 caret 行或最近相邻有序行
    val anchor: Int = when {
        caretLine in lines.indices && isOrderedLine(lines[caretLine]) -> caretLine
        caretLine + 1 < lines.size && isOrderedLine(lines[caretLine + 1]) -> caretLine + 1
        caretLine - 1 >= 0 && isOrderedLine(lines[caretLine - 1]) -> caretLine - 1
        else -> return text to caret
    }
    // 沿同缩进连续有序组双向扩到组边界（断组 / 孤立项不误伤，仅重排受影响组）
    var gStart = anchor
    while (gStart > 0 && sameOrderedGroup(lines[gStart - 1], lines[gStart])) gStart--
    var gEnd = anchor
    while (gEnd < lines.size - 1 && sameOrderedGroup(lines[gEnd], lines[gEnd + 1])) gEnd++
    val newLines = lines.toMutableList()
    val renumberRe = Regex("^(\\s*)(\\d+)[.)]")
    var n = 0
    for (i in gStart..gEnd) {
        n++
        // replaceFirstMapped 保留缩进（捕获组 1），避免嵌套有序项丢前导空格。
        // Kotlin Regex 无 replaceFirst(lambda) 变体（Java replacement 串 $n 会被组号
        // 贪婪吞并），手工拼「缩进组 + 新序号 + 匹配后余文」。
        val m = renumberRe.find(lines[i]) ?: continue
        newLines[i] = m.groupValues[1] + "$n." + lines[i].substring(m.range.last + 1)
    }
    val newText = newLines.joinToString("\n")
    if (newText == text) return text to caret
    return newText to remapCaretForRenumber(text, lines, newLines, gStart, gEnd, caretLine, caret)
}
