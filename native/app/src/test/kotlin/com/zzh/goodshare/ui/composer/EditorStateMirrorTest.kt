package com.zzh.goodshare.ui.composer

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.zzh.goodshare.core.composer.NoteTextSeg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 编辑器镜像层/IME 交互面回归（2026-12-31 镜像层收敛）：覆盖行内打字保组合态、
 *  reflect 不动他段组合态、拆段清失效 compositionRange、程序化动作/组合态收拢回写。 */
class EditorStateMirrorTest {

    private fun state(vararg texts: String): NoteComposerEditorState =
        NoteComposerEditorState(texts.map { listOf("t", it) })

    @Test
    fun `行内打字镜像接受 IME 缓冲并保留组合态`() {
        val st = state("")
        val seg = st.doc.segs.single() as NoteTextSeg
        val composing = TextFieldValue("n", selection = TextRange(1, 1), composition = TextRange(0, 1))
        st.onSegValueChange(seg, composing)
        assertEquals("n", seg.spans.plain)
        val mirror = st.segValues[seg.id]!!
        assertEquals("n", mirror.text)
        assertEquals(TextRange(0, 1), mirror.composition)
    }

    @Test
    fun `reflect 只回写标记段 不清他段 IME 组合态`() {
        val st = state("aa", "bb")
        val a = st.doc.segs[0] as NoteTextSeg
        val b = st.doc.segs[1] as NoteTextSeg
        // B 处于 IME 组合态（镜像 selection 为组合区间，与引擎折叠选区不一致）
        val composingB = TextFieldValue("bb", selection = TextRange(0, 2), composition = TextRange(0, 2))
        st.segValues[b.id] = composingB
        st.onSegValueChange(a, TextFieldValue("aaX", selection = TextRange(3, 3)))
        assertEquals("aaX", a.spans.plain)
        assertEquals("aaX", st.segValues[a.id]!!.text)
        assertEquals(composingB, st.segValues[b.id])
    }

    @Test
    fun `composition 期换行拆段后镜像不残留失效组合区间`() {
        val st = state("ab")
        val seg = st.doc.segs.single() as NoteTextSeg
        st.segValues[seg.id] = TextFieldValue("ab", selection = TextRange(2, 2))
        st.onSegValueChange(
            seg,
            TextFieldValue("a\nb", selection = TextRange(3, 3), composition = TextRange(0, 3)),
        )
        val texts = st.doc.segs.filterIsInstance<NoteTextSeg>()
        assertEquals(listOf("a", "b"), texts.map { it.spans.plain })
        val m0 = st.segValues[texts[0].id]!!
        assertEquals("a", m0.text)
        assertNull(m0.composition)
        val m1 = st.segValues[texts[1].id]!!
        assertEquals("b", m1.text)
        assertNull(m1.composition)
        for (v in st.segValues.values) {
            v.composition?.let { c ->
                assertTrue("组合区间越界: $v", c.start >= 0 && c.end <= v.text.length)
            }
        }
        assertNotNull(st.pendingFocus)
    }

    @Test
    fun `程序化软换行按回写标记同步镜像`() {
        val st = state("abc")
        val seg = st.doc.segs.single() as NoteTextSeg
        st.segValues[seg.id] = TextFieldValue("abc", selection = TextRange(3, 3))
        st.softBreak()
        assertEquals("abc\n", seg.spans.plain)
        val mirror = st.segValues[seg.id]!!
        assertEquals("abc\n", mirror.text)
        assertEquals(TextRange(4, 4), mirror.selection)
        assertNull(mirror.composition)
    }

    @Test
    fun `组合态收拢早退路径也清组合态`() {
        val st = state("- [ ] task")
        val seg = st.doc.segs.single() as NoteTextSeg
        assertEquals("task", seg.spans.plain)
        st.onSegValueChange(
            seg,
            TextFieldValue("task", selection = TextRange(0, 4), composition = TextRange(0, 4)),
        )
        st.applyBlockKind(BlockKind.TODO) // 已是 TODO → 线级动作早退，但组合态收拢须回写
        val mirror = st.segValues[seg.id]!!
        assertNull(mirror.composition)
        assertEquals(TextRange(4, 4), mirror.selection)
    }
}
