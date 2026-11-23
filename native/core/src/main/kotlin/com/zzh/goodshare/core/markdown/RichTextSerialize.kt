package com.zzh.goodshare.core.markdown

/** 块树 → Markdown 子集串（rich_text 兄弟仓 `lib/rich_text.dart` serialize 族逐字镜像）。
 *
 *  用途 = T4.8 往返护栏的**检验车**：Rust 解析（rt_parse_to_json）→ Kotlin 解码
 *  （RichBlocks）→ 本序列化镜像 → 再解析，断言块树相等且串幂等——镜像源 =
 *  Dart serializeInline/serializeBlock/serializeTable/serializeBlocks（向量组
 *  = test/rich_text_parser_test.dart「serialize 往返」组逐条）。生产写回出口
 *  （编辑器保存）归 T4.11 纯件面另行镜像；本文件不接入写路径。 */

// 行内纯文本需转义的字符：`\` 本身与子集语法标记（`*` `_` `[` `` ` `` `$`）。
// ⚠ Java 正则字符类内裸 `[` 是嵌套类联合语法（与 Dart 语义分叉）——必须转义。
private val escapeInlineRe = Regex("[\\\\*_\\[\\`\$]")

private fun escapeText(s: String): String =
    escapeInlineRe.replace(s) { m -> "\\" + m.value }

/** 行内节点 → Markdown 子集串（与 MarkdownSubsetParser.parseInline 互逆：纯文本中的
 *  语法标记一律转义，保证「字面内容」往返不变形）。 */
fun serializeInline(nodes: List<InlineNode>): String = nodes.joinToString("") { n ->
    when (n) {
        is InlineNode.InlineText -> escapeText(n.text)
        is InlineNode.InlineStrong -> "**${serializeInline(n.children)}**"
        is InlineNode.InlineEm -> "*${serializeInline(n.children)}*"
        is InlineNode.InlineUnderline -> "<u>${serializeInline(n.children)}</u>"
        is InlineNode.InlineCode -> "`${n.code}`"
        is InlineNode.InlineLink ->
            if (n.autolink) n.url else "[${escapeText(n.label)}](${n.url})"
        is InlineNode.InlineStrikethrough -> "~~${serializeInline(n.children)}~~"
        is InlineNode.InlineHighlight -> "==${serializeInline(n.children)}=="
        is InlineNode.InlineMath -> "\$${n.source}\$"
    }
}

/** 块 → Markdown 子集串（与 MarkdownSubsetParser.parse 互逆）。 */
fun serializeBlock(block: RichBlock): String = when (block) {
    is RichBlock.HeadingBlock -> "${"#".repeat(block.level)} ${serializeInline(block.inline)}"
    is RichBlock.ParagraphBlock -> serializeInline(block.inline)
    is RichBlock.QuoteBlock -> block.children
        .map(::serializeBlock)
        .map { md -> md.split('\n').joinToString("\n") { "> $it" } }
        // 子块间补空引用行（`>`），否则重解析时相邻段落会并段
        .joinToString("\n>\n")
    is RichBlock.ListBlock -> block.items.mapIndexed { i, item ->
        val first = serializeInline(item.lines.first())
        val head = if (item.done != null) {
            "- [${if (item.done) "x" else " "}] $first"
        } else if (block.ordered) {
            "${i + 1}. $first"
        } else {
            "- $first"
        }
        val cont = item.lines.drop(1).joinToString("\n") { "  ${serializeInline(it)}" }
        if (cont.isEmpty()) head else "$head\n$cont"
    }.joinToString("\n")
    is RichBlock.CodeBlock -> "```" + (block.language ?: "") + "\n" + block.code + "\n```"
    is RichBlock.DividerBlock -> "---"
    // 媒体块出口标准 Markdown 链接语法，MCP 桌面端零感知；label/alt 原话直出，
    // 禁注入类型前缀（往返幂等）
    is RichBlock.ImageBlock -> "![${escapeText(block.alt)}](${block.url})"
    is RichBlock.AudioBlock -> "[${escapeText(block.label)}](${block.url})"
    is RichBlock.VideoBlock -> "[${escapeText(block.label)}](${block.url})"
    is RichBlock.MathBlock -> "\$\$${block.source}\$\$"
    is RichBlock.TableBlock -> serializeTable(block)
}

/** 表格 → Markdown 子集串（GFM 管线语法；无尾随换行，块间空行由 serializeBlocks 给）。 */
private fun serializeTable(t: RichBlock.TableBlock): String {
    val align = t.align ?: List(t.header.size) { TableAlign.LEFT }
    val sep = "| " + align.joinToString(" | ") { al ->
        when (al) {
            TableAlign.CENTER -> ":---:"
            TableAlign.RIGHT -> "---:"
            TableAlign.LEFT -> ":---"
        }
    } + " |"
    return buildString {
        appendLine("| " + t.header.joinToString(" | ") + " |")
        appendLine(sep)
        for (r in t.rows) appendLine("| " + r.joinToString(" | ") + " |")
    }.trimEnd()
}

/** 块列表 → Markdown 子集串（块间空行分隔）。 */
fun serializeBlocks(blocks: List<RichBlock>): String =
    blocks.joinToString("\n\n") { serializeBlock(it) }

/** 行内节点 → 纯文本（待办回调取文本、复制、检索预览用）——只取「人读到的字」，
 *  不含标记符号（Dart inlineToPlain 逐字）。 */
fun inlineToPlain(nodes: List<InlineNode>): String = nodes.joinToString("") { n ->
    when (n) {
        is InlineNode.InlineText -> n.text
        is InlineNode.InlineStrong -> inlineToPlain(n.children)
        is InlineNode.InlineEm -> inlineToPlain(n.children)
        is InlineNode.InlineUnderline -> inlineToPlain(n.children)
        is InlineNode.InlineCode -> n.code
        is InlineNode.InlineLink -> n.label
        is InlineNode.InlineStrikethrough -> inlineToPlain(n.children)
        is InlineNode.InlineHighlight -> inlineToPlain(n.children)
        is InlineNode.InlineMath -> n.source
    }
}
