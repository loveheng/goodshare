package com.zzh.goodshare.core.composer

/** 把 md 片段解析后插入当前文本段光标处（或替换选区）：全维度坐标合并（runs/levelRuns/
 *  listRuns/codeRuns 随窗随动）。⚠ 顺序红线：先更新段状态（spans），insertSeededSpans
 *  内 adjust* 按 old→new 文本随动既有 run、片段侧平移并入（行属性真相，导入即收口）。
 *  导入=结构变更记一步撤销。 */
fun ComposerDoc.insertSeededFragment(seg: NoteTextSeg, md: String) {
    val frag = seedTextTruth(md)
    if (frag.plain.isEmpty()) return
    val len = seg.spans.plain.length
    val at = seg.spans.selBase.coerceIn(0, len)
    val replaceEnd = seg.spans.selExtent.coerceIn(at, len)
    beginStructuralStep()
    insertSeededSpans(seg.spans, frag, at, replaceEnd)
    val caret = (at + frag.plain.length).coerceIn(0, seg.spans.plain.length)
    seg.spans.selBase = caret
    seg.spans.selExtent = caret
    mergePending(EditOutcome(needsRebuild = true, writeBackSegIds = setOf(seg.id)))
}
