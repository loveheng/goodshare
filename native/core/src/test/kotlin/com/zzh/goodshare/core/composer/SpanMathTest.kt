package com.zzh.goodshare.core.composer

import com.zzh.goodshare.core.markdown.InlineNode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** span 纯函数数学（对拍锚 = rich_text.dart spanChangeRange/adjustRuns/toggleInlineMarkRuns
 *  语义镜像；adjustRuns 修实现对齐钉样 = 源崩溃窗/窄带欠裁剪两处，见函数 KDoc）。 */
class SpanMathTest {

    @Test
    fun `spanChangeRange 夹变更窗`() {
        assertEquals(2 to 2, spanChangeRange("abc", "abxc")) // 纯插入窗 [2,2)
        assertEquals(1 to 2, spanChangeRange("x0", "x1"))    // 替换窗 [1,2)
        assertEquals(2 to 3, spanChangeRange("abc", "ab"))   // 删除窗 [2,3)
    }

    @Test
    fun `纯插入 run 内延展`() {
        val out = adjustRuns(listOf(InlineRun(0, 3, InlineMark.BOLD)), 1, 1, 1)
        assertEquals(listOf(InlineRun(0, 4, InlineMark.BOLD)), out)
    }

    @Test
    fun `插入点run末尾边界不延续`() {
        val out = adjustRuns(listOf(InlineRun(0, 3, InlineMark.BOLD)), 3, 3, 1)
        assertEquals(listOf(InlineRun(0, 3, InlineMark.BOLD)), out)
    }

    @Test
    fun `插入点run起点整体位移`() {
        val out = adjustRuns(listOf(InlineRun(3, 6, InlineMark.BOLD)), 3, 3, 2)
        assertEquals(listOf(InlineRun(5, 8, InlineMark.BOLD)), out)
    }

    @Test
    fun `删除窗横跨run涵盖插入段`() {
        val out = adjustRuns(listOf(InlineRun(0, 5, InlineMark.BOLD)), 2, 4, 0)
        assertEquals(listOf(InlineRun(0, 3, InlineMark.BOLD)), out)
    }

    @Test
    fun `修实现对齐·严格包含于窗的run删空不崩`() {
        // 源实然：clamp(0, start-s) 下界>上界 → ArgumentError（dart run 实证）；
        // 镜像按源注释声明语义收口：窗内整段删空。
        val out = adjustRuns(listOf(InlineRun(5, 8, InlineMark.BOLD)), 2, 10, 0)
        assertTrue(out.isEmpty())
    }

    @Test
    fun `修实现对齐·尾部在窗内裁到窗起点`() {
        // 源实然窄带欠裁剪：[0,3) 窗 [2,5) → [0,1)；镜像按声明语义 → [0,2)。
        val out = adjustRuns(listOf(InlineRun(0, 3, InlineMark.BOLD)), 2, 5, 0)
        assertEquals(listOf(InlineRun(0, 2, InlineMark.BOLD)), out)
    }

    @Test
    fun `url载荷随run位移保全`() {
        val out = adjustRuns(listOf(InlineRun(2, 5, InlineMark.LINK, "http://a")), 0, 1, 0)
        assertEquals(listOf(InlineRun(1, 4, InlineMark.LINK, "http://a")), out)
    }

    @Test
    fun `toggle 开档`() {
        assertEquals(listOf(InlineRun(1, 3, InlineMark.BOLD)), toggleInlineMarkRuns(emptyList(), InlineMark.BOLD, 1, 3))
    }

    @Test
    fun `toggle 已整段覆盖则摘除`() {
        val out = toggleInlineMarkRuns(listOf(InlineRun(0, 4, InlineMark.BOLD)), InlineMark.BOLD, 1, 3)
        assertEquals(listOf(InlineRun(0, 1, InlineMark.BOLD)), out)
    }

    @Test
    fun `toggle 部分覆盖补满整段`() {
        val out = toggleInlineMarkRuns(listOf(InlineRun(1, 2, InlineMark.BOLD)), InlineMark.BOLD, 1, 3)
        assertEquals(listOf(InlineRun(1, 3, InlineMark.BOLD)), out)
    }

    @Test
    fun `toggle 选区塌缩原样返回`() {
        val runs = listOf(InlineRun(0, 2, InlineMark.ITALIC))
        assertEquals(runs, toggleInlineMarkRuns(runs, InlineMark.BOLD, 2, 2))
    }

    @Test
    fun `inlineNodesOf 嵌套与link载荷`() {
        val nodes = inlineNodesOf("abc", listOf(InlineRun(0, 3, InlineMark.BOLD)))
        assertTrue(nodes.single() is InlineNode.InlineStrong)
        val link = inlineNodesOf("abc", listOf(InlineRun(0, 3, InlineMark.LINK, "http://u")))
        val l = link.single() as InlineNode.InlineLink
        assertEquals("abc", l.label)
        assertEquals("http://u", l.url)
        assertTrue(!l.autolink)
    }

    @Test
    fun `inlineNodesOf 相邻同集合合并`() {
        val nodes = inlineNodesOf("abcd", listOf(InlineRun(0, 2, InlineMark.BOLD), InlineRun(2, 4, InlineMark.BOLD)))
        assertEquals(1, nodes.size)
        assertTrue(nodes.single() is InlineNode.InlineStrong)
    }
}
