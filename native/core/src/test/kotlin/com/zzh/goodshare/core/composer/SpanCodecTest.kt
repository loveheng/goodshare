package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 速记 codec（对拍锚 = Dart test/quick_note_span_codec_test.dart 逐条镜像 +
 *  quick_note_text_actions_test 派生视图组）。 */
class SpanCodecTest {

    @Test
    fun `媒体插入拆段runs截断两侧`() {
        val s = seedTextTruth("前面**粗**面\n后面")
        // seed 后 plain = `前面粗面\n后面`，在 3 拆
        val (left, right) = splitQuickNoteSpansAt(s, 3)
        assertEquals("前面粗", left.plain)
        assertEquals("面\n后面", right.plain)
        assertEquals(2, left.runs.single().start)
        assertEquals(3, left.runs.single().end)
        assertTrue(right.runs.isEmpty())
    }

    @Test
    fun `拆段合并无损往返`() {
        val s = seedTextTruth("**AB**CD\n后面")
        val (left, right) = splitQuickNoteSpansAt(s, 3)
        mergeQuickNoteSpansInto(left, right)
        assertEquals(s.plain, left.plain)
        assertEquals(s.runs.size, left.runs.size)
        assertEquals(0, left.runs.single().start)
        assertEquals(2, left.runs.single().end)
        assertEquals(serializeTextTruthSpans(s), serializeTextTruthSpans(left))
    }

    @Test
    fun `拆段合并往返保留围栏区域`() {
        // codeRuns 是行属性真相：拆段分配两侧、合并平移拼接，往返后区域须与原一致
        val s = seedTextTruth("正文\n```dart\nint x = 1;\n```\n尾行")
        assertEquals(1, s.codeRuns.size)
        val (left, right) = splitQuickNoteSpansAt(s, s.codeRuns.single().start)
        // 围栏区域整体落在右侧（拆点在开栏行首之前）
        assertEquals(1, right.codeRuns.size)
        assertEquals(0, right.codeRuns.single().start)
        mergeQuickNoteSpansInto(left, right)
        assertEquals(s.codeRuns, left.codeRuns, "合并后围栏区域须还原")
        assertEquals(serializeTextTruthSpans(s), serializeTextTruthSpans(left), "落盘序列化须无损")
    }

    @Test
    fun `拆段合并往返保留行内与围栏混合区域`() {
        // 拆点落在围栏区域内部：两侧各得半区，合并=平移拼接（相邻两 run，与 listRuns 同语义）；
        // 序列化按行扫描 codeRun 覆盖判定，相邻半区与单区域对每行覆盖等价 → 落盘无损。
        val s = seedTextTruth("```\nab\ncd\n```")
        val split = s.codeRuns.single().start + 3 // 落在围栏内部
        val (left, right) = splitQuickNoteSpansAt(s, split)
        assertEquals(1, left.codeRuns.size)
        assertEquals(1, right.codeRuns.size)
        mergeQuickNoteSpansInto(left, right)
        assertEquals(
            listOf(SpanCodeRun(0, 3), SpanCodeRun(3, 13)),
            left.codeRuns,
            "合并后得相邻两半区（平移拼接不重并）",
        )
        assertEquals(serializeTextTruthSpans(s), serializeTextTruthSpans(left), "落盘序列化须无损")
    }

    @Test
    fun `片段插入派生视图出列表`() {
        val target = seedTextTruth("开头\n")
        val frag = seedTextTruth("- 甲\n- [ ] 乙")
        insertSeededSpans(target, frag, target.plain.length)
        assertEquals("开头\n甲\n乙", target.plain, "行属性真相：plain 零标记")
        assertEquals(2, target.listRuns.size)
        assertEquals(SpanListKind.BULLET, target.listRuns[0].kind)
        assertEquals(SpanListKind.TODO, target.listRuns[1].kind)
    }

    @Test
    fun `片段插入并入围栏区域`() {
        // 导入含围栏片段：frag 的 codeRuns 须平移并入 target（行属性真相，导入即收口）
        val target = seedTextTruth("开头\n")
        val frag = seedTextTruth("```\ncode\n```")
        insertSeededSpans(target, frag, target.plain.length)
        assertEquals(1, target.codeRuns.size, "片段围栏并入")
        assertEquals("开头\n".length, target.codeRuns.single().start, "平移 at 后落插入区")
    }

    @Test
    fun `片段插入既有围栏随窗位移`() {
        // target 已有围栏，在其后插入片段：既有 codeRuns 须随窗位移（old→new 随动）
        val target = seedTextTruth("```\ncode\n```")
        val frag = seedTextTruth("尾行")
        val before = target.codeRuns.single()
        insertSeededSpans(target, frag, target.plain.length)
        val after = target.codeRuns.single()
        assertEquals(before.start, after.start, "窗在区域后：区域不动")
        assertEquals(before.end, after.end)
    }

    @Test
    fun `派生视图语义序列与行边界贴合`() {
        val s = seedTextTruth("# 甲\n正文\n- 乙\n  续\n- [x] 丙\n2. 丁\n")
        assertEquals(listOf(1), s.levelRuns.map { it.level })
        assertEquals(
            listOf(
                SpanListKind.BULLET to false,
                SpanListKind.TODO to true,
                SpanListKind.ORDERED to false,
            ),
            s.listRuns.map { it.kind to it.done },
        )
        val starts = mutableSetOf<Int>()
        var pos = 0
        for (l in s.plain.split("\n")) {
            starts.add(pos)
            pos += l.length + 1
        }
        for (r in s.levelRuns) assertTrue(r.start in starts, "level ${r.level}")
        for (r in s.listRuns) assertTrue(r.start in starts, "list ${r.kind}")
    }

    @Test
    fun `续行吞并不新建run`() {
        val s = seedTextTruth("- 甲\n  续\n- 乙\n")
        assertEquals(2, s.listRuns.size, "续行不新建 run")
        assertEquals(SpanListKind.BULLET, s.listRuns[0].kind)
        assertEquals(5, s.listRuns[0].end, "bullet end 吞入续行行尾（plain 零标记）")
        assertEquals(6, s.listRuns[1].start, "第二项独立成 run")
    }

    @Test
    fun `seed后plain剥行内保留线级`() {
        assertEquals("甲\n乙", seedTextTruth("- **甲**\n# 乙").plain, "行属性真相：plain 零标记")
    }

    @Test
    fun `围栏区域开栏到合栏`() {
        val s = seedTextTruth("正文\n```dart\nint x = 1;\n```\n尾行")
        assertEquals(1, s.codeRuns.size)
        assertEquals(3, s.codeRuns.single().start)
        assertEquals("正文\n```dart\nint x = 1;\n```".length, s.codeRuns.single().end)
    }

    @Test
    fun `围栏未合栏延伸到文本末`() {
        val s = seedTextTruth("```\ncode line")
        assertEquals(0, s.codeRuns.single().start)
        assertEquals("```\ncode line".length, s.codeRuns.single().end)
    }

    @Test
    fun `栏内标记不再认`() {
        val s = seedTextTruth("```\n# 不是标题\n- 不是列表\n```")
        assertTrue(s.levelRuns.isEmpty())
        assertTrue(s.listRuns.isEmpty())
        assertEquals(1, s.codeRuns.size)
    }

    @Test
    fun `多组围栏独立成区`() {
        assertEquals(2, seedTextTruth("```\na\n```\n中\n```\nb\n```").codeRuns.size)
    }

    @Test
    fun `有序序号表按run推算断组归零`() {
        // runs：bullet / ordered / bullet / ordered——两组各自从 1 起
        val runs = listOf(
            SpanListRun(0, 3, SpanListKind.BULLET),
            SpanListRun(4, 8, SpanListKind.ORDERED),
            SpanListRun(9, 12, SpanListKind.BULLET),
            SpanListRun(13, 18, SpanListKind.ORDERED),
        )
        assertEquals(mapOf(4 to 1, 13 to 1), quickNoteOrderedOrdinals(runs))
    }

    @Test
    fun `行级随动窗在行前整行位移`() {
        // 行级 run 恒与实际整行对齐（宿主侧按行 snap）：窗在行前 → 整行位移
        val runs = listOf(SpanLevelRun(4, 7, 1))
        val out = adjustQuickNoteLevelRuns(runs, "# 甲\n正文", "X# 甲\n正文")
        assertEquals(listOf(SpanLevelRun(5, 7, 1)), out)
    }
}
