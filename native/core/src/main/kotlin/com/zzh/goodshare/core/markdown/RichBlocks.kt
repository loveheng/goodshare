package com.zzh.goodshare.core.markdown

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonParser

/** Rust 核心导出的块树 JSON → Kotlin 模型（RichBlocks/RichBlocks.kt 逐字镜像）。
 *
 *  SSOT：rich_text 兄弟仓 `lib/src/ast_json.dart`（解码器与 Rust ast.rs 1:1）。
 *  serde 形态（2026-11-19 fuzz 实证口径）：枚举**外部标签** `{"Heading":{"level":1,...}}`；
 *  **单元变体**（Divider）序列化为裸字符串 `"Divider"`。未知块/行内变体降级为
 *  空段落/空文本（与降级铁律一致：不崩不丢——内容级降级由 Rust 解析器承担，
 *  解码层只防跨版本变体漂移）。解析本体走 rt_parse_to_json（T1.7 方案 B，
 *  禁另起解析实现），本文件只做 JSON→模型解码。 */

/** 行内节点（Dart InlineNode 镜像）。 */
sealed class InlineNode {
    /** 纯文本（含转义还原后的字面）。 */
    data class InlineText(val text: String) : InlineNode()

    data class InlineStrong(val children: List<InlineNode>) : InlineNode()
    data class InlineEm(val children: List<InlineNode>) : InlineNode()
    data class InlineUnderline(val children: List<InlineNode>) : InlineNode()

    /** 行内码（无 tap，区别于链接）。 */
    data class InlineCode(val code: String) : InlineNode()

    /** 链接（渲染不可点；autolink=true = GFM 角括号/裸链接形态，序列化直出 url）。 */
    data class InlineLink(val label: String, val url: String, val autolink: Boolean) : InlineNode()

    data class InlineStrikethrough(val children: List<InlineNode>) : InlineNode()
    data class InlineHighlight(val children: List<InlineNode>) : InlineNode()

    /** 行内数学（`$…$` 源码）。 */
    data class InlineMath(val source: String) : InlineNode()
}

/** 块节点（Dart RichBlock 镜像）。 */
sealed class RichBlock {
    data class HeadingBlock(val level: Int, val inline: List<InlineNode>) : RichBlock()
    data class ParagraphBlock(val inline: List<InlineNode>) : RichBlock()
    data class QuoteBlock(val children: List<RichBlock>) : RichBlock()
    data class ListBlock(val ordered: Boolean, val items: List<ListItem>) : RichBlock()
    data class CodeBlock(val code: String, val language: String?) : RichBlock()
    object DividerBlock : RichBlock()
    data class ImageBlock(val url: String, val alt: String) : RichBlock()
    data class AudioBlock(val url: String, val label: String) : RichBlock()
    data class VideoBlock(val url: String, val label: String) : RichBlock()

    /** 块级数学（`$$…$$` 源码）。 */
    data class MathBlock(val source: String) : RichBlock()
    data class TableBlock(
        val header: List<String>,
        val rows: List<List<String>>,
        val align: List<TableAlign>?,
    ) : RichBlock()
}

/** 列表项：多行（首行 + ≥2 空格缩进续行）；done 非 null = 待办行。 */
data class ListItem(
    val lines: List<List<InlineNode>>,
    val done: Boolean?,
)

enum class TableAlign { LEFT, CENTER, RIGHT }

object RichBlocks {

    /** 块树 JSON → 模型列表（非数组输入返回空表，ast_json.dart 同口径）。 */
    fun decode(json: String): List<RichBlock> {
        val root = JsonParser.parseString(json)
        if (!root.isJsonArray) return emptyList()
        return decode(root.asJsonArray)
    }

    fun decode(arr: JsonArray): List<RichBlock> =
        (0 until arr.size()).map { decodeEntry(arr.get(it)) }

    /** 单元素分发：裸字符串 = serde 单元变体（仅 Divider）；Map = 带参变体。 */
    private fun decodeEntry(e: JsonElement): RichBlock {
        if (e.isJsonPrimitive) {
            // 裸字符串：现行只有 "Divider"；其余未知单元变体降级空段落
            return if (e.asString == "Divider") RichBlock.DividerBlock else emptyParagraph()
        }
        if (!e.isJsonObject) return emptyParagraph()
        val obj = e.asJsonObject
        if (obj.size() != 1) return emptyParagraph()
        val entry = obj.entrySet().first()
        val name = entry.key
        val p = entry.value
        return when (name) {
            "Heading" -> RichBlock.HeadingBlock(
                level = p.asJsonObject.get("level").asInt,
                inline = decodeInlines(p.asJsonObject.getAsJsonArray("inline")),
            )
            "Paragraph" -> RichBlock.ParagraphBlock(decodeInlines(p.asJsonArray))
            "Quote" -> RichBlock.QuoteBlock(decode(p.asJsonArray))
            "List" -> {
                val o = p.asJsonObject
                RichBlock.ListBlock(
                    ordered = o.get("ordered").asBoolean,
                    items = o.getAsJsonArray("items").map { decodeItem(it) },
                )
            }
            "CodeBlock" -> RichBlock.CodeBlock(
                code = p.asJsonObject.get("code").asString,
                language = p.asJsonObject.get("language")?.takeIf { it.isJsonPrimitive }?.asString,
            )
            "Divider" -> RichBlock.DividerBlock
            "Image" -> RichBlock.ImageBlock(
                url = p.asJsonObject.get("url").asString,
                alt = p.asJsonObject.get("alt")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
            )
            "Audio" -> RichBlock.AudioBlock(
                url = p.asJsonObject.get("url").asString,
                label = p.asJsonObject.get("label")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
            )
            "Video" -> RichBlock.VideoBlock(
                url = p.asJsonObject.get("url").asString,
                label = p.asJsonObject.get("label")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
            )
            // MathBlock payload 即源码字符串（非 Map）
            "MathBlock" -> RichBlock.MathBlock(p.asString)
            "Table" -> {
                val o = p.asJsonObject
                RichBlock.TableBlock(
                    header = o.getAsJsonArray("header").map { it.asString },
                    rows = o.getAsJsonArray("rows").map { r -> r.asJsonArray.map { it.asString } },
                    align = o.get("align")?.takeIf { it.isJsonArray }
                        ?.asJsonArray?.map { decodeAlign(it.asString) },
                )
            }
            // 未知块降级为段落（ast_json.dart 同口径：不崩不丢）
            else -> emptyParagraph()
        }
    }

    private fun decodeItem(e: JsonElement): ListItem {
        val o = e.asJsonObject
        return ListItem(
            lines = o.getAsJsonArray("lines").map { l -> decodeInlines(l.asJsonArray) },
            done = o.get("done")?.takeIf { it.isJsonPrimitive }?.let {
                when (it.asString) {
                    // serde 可选 bool：true/false 原生形态；防御字符串 "true"/"false"
                    "true" -> true
                    "false" -> false
                    else -> it.asBoolean
                }
            },
        )
    }

    private fun decodeInline(e: JsonElement): InlineNode {
        if (!e.isJsonObject || e.asJsonObject.size() != 1) return InlineNode.InlineText("")
        val entry = e.asJsonObject.entrySet().first()
        val name = entry.key
        val p = entry.value
        return when (name) {
            "Text" -> InlineNode.InlineText(p.asString)
            "Strong" -> InlineNode.InlineStrong(decodeInlines(p.asJsonArray))
            "Em" -> InlineNode.InlineEm(decodeInlines(p.asJsonArray))
            "Underline" -> InlineNode.InlineUnderline(decodeInlines(p.asJsonArray))
            "Code" -> InlineNode.InlineCode(p.asString)
            "Link" -> InlineNode.InlineLink(
                label = p.asJsonObject.get("label").asString,
                url = p.asJsonObject.get("url").asString,
                autolink = p.asJsonObject.get("autolink")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
            )
            "Strikethrough" -> InlineNode.InlineStrikethrough(decodeInlines(p.asJsonArray))
            "Highlight" -> InlineNode.InlineHighlight(decodeInlines(p.asJsonArray))
            "Math" -> InlineNode.InlineMath(p.asString)
            else -> InlineNode.InlineText("")
        }
    }

    private fun decodeInlines(arr: JsonArray?): List<InlineNode> =
        arr?.map { decodeInline(it) } ?: emptyList()

    private fun decodeAlign(s: String): TableAlign = when (s) {
        "Center" -> TableAlign.CENTER
        "Right" -> TableAlign.RIGHT
        else -> TableAlign.LEFT
    }

    private fun emptyParagraph(): RichBlock = RichBlock.ParagraphBlock(listOf(InlineNode.InlineText("")))
}
