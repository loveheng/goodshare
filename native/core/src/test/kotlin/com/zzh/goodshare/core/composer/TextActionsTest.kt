package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 行级动作纯函数（对拍锚 = Dart test/quick_note_text_actions_test.dart 逐条镜像）。 */
class TextActionsTest {

    // ---- enterWithMarker（回车续标记） ----

    @Test
    fun `普通列表项行尾回车新行同类型标记`() {
        val r = enterWithMarker("- 甲\n- 乙", 7)!!
        assertEquals("- 甲\n- 乙\n- ", r.text)
        assertEquals(r.text.length, r.caret)
    }

    @Test
    fun `待办项回车新项未勾`() {
        assertEquals("- [x] 甲\n- [ ] ", enterWithMarker("- [x] 甲", 7)!!.text)
    }

    @Test
    fun `有序项回车字面序号加一`() {
        assertEquals("3. 甲\n4. ", enterWithMarker("3. 甲", 4)!!.text)
    }

    @Test
    fun `空列表项回车退出列表`() {
        val r = enterWithMarker("- \n- 乙", 2)!!
        assertEquals("\n\n- 乙", r.text)
        assertEquals(0, r.caret)
    }

    @Test
    fun `标记区内回车只插换行`() {
        assertEquals("-\n 甲", enterWithMarker("- 甲", 1)!!.text)
    }

    @Test
    fun `标题行回车新行回正文`() {
        assertEquals("# 甲\n", enterWithMarker("# 甲", 3)!!.text)
    }

    @Test
    fun `纯文本行回车只插换行`() {
        assertEquals("甲乙\n", enterWithMarker("甲乙", 2)!!.text)
    }

    // ---- backspaceOutdent（行首退格出列） ----

    @Test
    fun `列表行行首退格删标记出列`() {
        val r = backspaceOutdent("甲\n- 乙", 2)!!
        assertEquals("甲\n乙", r.text)
        assertEquals(2, r.caret)
    }

    @Test
    fun `标题行行首退格删档位`() {
        assertEquals("x\n甲", backspaceOutdent("x\n# 甲", 2)!!.text)
    }

    @Test
    fun `非行首退格返回null`() {
        assertNull(backspaceOutdent("- 甲", 3))
    }

    @Test
    fun `纯文本行行首退格返回null`() {
        assertNull(backspaceOutdent("甲\n乙", 2))
    }

    @Test
    fun `文本首行行首退格删标记`() {
        val r = backspaceOutdent("- 甲", 0)!!
        assertEquals("甲", r.text)
        assertEquals(0, r.caret)
    }

    @Test
    fun `caret0纯文本首行返回null`() {
        assertNull(backspaceOutdent("甲\n- 乙", 0))
    }

    // ---- toggleTodo（勾选翻转） ----

    @Test
    fun `未勾翻转已勾`() {
        assertEquals("- [x] 甲", toggleTodo("- [ ] 甲", 0)!!.text)
    }

    @Test
    fun `已勾大小写均翻转未勾`() {
        assertEquals("- [ ] 甲", toggleTodo("- [x] 甲", 0)!!.text)
        assertEquals("- [ ] 甲", toggleTodo("- [X] 甲", 0)!!.text)
    }

    @Test
    fun `裸勾选框行翻转`() {
        assertEquals("[x] 甲", toggleTodo("[ ] 甲", 0)!!.text)
    }

    @Test
    fun `非待办行返回null`() {
        assertNull(toggleTodo("- 甲", 0))
        assertNull(toggleTodo("# 甲", 0))
    }

    // ---- normalizeOrderedNumbers 细节 ----

    @Test
    fun `断组归零`() {
        assertEquals("1. 甲\n\n1. 乙", normalizeOrderedNumbers("3. 甲\n\n4. 乙"))
    }

    @Test
    fun `缩进续行不断组`() {
        assertEquals("1. 甲\n  续\n2. 乙", normalizeOrderedNumbers("1. 甲\n  续\n2. 乙"))
    }

    @Test
    fun `右括号分隔统一为点`() {
        assertEquals("1. 甲", normalizeOrderedNumbers("1) 甲"))
    }

    // ---- renumberOrderedGroup（B 专项·编辑期空洞序号） ----

    private fun outdentThenRenumber(text: String, caret: Int): Pair<String, Int> {
        val r = backspaceOutdent(text, caret)!!
        return renumberOrderedGroup(r.text, r.caret)
    }

    @Test
    fun `删中间项组内后续重编号`() {
        val (t, _) = outdentThenRenumber("1. 甲\n2. 乙\n3. 丙", 5)
        assertEquals("1. 甲\n乙\n1. 丙", t)
    }

    @Test
    fun `删首项后续整组重编号`() {
        val (t, _) = outdentThenRenumber("1. 甲\n2. 乙\n3. 丙", 0)
        assertEquals("甲\n1. 乙\n2. 丙", t)
    }

    @Test
    fun `删末项前组不误改`() {
        val (t, c) = outdentThenRenumber("1. 甲\n2. 乙\n3. 丙", 10)
        assertEquals("1. 甲\n2. 乙\n丙", t)
        assertEquals(10, c)
    }

    @Test
    fun `顺序列表删除重编号恒等光标不漂`() {
        val (t, c) = outdentThenRenumber("1. 甲\n2. 乙", 5)
        assertEquals("1. 甲\n乙", t)
        assertEquals(5, c)
    }

    @Test
    fun `bullet出列不触发重编号`() {
        val (t, _) = outdentThenRenumber("- 甲\n- 乙", 0)
        assertEquals("甲\n- 乙", t)
    }

    @Test
    fun `跨位边界删项后新组重编`() {
        val before = "8. 甲\n9. 乙\n10. 丙\n11. 丁"
        val (t, c) = outdentThenRenumber(before, 5)
        assertEquals("8. 甲\n乙\n1. 丙\n2. 丁", t)
        assertEquals(5, c)
    }

    @Test
    fun `嵌套组隔离仅同缩进重编号`() {
        val (t, _) = outdentThenRenumber("1. 甲\n  2. 乙\n  3. 丙", 5)
        assertEquals("1. 甲\n乙\n  1. 丙", t)
    }

    @Test
    fun `直接重编号相邻空洞愈合`() {
        val (t, _) = renumberOrderedGroup("1. 甲\n3. 丙", 0)
        assertEquals("1. 甲\n2. 丙", t)
    }
}
