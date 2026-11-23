package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 段结构引擎级路径（composer_list_enter / composer_enter_split 镜像）。 */
class ComposerDocSegTest {

    private fun lastText(doc: ComposerDoc): NoteTextSeg = doc.segs.filterIsInstance<NoteTextSeg>().last()

    private fun type(doc: ComposerDoc, seg: NoteTextSeg, s: String) {
        doc.applyTextEdit(seg, TextValue(s, s.length, s.length))
    }


    @Test
    fun `列表项行尾回车就地起新项不拆段`() {
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "- 甲\n")
        assertEquals(1, doc.segs.size, "列表行回车不拆段")
        assertEquals("- 甲\n- ", lastText(doc).spans.plain)
        assertEquals(2, lastText(doc).spans.listRuns.size, "新项与原项各一个列表 run")
    }

    @Test
    fun `空项首次回车防误退吞键再按才退`() {
        val doc = ComposerDoc(listOf(listOf("t", "- ")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "- \n") // 预存空项首次回车：回退 \n 保留列表
        assertEquals("- ", seg.spans.plain)
        type(doc, seg, "- \n") // latch 已武装：再按退出列表
        assertEquals("\n", seg.spans.plain)
        assertNull(quickNoteListRunAt(seg.spans, 0), "列表已退出")
    }

    @Test
    fun `软键盘回车拆段焦点落尾段`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "甲\n乙")
        assertEquals(2, doc.segs.size)
        assertEquals("甲", (doc.segs[0] as NoteTextSeg).spans.plain)
        assertEquals("乙", (doc.segs[1] as NoteTextSeg).spans.plain)
        val out = doc.consumeOutcome()
        assertEquals("乙", (doc.segs[doc.segs.indexOf(doc.segs.last())] as NoteTextSeg).spans.plain)
        assertTrue(out != null && out.needsRebuild)
    }

    @Test
    fun `多行粘贴逐行拆段空行保留`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        type(doc, seg, "甲\n\n乙")
        assertEquals(3, doc.segs.size, "空行保留为段落间距（空段边界）")
    }

    @Test
    fun `段首退格合并撤销恢复两段`() {
        var t = 0L
        val doc = ComposerDoc(listOf(listOf("t", "第一段"), listOf("t", "第二段"))) { t }
        val seg2 = doc.segs[1] as NoteTextSeg
        doc.activeSegId = seg2.id
        t += 10
        doc.mergeIntoPrev(seg2, doc.segs[0] as NoteTextSeg)
        assertEquals(1, doc.segs.size)
        doc.undo()
        assertEquals(2, doc.segs.size, "撤销恢复两段")
        assertEquals("第一段", (doc.segs[0] as NoteTextSeg).spans.plain)
        assertEquals("第二段", (doc.segs[1] as NoteTextSeg).spans.plain)
        val out = doc.consumeOutcome()
        // 重建后段对象全新（id 重编）：焦点恢复落「第二段」的当前段
        assertEquals((doc.segs[1] as NoteTextSeg).id, out?.focusSegId, "焦点恢复到被并段")
        assertEquals(0, out?.focusCaret)
    }

    @Test
    fun `Shift回车软换行不拆段`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        doc.shiftEnter(seg, TextValue("甲", 1, 1))
        assertEquals(1, doc.segs.size)
        assertEquals("甲\n", seg.spans.plain)
    }
}
