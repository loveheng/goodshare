package com.zzh.goodshare.core.composer

/** 文本变更点与键盘路由（ComposerDoc 扩展，composer_doc.dart 同名段镜像）。 */

/** 控制器文本 → 段状态随动（行内 runs 字符级 + 激活 mark 落插入段 + 行级档位按行重
 *  snap），选择区同源记账。 */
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
    seg.spans.plain = text
    deriveLineRuns(seg.spans)
    seg.spans.selBase = selBase
    seg.spans.selExtent = selExtent
}

internal fun ComposerDoc.isListLineAt(seg: NoteTextSeg, caret: Int): Boolean {
    val line = quickNoteLineRangeAt(seg.spans, caret) ?: return false
    return quickNoteListRunAt(seg.spans, line.first) != null
}

internal fun lineStartAt(text: String, caret: Int): Int {
    var s = caret
    while (s > 0 && text[s - 1] != '\n') s--
    return s
}

/** 光标所在行是空列表项 → 返回其行首；否则 null。用于防误退判定与 latch 维护。 */
internal fun emptyItemLineStartAt(text: String, caret: Int): Int? {
    val start = lineStartAt(text, caret)
    val end = text.indexOf('\n', start)
    val lineEnd = if (end < 0) text.length else end
    if (lineEnd <= start) return null // 整行空（含 \n 本体）非列表项
    val shape = parseLine(text.substring(start, lineEnd))
    if (shape.isList && shape.bodyStart >= lineEnd - start) return start
    return null
}

/** 应用回车结果并维护空项退出 latch；同时触发有序组局部重编号（B 专项，动作层离散点）。 */
internal fun ComposerDoc.commitEnter(seg: NoteTextSeg, r: TextActionResult) {
    val (nt, nc) = renumberOrderedGroup(r.text, r.caret)
    seg.spans.plain = nt
    seg.spans.selBase = nc
    seg.spans.selExtent = nc
    deriveLineRuns(seg.spans)
    val empty = emptyItemLineStartAt(nt, nc)
    armedEmptyExit = if (empty == null) null else seg.id to empty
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
    // 非列表回车（打字/拆段）使空项退列 latch 失效；列表回车需在分支内自行维护。
    if (plan.kind != TextEditKind.LIST_ENTER) armedEmptyExit = null
    when (plan.kind) {
        TextEditKind.LIST_ENTER -> {
            // 与物理回车同源——去掉 IME 已插入的 \n，交给 enterWithMarker 统一决定
            //（续标记/空项退出），再写回。
            beginStructuralStep(asTextEdit = true)
            val base = next.text.replaceRange(plan.start, plan.start + 1, "")
            // 中困惑 #C 防误退（软键盘主路）：空项首次回车回退插入的 \n，保留列表，
            // 需再按一次才退列；新建空项（latch 已武装）维持「再按即退」自然手势。
            val emptyStart = emptyItemLineStartAt(base, plan.start)
            if (emptyStart != null && armedEmptyExit != (seg.id to emptyStart)) {
                armedEmptyExit = seg.id to emptyStart
                val keep = emptyStart + parseLine(base.substring(emptyStart)).markerEnd
                syncSegFromCtrl(seg, base, keep, keep)
                mergePending(EditOutcome(textEdited = true))
                return
            }
            val r = enterWithMarker(base, plan.start) ?: TextActionResult(next.text, plan.start + 1)
            commitEnter(seg, r)
            recordOp(StructureOp(seg.id, "listEnter"))
            mergePending(EditOutcome(needsRebuild = true, clearActiveMarks = true))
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
    // B+ 收口（治 #3 编辑期空洞序号）：删除型结构性变更在内存中一次性合成最终文本，
    // 与本次编辑原子落盘、记单步撤销；IME 组合态绝热（门禁1），普通删字 O(1) 放行
    //（门禁2 detectStructuralDeletion）。
    var finalText = next.text
    var finalCaret = next.selExtent
    if (!next.composingActive && detectStructuralDeletion(oldPlain, next.text)) {
        val (rt, rc) = renumberOrderedGroup(next.text, finalCaret)
        finalText = rt
        finalCaret = rc
    }
    syncSegFromCtrl(seg, finalText, finalCaret, finalCaret, activeMarks)
    // ops 日志：文本变更 = 插入/删除（据 LCS 夹出区间，与 trackUndo 同口径）。
    val (s0, e0) = spanChangeRange(oldPlain, finalText)
    val insLen = finalText.length - oldPlain.length + (e0 - s0)
    if (insLen > 0) {
        recordOp(InsertTextOp(seg.id, s0, finalText.substring(s0, s0 + insLen)))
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
    for (i in inserted.indices) {
        if (inserted[i] != '\n') continue
        val k = start + i
        val local = k - base
        if (local < 0 || local >= cur.spans.plain.length) continue
        val (l, r0) = splitQuickNoteSpansAt(cur.spans, local)
        val (_, r) = splitQuickNoteSpansAt(r0, 1) // 丢弃 \n 本体
        cur.spans = l
        // 文本真相：拆段后重派生，保证 run 视图与各自 plain 逐行贴合。
        deriveLineRuns(cur.spans)
        val tail = NoteTextSeg().also { it.spans = r }
        deriveLineRuns(tail.spans)
        val idx = segs.indexOf(cur)
        segs.add(idx + 1, tail)
        base = k + 1
        cur = tail
    }
    mergePending(
        EditOutcome(
            focusSegId = cur.id,
            focusCaret = cur.spans.plain.length,
            needsRebuild = true,
            clearActiveMarks = true,
        ),
    )
}
