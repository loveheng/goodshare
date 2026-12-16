package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 行属性版行级动作（对拍锚 = Dart test/quick_note_text_actions_test.dart，语义按
 *  行属性真相重述：plain 零标记，回车只插 \n + 属性接续；序号实时推算）。 */
class TextActionsTest {

    // ---- enterWithAttrs（回车·行属性续项） ----

    @Test
    fun `普通列表项行尾回车续空项`() {
        val s = seedTextTruth("- 甲\n- 乙")
        enterWithAttrs(s, s.plain.length) // 末行行尾
        assertEquals("- 甲\n- 乙\n- ", serializeTextTruthSpans(s))
    }

    @Test
    fun `待办项回车新项未勾`() {
        val s = seedTextTruth("- [x] 甲")
        enterWithAttrs(s, s.plain.length)
        assertEquals("- [x] 甲\n- [ ] ", serializeTextTruthSpans(s))
        assertTrue(s.listRuns.last().let { it.kind == SpanListKind.TODO && !it.done })
    }

    @Test
    fun `有序项回车序号实时推算`() {
        // 行属性真相：字面序号不复存在，序号由连续组实时推算（3. 甲 = 组内第 1 项）
        val s = seedTextTruth("3. 甲")
        enterWithAttrs(s, s.plain.length)
        assertEquals("1. 甲\n2. ", serializeTextTruthSpans(s))
    }

    @Test
    fun `空列表项回车续空项_Keep口径`() {
        // 2026-12-08 拍板（对标 Google Keep）：空项回车续空项不退出；退出唯一路径=行首退格。
        val s = seedTextTruth("- \n- 乙")
        enterWithAttrs(s, 0) // 空项行体空 → 原空项保留 + 新行续同 kind 空项
        assertEquals("- \n- \n- 乙", serializeTextTruthSpans(s))
        assertTrue(s.listRuns.any { it.start == 0 && it.end == 0 }, "行 1 空项保留")
        assertTrue(s.listRuns.any { it.start == 1 && it.end == 1 }, "行 2 新空项")
        assertTrue(s.listRuns.any { it.start == 2 && it.kind == SpanListKind.BULLET }, "行 3 列表保留")
    }

    @Test
    fun `续空项后回车再续空项_Keep口径`() {
        // 2026-12-08 拍板（对标 Google Keep）：连续回车连续建空项，不再退出。
        // 旧契约（再按即退）被 Keep 口径取代；退出路径=行首退格出列（backspaceOutdentAt）。
        val s = seedTextTruth("- 甲")
        enterWithAttrs(s, s.plain.length) // 建空项
        assertTrue(s.listRuns.any { it.start == s.plain.length && it.kind == SpanListKind.BULLET }, "空项零宽 run 已建")
        enterWithAttrs(s, s.plain.length) // 空项回车 → 续空项
        assertEquals("甲\n\n", s.plain)
        assertTrue(s.listRuns.any { it.start == 0 && it.kind == SpanListKind.BULLET }, "行 1 列表保留")
        assertTrue(s.listRuns.any { it.start == 2 && it.end == 2 }, "旧行空项保留")
        assertTrue(s.listRuns.any { it.start == 3 && it.end == 3 }, "新行空项已续")
        assertEquals("- 甲\n- \n- ", serializeTextTruthSpans(s))
    }

    @Test
    fun `行首回车属性随内容行下移`() {
        val s = seedTextTruth("- 甲")
        enterWithAttrs(s, 0) // 行首回车：新空行在上、列表属性随内容下移
        assertEquals("\n甲", s.plain)
        assertTrue(s.listRuns.any { it.start == 1 && it.kind == SpanListKind.BULLET }, "属性随内容行下移")
    }

    @Test
    fun `正文行回车只插换行`() {
        val s = seedTextTruth("甲乙")
        enterWithAttrs(s, 1)
        assertEquals("甲\n乙", s.plain)
        assertTrue(s.listRuns.isEmpty())
    }

    @Test
    fun `列表项中部回车拆项双行均列表`() {
        val s = seedTextTruth("- 甲乙")
        enterWithAttrs(s, 1) // "甲" 后拆项（plain 零标记："甲乙" 中点在 index 1）
        assertEquals("- 甲\n- 乙", serializeTextTruthSpans(s))
    }

    // ---- backspaceOutdentAttrs（行首退格出列） ----

    @Test
    fun `行首退格摘属性回正文`() {
        val s = seedTextTruth("- 甲")
        assertTrue(backspaceOutdentAttrs(s, 0))
        assertEquals("甲", s.plain)
        assertTrue(s.listRuns.isEmpty())
    }

    @Test
    fun `非属性行行首退格不处理`() {
        val s = seedTextTruth("甲")
        assertTrue(!backspaceOutdentAttrs(s, 0))
    }

    // ---- toggleTodoAt（勾选翻转） ----

    @Test
    fun `勾选翻转属性到位`() {
        val s = seedTextTruth("- [ ] 甲")
        assertTrue(toggleTodoAt(s, 0))
        assertEquals("- [x] 甲", serializeTextTruthSpans(s))
    }
}
