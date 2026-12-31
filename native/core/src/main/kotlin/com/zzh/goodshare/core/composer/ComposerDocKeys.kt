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
    mergePending(EditOutcome(textEdited = true, writeBackSegIds = setOf(seg.id)))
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
    mergePending(EditOutcome(textEdited = true, writeBackSegIds = setOf(seg.id)))
}

/** 回车落在列表行：不拆段，就地起新项 / �项退出列表。返回键盘结果给宿主。
 *  行属性真相：回车=插 \n + 属性接续（新行继承同 kind；空项续空项——Keep 口径）。 */
fun ComposerDoc.enterOnListLine(seg: NoteTextSeg, v: TextValue): KeyGateResult {
    if (v.composingActive) return KeyGateResult.IGNORED
    if (!v.selectionCollapsed) return KeyGateResult.IGNORED
    val caret = v.selExtent
    // 非列表行放行拆段（applyTextEdit splitLines）——否则纯文本行回车被吞、段不物化
    if (!isListLineAt(seg, caret)) return KeyGateResult.IGNORED
    beginStructuralStep(asTextEdit = true)
    val r = enterWithAttrs(seg.spans, caret)
    recordOp(StructureOp(seg.id, "listEnter"))
    // 焦点回传必须带：reflect 换镜像值后无人重申焦点则 IME 连接断开收起（真机实证）
    mergePending(
        EditOutcome(
            focusSegId = seg.id,
            focusCaret = r.caret,
            clearActiveMarks = true,
            writeBackSegIds = setOf(seg.id),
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
    if (ls > 0 && le - ls == 0) {
        // 逃生舱（2026-12-08 拍板）：列表内已无任何非空项 → 整表解除回正文（文本不变），
        // 避免「空项回车续空项 + 空项退格并上一项」把用户困在全空列表里。
        val listHasContent = seg.spans.listRuns.any {
            it.kind != SpanListKind.QUOTE &&
                seg.spans.plain.substring(it.start, it.end.coerceAtMost(seg.spans.plain.length)).isNotBlank()
        }
        if (!listHasContent) {
            for (l in lineRanges(seg.spans.plain)) clearLineAttrs(seg.spans, l.start, l.end)
            seg.spans.selBase = ls
            seg.spans.selExtent = ls
            recordOp(StructureOp(seg.id, "emptyListDissolve"))
            mergePending(
                EditOutcome(
                    focusSegId = seg.id,
                    focusCaret = ls,
                    clearActiveMarks = true,
                    writeBackSegIds = setOf(seg.id),
                ),
            )
            return true
        }
        // 空项就地出列（2026-12-15 拍板，取代 2026-12-08「并入上一项」Keep 口径）：
        // 摘本行零宽属性——并入会把光标甩到上一项末尾，人仍在列表项中永远出不了列
        // （用户实录）。凹槽仍在 → 落入下方共享分拆机剥离为独立正文段（渲染 x=0 行首）。
        clearLineAttrs(seg.spans, ls, le)
    } else {
        clearLineAttrs(seg.spans, ls, le)
    }
    val gutterRemains = seg.spans.listRuns.isNotEmpty() || seg.spans.levelRuns.isNotEmpty()
    if (!gutterRemains) {
        // 段内已无其他列表行 → 无凹槽，就地回正文
        seg.spans.selBase = ls
        seg.spans.selExtent = ls
        recordOp(StructureOp(seg.id, "backspaceOutdent"))
        mergePending(EditOutcome(clearActiveMarks = true, writeBackSegIds = setOf(seg.id)))
        return true
    }
    // 凹槽保持 → 本行剥离为独立正文段（A=上方行 / B=本行 / C=下方行，分隔 \n 归 A/B，
    // 段尾空行不可见）：留在原段会被凹槽顶在列表缩进位，光标/文字回不到行首
    // （真机 2026-11-29、模拟器+真机 2026-12-07 用户报障）。
    val lineLen = le - ls
    var body = seg.spans
    var headSeg: NoteTextSeg? = null
    if (ls > 0) {
        // 空项（lineLen==0）：分段点取 ls-1，分隔 \n 本体整个丢弃（同 materializeNewlines
        // 口径），原段不带尾随空行；非空行：分段点取 ls，分隔 \n 归本段（段尾空行不可见）
        val splitAt = if (lineLen == 0) ls - 1 else ls
        val (l, r) = splitQuickNoteSpansAt(body, splitAt)
        seg.spans = l
        headSeg = seg
        body = if (lineLen == 0) {
            val (_, r2) = splitQuickNoteSpansAt(r, 1)
            r2
        } else r
    }
    val bodySeg: NoteTextSeg
    var cSeg: NoteTextSeg? = null
    if (lineLen < body.plain.length && body.plain[lineLen] == '\n') {
        val (b, c) = splitQuickNoteSpansAt(body, lineLen + 1)
        body = b
        if (c.plain.isNotEmpty()) cSeg = NoteTextSeg().also { it.spans = c }
    }
    bodySeg = if (ls > 0) NoteTextSeg().also { it.spans = body } else seg.also { it.spans = body }
    bodySeg.spans.selBase = 0
    bodySeg.spans.selExtent = 0
    val idx = segs.indexOf(headSeg ?: seg)
    segs.add(idx + 1, bodySeg)
    cSeg?.let { segs.add(idx + 2, it) }
    recordOp(StructureOp(bodySeg.id, "backspaceOutdentSplit"))
    mergePending(
        EditOutcome(
            focusSegId = bodySeg.id,
            focusCaret = 0,
            needsRebuild = true,
            clearActiveMarks = true,
            noScroll = true,
            writeBackSegIds = setOfNotNull(seg.id, bodySeg.id, cSeg?.id),
        ),
    )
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
            writeBackSegIds = setOf(prev.id),
        ),
    )
}
