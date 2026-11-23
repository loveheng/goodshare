package com.zzh.goodshare.core.composer

/** 动作结果：新文本 + 新光标（null = 动作不适用，调用方放行既有逻辑）。 */
data class TextActionResult(val text: String, val caret: Int)

/** 行区间（含行内偏移定位的公共 helper）：[start, end)，end = '\n' 位置或文本长（不含行尾）。 */
internal fun lineRangeAt(text: String, caret: Int): Pair<Int, Int>? {
    if (caret < 0 || caret > text.length) return null
    var start = 0
    for (i in 0..text.length) {
        if (i == text.length || text[i] == '\n') {
            if (caret in start..i) return start to i
            start = i + 1
        }
    }
    return null
}

/** 行首列表标记的字面前缀（回车续标记用；todo 新项恒未勾选）。 */
private fun markerPrefix(kind: SpanListKind): String = when (kind) {
    SpanListKind.BULLET -> "- "
    SpanListKind.TODO -> "- [ ] "
    SpanListKind.ORDERED -> ""
}

/** 回车落在 [caret]（文本真相版，quick_note_text_actions.dart enterWithMarker 镜像）：
 *  - 空列表项（标记后无正文）：退出列表——删掉本行标记，插 `\n`，新行回正文；
 *  - 列表项且光标在正文区：插 `\n` + 新行同类型标记（todo 恒 `[ ]` 不继承勾选；
 *    有序新行字面序号 = 当前行 + 1）；
 *  - 光标在标记区内（正在编辑标记本身）：只插 `\n`，不续标记；
 *  - 标题行：插 `\n`，新行回正文（档位止于本行）；
 *  - 纯文本行：只插 `\n`（调用方既有拆段/软换行逻辑接管）。
 *  选区塌缩由调用方保证。 */
fun enterWithMarker(text: String, caret: Int): TextActionResult? {
    val range = lineRangeAt(text, caret) ?: return null
    val (start, end) = range
    val line = text.substring(start, end)
    val shape = parseLine(line)
    val localCaret = caret - start

    // 空列表项 → 退出列表：标记换成换行（删标记 + 落到新空行）
    if (shape.isList && shape.bodyStart >= line.length) {
        val newText = text.replaceRange(start, end, "\n")
        return TextActionResult(newText, start)
    }

    var insert = "\n"
    if (shape.isList && localCaret > shape.markerEnd) {
        val prefix = if (shape.listKind == SpanListKind.ORDERED) {
            val num = Regex("^\\s*(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            "${num + 1}. "
        } else {
            markerPrefix(shape.listKind!!)
        }
        insert = "\n$prefix"
    }
    val newText = text.replaceRange(caret, caret, insert)
    return TextActionResult(newText, caret + insert.length)
}

/** 行首退格（文本真相版）：光标塌缩在标记行行首（caret==0 或前一字符为 `\n`）时删掉
 *  本行标记（出列回正文），`\n` 不动；否则返回 null（并行/删字符归既有文本变更路径）。 */
fun backspaceOutdent(text: String, caret: Int): TextActionResult? {
    if (caret < 0 || caret > text.length) return null
    if (caret != 0 && text[caret - 1] != '\n') return null
    val range = lineRangeAt(text, caret) ?: return null
    val (start, end) = range
    val shape = parseLine(text.substring(start, end))
    if (!shape.isList && !shape.isHeading) return null
    val newText = text.replaceRange(start, start + shape.markerEnd, "")
    return TextActionResult(newText, start)
}

/** 勾选翻转（文本真相版）：翻转 [lineStart] 行内 `[ ]` ↔ `[x]` 字面（`[X]` 大写同归翻转）。
 *  非待办行返回 null。 */
fun toggleTodo(text: String, lineStart: Int): TextActionResult? {
    if (lineStart < 0 || lineStart >= text.length) return null
    val end = text.indexOf('\n', lineStart)
    val lineEnd = if (end < 0) text.length else end
    val line = text.substring(lineStart, lineEnd)
    val shape = parseLine(line)
    if (!shape.isList || shape.listKind != SpanListKind.TODO) return null
    // 字面里找勾选框（裸写与 `- ` 前缀都在标记区内）
    val cbStart = line.indexOf('[', 0)
    val cbEnd: Int
    val replacement: String
    if (line.startsWith("[x]", cbStart) || line.startsWith("[X]", cbStart)) {
        cbEnd = cbStart + 3
        replacement = "[ ]"
    } else if (line.startsWith("[ ]", cbStart)) {
        cbEnd = cbStart + 3
        replacement = "[x]"
    } else {
        return null // 标记已被剥掉（转换后状态）——文本真相下不应发生
    }
    val newText = text.replaceRange(lineStart + cbStart, lineStart + cbEnd, replacement)
    return TextActionResult(newText, lineStart + cbStart + 2)
}

/** 档位直设（文本真相版）：[caret] 所在行 level>0 → 行首写「`#`×level + 空格」前缀
 *  （与 headingRe 同源——写成 `#1 ` 派生产不出档位，保存即丢）；level==0 → 删行首标记
 *  回正文。返回 null = 行无变化（已是目标档位/越界）。 */
fun setLineLevel(text: String, caret: Int, level: Int): TextActionResult? {
    if (caret < 0 || caret > text.length || level < 0 || level > 6) return null
    val range = lineRangeAt(text, caret) ?: return null
    val (start, end) = range
    val line = text.substring(start, end)
    val shape = parseLine(line)
    if (level == 0) {
        if (shape.markerEnd == 0) return null
        val newText = text.replaceRange(start, start + shape.markerEnd, "")
        return TextActionResult(newText, (caret - shape.markerEnd).coerceIn(0, newText.length))
    }
    val prefix = "${"#".repeat(level)} "
    if (shape.isHeading && shape.level == level) return null
    // 换挡：替换旧标记（含标题档位与列表标记）；正文起手：插前缀
    val oldLen = if (shape.isHeading || shape.isList) shape.markerEnd else 0
    val newText = text.replaceRange(start, start + oldLen, prefix)
    return TextActionResult(newText, caret - oldLen + prefix.length)
}

/** 浮层选块·目标类型（引导层）：把光标行直设为下列之一。有序是列表的自动派生变体，
 *  不由面板直设（有序走回车续号）。待办 2026-10-08 回归浮层：建行走本枚举写 `- [ ] `，
 *  翻勾选仍走 [toggleTodo]。 */
enum class LineKindTarget { PLAIN, H1, H2, BULLET, QUOTE, TODO }

/** 段类型直设（文本真相，与 [setLineLevel] 同源）：把 [caret] 所在行整行直设为 [target]
 *  语义。复用 parseLine.markerEnd 原子替换行首标记区（零坐标搬运）。返回 null = 已是目标
 *  （无变化，调用方不记撤销步）。 */
fun setLineKindAction(text: String, caret: Int, target: LineKindTarget): TextActionResult? {
    if (caret < 0 || caret > text.length) return null
    val range = lineRangeAt(text, caret) ?: return null
    val (start, end) = range
    val line = text.substring(start, end)
    val shape = parseLine(line)
    val desired = when (target) {
        LineKindTarget.PLAIN -> ""
        LineKindTarget.H1 -> "# "
        LineKindTarget.H2 -> "## "
        LineKindTarget.BULLET -> "- "
        LineKindTarget.QUOTE -> "> "
        LineKindTarget.TODO -> "- [ ] "
    }
    // 已是目标（含裸勾选框/todo/有序等非显式类型——需显式转才清）：仅当旧标记区字面
    // 等于目标前缀才视为无变化，避免重复改写搅动 undo。
    if (line.substring(0, shape.markerEnd) == desired) return null
    val newText = text.replaceRange(start, start + shape.markerEnd, desired)
    val newCaret = (caret - shape.markerEnd + desired.length).coerceIn(0, newText.length)
    return TextActionResult(newText, newCaret)
}
