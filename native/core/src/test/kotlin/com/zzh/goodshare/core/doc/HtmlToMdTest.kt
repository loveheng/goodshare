package com.zzh.goodshare.core.doc

import com.zzh.goodshare.core.markdown.InlineNode
import com.zzh.goodshare.core.markdown.RichBlock
import com.zzh.goodshare.core.markdown.RichTextNative
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** HTML 表 → GFM 表格转换护栏（2026-12-27 表格演进）。
 *
 *  背景：原移植（html_to_md.dart）把表格标签剥成纯文本——网页来源的表格在采集面
 *  即丢结构，渲染层 TableBlock 无从渲染（用户报「笔记不能正常渲染出表格」根因）。
 *  本测试钉样：① 完整表转 GFM 且经 Rust 同核解析还原 TableBlock（采集 → 渲染全链路
 *  联动断言）② 残缺/空表维持剥除降级计数（铁律：不吞内容）③ 单元格形态边界
 *  （字面竖线换全角、内嵌标签剥除、空单元格占位防列错位、实体统一解码）。 */
class HtmlToMdTest {

    /** 产出 markdown 经 Rust 同核解析的首块（表格联动断言用）。 */
    private fun parsed(md: String): List<RichBlock> = RichTextNative.parseRichBlocks(md)

    private fun normalized(html: String): String = htmlToMarkdown(html).markdown

    // ── 完整表 → GFM（采集 → Rust 解析全链路联动）──

    @Test
    fun `th 表头 td 数据表转 GFM 且解析还原 TableBlock`() {
        val md = normalized(
            "<table><tr><th>名称</th><th>数量</th></tr>" +
                "<tr><td>苹果</td><td>3</td></tr><tr><td>香蕉</td><td>5</td></tr></table>",
        )
        assertTrue(md.contains("| 名称 | 数量 |"), md)
        assertTrue(md.contains("| --- | --- |"), md)
        assertTrue(md.contains("| 苹果 | 3 |"), md)
        val result = htmlToMarkdown(
            "<table><tr><th>名称</th><th>数量</th></tr>" +
                "<tr><td>苹果</td><td>3</td></tr></table>",
        )
        assertEquals(0, result.meta.degradedBlocks)
        val table = parsed(result.markdown).first() as RichBlock.TableBlock
        assertEquals(listOf("名称", "数量"), table.header)
        assertEquals(listOf(listOf("苹果", "3")), table.rows)
    }

    @Test
    fun `thead tbody 结构同口径`() {
        val md = normalized(
            "<table><thead><tr><th>a</th><th>b</th></tr></thead>" +
                "<tbody><tr><td>1</td><td>2</td></tr></tbody></table>",
        )
        val table = parsed(md).first() as RichBlock.TableBlock
        assertEquals(listOf("a", "b"), table.header)
        assertEquals(listOf(listOf("1", "2")), table.rows)
    }

    @Test
    fun `无 th 表空表头且数据行全保留`() {
        val result = htmlToMarkdown(
            "<table><tr><td>甲</td><td>乙</td></tr><tr><td>丙</td><td>丁</td></tr></table>",
        )
        assertEquals(0, result.meta.degradedBlocks)
        val table = parsed(result.markdown).first() as RichBlock.TableBlock
        // GFM 必须有 header 行：空表头占位，数据零丢失（首行不重复、不吞）
        assertEquals(listOf("", ""), table.header)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("甲", "乙"), table.rows[0])
        assertEquals(listOf("丙", "丁"), table.rows[1])
    }

    @Test
    fun `单行 td 表空表头加数据行`() {
        val table = parsed(normalized("<table><tr><td>唯一行</td></tr></table>")).first()
            as RichBlock.TableBlock
        assertEquals(0, table.header.count { it.isNotEmpty() })
        assertEquals(listOf(listOf("唯一行")), table.rows)
    }

    @Test
    fun `表格前后文块边界成立`() {
        val md = normalized("<p>前言</p><table><tr><th>k</th></tr><tr><td>v</td></tr></table><p>后记</p>")
        val blocks = parsed(md)
        assertEquals(3, blocks.size, md)
        assertEquals("前言", inlinePlain(blocks[0]).trim())
        assertTrue(blocks[1] is RichBlock.TableBlock)
        assertEquals("后记", inlinePlain(blocks[2]).trim())
    }

    // ── 单元格形态边界 ──

    @Test
    fun `单元格字面竖线换全角防列切分破坏`() {
        val table = parsed(
            normalized("<table><tr><th>k</th></tr><tr><td>a|b</td></tr></table>"),
        ).first() as RichBlock.TableBlock
        assertEquals(1, table.header.size)
        assertEquals(listOf(listOf("a｜b")), table.rows)
    }

    @Test
    fun `单元格内嵌标签剥除`() {
        val table = parsed(
            normalized("<table><tr><td><b>粗</b>体与<i>斜</i></td></tr></table>"),
        ).first() as RichBlock.TableBlock
        assertEquals(listOf(listOf("粗体与斜")), table.rows)
    }

    @Test
    fun `空单元格占位防列错位`() {
        val table = parsed(
            normalized("<table><tr><th>l</th><th>m</th><th>r</th></tr><tr><td>a</td><td></td><td>c</td></tr></table>"),
        ).first() as RichBlock.TableBlock
        assertEquals(3, table.header.size)
        assertEquals(listOf(listOf("a", "", "c")), table.rows)
    }

    @Test
    fun `列数不齐按最大列补空`() {
        val table = parsed(
            normalized("<table><tr><th>l</th><th>m</th></tr><tr><td>a</td></tr><tr><td>b</td><td>c</td><td>d</td></tr></table>"),
        ).first() as RichBlock.TableBlock
        assertEquals(3, table.header.size)
        assertEquals(listOf("a", "", ""), table.rows[0])
        assertEquals(listOf("b", "c", "d"), table.rows[1])
    }

    @Test
    fun `单元格内换行与实体归一`() {
        val table = parsed(
            normalized("<table><tr><td>甲<br>乙</td><td>a&amp;b</td></tr></table>"),
        ).first() as RichBlock.TableBlock
        assertEquals("甲 乙", table.rows[0][0])
        assertEquals("a&b", table.rows[0][1])
    }

    // ── 残缺/空表维持剥除降级（铁律钉样）──

    @Test
    fun `空表计数降级且不产出表格语法`() {
        val result = htmlToMarkdown("<p>文</p><table></table>")
        assertEquals(1, result.meta.degradedBlocks)
        assertFalse(result.markdown.contains("|"), result.markdown)
        assertTrue(result.markdown.contains("文"))
    }

    @Test
    fun `无闭合残缺表剥文本并计数`() {
        val result = htmlToMarkdown("<table><tr><td>内容还在</td>")
        assertEquals(1, result.meta.degradedBlocks)
        assertTrue(result.markdown.contains("内容还在"), result.markdown)
    }

    @Test
    fun `多表混合计数只对降级部分`() {
        val result = htmlToMarkdown(
            "<table><tr><th>k</th></tr><tr><td>v</td></tr></table>" +
                "<table></table>",
        )
        assertEquals(1, result.meta.degradedBlocks)
        val table = parsed(result.markdown).firstOrNull { it is RichBlock.TableBlock }
        assertTrue(table != null, result.markdown)
    }

    // ── 嵌套表（外层剥除、内层转换、不炸）──

    @Test
    fun `嵌套表内层转换外层剥除不炸`() {
        val md = normalized(
            "<table><tr><td>外壳<table><tr><th>k</th></tr><tr><td>v</td></tr></table>尾</td></tr></table>",
        )
        // 内层完整表转 GFM；外层残缺剥文本——外壳/尾/内层内容全部保留
        assertTrue(md.contains("| k |"), md)
        assertTrue(md.contains("| v |"), md)
        assertTrue(md.contains("外壳"), md)
        assertTrue(md.contains("尾"), md)
        assertTrue(parsed(md).any { it is RichBlock.TableBlock })
    }

    private fun inlinePlain(b: RichBlock): String =
        inlineToPlain((b as? RichBlock.ParagraphBlock)?.inline ?: emptyList())

    private fun inlineToPlain(nodes: List<InlineNode>): String =
        nodes.joinToString("") { (it as? InlineNode.InlineText)?.text ?: "" }
}
