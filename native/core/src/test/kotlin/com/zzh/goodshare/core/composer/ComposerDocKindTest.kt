package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/** 档位/类型直设（composer_doc_set_line_kind_test 引擎级镜像）。 */
class ComposerDocKindTest {

    private fun lastText(doc: ComposerDoc): NoteTextSeg = doc.segs.filterIsInstance<NoteTextSeg>().last()

    @Test
    fun `正文直设H1单步撤销可还原`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        doc.setLineKind(seg, LineKindTarget.H1)
        assertEquals("# 甲", seg.spans.plain)
        doc.undo()
        assertEquals("甲", lastText(doc).spans.plain, "撤销恒重建段序列，断言重读当前段")
    }

    @Test
    fun `已为目标类型不记撤销步`() {
        val doc = ComposerDoc(listOf(listOf("t", "# 甲")))
        val seg = lastText(doc)
        doc.setLineKind(seg, LineKindTarget.H1) // 已是 H1 → 无变化
        assertFalse(doc.canUndo, "已是目标不搅动 undo")
    }

    @Test
    fun `正文直设待办写未勾字面`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        doc.setLineKind(seg, LineKindTarget.TODO)
        assertEquals("- [ ] 甲", seg.spans.plain)
    }

    @Test
    fun `选区套格式runs切换`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲乙")))
        val seg = lastText(doc)
        seg.spans.selBase = 0
        seg.spans.selExtent = 2
        doc.applyMarkToSelection(seg, InlineMark.BOLD)
        assertEquals(1, seg.spans.runs.size)
        assertEquals(InlineMark.BOLD, seg.spans.runs[0].mark)
        // 再套同 mark = 摘除
        doc.applyMarkToSelection(seg, InlineMark.BOLD)
        assertEquals(0, seg.spans.runs.size)
    }
}
