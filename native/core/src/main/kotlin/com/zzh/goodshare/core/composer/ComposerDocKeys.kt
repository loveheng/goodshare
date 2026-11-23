package com.zzh.goodshare.core.composer

// 键盘路由（段变换内核；KeyEvent 解读在 :app 宿主）

/** 段级按键门·Shift+Enter 块内软换行：手动插 \n，下一次文字变更不拆段。
 *  [v] 需为调用方当下控制器值；组合期/选区放行（前者=提交拼音，后者=替换文本经变更
 *  路径照常拆段）。 */
fun ComposerDoc.shiftEnter(seg: NoteTextSeg, v: TextValue) {
    if (v.composingActive) return
    if (!v.selectionCollapsed) return
    val p = v.selExtent
    // 程序化赋值不触发 onChanged（Compose 仅用户编辑触发）——随动在此直接完成；
    // 若平台差异仍回调，重入 applyTextEdit 会再 sync 一次（无变化），双跑安全。
    syncSegFromCtrl(seg, v.text.replaceRange(p, p, "\n"), p + 1, p + 1)
    recordOp(StructureOp(seg.id, "shiftEnter"))
    trackUndo(textEdit = true)
    mergePending(EditOutcome(textEdited = true))
}

/** 软换行（高困惑 #1/#3 统一入口）：块内插入换行不拆段。列表项内插 `\n  `（2 空格缩进
 *  → 续行并入同一项）；普通块插 `\n`（软换行，移动端无 Shift 也可达）。 */
fun ComposerDoc.softNewline(seg: NoteTextSeg, v: TextValue) {
    if (v.composingActive) return
    if (!v.selectionCollapsed) return // 选区软换行由替换路径处理
    val p = v.selExtent
    val ins = if (isListLineAt(seg, p)) "\n  " else "\n"
    syncSegFromCtrl(seg, v.text.replaceRange(p, p, ins), p + ins.length, p + ins.length)
    recordOp(StructureOp(seg.id, "softNewline"))
    trackUndo(textEdit = true)
    mergePending(EditOutcome(textEdited = true))
}

/** 回车落在列表行：不拆段，就地起新项 / 空项退出列表。返回键盘结果给宿主。 */
fun ComposerDoc.enterOnListLine(seg: NoteTextSeg, v: TextValue): KeyGateResult {
    if (v.composingActive) return KeyGateResult.IGNORED
    if (!v.selectionCollapsed) return KeyGateResult.IGNORED
    val caret = v.selExtent
    // 中困惑 #C 防误退：空列表项首次回车吞键保留列表，需再按一次才退列；
    // 新建空项（latch 已武装）维持「再按即退」自然双击离开手势。
    val emptyStart = emptyItemLineStartAt(v.text, caret)
    if (emptyStart != null && armedEmptyExit != (seg.id to emptyStart)) {
        armedEmptyExit = seg.id to emptyStart
        return KeyGateResult.HANDLED // 吞键：文本不变，列表保留
    }
    // 文本真相：L1 动作写真实文本（enterWithMarker 统一决定续标记/空项退出）；
    // 不适用（纯文本行）→ 放行既有拆段（applyTextEdit 的 splitLines）。
    val r = enterWithMarker(v.text, caret) ?: return KeyGateResult.IGNORED
    beginStructuralStep(asTextEdit = true)
    commitEnter(seg, r)
    recordOp(StructureOp(seg.id, "listEnter"))
    mergePending(EditOutcome(clearActiveMarks = true))
    return KeyGateResult.HANDLED
}

/** 行首退格出列/出挡：光标塌缩在标记行行首时删标记回正文。返回是否已处理。
 *  有序项出列会改变组结构，编号立即重编（B 专项，动作层离散点）。 */
fun ComposerDoc.backspaceOutdentAt(seg: NoteTextSeg, caret: Int): Boolean {
    val r = backspaceOutdent(seg.spans.plain, caret) ?: return false // 非列表标记行
    beginStructuralStep(asTextEdit = true)
    val (nt, nc) = renumberOrderedGroup(r.text, r.caret)
    seg.spans.plain = nt
    seg.spans.selBase = nc
    seg.spans.selExtent = nc
    deriveLineRuns(seg.spans)
    recordOp(StructureOp(seg.id, "backspaceOutdent"))
    mergePending(EditOutcome(clearActiveMarks = true))
    return true
}

/** 把 [seg] 并入上一文本段 [prev]（段首退格合并）：spans 平移拼接（runs/levels 零丢失），
 *  光标落合并点=prev 文末；被并段加入 removedSegs 交给宿主帧尾释放。 */
fun ComposerDoc.mergeIntoPrev(seg: NoteTextSeg, prev: NoteTextSeg) {
    val i = segs.indexOf(seg)
    if (i <= 0 || segs[i - 1] !== prev) return
    beginStructuralStep()
    mergeQuickNoteSpansInto(prev.spans, seg.spans)
    prev.spans.selBase = prev.spans.plain.length
    prev.spans.selExtent = prev.spans.plain.length
    segs.removeAt(i)
    // 活跃段 id 随并段迁移到宿主段（被并段即将释放，否则下次快照按末段回退，与焦点
    // 实际落点错位）。
    if (activeSegId == seg.id) activeSegId = prev.id
    ensureTrailingText()
    recordOp(StructureOp(seg.id, "mergeIntoPrev", prev.id))
    mergePending(
        EditOutcome(
            focusSegId = prev.id,
            focusCaret = prev.spans.plain.length,
            needsRebuild = true,
            removedSegs = listOf(seg),
        ),
    )
}
