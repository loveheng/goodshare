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
    fun `空项回车续空项_Keep口径`() {
        // 2026-12-08 拍板（对标 Google Keep）：空项回车续空项不退出；退出唯一路径=行首退格。
        val doc = ComposerDoc(listOf(listOf("t", "- ")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "\n") // 空项回车：续空项（原零宽 run 保留 + 新零宽 run）
        assertEquals("\n", seg.spans.plain)
        type(doc, seg, "\n\n") // 再按：继续续空项
        assertEquals("\n\n", seg.spans.plain, "连续回车连续建空项")
        assertTrue(quickNoteListRunAt(seg.spans, 0) != null, "列表始终保留")
        assertEquals(3, seg.spans.listRuns.size, "三个空项各一个零宽 run")
    }

    @Test
    fun `全空列表退格解除列表逃生舱`() {
        // 2026-12-08 拍板：列表内已无任何非空项时，空项退格=整表解除回正文（退出逃生舱），
        // 防「空项回车续空项 + 空项退格并上一项」把用户困在全空列表里。
        val doc = ComposerDoc(listOf(listOf("t", "- ")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "\n") // 续一个空项 → 两个空项
        assertEquals("\n", seg.spans.plain)
        assertTrue(doc.backspaceOutdentAt(seg, 1), "全空列表退格应命中解除")
        assertEquals("\n", seg.spans.plain, "文本不变，仅摘属性")
        assertTrue(seg.spans.listRuns.isEmpty(), "列表已解除")
        assertEquals(1, seg.spans.selExtent, "光标保持原位")
    }

    @Test
    fun `列表有内容时空项退格就地出列`() {
        // 2026-12-15 拍板（取代 2026-12-08 Keep 并入口径）：空项退格摘属性回正文——并入会
        // 把光标甩到上一项末尾，列表永远退不出去（用户实录）。凹槽仍在 → 剥离独立正文段。
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        doc.enterOnListLine(seg, TextValue("甲", 1, 1, -1, -1)) // 行 2 空项，零宽 run
        assertTrue(doc.backspaceOutdentAt(seg, 2), "空项行首退格应命中出列")
        assertEquals("甲", seg.spans.plain, "行 1 文本不变（\\n 随段界物化）")
        assertEquals(2, doc.segs.size, "出列空行剥离为独立正文段（凹槽外渲染）")
        val tail = doc.segs.filterIsInstance<NoteTextSeg>().last()
        assertTrue(tail !== seg && tail.spans.plain.isEmpty() && tail.spans.listRuns.isEmpty(), "尾段=无属性空正文行")
        assertEquals(0, tail.spans.selExtent, "光标落独立正文段行首")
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
    fun `列表行回车建空项后再按续空项`() {
        // 2026-12-08 拍板（对标 Google Keep）：空项回车续空项不退出、不拆段。
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.enterOnListLine(seg, TextValue("甲", 1, 1, -1, -1)) // 回车建空项
        assertEquals("甲\n", seg.spans.plain)
        assertEquals(2, seg.spans.selExtent, "选区推进到 \\n 之后")
        doc.enterOnListLine(seg, TextValue("甲\n", 2, 2, -1, -1)) // 空项回车 → 续空项
        assertEquals("甲\n\n", seg.spans.plain, "段内续空项不拆段")
        assertEquals(1, doc.segs.size, "空项续空项不触发拆段")
        assertEquals(3, seg.spans.selExtent, "选区推进到新空项行首")
        assertTrue(seg.spans.listRuns.any { it.start == 0 && it.kind == SpanListKind.BULLET }, "行 1 列表保留")
        assertEquals(3, seg.spans.listRuns.size, "原项 + 两个空项 run")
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
    fun `空项退格就地出列光标落本行首`() {
        // 2026-12-15 拍板（取代 2026-12-08 Keep 并入口径）：空项退格摘属性，凹槽仍在 →
        // 剥离为独立正文段（渲染 x=0 行首）；出列后第二次退格=空正文行并回上一行。
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        doc.enterOnListLine(seg, TextValue("甲", 1, 1, -1, -1)) // 行 2 空项，零宽 run
        assertEquals("甲\n", seg.spans.plain)
        assertTrue(doc.backspaceOutdentAt(seg, 2), "空项行首退格应命中出列")
        assertEquals("甲", seg.spans.plain, "行 1 文本不变（\\n 随段界物化）")
        assertEquals(2, doc.segs.size, "出列空行剥离为独立正文段（凹槽外渲染）")
        val tail = doc.segs.filterIsInstance<NoteTextSeg>().last()
        assertTrue(tail !== seg && tail.spans.plain.isEmpty(), "尾段=空正文行")
        assertTrue(tail.spans.listRuns.isEmpty(), "出列行无属性（真行首渲染）")
        assertEquals(0, tail.spans.selExtent, "光标落独立正文段行首")
    }

    @Test
    fun `IME退格删空项前导换行符路由就地出列`() {
        // 真机回归钉（2026-12-15 用户实录）：软键盘退格不走按键门——DEL 以「删空项前导
        // \n」的文本变更到达，意图判定 imeBackspaceOutdentCaret 命中后路由就地出列。
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        doc.enterOnListLine(seg, TextValue("甲", 1, 1, -1, -1)) // 行 2 空项，光标=2（行首）
        assertEquals(2, seg.spans.selExtent, "前置光标在空项行首")
        // Gboard DEL：文本删 \n，选区塌缩到合并点 1（⚠ 前置光标可能被 Gboard 光标同步
        // 事件重置——路由判定刻意不依赖它）
        val next = TextValue("甲", 1, 1, -1, -1)
        assertEquals(2, doc.imeBackspaceOutdentCaret(seg, "甲\n", next), "命中空项退格意图，落点=空项行首")
        assertTrue(doc.backspaceOutdentAt(seg, 2), "路由出列")
        assertEquals("甲", seg.spans.plain, "行 1 文本不变（\\n 随段界物化）")
        assertEquals(2, doc.segs.size, "出列空行剥离为独立正文段（凹槽外渲染）")
        val tail = doc.segs.filterIsInstance<NoteTextSeg>().last()
        assertTrue(tail.spans.plain.isEmpty() && tail.spans.listRuns.isEmpty(), "尾段=无属性空正文行")
        assertEquals(0, tail.spans.selExtent, "光标落独立正文段行首")
    }

    @Test
    fun `空正文行行首退格仍并入上一行`() {
        // 出列后的空正文行（无属性）：DEL 不命中空项退格意图，删 \n 走普通文本合并（既有路径）。
        val doc = ComposerDoc(listOf(listOf("t", "甲\n乙")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "甲\n") // 无列表行：光标 2，行 2 前无属性
        val next = TextValue("甲", 1, 1, -1, -1)
        assertEquals(null, doc.imeBackspaceOutdentCaret(seg, "甲\n", next), "无属性空行不命中空项退格意图")
        doc.applyTextEdit(seg, next)
        assertEquals("甲", seg.spans.plain, "无属性行的 \\n 删除保持普通合并")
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

    // ---- softNewline 缩进续行（lessons 2026-11-27 双空格残留 bug 的真实回归钉；
    //      旧钉「ComposerDocKindTest 续行缩进三例」核实从未落盘，此处补实） ----

    @Test
    fun `软换行列表行插两空格缩进且续行并入同一项`() {
        val doc = ComposerDoc(listOf(listOf("t", "- 甲")))
        val seg = lastText(doc)
        doc.softNewline(seg, TextValue("甲", 1, 1)) // 列表行行尾软换行
        assertEquals("甲\n  ", seg.spans.plain, "列表行软换行插 \\n+2 空格缩进（plain 零标记）")
        assertEquals(1, doc.segs.size, "软换行不拆段")
        // 续行吞并：缩进行并入同一 list run，序列化仍单项（双空格残留 bug 的反向钉）
        val s = seedTextTruth(serializeTextTruthSpans(seg.spans))
        assertEquals(1, s.listRuns.size, "续行并入同一项不新建 run")
        assertEquals(SpanListKind.BULLET, s.listRuns[0].kind)
    }

    @Test
    fun `软换行正文行只插换行无缩进`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        doc.softNewline(seg, TextValue("甲", 1, 1)) // 正文行软换行
        assertEquals("甲\n", seg.spans.plain, "正文行软换行不插缩进")
        assertEquals(1, doc.segs.size)
        assertTrue(seg.spans.listRuns.isEmpty(), "正文行软换行不产生列表属性")
    }

    // ---- 2026-12-16 评审防御回归钉（imeBackspace 歧义 / extendList 缩进 / materializeNewlines 越界） ----

    @Test
    fun `IME退格删非空项间换行不误路由出列`() {
        // 反向钉（2026-12-16 评审 #3）：被删 \n 的下一行行体非空 = 普通删换行合并，
        // 不得命中空项退格——防粘贴含 \n 文本后光标落列表项前行尾按 DEL 被误路由。
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "甲\n- 乙") // 行 2 有内容列表项（非零宽空项）
        // 光标落行 1 行尾（caret=1），DEL 删的是甲与- 乙之间的 \n
        val oldPlain = "甲\n- 乙"
        val next = TextValue("甲- 乙", 1, 1, -1, -1)
        assertEquals(null, doc.imeBackspaceOutdentCaret(seg, oldPlain, next), "下一行行体非空不命中空项退格")
    }

    @Test
    fun `四空格缩进续行并入同一有序项`() {
        // 2026-12-16 评审 #6a：markdown 嵌套续行 4 空格合法——seedTextTruth 已正确吞入
        // （首 run 延伸过续行），extendListContinuations 的 2 空格硬编码是冗余路径的
        // 防御不一致（行为已由 seed 层保证正确）；本钉守住「续行不断 run」语义。
        val s = seedTextTruth("1. 甲\n    续\n2. 乙\n")
        assertEquals(2, s.listRuns.size, "4 空格续行并入同一项不新建 run")
        assertEquals(7, s.listRuns[0].end, "首 run 延伸过 4 空格续行（不断组）")
        assertEquals(8, s.listRuns[1].start, "次项独立成 run")
        val ordinals = quickNoteOrderedOrdinals(s.listRuns)
        assertEquals(1, ordinals[s.listRuns[0].start], "首项序号 1")
        assertEquals(2, ordinals[s.listRuns[1].start], "次项序号 2（续行不断组）")
    }

    @Test
    fun `多行粘贴段首连续换行不级联错位`() {
        // 2026-12-16 评审 #5：materializeNewlines 越界拆点须推进 base，否则后续拆点
        // local 基于旧 base 级联错位（连续 \n 粘贴的潜伏缺口）。
        val doc = ComposerDoc(listOf(listOf("t", "乙")))
        val seg = lastText(doc)
        doc.activeSegId = seg.id
        type(doc, seg, "\n甲\n乙") // 段首粘贴前导 \n 的多行文本
        assertEquals(3, doc.segs.size, "两个 \\n 各拆一段：空段/甲/乙")
        assertEquals("", (doc.segs[0] as NoteTextSeg).spans.plain, "首段=空行保留")
        assertEquals("甲", (doc.segs[1] as NoteTextSeg).spans.plain)
        assertEquals("乙", (doc.segs[2] as NoteTextSeg).spans.plain)
    }
}
