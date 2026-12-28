package com.zzh.goodshare.core.doc

import com.zzh.goodshare.core.ai.decodeEntities

/** HTML → Markdown 子集（**保结构**；lib/doc/html_to_md.dart 移植 + 2026-12-27 表格
 *  演进：HTML 表 → GFM 一等公民，native 活跃面独有，Flutter 冻结面仍为剥除降级）。
 *  背景：url_extract.extractReadableText 把标签全剥成纯文本，结构全丢——本转换器保留结构。
 *  降级纪律（铁律：宁可样式平，不可吞内容）：完整表格 → GFM 表格（渲染层 TableBlock
 *  一等公民）；残缺/空表 → 纯文本并计数进 degradedBlocks；图片 → `[图片：alt]` 文本占位；
 *  有序列表 → 统一 `- `（有序性不保留，已知降级）；其余不认识的标签 → 剥为纯文本。 */

private val NOISE_RE =
    Regex("<(script|style|head|noscript|svg|iframe)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val COMMENT_RE = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))
private val TABLE_TAG_RE = Regex("<table", RegexOption.IGNORE_CASE)
private val TABLE_BLOCK_RE =
    Regex("<table[^>]*>.*?</table>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val TABLE_ROW_RE = Regex("<tr[^>]*>.*?</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val TABLE_CELL_RE = Regex("<t([dh])[^>]*>(.*?)</t\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val HEADING_RE =
    Regex("<h([1-6])[^>]*>(.*?)</h\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val BLOCKQUOTE_RE = Regex("<blockquote[^>]*>(.*?)</blockquote>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val PRE_RE = Regex("<pre[^>]*>(.*?)</pre>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val LI_RE = Regex("<li[^>]*>(.*?)</li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val STRONG_RE = Regex("<(strong|b)[^>]*>(.*?)</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val EM_RE = Regex("<(em|i)[^>]*>(.*?)</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val CODE_RE = Regex("<code[^>]*>(.*?)</code>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val LINK_RE = Regex("<a\\s[^>]*href=\"([^\"]*)\"[^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val IMG_ALT_RE = Regex("<img[^>]*?alt=\"([^\"]*)\"[^>]*>", RegexOption.IGNORE_CASE)
private val IMG_RE = Regex("<img[^>]*>", RegexOption.IGNORE_CASE)
private val BR_RE = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val BLOCK_CLOSE_RE =
    Regex("</(p|div|tr|h[1-6]|ul|ol|blockquote|pre|section|article)>", RegexOption.IGNORE_CASE)
private val ANY_TAG_RE = Regex("<[^>]+>")
private val SPACES_RE = Regex("[ \\t\\r\\f]+")
private val BLANK_LINES_RE = Regex("\\n[ \\t]*\\n(?:\\s*\\n)+")

class HtmlNormalizer : DocumentNormalizer() {
    override val extensions = listOf("html", "htm", "xhtml")
    override fun normalize(content: String, maxChars: Int): NormalizedDoc =
        htmlToMarkdown(content, maxChars)
}

/** HTML → Markdown 纯函数（可单测，无平台依赖）。 */
fun htmlToMarkdown(html: String, maxChars: Int = K_NORMALIZE_MAX_CHARS): NormalizedDoc {
    var s = html
    var degraded = 0

    // 1. 去噪：脚本 / 样式 / 注释
    s = NOISE_RE.replace(s, " ")
    s = COMMENT_RE.replace(s, " ")

    // 2. 表格：完整 HTML 表 → GFM 表格（转成渲染层 TableBlock 一等公民）；
    //    残缺/空表维持剥为纯文本并计数（degraded = 总表数 - 转换成功数）
    val tableTotal = TABLE_TAG_RE.findAll(s).count()
    var tableConverted = 0
    s = TABLE_BLOCK_RE.replace(s) { m ->
        if (m.value.indexOf("<table", 1) >= 0) {
            // 嵌套表：非贪婪匹配截到首个 </table>，外层结构残缺——外层前缀剥标签保文本，
            // 自首个内层 <table 起递归转 GFM（铁律：外壳文本不可随外层结构丢失）
            val start = m.value.indexOf("<table", 1)
            val nested = TABLE_BLOCK_RE.replace(m.value.substring(start)) { n ->
                tableToGfm(n.value)?.let { tableConverted++; "\n\n$it\n\n" } ?: " "
            }
            text(m.value.substring(0, start)) + nested
        } else {
            tableToGfm(m.value)?.let { tableConverted++; "\n\n$it\n\n" } ?: " "
        }
    }
    degraded += tableTotal - tableConverted

    // 3. 块级结构（必须先于剩余标签剥离处理）
    s = HEADING_RE.replace(s) { m -> "\n\n" + "#".repeat(m.groupValues[1].toInt()) + " " + text(m.groupValues[2]) + "\n\n" }
    s = BLOCKQUOTE_RE.replace(s) { m ->
        val body = text(m.groupValues[1]).trim()
        if (body.isEmpty()) "" else "\n\n" + body.split("\n").joinToString("\n") { l -> "> ${l.trim()}" } + "\n\n"
    }
    s = PRE_RE.replace(s) { m ->
        val body = text(m.groupValues[1]).trim()
        if (body.isEmpty()) "" else "\n\n```\n$body\n```\n\n"
    }
    s = LI_RE.replace(s) { m -> "\n- ${text(m.groupValues[1])}" }

    // 4. 行内样式
    s = STRONG_RE.replace(s) { m -> "**${text(m.groupValues[2])}**" }
    s = EM_RE.replace(s) { m -> "*${text(m.groupValues[2])}*" }
    s = CODE_RE.replace(s) { m -> "`${text(m.groupValues[1])}`" }
    s = LINK_RE.replace(s) { m -> "[${text(m.groupValues[2])}](${m.groupValues[1]})" }

    // 5. 图片：降级为文本占位（载体不支持内联图片）
    s = IMG_ALT_RE.replace(s) { m -> "[图片：${m.groupValues[1].trim()}]" }
    s = IMG_RE.replace(s, "")

    // 6. 换行与段落边界
    s = BR_RE.replace(s, "\n")
    s = BLOCK_CLOSE_RE.replace(s, "\n\n")

    // 7. 剩余标签一律剥为纯文本；实体在最后统一解码
    s = ANY_TAG_RE.replace(s, " ")
    s = decodeEntities(s)

    // 8. 空白压缩
    s = SPACES_RE.replace(s, " ")
    s = BLANK_LINES_RE.replace(s, "\n\n")
    s = s.trim()

    // 9. 长度门控
    var truncated = false
    if (s.length > maxChars) {
        s = s.substring(0, maxChars)
        truncated = true
    }

    return NormalizedDoc(
        markdown = s,
        meta = NormalizeMeta(chars = s.length, degradedBlocks = degraded, truncated = truncated),
    )
}

/** 剥掉片段内所有标签（**不解码实体**——实体留到最后统一解码，避免 `&lt;` 变 `<` 后被误判为标签）。 */
private fun text(s: String): String = ANY_TAG_RE.replace(s, "").trim()

// ---- HTML 表 → GFM 表格（2026-12-27，渲染层 TableBlock 对位）----

/** 单行提取结果：cells + 是否整行 `<th>`（真表头判定）。 */
private class HtmlTableRow(val cells: List<String>, val headerLike: Boolean)

/** 完整表 HTML → GFM 表格文本；无有效行/列返回 null（调用方剥除降级）。
 *  形态契约（Rust parser.split_row 按 `|` 直切，**无 `\|` 转义**）：
 *  - 单元格字面 `|` 换全角 `｜`（直通会破坏列切分——变形不丢字，符合降级铁律）；
 *  - 单元格内嵌标签剥除 + 空白（含换行）压空格；
 *  - 首行整行 `<th>` 且存在数据行 → 作表头；否则空表头列（GFM 必须有 header 行，
 *    空表头不重复/不丢失任何数据行）；
 *  - 列数不齐按最大列补空；对齐属性忽略（一律 `---`，已知降级）。 */
private fun tableToGfm(tableHtml: String): String? {
    val rows = TABLE_ROW_RE.findAll(tableHtml).map { tr ->
        val cellMatches = TABLE_CELL_RE.findAll(tr.value).toList()
        // 空单元格保留占位（滤掉会列错位）；整行全空才剔除
        val cells = cellMatches.map { cellText(it.groupValues[2]) }
        HtmlTableRow(cells, headerLike = cellMatches.isNotEmpty() && cellMatches.all { it.groupValues[1] == "h" })
    }.filter { it.cells.any { c -> c.isNotEmpty() } }.toList()
    if (rows.isEmpty()) return null
    val cols = rows.maxOf { it.cells.size }
    fun pad(cells: List<String>): List<String> = List(cols) { cells.getOrElse(it) { "" } }
    val first = rows.first()
    val header: List<String>
    val body: List<HtmlTableRow>
    if (first.headerLike && rows.size > 1) {
        header = pad(first.cells)
        body = rows.drop(1)
    } else {
        header = pad(List(cols) { "" })
        body = rows
    }
    fun row(cells: List<String>): String = "| " + cells.joinToString(" | ") + " |"
    val lines = ArrayList<String>()
    lines.add(row(header))
    lines.add("| " + List(cols) { "---" }.joinToString(" | ") + " |")
    for (r in body) lines.add(row(pad(r.cells)))
    return lines.joinToString("\n")
}

/** 单元格文本：`<br>` 先转空格（剥标签前，防换行信息随标签丢失）→ 剥内嵌标签 →
 *  空白压空格 → 字面 `|` 换全角 `｜`（防列切分破坏）。 */
private fun cellText(s: String): String =
    text(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE).replace(s, " "))
        .replace(Regex("\\s+"), " ").replace("|", "｜").trim()
