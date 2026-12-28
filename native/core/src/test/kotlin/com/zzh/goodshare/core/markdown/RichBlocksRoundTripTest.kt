package com.zzh.goodshare.core.markdown

import com.zzh.goodshare.core.model.TodoMark
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 富文本块树往返护栏（T4.8，C6 对拍锚：解析往返测试 parser 族）。
 *
 *  向量组 = Dart `test/rich_text_parser_test.dart`「serialize 往返」组 + 下划线
 *  往返层①逐条镜像（golden-镜像纪律：expect 与源断言逐字段机械核对）。检验车
 *  = Rust 解析（rt_parse_to_json 同库同函数，T1.7 禁另起解析实现）→ Kotlin 解码
 *  （RichBlocks，ast_json.dart 1:1）→ serialize 镜像（rich_text.dart serialize 族）。
 *  降级铁律钉样：不识块/未闭合语法 → 内容保留（宁可样式平，不可吞内容）。 */
class RichBlocksRoundTripTest {

    private fun parse(md: String): List<RichBlock> = RichTextNative.parseRichBlocks(md)

    /** parse→serialize→parse 块树逐节点相等（幂等）——Dart expectRoundtrip 同构。 */
    private fun expectRoundtrip(markdown: String) {
        val first = parse(markdown)
        val md2 = serializeBlocks(first)
        val second = parse(md2)
        assertEquals(first, second, "往返后块树变化：\n$md2")
    }

    // ── serialize 往返向量组（parser_test.dart §serialize 往返）──

    @Test
    fun `标题段落分隔线往返`() {
        expectRoundtrip("# 标题一\n\n## 二级 **加粗**\n\n正文段落。\n\n---\n\n尾段")
    }

    @Test
    fun `下划线 u 往返解析序列化互逆`() {
        expectRoundtrip("段落含<u>下划线</u>与 **粗** 混排\n\n<u>整段下划线</u>")
    }

    @Test
    fun `无序列表待办勾选混合往返`() {
        expectRoundtrip("- 普通项\n- [ ] 待办甲\n- [x] 待办乙\n- 尾项")
    }

    @Test
    fun `有序列表往返`() {
        expectRoundtrip("1. 第一\n2. 第二 **粗**\n3. 第三")
    }

    @Test
    fun `多行列表项续行归入同一项`() {
        val blocks = parse("- 第一项\n  续行一\n  续行二\n- 第二项")
        val list = blocks.single() as RichBlock.ListBlock
        assertEquals(2, list.items.size)
        assertEquals(3, list.items[0].lines.size)
        assertEquals(1, list.items[1].lines.size)
        expectRoundtrip("- 第一项\n  续行一\n  续行二\n- 第二项")
    }

    @Test
    fun `裸待办并入前序无序列表`() {
        val blocks = parse("- 甲\n- 乙\n[x] 待办丙\n[ ] 待办丁")
        val list = blocks.single() as RichBlock.ListBlock
        assertEquals(4, list.items.size)
        assertEquals(true, list.items[2].done)
        assertEquals(false, list.items[3].done)
        expectRoundtrip("- 甲\n- 乙\n[x] 待办丙\n[ ] 待办丁")
    }

    @Test
    fun `裸待办与续行可叠加`() {
        expectRoundtrip("- 甲\n[ ] 待办\n  待办续行")
    }

    @Test
    fun `引用多段嵌套列表往返`() {
        expectRoundtrip("> 引用第一段\n> 第二行\n>\n> 第二段\n> - 列表甲\n> - 列表乙")
    }

    @Test
    fun `引用嵌套引用往返`() {
        expectRoundtrip("> 外层\n> > 内层\n> > 第二行")
    }

    @Test
    fun `代码块带语言无语言多行往返`() {
        expectRoundtrip("```dart\nvoid main() {}\n// 注释\n```\n\n前段\n\n```\n纯文本代码\n```")
    }

    @Test
    fun `行内全家桶往返`() {
        expectRoundtrip("**粗** 与 *斜* 与 `码` 与 [官网](https://a.com) 混排")
    }

    @Test
    fun `字面语法标记不丢不变形转义往返`() {
        expectRoundtrip("乘法 5*3*2=30 与 下划线 snake_case_name 与 伪链接 [不是链接](真的不是)")
    }

    @Test
    fun `字面反斜杠与反引号往返`() {
        expectRoundtrip("路径 C:\\Users\\test 与 反引号 ` 出现在文中")
    }

    @Test
    fun `serializeBlocks 输出可被二次 parse 稳定`() {
        val md1 = serializeBlocks(parse("- [ ] 甲\n\n段 **粗**"))
        val md2 = serializeBlocks(parse(md1))
        assertEquals(md1, md2)
    }

    @Test
    fun `媒体块往返`() {
        expectRoundtrip(
            "![说明图](https://a.com/x.jpg)\n\n[备注语音](https://a.com/y.mp3)\n\n[演示视频](https://a.com/z.mp4)",
        )
    }

    // ── 下划线层①（test/underline_roundtrip_test.dart codec 往返组镜像）──

    @Test
    fun `落库 md 解析回 InlineUnderline 并复原同串`() {
        val src = "<u>abc</u> def"
        val block = parse(src).first() as RichBlock.ParagraphBlock
        assertTrue(block.inline.first() is InlineNode.InlineUnderline)
        assertEquals(src, serializeInline(block.inline))
    }

    // ── 降级铁律钉样（不识块/未闭合 → 内容保留）──

    @Test
    fun `孤立表行无分隔线降级段落且内容保留`() {
        // parser_test.dart「表格等不认识的内容降级为段落」向量：单行表无分隔线 → 段落
        val blocks = parse("| a | b |")
        assertTrue(blocks.isNotEmpty())
        val all = blocks.joinToString("") { serializeInline((it as? RichBlock.ParagraphBlock)?.inline ?: emptyList()) }
        assertTrue(all.contains("| a | b |"))
    }

    @Test
    fun `真表格带分隔线为一等公民`() {
        // rich_text_view TableBlock 分支 + Rust parser.rs parse_table 实证：分隔线齐全即 TableBlock
        val blocks = parse("| a | b |\n| --- | --- |\n| 1 | 2 |")
        val table = blocks.first() as RichBlock.TableBlock
        assertEquals(listOf("a", "b"), table.header)
        assertEquals(listOf(listOf("1", "2")), table.rows)
    }

    @Test
    fun `表格 serialize 往返幂等`() {
        // 2026-12-27 表格排查钉样：Rust serialize 表格块在块间补空行、分隔行输出
        // `:---` 对齐形态——二次 parse 仍 TableBlock，往返逐节点相等不降级
        expectRoundtrip("前段\n\n| a | b |\n| --- | --- |\n| 1 | 2 |\n\n后段")
        expectRoundtrip("| 名称 | 数量 |\n| :--- | :---: |\n| 苹果 | 3 |")
    }

    @Test
    fun `未闭合围栏不抛异常且保留内容`() {
        val blocks = parse("```dart\nvoid main() {}")
        val code = blocks.first() as RichBlock.CodeBlock
        assertEquals("void main() {}", code.code)
        assertEquals("dart", code.language)
    }

    @Test
    fun `空输入不炸`() {
        assertEquals(emptyList<RichBlock>(), parse(""))
        assertEquals(emptyList<RichBlock>(), parse("\n\n\n"))
    }

    @Test
    fun `标题六档解析`() {
        val blocks = parse("# 一\n## 二\n### 三\n#### 四\n##### 五\n###### 六")
        val levels = blocks.map { (it as RichBlock.HeadingBlock).level }
        assertEquals(listOf(1, 2, 3, 4, 5, 6), levels)
    }

    @Test
    fun `行内未闭合语法原样保留`() {
        // 未闭合粗体/<u>：作为字面文本（降级铁律：不丢内容）
        val nodes = (parse("星号*没闭合").first() as RichBlock.ParagraphBlock).inline
        assertTrue(nodes.none { it is InlineNode.InlineEm })
        assertEquals("星号*没闭合", inlineToPlain(nodes))
        val u = (parse("开始<u>没闭合").first() as RichBlock.ParagraphBlock).inline
        assertTrue(u.none { it is InlineNode.InlineUnderline })
        assertEquals("开始<u>没闭合", inlineToPlain(u))
    }

    // ── 媒体行怪点钉样（与 lostMediaUrls/findMediaRow 口径联动，T1.7 契约）──

    @Test
    fun `引用块内媒体不进护城河顶层集合但 findMediaRow 可递归命中`() {
        val md = "> ![嵌套图](local://x/a.png)"
        // lostMediaUrls 顶层 only（RichTextNative.topLevelMediaUrls 不递归 Quote）
        assertTrue(RichTextNative.topLevelMediaUrls(md).isEmpty())
        // findMediaRow 递归 Quote（块校验口径，两消费点递归不对称属实然契约禁统一）
        val row = RichTextNative.findMediaRow(md, "local://x/a.png")
        assertEquals("local://x/a.png", row?.url)
        assertTrue(row?.isImage == true)
    }

    @Test
    fun `媒体行 url 逐字即块 key`() {
        val md = "![说明](https://a.com/x.jpg)\n\n[语音](local://shares/a.m4a)"
        val blocks = parse(md)
        val img = blocks[0] as RichBlock.ImageBlock
        val aud = blocks[1] as RichBlock.AudioBlock
        assertEquals("https://a.com/x.jpg", img.url)
        assertEquals("说明", img.alt)
        assertEquals("local://shares/a.m4a", aud.url)
        assertEquals("语音", aud.label)
    }

    @Test
    fun `待办行纯文本与 FNV hash 联动`() {
        // 渲染侧 todo 文本 = item.lines.map(inlineToPlain).join('\n')；hash 与 :core TodoMark.hashOf 同源
        val blocks = parse("- [ ] 买 **牛奶**\n- [x] <u>取件</u>")
        val list = blocks.first() as RichBlock.ListBlock
        val t1 = inlineToPlain(list.items[0].lines[0])
        val t2 = inlineToPlain(list.items[1].lines[0])
        assertEquals("买 牛奶", t1)
        assertEquals("取件", t2)
        // FNV-1a 32hex（lib/models/item.dart TodoMark.hashOf 镜像，:core InboxItem 已落）
        assertEquals(TodoMark.hashOf("买 牛奶"), TodoMark.hashOf("买 牛奶"))
        assertTrue(TodoMark.hashOf("买 牛奶") != TodoMark.hashOf("取件"))
        assertFalse(list.items[0].done!!) // [ ] 未完成
        assertTrue(list.items[1].done!!) // [x] 已完成
    }
}
