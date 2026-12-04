package com.zzh.goodshare.core.composer

import com.zzh.goodshare.core.markdown.InlineNode
import com.zzh.goodshare.core.markdown.serializeInline
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 三层护栏①②（T4.11 桥接；对拍锚 = Dart test/underline_roundtrip_test.dart 逐条镜像）。
 *  ①codec 往返：seedTextTruth → plain+runs → serializeTextTruthSpans 复原同串且幂等；
 *  ②编辑组件播种：initialRows → 段 plain 无 md 标记 + runs 携带 InlineMark →
 *    toNoteSegments → serializeNoteMd 复原落库串（:core 引擎层镜像，UI 面随真机走查）。 */
class ComposerRoundTripTest {

    /** ① 恒等样本：播种后立即序列化 = 原文（quick_note_text_actions_test 同向量）。 */
    @Test
    fun `seed 后立即序列化恒等原文`() {
        val samples = listOf(
            "# 甲\n",
            "- 甲\n- 乙\n",
            "- [ ] 待办\n- [x] 已办\n",
            "1. 甲\n2. 乙\n",
            "正文行\n",
            "- 甲\n  续行\n",
        )
        for (md in samples) {
            assertEquals(md, serializeTextTruthSpans(seedTextTruth(md)), "seed→serialize 应恒等：$md")
        }
    }

    /** ① 下划线母本：`<u>abc</u> def` 播种 → plain 无标记 + underline run → 复原。 */
    @Test
    fun `下划线播种复原同串`() {
        val src = "<u>abc</u> def"
        val s = seedTextTruth(src)
        assertEquals("abc def", s.plain)
        assertEquals(1, s.runs.size)
        assertEquals(InlineMark.UNDERLINE, s.runs.single().mark)
        assertEquals(0, s.runs.single().start)
        assertEquals(3, s.runs.single().end)
        assertEquals(src, serializeTextTruthSpans(s))
    }

    /** ① 落库 md 解析回行内节点并序列化复原（阅读态入口同口径，serializeInline 镜像复用）。 */
    @Test
    fun `落库 md 解析回 InlineUnderline 并复原`() {
        val src = "<u>abc</u> def"
        val s = seedTextTruth(src)
        val nodes: List<InlineNode> = inlineNodesOf(s.plain, s.runs)
        assertTrue(nodes.first() is InlineNode.InlineUnderline)
        assertEquals(src, serializeInline(nodes))
    }

    /** ② 编辑组件播种（引擎层）：initialRows → 段 ctrl 文本无 md 标记 → 序列化复原。 */
    @Test
    fun `编辑组件播种无标记且保存复原`() {
        val src = "<u>abc</u> def"
        val doc = ComposerDoc(listOf(listOf("t", src)))
        val seg = doc.segs.filterIsInstance<NoteTextSeg>().single()
        assertEquals("abc def", seg.spans.plain, "所见即所得：编辑区不得出现 <u>")
        assertEquals(InlineMark.UNDERLINE, seg.spans.runs.single().mark)
        val saved = noteSegsToNoteSegments(doc.segs).single() as NoteTextSegment
        assertEquals(src, saved.text, "保存序列化必须复原 <u>（详情页据此渲染）")
    }

    /** ① 存量草稿样本：线级标记原样保留，有序组落盘规整（源断言逐行核对）。 */
    @Test
    fun `存量草稿样本有序组落盘规整`() {
        val cases = listOf(
            "# 甲\n正文 **粗**\n" to "# 甲\n正文 **粗**\n",
            "- 甲\n- 乙\n" to "- 甲\n- 乙\n",
            "- [ ] 待办\n- [x] 已办\n" to "- [ ] 待办\n- [x] 已办\n",
            "1. 甲\n2. 乙\n- 丙\n5. 丁\n" to "1. 甲\n2. 乙\n- 丙\n1. 丁\n",
            "- 甲\n  续行\n2. 乙\n" to "- 甲\n  续行\n1. 乙\n",
            "普通行\n" to "普通行\n",
        )
        for ((md, expected) in cases) {
            assertEquals(expected, serializeTextTruthSpans(seedTextTruth(md)), md)
        }
    }

    /** ① 有序规整：出口按连续组重排字面序号（normalizeOrderedNumbers 同口径）。 */
    @Test
    fun `有序规整出口重排`() {
        val md = "2. 甲\n3. 乙\n- 丙\n5. 丁\n"
        assertEquals("1. 甲\n2. 乙\n- 丙\n1. 丁\n", serializeTextTruthSpans(seedTextTruth(md)))
    }

    /** ① 动作产出经往返无损（落盘口径）。 */
    @Test
    fun `动作产出经往返无损`() {
        val acted = seedTextTruth("- 甲\n- 乙")
        enterWithAttrs(acted, acted.plain.length) // 末行尾回车 → 续空项（属性）
        assertEquals("- 甲\n- 乙\n- ", serializeTextTruthSpans(acted))

        val todo = seedTextTruth("- [x] 甲")
        enterWithAttrs(todo, todo.plain.length)
        assertEquals("- [x] 甲\n- [ ] ", serializeTextTruthSpans(todo))

        val outdent = seedTextTruth("x\n- 乙")
        backspaceOutdentAttrs(outdent, 2) // 行首退格 → 出列（摘属性）
        assertEquals("x\n乙", serializeTextTruthSpans(outdent))

        val toggled = seedTextTruth("- [ ] 甲")
        assertTrue(toggleTodoAt(toggled, 0))
        assertEquals("- [x] 甲", serializeTextTruthSpans(toggled))
    }

    /** ① 行内样式：粗体 run 在含标记文本上往返不变形。 */
    @Test
    fun `粗体 run 含标记文本往返不变形`() {
        val s = seedTextTruth("- **甲乙**\n")
        assertEquals("- **甲乙**\n", serializeTextTruthSpans(s))
    }

    /** ① S4 围栏：seed→serialize→parse 结构等价（parse 面 = :core RichTextNative 通道）。 */
    @Test
    fun `围栏样本往返恒等`() {
        val samples = listOf(
            "```\ncode\n```",
            "```dart\nint x;\n```",
            "正文\n> 引用行\n",
            "> 引用\n> 第二行\n",
        )
        for (md in samples) {
            val s = seedTextTruth(md)
            assertEquals(md, serializeTextTruthSpans(s), "往返恒等失败：$md")
        }
    }

    /** ① S4 围栏内行内标记按字面保留（代码不解析行内——与解析器同语义）。 */
    @Test
    fun `围栏内行内标记字面保留`() {
        val s = seedTextTruth("```\n**不是粗体**\n```")
        assertEquals(1, s.codeRuns.size)
        assertEquals("```\n**不是粗体**\n```", serializeTextTruthSpans(s))
    }
}
