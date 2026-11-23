package com.zzh.goodshare.core.composer

/** 把 md 片段解析后插入当前文本段光标处（或替换选区）：全维度坐标合并（runs/levelRuns/
 *  listRuns 随窗随动）。⚠ 顺序红线：先更新段状态（spans），行级身份由派生视图重算——
 *  insertSeededSpans 内的 adjust* 是旧模型坐标搬运（只挪不建）。导入=结构变更记一步撤销。 */
fun ComposerDoc.insertSeededFragment(seg: NoteTextSeg, md: String) {
    val frag = seedTextTruth(md)
    if (frag.plain.isEmpty()) return
    val len = seg.spans.plain.length
    val at = seg.spans.selBase.coerceIn(0, len)
    val replaceEnd = seg.spans.selExtent.coerceIn(at, len)
    beginStructuralStep()
    insertSeededSpans(seg.spans, frag, at, replaceEnd)
    deriveLineRuns(seg.spans)
    val caret = (at + frag.plain.length).coerceIn(0, seg.spans.plain.length)
    seg.spans.selBase = caret
    seg.spans.selExtent = caret
    mergePending(EditOutcome(needsRebuild = true))
}
