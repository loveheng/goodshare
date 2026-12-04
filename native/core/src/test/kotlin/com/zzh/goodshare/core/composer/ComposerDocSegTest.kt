package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 段结构引擎级路径（composer_list_enter / composer_enter_split 镜像）。 */
class ComposerDocSegTest {

    private fun lastText(doc: ComposerDoc): NoteTextSeg = doc.segs.filterIsInstance<NoteTextSeg>().last()

    private fun type(
        doc: ComposerDoc,
        seg: NoteTextSeg,
        s: String,
        composingStart: Int = -1,
        composingEnd: Int = -1,
    ) {
        doc.applyTextEdit(seg, TextValue(s, s.length, s.length, composingStart, composingEnd))
    }


    @Test
    fun `列表项行尾回车就地起新项不拆段`() {
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "甲\n") // 行属性真相：plain 零标记，回车前文本=甲
        assertEquals(1, doc.segs.size, "列表行回车不拆段")
        assertEquals("甲\n", lastText(doc).spans.plain)
        assertEquals(2, lastText(doc).spans.listRuns.size, "新项与原项各一个列表 run")
    }

    @Test
    fun `空项首次回车防误退吞键再按才退`() {
        val doc = ComposerDoc(listOf(listOf("t", "- ")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "\n") // 预存空项首次回车：吞 \n 保留列表
        assertEquals("", seg.spans.plain)
        type(doc, seg, "\n") // latch 已武装：再按退出列表
        assertEquals("\n", seg.spans.plain)
        assertNull(quickNoteListRunAt(seg.spans, 0), "列表已退出")
    }

    @Test
    fun `非列表行回车放行拆段`() {
        // 真机回归钉（2026-11-28）：enterOnListLine 缺列表行守卫时，纯文本行回车被吞、段不物化
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        val r = doc.enterOnListLine(seg, TextValue("甲", 1, 1, -1, -1))
        assertEquals(KeyGateResult.IGNORED, r, "非列表行回车必须放行拆段")
    }

    @Test
    fun `列表回车不触发结构重建`() {
        // 真机回归钉（2026-11-28）：LIST_ENTER 带 needsRebuild → rebuildTick++ → UI 层
        // key(rebuildTick) 销毁重建作曲器子树 → 焦点丢失 IME 收起（用户报障：一换行输入自动收起）
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.enterOnListLine(seg, TextValue("甲", 1, 1, -1, -1))
        val out = doc.consumeOutcome()
        assertTrue(out != null && !out.needsRebuild, "段内续项不得触发结构重建")
    }

    @Test
    fun `列表行回车建空项后再按退出`() {
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.enterOnListLine(seg, TextValue("甲", 1, 1, -1, -1)) // 回车建空项（latch 当刻武装）
        assertEquals("甲\n", seg.spans.plain)
        assertEquals(2, seg.spans.selExtent, "选区推进到 \\n 之后")
        doc.enterOnListLine(seg, TextValue("甲\n", 2, 2, -1, -1)) // 新建空项「再按即退」：直接退出
        assertEquals("甲\n\n", seg.spans.plain)
        assertTrue(seg.spans.listRuns.none { it.start == 2 && it.end == 2 }, "空项属性已摘")
        assertTrue(seg.spans.listRuns.any { it.start == 0 && it.kind == SpanListKind.BULLET }, "行 1 列表保留")
    }

    @Test
    fun `组合期软键盘回车仍延续列表`() {
        // 真机回归钉（2026-11-28）：IME 组合期回车走 SPLIT_LINES 拆段，右段必须继承
        // 列表属性——否则软键盘回车不续项（keyevent 自动化走 segEnter 硬件门测不出）。
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "甲\n", composingStart = 1, composingEnd = 2)
        assertEquals(2, doc.segs.filterIsInstance<NoteTextSeg>().size, "组合期回车拆段")
        val tail = doc.segs.filterIsInstance<NoteTextSeg>().last()
        assertTrue(tail.spans.listRuns.any { it.kind == SpanListKind.BULLET }, "右段首行继承列表属性")
        assertEquals("- ", serializeTextTruthSpans(tail.spans), "序列化再生续项标记（tail 段仅空行）")
    }

    @Test
    fun `列表续项打字后第二次回车继续起新项`() {
        // 真机回归钉（2026-11-29 用户报障）：列表行回车 → 打字 → 再回车应继续续项不退列
        val doc = ComposerDoc(listOf(listOf("t", "- 123")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        doc.enterOnListLine(seg, TextValue("123", 3, 3, -1, -1))
        assertEquals("123\n", seg.spans.plain)
        type(doc, seg, "123\n456") // 新项打字：空项零宽 run 应扩张覆盖行
        val r = doc.enterOnListLine(seg, TextValue("123\n456", 7, 7, -1, -1))
        assertEquals(KeyGateResult.HANDLED, r, "行 2 有列表属性时回车必须续项")
        assertEquals("123\n456\n", seg.spans.plain)
        assertTrue(seg.spans.listRuns.any { it.start == 8 && it.kind == SpanListKind.BULLET }, "行 3 继承列表属性")
    }

    @Test
    fun `IME组合期回车拆段打字后再回车仍续项`() {
        // 真机回归钉（2026-11-29 用户报障）：组合期回车拆段 → 新项打字 → 再回车仍续项
        val doc = ComposerDoc(listOf(listOf("t", "- 123")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "123\n", composingStart = 1, composingEnd = 2) // 组合期回车拆段
        val tail = lastText(doc)
        type(doc, tail, "456")
        assertTrue(quickNoteListRunAt(tail.spans, 0) != null, "打字后空项 run 扩张覆盖行")
        val r = doc.enterOnListLine(tail, TextValue("456", 3, 3, -1, -1))
        assertEquals(KeyGateResult.HANDLED, r, "回车续项不退列")
        assertEquals("456\n", tail.spans.plain)
    }

    @Test
    fun `空项退格摘属性回正文不并吞整行`() {
        // 真机回归钉（2026-11-29 用户报障）：空列表项退格=摘子弹标并拆为独立空段
        // （无凹槽、光标落行最左侧），而非零宽 run 被左闭右开判定漏掉、退格直接删 \n 并吞整行
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        doc.enterOnListLine(seg, TextValue("甲", 1, 1, -1, -1)) // 行 2 空项，零宽 run
        assertEquals("甲\n", seg.spans.plain)
        assertTrue(doc.backspaceOutdentAt(seg, 2), "空项行首退格应命中出列")
        assertEquals("甲", seg.spans.plain, "上一段保留列表行（尾部空行拆出）")
        assertTrue(seg.spans.listRuns.any { it.start == 0 && it.kind == SpanListKind.BULLET }, "行 1 列表保留")
        val tail = lastText(doc)
        assertEquals("", tail.spans.plain, "出列空行独立成段")
        assertTrue(tail.spans.listRuns.isEmpty(), "尾段无列表属性（光标落行最左侧）")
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
