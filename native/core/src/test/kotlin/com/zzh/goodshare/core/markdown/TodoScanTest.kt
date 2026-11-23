package com.zzh.goodshare.core.markdown

import com.zzh.goodshare.core.model.TodoMark
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** scanTodoTexts 写侧递归扫描向量（T4.9 待办勾选写路径配套；对拍锚 = e4-detail.md §8）。
 *
 *  口径：Quote 块**递归**（与渲染侧 Quote 不递归的不对称属实然契约，禁统一）；
 *  todo 项文本 = lines.map(inlineToPlain).join("\n")（不 trim，hashOf 内部 trim）；
 *  非待办列表项不收；同文多行不去重（调用方 GC 重算时 LinkedHashSet 保序去重）。 */
class TodoScanTest {

    @Test
    fun `顶层待办清单全量收集`() {
        val texts = RichTextNative.scanTodoTexts("- [ ] 买牛奶\n- [x] 已跑步\n\n正文段落")
        assertEquals(listOf("买牛奶", "已跑步"), texts)
    }

    @Test
    fun `多行待办续行并入同一条`() {
        val texts = RichTextNative.scanTodoTexts("- [ ] 首行内容\n  续行第二行")
        assertEquals(listOf("首行内容\n续行第二行"), texts)
    }

    @Test
    fun `引用块内待办写侧照扫（与渲染侧只读不对称属实然）`() {
        val texts = RichTextNative.scanTodoTexts("> - [ ] 引用内待办\n\n- [ ] 顶层待办")
        assertEquals(listOf("引用内待办", "顶层待办"), texts)
    }

    @Test
    fun `非待办列表不收`() {
        val texts = RichTextNative.scanTodoTexts("- 普通列表项\n1. 有序列表项\n\n- [ ] 真待办")
        assertEquals(listOf("真待办"), texts)
    }

    @Test
    fun `行内标记剥离为纯文本`() {
        val texts = RichTextNative.scanTodoTexts("- [ ] **加粗**与 `代码` 混排")
        assertEquals(listOf("加粗与 代码 混排"), texts)
    }

    @Test
    fun `无待办正文返回空表`() {
        assertTrue(RichTextNative.scanTodoTexts("纯段落正文\n\n# 标题").isEmpty())
        assertTrue(RichTextNative.scanTodoTexts("").isEmpty())
    }

    @Test
    fun `hash 关联键稳定且八位十六进制`() {
        val texts = RichTextNative.scanTodoTexts("- [ ] 买牛奶")
        val h = TodoMark.hashOf(texts[0])
        assertEquals(8, h.length)
        assertTrue(h.matches(Regex("[0-9a-f]{8}")))
        // 同文本同 hash（按内容寻址不掺行号）
        assertEquals(h, TodoMark.hashOf("买牛奶"))
    }
}
