package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** planTextEdit 判据矩阵 + 删除门禁（quick_note_text_actions_test 镜像后半）。 */
class TextEditPlanTest {

    private fun isListLineAt(old: String): (Int) -> Boolean = { at ->
        val s = seedTextTruth(old)
        val line = quickNoteLineRangeAt(s, at)
        line != null && quickNoteListRunAt(s, line.first) != null
    }

    private fun kindOf(old: String, neu: String, composing: Boolean = false): TextEditKind =
        planTextEdit(old, neu, composing, isListLineAt(old)).kind

    @Test
    fun `普通输入与删除走inline`() {
        assertEquals(TextEditKind.INLINE, kindOf("甲", "甲乙"), "普通输入")
        assertEquals(TextEditKind.INLINE, kindOf("甲", "甲"), "无变更")
        assertEquals(TextEditKind.INLINE, kindOf("甲乙", "甲"), "删除")
    }

    @Test
    fun `非列表回车与多行粘贴走拆段`() {
        assertEquals(TextEditKind.SPLIT_LINES, kindOf("甲", "甲\n"), "非列表行回车→拆段物化")
        assertEquals(TextEditKind.SPLIT_LINES, kindOf("甲", "甲\n乙\n丙"), "多行粘贴")
        assertEquals(TextEditKind.SPLIT_LINES, kindOf("- 甲", "- 甲\n乙"), "插入不止单个换行")
    }

    @Test
    fun `列表行回车走listEnter`() {
        assertEquals(TextEditKind.LIST_ENTER, kindOf("- 甲", "- 甲\n"), "列表行回车→就地起新项")
    }

    @Test
    fun `组合期不打断IME`() {
        assertEquals(TextEditKind.SPLIT_LINES, kindOf("- 甲", "- 甲\n", composing = true))
    }

    @Test
    fun `有序待办行同样走列表回车`() {
        for (md in listOf("1. 甲", "- [ ] 甲", "- [x] 甲")) {
            assertEquals(TextEditKind.LIST_ENTER, kindOf(md, "$md\n"), md)
        }
    }

    @Test
    fun `续行不是列表首行走拆段`() {
        val old = "- 甲\n  续"
        assertEquals(TextEditKind.SPLIT_LINES, kindOf(old, "$old\n"))
    }

    @Test
    fun `plan携带变更窗起点与插入文本`() {
        val plan = planTextEdit("甲", "甲\n乙", false) { _ -> false }
        assertEquals(1, plan.start)
        assertEquals("\n乙", plan.inserted)
    }

    @Test
    fun `删除门禁跨行或marker触发`() {
        assertTrue(detectStructuralDeletion("1. 甲\n2. 乙", "1. 甲"), "跨行删")
        assertTrue(detectStructuralDeletion("1. 甲\n2. 乙", "\n2. 乙"), "删行首 marker")
        assertFalse(detectStructuralDeletion("甲乙丙", "甲丙"), "纯中段删字 O(1) 放行")
        assertFalse(detectStructuralDeletion("1. 甲", "1. 乙"), "等长替换不视为删除")
        assertFalse(detectStructuralDeletion("甲", "甲乙"), "插入")
    }
}
