package com.zzh.goodshare.core.ai

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Inline Diff 纯函数单测（test/ai_diff_test.dart 8 例镜像，T4.16 归属改判件；
 *  SSOT=behavior/e4-ai-diff.md，ai-writeback-revert §7）。 */
class AiDiffTest {

    // ───────── computeAiDiff 基础 ─────────

    @Test
    fun `两侧完全一致 无差异 概览明说一致`() {
        val r = computeAiDiff(before = "a\nb\nc", after = "a\nb\nc")
        assertFalse(r.hasDiff)
        assertEquals(-1, r.firstDiff)
        assertEquals("与你的版本一致", r.summary)
        assertEquals(0, r.added)
        assertEquals(0, r.deleted)
    }

    @Test
    fun `纯新增一行 只有 insert 行 统计只记新增`() {
        val r = computeAiDiff(before = "a\nb", after = "a\nb\nc")
        assertTrue(r.hasDiff)
        assertEquals(2, r.firstDiff)
        assertEquals(DiffKind.INSERT, r.lines[2].kind)
        assertEquals("c", r.lines[2].spans.single().text)
        assertEquals(1, r.added)
        assertEquals(0, r.deleted)
    }

    @Test
    fun `纯删除一行 只有 delete 行 统计只记删除`() {
        val r = computeAiDiff(before = "a\nb\nc", after = "a\nc")
        assertEquals(DiffKind.DELETE, r.lines[1].kind)
        assertEquals(1, r.deleted)
        assertEquals(0, r.added)
        assertEquals("新增 0 字 · 删除 1 字", r.summary)
    }

    @Test
    fun `改一行等于成对的一删一增 行内只标真正动过的部分`() {
        val r = computeAiDiff(before = "hello", after = "hello world")
        val del = r.lines.filter { it.kind == DiffKind.DELETE }.single()
        val ins = r.lines.filter { it.kind == DiffKind.INSERT }.single()
        // 两侧都保留未改动的 "hello"，只把新增片段标成 insert
        assertTrue(del.spans.any { it.kind == DiffKind.EQUAL })
        assertEquals(
            true,
            ins.spans.filter { it.kind == DiffKind.INSERT }.joinToString("") { it.text }
                .contains("world"),
        )
        assertTrue(r.added > 0)
    }

    // ───────── 中文与词元切分 ─────────

    @Test
    fun `中文按字切分 改一个字只标那一个字`() {
        val r = computeAiDiff(before = "你好世界", after = "你们好世界")
        val ins = r.lines.filter { it.kind == DiffKind.INSERT }.single()
        val changed = ins.spans
            .filter { it.kind == DiffKind.INSERT }
            .joinToString("") { it.text }
        assertEquals("们", changed)
    }

    @Test
    fun `多行中文 差异行下标可定位`() {
        val r = computeAiDiff(before = "第一段\n第二段\n第三段", after = "第一段\n第二段改了\n第三段")
        assertEquals(1, r.firstDiff)
        assertEquals(DiffKind.DELETE, r.lines[1].kind)
    }

    // ───────── 性能防线 ─────────

    @Test
    fun `超阈值退化为粗粒度 diff 不卡死仍给出结果`() {
        // 600×600 = 360000 > AI_LCS_CELL_CAP(250000) → 走公共前后缀裁剪路径
        val before = (0 until 600).joinToString("\n") { "line $it" }
        val after = (0 until 600).joinToString("\n") { if (it == 300) "changed" else "line $it" }
        val r = computeAiDiff(before = before, after = after)
        assertTrue(r.hasDiff)
        assertEquals(300, r.firstDiff)
    }

    @Test
    fun `空文本不炸`() {
        val r = computeAiDiff(before = "", after = "x")
        assertTrue(r.hasDiff)
    }
}
