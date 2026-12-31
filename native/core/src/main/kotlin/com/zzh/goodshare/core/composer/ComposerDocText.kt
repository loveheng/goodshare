package com.zzh.goodshare.core.composer

/** 文本变更点与键盘路由（ComposerDoc 扩展，composer_doc.dart 同名段镜像）。 */

/** 控制器文本 → 段状态随动（行内 runs 字符级 + 激活 mark 落插入段 + 行属性按窗随动），
 *  选择区同源记账。行属性真相：runs 不再从文本反解——文本变更只做坐标随动（SpanAdjust），
 *  行身份只经显式动作（面板选块/续项/退列）变更。 */
internal fun ComposerDoc.syncSegFromCtrl(
    seg: NoteTextSeg,
    text: String,
    selBase: Int,
    selExtent: Int,
    activeMarks: List<InlineMark> = emptyList(),
) {
    val (s0, e0) = spanChangeRange(seg.spans.plain, text)
    val insLen = text.length - seg.spans.plain.length + (e0 - s0)
    seg.spans.runs = adjustRuns(seg.spans.runs, s0, e0, insLen).toMutableList()
    if (insLen > 0) {
        for (m in activeMarks) seg.spans.runs.add(InlineRun(s0, s0 + insLen, m))
    }
    seg.spans.levelRuns = adjustQuickNoteLevelRuns(seg.spans.levelRuns, seg.spans.plain, text).toMutableList()
    seg.spans.listRuns = adjustQuickNoteListRuns(seg.spans.listRuns, seg.spans.plain, text).toMutableList()
    seg.spans.codeRuns = adjustQuickNoteCodeRuns(seg.spans.codeRuns, seg.spans.plain, text).toMutableList()
    seg.spans.plain = text
    extendListContinuations(seg.spans)
    seg.spans.selBase = selBase
    seg.spans.selExtent = selExtent
}

internal fun ComposerDoc.isListLineAt(seg: NoteTextSeg, caret: Int): Boolean {
    val line = quickNoteLineRangeAt(seg.spans, caret) ?: return false
    return quickNoteListRunAt(seg.spans, line.first)
        .let { it != null && it.kind != SpanListKind.QUOTE }
}

/** 光标所在行是空列表项 → 返回其行首；否则 null。用于防误退判定与 latch 维护。
 *  行属性真相：空项 = 零长行 + 零宽列表 run 锚定行首。 */
internal fun emptyItemLineStartAt(spans: QuickNoteSpans, caret: Int): Int? {
    val start = lineStartAt(spans.plain, caret)
    val end = lineEndAt(spans.plain, caret)
    if (end > start) return null // 行体非空
    return if (spans.listRuns.any { it.start <= start && start <= it.end && it.kind != SpanListKind.QUOTE }) {
        start
    } else {
        null
    }
}

/** 应用回车（行属性版）：插 \n + 属性接续（续项/空项续空项——Keep 口径）。 */
internal fun ComposerDoc.commitEnter(seg: NoteTextSeg, r: TextActionResult) {
    seg.spans.plain = r.text
    seg.spans.selBase = r.caret
    seg.spans.selExtent = r.caret
}

/** 文字变更点：UI 把控制器最新值交来，引擎算 plan、改 spans、按需拆/合段，结果累积进
 *  pending（activeMarks=当前格式化激活态，落插入段用）。 */
fun ComposerDoc.applyTextEdit(
    seg: NoteTextSeg,
    next: TextValue,
    activeMarks: List<InlineMark> = emptyList(),
) {
    val oldPlain = seg.spans.plain
    // 路径分流判据（纯函数，表驱动单测钉住）：软键盘无 shift 语义、粘贴无按键事件，
    // 行级动作只能从文本变更侧判据，物理无修饰回车同路收敛。四条入口在此合一。
    val plan = planTextEdit(oldPlain, next.text, next.composingActive) { at -> isListLineAt(seg, at) }
    when (plan.kind) {
        TextEditKind.LIST_ENTER -> {
            beginStructuralStep(asTextEdit = true)
            val r = enterWithAttrs(seg.spans, plan.start)
            recordOp(StructureOp(seg.id, "listEnter"))
            // 段内文本变更不触发结构重建（needsRebuild 会令 rebuildTick++ → UI 层
            // key(rebuildTick) 销毁重建整个作曲器子树 → 焦点丢失 IME 收起——真机实证）。
            // 焦点回传必须带：reflect 换镜像值后无人重申焦点则 IME 连接断开收起。
            mergePending(
                EditOutcome(
                    textEdited = true,
                    focusSegId = seg.id,
                    focusCaret = r.caret,
                    clearActiveMarks = true,
                    writeBackSegIds = setOf(seg.id),
                ),
            )
            return
        }
        TextEditKind.SPLIT_LINES -> {
            // 先随动段状态（含 \n 的全文本），再按新插 \n 逐一物化为独立段；
            // undo 记账与打字同窗连击（连打带敲回车=一步）。
            syncSegFromCtrl(seg, next.text, next.selBase, next.selExtent, activeMarks)
            beginStructuralStep(asTextEdit = true)
            recordOp(StructureOp(seg.id, "splitLines"))
            materializeNewlines(seg, plan.start, plan.inserted)
            mergePending(EditOutcome(clearActiveMarks = true))
            return
        }
        TextEditKind.INLINE -> {}
    }
    // 行属性真相：有序序号实时推算，删除文本不再产生「序号空洞」——旧 B+ 重编收口退役。
    syncSegFromCtrl(seg, next.text, next.selExtent, next.selExtent, activeMarks)
    // ops 日志：文本变更 = 插入/删除（据 LCS 夹出区间，与 trackUndo 同口径）。
    val (s0, e0) = spanChangeRange(oldPlain, next.text)
    val insLen = next.text.length - oldPlain.length + (e0 - s0)
    if (insLen > 0) {
        recordOp(InsertTextOp(seg.id, s0, next.text.substring(s0, s0 + insLen)))
    }
    if (e0 > s0) {
        recordOp(DeleteOp(seg.id, s0, e0))
    }
    trackUndo(textEdit = true)
}

/** 把本次插入的 `\n` 逐一物化为段边界：拆点=\n 前一位，`\n` 本体不进任何段（run/level
 *  按 splitQuickNoteSpansAt 分配两侧，标题档留上侧与回车语义一致）。焦点/光标落最尾段
 *  末尾——打字=新空段段首、粘贴=续写位。 */
internal fun ComposerDoc.materializeNewlines(seg: NoteTextSeg, start: Int, inserted: String) {
    var cur = seg
    var base = 0 // cur.spans.plain 在变更后全文中的起始偏移
    val touched = mutableSetOf(seg.id)
    for (i in inserted.indices) {
        if (inserted[i] != '\n') continue
        val k = start + i
        val local = k - base
        if (local < 0 || local >= cur.spans.plain.length) {
            // 越界拆点（防御）：本 \\n 不拆段，但 base 必须推进到本拆点之后，否则后续
            // 拆点 local 基于旧 base 级联错位（连续 \\n 粘贴等路径的潜伏缺口）。
            base = k + 1
            continue
        }
        // 软键盘回车（IME 组合期）与多行粘贴都走本路：拆点所在行若是列表行，
        // 右段首行必须继承延续属性——否则软键盘回车不续项（真机 2026-11-28 用户报障）。
        val lineStart = lineStartAt(cur.spans.plain, local)
        val host = cur.spans.listRuns.firstOrNull {
            it.start <= lineStart && local <= it.end && it.kind != SpanListKind.QUOTE
        }
        val bodyBlank = cur.spans.plain.substring(lineStart, local).isBlank()
        val (l, r0) = splitQuickNoteSpansAt(cur.spans, local)
        val (_, r) = splitQuickNoteSpansAt(r0, 1) // 丢弃 \n 本体
        cur.spans = l
        val tail = NoteTextSeg().also { it.spans = r }
        if (host != null && !bodyBlank) {
            // 右段首行继承同 kind（done=false）；行体空（空项上拆行）→ 不继承=自然退出
            val rightEnd = tail.spans.plain.indexOf('\n').let { if (it < 0) tail.spans.plain.length else it }
            tail.spans.listRuns.add(SpanListRun(0, rightEnd, host.kind, false))
        }
        val idx = segs.indexOf(cur)
        segs.add(idx + 1, tail)
        touched.add(tail.id)
        base = k + 1
        cur = tail
    }
    extendListContinuations(seg.spans)
    mergePending(
        EditOutcome(
            focusSegId = cur.id,
            focusCaret = cur.spans.plain.length,
            needsRebuild = true,
            clearActiveMarks = true,
            writeBackSegIds = touched,
        ),
    )
}

/** 列表 run 续行延伸（行属性版「续行吞入」）：紧跟列表 run 的 ≥2 空格缩进行并入该 run
 *  （凹槽按 run 首行画一次）。行属性真相下这是显式修补——旧模型靠 deriveLineRuns 重解。
 *  ⚠ 已知限制（2026-12-16 评审留痕，待后续轮收敛）：startsRun 要求 run.start 与行首
 *  **精确相等**，窗交叠重 snap（SpanAdjust winEnd 锚）产出的 run 若 start 差 1 即失配
 *  → 该行属性被静默吞出 out；且每次文本变更 adjust+extend 对同一 listRuns 做两套
 *  真值判定，双重真相未收敛。修法方向=run 锚点容差匹配或统一单点真值判定。 */
internal fun extendListContinuations(spans: QuickNoteSpans) {
    if (spans.listRuns.isEmpty()) return
    val runs = spans.listRuns.sortedBy { it.start }.toMutableList()
    val out = mutableListOf<SpanListRun>()
    var runIdx = 0
    var current: SpanListRun? = null
    for (l in lineRanges(spans.plain)) {
        val line = spans.plain.substring(l.start, l.end)
        val startsRun = runIdx < runs.size && runs[runIdx].start == l.start
        if (startsRun) {
            current = runs[runIdx]
            out.add(current)
            runIdx++
            continue
        }
        // 续行吞并放宽为任意前导空白（≥1 空格或 Tab）：markdown 嵌套续行 4 空格/Tab 合法，
        // 只认 2 空格会在 4 空格续行处断 run 致有序组断组归零、落盘序号重排错误（2026-12-16 修复）。
        if (line.isNotBlank() && (line[0] == ' ' || line[0] == '\t') && current != null) {
            current = SpanListRun(current.start, l.end, current.kind, current.done)
            out[out.size - 1] = current
        } else {
            current = null
        }
    }
    spans.listRuns = out
}

/** IME 退格意图判定（2026-12-15 系统性收口）：软键盘 DEL 不发按键事件，以「删掉空列表项
 *  前导 \n」的文本变更到达 applyTextEdit（真机 cta-debug 实录）。单字符删 \n + 被删点后
 *  一行为带零宽列表 run 的空项 = 空项退格意图，返回出列落点（=空项行首，宿主据此改道
 *  backspaceOutdentAt）；null=非空项退格，走普通文本路径。⚠ 刻意不依赖前置光标：Gboard
 *  会在 DEL 前插入它自己的光标同步事件（真机实录 18:47:56 前提被重置致路由失守），
 *  纯文本+run 事实才可预期。 */
fun ComposerDoc.imeBackspaceOutdentCaret(
    seg: NoteTextSeg,
    oldPlain: String,
    next: TextValue,
): Int? {
    if (next.composingActive) return null
    if (next.text.length != oldPlain.length - 1) return null
    val d = (0..oldPlain.length).firstOrNull { p ->
        p == next.text.length || next.text[p] != oldPlain[p]
    } ?: oldPlain.length
    if (oldPlain.getOrNull(d) != '\n') return null
    val itemStart = d + 1
    // 空项防御（对照 emptyItemLineStartAt 行体非空口径）：被删 \n 的下一行行体必为空，
    // 否则是「普通删换行合并两行」而非空项退格——防粘贴含 \n 文本后光标落列表项前行尾
    // 按 DEL 被误路由出列（零宽 run 残留 + 特定光标位的叠加误判）。
    val nextLineEnd = oldPlain.indexOf('\n', itemStart).let { if (it < 0) oldPlain.length else it }
    if (nextLineEnd > itemStart) return null // 下一行行体非空 → 普通删 \n
    return if (seg.spans.listRuns.any { it.start == itemStart && it.end == itemStart && it.kind != SpanListKind.QUOTE }) {
        itemStart
    } else {
        null
    }
}
