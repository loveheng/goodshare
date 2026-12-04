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

/** 回车落在列表行：不拆段，就地起新项 / �项退出列表。返回键盘结果给宿主。
 *  行属性真相：回车=插 \n + 属性接续（新行继承同 kind；空项退出摘属性）。 */
fun ComposerDoc.enterOnListLine(seg: NoteTextSeg, v: TextValue): KeyGateResult {
    if (v.composingActive) return KeyGateResult.IGNORED
    if (!v.selectionCollapsed) return KeyGateResult.IGNORED
    val caret = v.selExtent
    // 非列表行放行拆段（applyTextEdit splitLines）——否则纯文本行回车被吞、段不物化
    if (!isListLineAt(seg, caret)) return KeyGateResult.IGNORED
    // 中困惑 #C 防误退：空列表项首次回车吞键保留列表，需再按一次才退列；
    // 新建空项（latch 已武装）维持「再按即退」自然双击离开手势。
    val emptyStart = emptyItemLineStartAt(seg.spans, caret)
    if (emptyStart != null && armedEmptyExit != (seg.id to emptyStart)) {
        armedEmptyExit = seg.id to emptyStart
        return KeyGateResult.HANDLED // 吞键：文本不变，列表保留
    }
    beginStructuralStep(asTextEdit = true)
    val r = enterWithAttrs(seg.spans, caret)
    recordOp(StructureOp(seg.id, "listEnter"))
    val empty = emptyItemLineStartAt(seg.spans, r.caret)
    armedEmptyExit = if (empty == null) null else seg.id to empty
    // 焦点回传必须带：reflect 换镜像值后无人重申焦点则 IME 连接断开收起（真机实证）
    mergePending(
        EditOutcome(
            focusSegId = seg.id,
            focusCaret = r.caret,
            clearActiveMarks = true,
        ),
    )
    return KeyGateResult.HANDLED
}

/** 行首退格出列/出挡：光标塌缩在属性行行首时摘属性回正文（plain 零标记，文本不变）。
 *  返回是否已处理。 */
fun ComposerDoc.backspaceOutdentAt(seg: NoteTextSeg, caret: Int): Boolean {
    val ls = lineStartAt(seg.spans.plain, caret)
    val le = lineEndAt(seg.spans.plain, caret)
    // 闭区间：空项的零宽 run（start==end==ls）也视为命中——左闭右开会让空项退格
    // 判定恒假，退格直接落 IME 删 \n 整行并吞掉（真机 2026-11-29 用户报障）
    val hasAttr = seg.spans.listRuns.any { it.start <= ls && ls <= it.end } ||
        seg.spans.levelRuns.any { it.start <= ls && ls <= it.end }
    if (!hasAttr) return false // 非属性行行首
    beginStructuralStep(asTextEdit = true)
    clearLineAttrs(seg.spans, ls, le)
    // 空项出列：行体为空且上方有内容 → 拆为独立空段——留在原段会被其他列表行的
    // 凹槽（28dp）顶住，光标到不了行最左侧（真机 2026-11-29 用户报障「不能到行最左侧」）。
    // 拆分点取 ls-1（上一行的 \n 归上段），出列空行独立成段、无列表属性、光标落行首。
    if (ls == le && ls > 0) {
        val (l, r0) = splitQuickNoteSpansAt(seg.spans, ls - 1)
        val (_, r) = splitQuickNoteSpansAt(r0, 1) // 丢弃分隔 \n 本体（同 materializeNewlines 口径）
        seg.spans = l
        val tail = NoteTextSeg().also { it.spans = r }
        val idx = segs.indexOf(seg)
        segs.add(idx + 1, tail)
        recordOp(StructureOp(seg.id, "backspaceOutdentSplit"))
        mergePending(
            EditOutcome(
                focusSegId = tail.id,
                focusCaret = 0,
                needsRebuild = true,
                clearActiveMarks = true,
                noScroll = true,
            ),
        )
        return true
    }
    seg.spans.selBase = ls
    seg.spans.selExtent = ls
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
