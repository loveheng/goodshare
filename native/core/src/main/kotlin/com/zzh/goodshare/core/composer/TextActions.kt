package com.zzh.goodshare.core.composer

/** 浮层选块·目标类型（引导层）：把光标行直设为下列之一。有序是列表的自动派生变体，
 *  不由面板直设（有序走回车续号）。 */
enum class LineKindTarget { PLAIN, H1, H2, BULLET, QUOTE, TODO }

/** 动作结果（行属性版）：文本仅 \n 类变更；行身份变更直接落在 runs 上。
 *  旧 marker 文本编辑（enterWithMarker/backspaceOutdent/setLineLevel/setLineKindAction）
 *  全部退役——plain 零标记，行属性 run 是行身份唯一事实源（2026-11-28 拍板）。 */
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

internal fun lineStartAt(text: String, caret: Int): Int {
    var s = caret
    while (s > 0 && text[s - 1] != '\n') s--
    return s
}

internal fun lineEndAt(text: String, caret: Int): Int =
    text.indexOf('\n', caret).let { if (it < 0) text.length else it }

/** caret 所在行的列表/引用属性 run（覆盖该行，含续行延伸的宿主 run）。QUOTE 亦命中。 */
fun listRunCovering(spans: QuickNoteSpans, caret: Int): SpanListRun? =
    spans.listRuns.firstOrNull { it.start <= caret && caret <= it.end }

/** 行属性直设：把 [caret] 所在行的行身份改为 [target]。
 *  plain 零标记——本操作不改编文本，只增删行属性 run（跨续行的宿主 run 拆界保留）。
 *  返回 false = 已是目标（调用方不记撤销步）。 */
fun setLineKindAt(spans: QuickNoteSpans, caret: Int, target: LineKindTarget): Boolean {
    if (caret < 0 || caret > spans.plain.length) return false
    if (lineAttrSatisfied(spans, caret, target)) return false
    val ls = lineStartAt(spans.plain, caret)
    val le = lineEndAt(spans.plain, caret)
    clearLineAttrs(spans, ls, le)
    when (target) {
        LineKindTarget.PLAIN -> Unit
        LineKindTarget.H1 -> spans.levelRuns.add(SpanLevelRun(ls, le, 1))
        LineKindTarget.H2 -> spans.levelRuns.add(SpanLevelRun(ls, le, 2))
        LineKindTarget.BULLET -> spans.listRuns.add(SpanListRun(ls, le, SpanListKind.BULLET))
        LineKindTarget.QUOTE -> spans.listRuns.add(SpanListRun(ls, le, SpanListKind.QUOTE))
        LineKindTarget.TODO -> spans.listRuns.add(SpanListRun(ls, le, SpanListKind.TODO))
    }
    return true
}

/** 行属性预检（零变异）：[caret] 行的行身份是否已等于 [target]。
 *  供调用方在快照（beginStructuralStep）前判定「已是目标」，避免变异污染 PRE 快照。 */
fun lineAttrSatisfied(spans: QuickNoteSpans, caret: Int, target: LineKindTarget): Boolean {
    if (caret < 0 || caret > spans.plain.length) return false
    val ls = lineStartAt(spans.plain, caret)
    val le = lineEndAt(spans.plain, caret)
    val listRun = spans.listRuns.firstOrNull { it.start <= ls && it.end >= le }
    val levelRun = spans.levelRuns.firstOrNull { it.start <= ls && it.end >= le }
    return when (target) {
        LineKindTarget.PLAIN -> listRun == null && levelRun == null
        LineKindTarget.H1 -> listRun == null && levelRun?.level == 1
        LineKindTarget.H2 -> listRun == null && levelRun?.level == 2
        LineKindTarget.BULLET -> listRun?.kind == SpanListKind.BULLET
        LineKindTarget.QUOTE -> listRun?.kind == SpanListKind.QUOTE
        LineKindTarget.TODO -> listRun?.kind == SpanListKind.TODO
    }
}

/** 勾选翻转（行属性版）：翻转 [lineStart] 行待办 run 的 done。非待办行返回 false。 */
fun toggleTodoAt(spans: QuickNoteSpans, lineStart: Int): Boolean {
    val r = spans.listRuns.firstOrNull {
        it.start == lineStart && it.kind == SpanListKind.TODO
    } ?: return false
    val i = spans.listRuns.indexOf(r)
    spans.listRuns[i] = r.copy(done = !r.done)
    return true
}

/** 摘除 [ls, le] 行的行属性（list/level/quote）；跨续行的宿主 run 拆界保留其余行身份。 */
internal fun clearLineAttrs(spans: QuickNoteSpans, ls: Int, le: Int) {
    val affectedLists = spans.listRuns.filter { it.start <= le && it.end >= ls }
    for (r in affectedLists) {
        spans.listRuns.remove(r)
        if (r.start < ls) spans.listRuns.add(SpanListRun(r.start, ls, r.kind, r.done))
        if (r.end > le) spans.listRuns.add(SpanListRun(le + 1, r.end, r.kind, r.done))
    }
    val affectedLevels = spans.levelRuns.filter { it.start <= le && it.end >= ls }
    for (r in affectedLevels) {
        spans.levelRuns.remove(r)
        if (r.start < ls) spans.levelRuns.add(SpanLevelRun(r.start, ls, r.level))
        if (r.end > le) spans.levelRuns.add(SpanLevelRun(le + 1, r.end, r.level))
    }
}

/** 回车·行属性版（替代旧 enterWithMarker）：在 [caret] 处插 `\n`。
 *  - caret 行有列表属性（BULLET/TODO/ORDERED）：
 *    - 行体（caret 前）非空 → 行 1 保留属性，新行继承同 kind（done=false）；
 *    - 行体空（空项）→ Keep 口径（2026-12-08 拍板）：续空项不退出——原零宽 run 原位
 *      锚旧行，新行补同 kind 零宽 run（done=false）；退出列表唯一路径=行首退格出列。
 *  - 其他行（正文/标题/引用）：只插 `\n`（标题档位止于本行——随动机器重 snap）。
 *  runs 原地更新（adjust 随动 + 属性接续修补）。返回新文本与光标。 */
fun enterWithAttrs(s: QuickNoteSpans, caret: Int): TextActionResult {
    val old = s.plain
    val ls = lineStartAt(old, caret)
    val bodyBlank = old.substring(ls, caret).isBlank()
    val newText = old.replaceRange(caret, caret, "\n")
    s.levelRuns = adjustQuickNoteLevelRuns(s.levelRuns, old, newText).toMutableList()
    s.codeRuns = adjustQuickNoteCodeRuns(s.codeRuns, old, newText).toMutableList()
    s.runs = adjustRuns(s.runs, caret, caret, 1).toMutableList()

    // list runs 不走 adjustQuickNoteListRuns——其重锚规则会把插入点上的零宽空项 run 锚到
    // 下一行（winEnd），导致下方接续/退出判定按旧 caret 找不到 run（真机实证：列表永不
    // 退出，\n 无限累积）。此处按边界语义手工分配：
    //   行 1 侧不动 / 行 2 之后平移 / 覆盖插入点按行体与零宽区分续项、下移、退出。
    val newRuns = mutableListOf<SpanListRun>()
    for (r in s.listRuns) {
        val covering = r.start <= caret && caret <= r.end
        when {
            !covering -> if (r.end <= caret) newRuns.add(r)
                else newRuns.add(SpanListRun(r.start + 1, r.end + 1, r.kind, r.done))
            r.kind == SpanListKind.QUOTE -> {
                // 引用：行 1 保留属性，新行回正文；行首插入则属性随内容行下移
                if (r.start < caret) newRuns.add(SpanListRun(r.start, caret, r.kind, r.done))
                else newRuns.add(SpanListRun(caret + 1, r.end + 1, r.kind, r.done))
            }
            !bodyBlank -> {
                // 续项：行 1 截短保留，新行继承同 kind（done=false）
                if (r.start < caret) newRuns.add(SpanListRun(r.start, caret, r.kind, r.done))
                newRuns.add(SpanListRun(caret + 1, r.end + 1, r.kind, false))
            }
            r.end > caret -> {
                // caret 在行首且行有内容：属性随内容行下移
                newRuns.add(SpanListRun(caret + 1, r.end + 1, r.kind, r.done))
            }
            else -> {
                // 零宽空项 run 且行体空 → Keep 口径（2026-12-08 拍板）：续空项不退出。
                // 原零宽 run 原位（插入点=旧行首锚）保旧行，新行补同 kind 零宽 run。
                newRuns.add(r)
                newRuns.add(SpanListRun(caret + 1, caret + 1, r.kind, false))
            }
        }
    }
    s.listRuns = newRuns
    s.plain = newText
    // 选区推进：光标必须落 \n 之后（旧缺陷——仅改文本不推进选区，reflect 后光标停在
    // 原位，后续回车在旧光标处反复插 \n，空项退出永不可达——真机 2026-11-28 实证）
    s.selBase = caret + 1
    s.selExtent = caret + 1
    return TextActionResult(newText, caret + 1)
}

/** 行首退格·行属性版：[caret] 在行首且该行有行属性 → 摘属性回正文（文本不变）。
 *  返回 false = 非属性行行首（并行/删字符归既有文本变更路径）。 */
fun backspaceOutdentAttrs(s: QuickNoteSpans, caret: Int): Boolean {
    if (caret < 0 || caret > s.plain.length) return false
    if (caret != 0 && s.plain[caret - 1] != '\n') return false
    val ls = lineStartAt(s.plain, caret)
    val le = lineEndAt(s.plain, caret)
    val hasAttr = s.listRuns.any { it.start <= ls && ls < it.end } ||
        s.levelRuns.any { it.start <= ls && ls < it.end }
    if (!hasAttr) return false
    clearLineAttrs(s, ls, le)
    return true
}
