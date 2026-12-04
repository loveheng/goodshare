package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 档位/类型直设（composer_doc_set_line_kind_test 引擎级镜像；行属性真相版）。
 *  plain 零标记：行身份断言全部落在 levelRuns/listRuns 上。 */
class ComposerDocKindTest {

    private fun lastText(doc: ComposerDoc): NoteTextSeg = doc.segs.filterIsInstance<NoteTextSeg>().last()

    @Test
    fun `正文直设H1单步撤销可还原`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        doc.setLineKind(seg, LineKindTarget.H1)
        assertEquals("甲", seg.spans.plain, "plain 零标记：标题不写前缀")
        assertTrue(seg.spans.levelRuns.any { it.level == 1 && it.start == 0 && it.end == 1 })
        doc.undo()
        val restored = lastText(doc)
        assertEquals("甲", restored.spans.plain, "撤销恒重建段序列，断言重读当前段")
        assertTrue(restored.spans.levelRuns.isEmpty(), "撤销回正文档位")
    }

    @Test
    fun `已为目标类型不记撤销步`() {
        val doc = ComposerDoc(listOf(listOf("t", "# 甲")))
        val seg = lastText(doc)
        doc.setLineKind(seg, LineKindTarget.H1) // 已是 H1 → 无变化
        assertFalse(doc.canUndo, "已是目标不搅动 undo")
    }

    @Test
    fun `正文直设待办建未勾属性`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        val seg = lastText(doc)
        doc.setLineKind(seg, LineKindTarget.TODO)
        assertEquals("甲", seg.spans.plain, "plain 零标记：待办不写字面前缀")
        assertTrue(seg.spans.listRuns.any {
            it.kind == SpanListKind.TODO && !it.done && it.start == 0 && it.end == 1
        })
    }

    @Test
    fun `选区套格式runs切换`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲乙")))
        val seg = lastText(doc)
        seg.spans.selBase = 0
        seg.spans.selExtent = 2
        doc.applyMarkToSelection(seg, InlineMark.BOLD)
        assertEquals(1, seg.spans.runs.size)
        assertEquals(InlineMark.BOLD, seg.spans.runs[0].mark)
        // 再套同 mark = 摘除
        doc.applyMarkToSelection(seg, InlineMark.BOLD)
        assertEquals(0, seg.spans.runs.size)
    }

    @Test
    fun `引用行属性驱动序列化`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲行")))
        val seg = lastText(doc)
        doc.setLineKind(seg, LineKindTarget.QUOTE)
        assertEquals("甲行", seg.spans.plain, "引用不写字面前缀")
        assertTrue(seg.spans.listRuns.any { it.kind == SpanListKind.QUOTE })
        // 对外契约：序列化再生 `> ` 前缀
        assertEquals("> 甲行", serializeTextTruthSpans(seg.spans))
    }
}
