package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 显隐判据（quick_note_reveal_test 逐条镜像）。 */
class RevealTest {

    private val text = "- 甲\n- 乙\n- 丙\n"

    @Test
    fun `行尾打字全程不显`() {
        for (caret in listOf(3, 7, 11)) {
            assertFalse(revealAt(text, caret, frozen = false, heldValue = false), "caret=$caret 行尾")
        }
    }

    @Test
    fun `行首标记区显`() {
        for (caret in listOf(0, 1, 2, 4, 5, 6, 8, 9, 10)) {
            assertTrue(revealAt(text, caret, frozen = false, heldValue = false), "caret=$caret")
        }
    }

    @Test
    fun `回删并入上一行正文末不显`() {
        assertFalse(revealAt("- 甲\n- 丙\n", 3, frozen = false, heldValue = false))
    }

    @Test
    fun `退到上一行标记区显`() {
        assertTrue(revealAt("- 甲\n- 丙\n", 1, frozen = false, heldValue = false))
    }

    @Test
    fun `空列表项行光标进入显`() {
        assertTrue(revealAt("- \n- 丙\n", 2, frozen = false, heldValue = false))
    }

    @Test
    fun `冻结期沿用进入前状态`() {
        assertFalse(revealAt(text, 1, frozen = true, heldValue = false))
        assertTrue(revealAt(text, 1, frozen = true, heldValue = true))
    }

    @Test
    fun `拖选冻结抬手结算`() {
        val latch = RevealLatch()
        latch.freeze()
        assertTrue(latch.frozen)
        assertFalse(latch.settle(revealAt(text, 3, frozen = false, heldValue = latch.heldValue)))
        assertFalse(latch.frozen)
        latch.freeze()
        assertTrue(latch.settle(revealAt(text, 4, frozen = false, heldValue = latch.heldValue)))
    }

    @Test
    fun `settle幂等无残留`() {
        val latch = RevealLatch().also { it.settle(true) }
        assertTrue(latch.heldValue)
        assertFalse(latch.settle(false))
        assertFalse(latch.heldValue)
    }

    @Test
    fun `同一文本光标两次求值一致`() {
        val t = "- 甲\n"
        assertEquals(
            revealAt(t, 0, frozen = false, heldValue = false),
            revealAt(t, 0, frozen = false, heldValue = false),
        )
    }

    @Test
    fun `判据消费单次解析markerEnd`() {
        val line = "- [x] 甲"
        val shape = parseLine(line)
        assertEquals(SpanListKind.TODO, shape.listKind)
        assertTrue(revealAt(line, shape.markerEnd, frozen = false, heldValue = false))
        assertFalse(revealAt(line, line.length, frozen = false, heldValue = false))
    }
}
