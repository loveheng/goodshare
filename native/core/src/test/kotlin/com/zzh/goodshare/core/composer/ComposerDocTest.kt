package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

/** 内容引擎（对拍锚 = composer_doc_op_log_test / composer_undo_test 全镜像 +
 *  composer_list_enter / composer_enter_split / composer_media_trash 的引擎级路径）。 */
class ComposerDocTest {

    private fun lastText(doc: ComposerDoc): NoteTextSeg = doc.segs.filterIsInstance<NoteTextSeg>().last()

    /** 模拟真实输入：TextField 已接受文本，再交 applyTextEdit（源 _type 同构）。 */
    private fun type(doc: ComposerDoc, seg: NoteTextSeg, s: String) {
        doc.applyTextEdit(seg, TextValue(s, s.length, s.length))
    }

    // ---- opLog（composer_doc_op_log_test 六条全镜像） ----

    @Test
    fun `打字插入记InsertTextOp`() {
        val doc = ComposerDoc(listOf(listOf("t", "")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "a")
        assertEquals(1, doc.opLog.size)
        val op = doc.opLog.single() as InsertTextOp
        assertEquals(seg.id, op.segId)
        assertEquals(0, op.pos)
        assertEquals("a", op.text)
    }

    @Test
    fun `连打后删Op序列正确`() {
        val doc = ComposerDoc(listOf(listOf("t", "")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "a")
        type(doc, seg, "ab")
        type(doc, seg, "a")
        assertEquals(3, doc.opLog.size)
        assertTrue(doc.opLog[0] is InsertTextOp)
        assertTrue(doc.opLog[1] is InsertTextOp)
        val del = doc.opLog[2] as DeleteOp
        assertEquals(1, del.start)
        assertEquals(2, del.end)
        assertEquals(seg.id, del.segId)
    }

    @Test
    fun `选区加粗记FormatRangeOp`() {
        val doc = ComposerDoc(listOf(listOf("t", "ab")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        seg.spans.selBase = 0
        seg.spans.selExtent = 2
        doc.applyMarkToSelection(seg, InlineMark.BOLD)
        val op = doc.opLog.filterIsInstance<FormatRangeOp>().single()
        assertEquals(seg.id, op.segId)
        assertEquals(0, op.start)
        assertEquals(2, op.end)
        assertEquals(InlineMark.BOLD, op.mark)
    }

    @Test
    fun `勾选记StructureOp`() {
        val doc = ComposerDoc(listOf(listOf("t", "- [ ] 买菜")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        doc.toggleTodo(seg, SpanListRun(0, seg.spans.plain.length, SpanListKind.TODO))
        val op = doc.opLog.filterIsInstance<StructureOp>().single()
        assertEquals(seg.id, op.segId)
        assertEquals("toggleTodo", op.kind)
        assertEquals("买菜", seg.spans.plain, "plain 零标记")
        assertTrue(seg.spans.listRuns.first().done, "勾选状态在行属性")
    }

    @Test
    fun `opLog独立于撤销栈`() {
        val doc = ComposerDoc(listOf(listOf("t", "")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "hi")
        assertEquals("hi", doc.opLog.filterIsInstance<InsertTextOp>().single().text)
        doc.undo()
        assertFalse(doc.opLog.isEmpty(), "撤销只回滚文本/光标，opLog 审计流保留")
        assertEquals("hi", doc.opLog.filterIsInstance<InsertTextOp>().single().text)
    }

    @Test
    fun `环形缓冲超上限裁剪最旧`() {
        val doc = ComposerDoc(listOf(listOf("t", "")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        for (i in 0 until ComposerDoc.OP_LOG_CAP + 5) {
            type(doc, seg, "x$i")
        }
        assertEquals(ComposerDoc.OP_LOG_CAP, doc.opLog.size)
        assertTrue(doc.opLog.filterIsInstance<InsertTextOp>().none { it.text == "x0" })
    }

    // ---- 撤销/重做（composer_undo_test 引擎级镜像，注入时钟控制连击窗） ----

    @Test
    fun `初始撤销重做均禁用`() {
        val doc = ComposerDoc(listOf(listOf("t", "前")))
        assertFalse(doc.canUndo)
        assertFalse(doc.canRedo)
    }

    @Test
    fun `打字后撤销回到初始文本光标落恢复点`() {
        var t = 0L
        val doc = ComposerDoc(listOf(listOf("t", "前"))) { t }
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        t += 10
        type(doc, seg, "前言后语")
        assertEquals("前言后语", lastText(doc).spans.plain)
        t += 10_000 // 出连击窗：本步独立入栈
        type(doc, seg, "前言后语记") // 再打一步，撤销只回本步
        doc.undo()
        // 撤销恒重建段序列：断言必须重读当前段（源 testWidgets 走 textOf(state) 同构）
        val restored = lastText(doc)
        assertEquals("前言后语", restored.spans.plain)
        assertEquals(4, restored.spans.selExtent, "光标落恢复点")
    }

    @Test
    fun `连击合并窗内连续输入只记一步`() {
        var t = 0L
        val doc = ComposerDoc(listOf(listOf("t", "前"))) { t }
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "前言")      // t=0
        type(doc, seg, "前言后语")  // t=0：同窗合并
        doc.undo()
        assertEquals("前", lastText(doc).spans.plain, "两步打字合并为一步撤销")
        assertFalse(doc.canUndo, "初始态即栈底，再无可撤销")
    }

    @Test
    fun `撤销后重做恢复再撤销回退`() {
        var t = 0L
        val doc = ComposerDoc(listOf(listOf("t", "前"))) { t }
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        t += 10
        type(doc, seg, "前言")
        doc.undo()
        assertEquals("前", lastText(doc).spans.plain)
        doc.redo()
        assertEquals("前言", lastText(doc).spans.plain)
        doc.undo()
        assertEquals("前", lastText(doc).spans.plain)
    }

    @Test
    fun `撤销后新输入清空重做栈`() {
        var t = 0L
        val doc = ComposerDoc(listOf(listOf("t", "前"))) { t }
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        t += 10
        type(doc, seg, "前言")
        doc.undo()
        assertTrue(doc.canRedo)
        t += 10_000
        type(doc, seg, "新内容")
        assertFalse(doc.canRedo, "撤销后打字=新分支，重做栈必须清空")
        doc.undo()
        assertEquals("前", lastText(doc).spans.plain, "新分支撤销不窜进旧分支")
    }
}
