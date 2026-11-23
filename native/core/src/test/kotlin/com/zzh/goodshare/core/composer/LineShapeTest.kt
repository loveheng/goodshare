package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 单行解析原语 + 显隐判据（对拍锚 = quick_note_line_shape_test / quick_note_reveal_test
 *  逐条镜像）。 */
class LineShapeRevealTest {

    // ---- parseLine 标题 ----

    @Test
    fun `标题一至六级识别`() {
        for ((line, level) in listOf("# 甲" to 1, "## 甲" to 2, "###### 甲" to 6)) {
            val s = parseLine(line)
            assertTrue(s.isHeading, line)
            assertEquals(level, s.level)
        }
    }

    @Test
    fun `无空格井号不是标题`() {
        val s = parseLine("#甲")
        assertFalse(s.isHeading)
        assertTrue(s.isPlain)
    }

    @Test
    fun `非行首井号不是标题`() {
        assertTrue(parseLine("甲 #乙").isPlain)
    }

    // ---- parseLine 列表 ----

    @Test
    fun `星号短横均识别为bullet`() {
        for (mk in listOf("- 甲", "* 甲")) {
            val s = parseLine(mk)
            assertTrue(s.isList, mk)
            assertEquals(SpanListKind.BULLET, s.listKind)
            assertEquals(2, s.markerEnd)
        }
    }

    @Test
    fun `加号不是bullet`() {
        assertFalse(parseLine("+ 甲").isList, "codec listRe 只认 [-*]")
    }

    @Test
    fun `空列表项marker吞尾随空白`() {
        val s = parseLine("- ")
        assertTrue(s.isList)
        assertEquals(2, s.markerEnd)
    }

    @Test
    fun `点与右括号均识别为有序`() {
        for (mk in listOf("12. 甲", "3) 甲")) {
            val s = parseLine(mk)
            assertTrue(s.isList, mk)
            assertEquals(SpanListKind.ORDERED, s.listKind)
        }
    }

    @Test
    fun `数字后无点括号不是有序`() {
        assertFalse(parseLine("12 甲").isList)
    }

    // ---- parseLine 待办 ----

    @Test
    fun `勾选框三态`() {
        assertEquals(SpanListKind.TODO, parseLine("- [ ] 甲").listKind)
        assertFalse(parseLine("- [ ] 甲").done)
        assertTrue(parseLine("- [x] 甲").done)
        assertTrue(parseLine("- [X] 甲").done)
    }

    @Test
    fun `裸勾选框识别为todo`() {
        val s = parseLine("[ ] 甲")
        assertTrue(s.isList)
        assertEquals(SpanListKind.TODO, s.listKind)
        assertFalse(s.done)
    }

    @Test
    fun `混合写法勾选框优先`() {
        assertEquals(SpanListKind.TODO, parseLine("1. [ ] 甲").listKind)
    }

    // ---- parseLine 非标记行与互斥 ----

    @Test
    fun `普通行空行缩进行分隔线均为plain`() {
        for (line in listOf("甲乙丙", "", "  甲", "---")) {
            val s = parseLine(line)
            assertTrue(s.isPlain, line)
            assertEquals(0, s.markerEnd)
        }
    }

    @Test
    fun `引用与围栏识别`() {
        val q = parseLine("> 甲")
        assertTrue(q.isQuote)
        assertEquals(2, q.markerEnd)
        val f = parseLine("```dart")
        assertTrue(f.isFence)
        assertEquals(7, f.markerEnd)
        assertTrue(parseLine("```").isFence)
        assertTrue(parseLine("***").isPlain, "分隔线是块级语法，行内不认")
    }

    @Test
    fun `标题与列表互斥标题优先`() {
        val s = parseLine("# - 甲")
        assertTrue(s.isHeading)
        assertEquals(1, s.level)
    }

    @Test
    fun `纯函数性同输入两次一致`() {
        val line = "- [x] 甲"
        val a = parseLine(line)
        val b = parseLine(line)
        assertEquals(a.kind, b.kind)
        assertEquals(a.markerEnd, b.markerEnd)
        assertEquals(a.done, b.done)
    }

    @Test
    fun `markerEnd与listMarkerOf一致`() {
        for (line in listOf("- 甲", "* [x] 乙", "2) 丙", "[ ] 丁", "- ")) {
            assertEquals(parseLine(line).markerEnd, listMarkerOf(line)!!.end, line)
        }
    }
}
