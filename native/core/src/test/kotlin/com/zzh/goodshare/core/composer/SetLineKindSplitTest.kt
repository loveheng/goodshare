package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 方案 A（列表切正文拆段）：多行列表段内把某行切回正文，该行应独立成段（无列表 run
 *  → 无凹槽自然靠左）；其余行留在原段保持列表凹槽。 */
class SetLineKindSplitTest {

    private fun textSegs(doc: ComposerDoc): List<NoteTextSeg> =
        doc.segs.filterIsInstance<NoteTextSeg>()

    @Test
    fun `末行列表切正文 拆出 plain 段且无列表凹槽`() {
        val doc = ComposerDoc(listOf(listOf("t", "- itemA\n- itemB")))
        val seg = doc.segs[0] as NoteTextSeg
        seg.spans.selExtent = seg.spans.plain.length // caret 在末行行尾
        doc.setLineKind(seg, LineKindTarget.PLAIN)
        val segs = textSegs(doc)
        assertEquals(2, segs.size, "拆为 [列表行] + [plain 行] 两段")
        assertEquals("itemA", segs[0].spans.plain)
        assertEquals("itemB", segs[1].spans.plain)
        assertTrue(segs[0].spans.listRuns.isNotEmpty(), "列表行保留凹槽")
        assertTrue(segs[1].spans.listRuns.isEmpty(), "plain 行无凹槽（自然靠左）")
    }

    @Test
    fun `首行列表切正文 拆出 plain 段且后续列表保持凹槽`() {
        val doc = ComposerDoc(listOf(listOf("t", "- itemA\n- itemB")))
        val seg = doc.segs[0] as NoteTextSeg
        seg.spans.selExtent = 4 // caret 在首行 "itemA" 行内（"- " marker 之后）
        doc.setLineKind(seg, LineKindTarget.PLAIN)
        val segs = textSegs(doc)
        assertEquals(2, segs.size)
        assertEquals("itemA", segs[0].spans.plain)
        assertEquals("itemB", segs[1].spans.plain)
        assertTrue(segs[0].spans.listRuns.isEmpty(), "首行 plain 无凹槽")
        assertTrue(segs[1].spans.listRuns.isNotEmpty(), "后续列表行保持凹槽")
    }
}
