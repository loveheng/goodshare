package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 镜像回写标记契约（2026-12-31 镜像层收敛）：引擎主动改写段必须置位 writeBackSegIds，
 *  供宿主镜像层按标记回写（不再按文本/选区差异猜测）。 */
class ComposerDocWriteBackTest {

    @Test
    fun `EditOutcome merge 并集 writeBackSegIds`() {
        val merged = EditOutcome(writeBackSegIds = setOf("a")).merge(EditOutcome(writeBackSegIds = setOf("b")))
        assertEquals(setOf("a", "b"), merged.writeBackSegIds)
    }

    @Test
    fun `换行拆段回写标记含原段与全部尾段`() {
        val doc = ComposerDoc(listOf(listOf("t", "ab")))
        val seg = doc.segs.single() as NoteTextSeg
        doc.applyTextEdit(
            seg,
            TextValue(text = "a\nb", selBase = 3, selExtent = 3, composingStart = 0, composingEnd = 3),
        )
        val out = doc.consumeOutcome()!!
        val ids = doc.segs.filterIsInstance<NoteTextSeg>().map { it.id }.toSet()
        assertEquals(2, ids.size)
        assertTrue(out.writeBackSegIds.containsAll(ids), "原段与尾段都须标记回写: ${out.writeBackSegIds}")
    }

    @Test
    fun `段首退格出列（文本不变）置位回写标记`() {
        val doc = ComposerDoc(listOf(listOf("t", "- item")))
        val seg = doc.segs.single() as NoteTextSeg
        assertEquals("item", seg.spans.plain)
        assertTrue(doc.backspaceOutdentAt(seg, 0))
        val out = doc.consumeOutcome()!!
        assertTrue(seg.id in out.writeBackSegIds)
    }
}
