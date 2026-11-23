package com.zzh.goodshare.ui.components.richtext

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.unit.sp
import com.zzh.goodshare.core.markdown.InlineNode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 渲染结构断言（T4.8 三层护栏之③「阅读态双渲染断言」的 Compose 面：
 *  test/underline_roundtrip_test.dart 层③「落库 md 渲染出 TextDecoration.underline
 *  等真实样式在树」对位——断言 buildRichInlineSpans 产物的 SpanStyle 结构）。
 *  层① codec 往返 = :core RichBlocksRoundTripTest；层② 编辑组件播种 = T4.11
 *  编辑器内核同轮锁全（报位留痕 todos T4.8）。 */
class RichInlineSpansTest {

    private val scheme = darkColorScheme()
    private val base = TextStyle(fontSize = 16.sp)

    @Test
    fun `underline 节点携带真实装饰样式在串`() {
        val nodes = listOf<InlineNode>(
            InlineNode.InlineUnderline(listOf(InlineNode.InlineText("abc"))),
            InlineNode.InlineText(" def"),
        )
        val s = buildRichInlineSpans(nodes, base, scheme)
        assertEquals("abc def", s.text)
        val underline = s.spanStyles.any {
            it.item.textDecoration == TextDecoration.Underline && it.start == 0 && it.end == 3
        }
        assertTrue("下划线装饰必须真实落在携带文字的区间上", underline)
    }

    @Test
    fun `strong 斜体删除线高亮样式各就位`() {
        val nodes = listOf<InlineNode>(
            InlineNode.InlineStrong(listOf(InlineNode.InlineText("粗"))),
            InlineNode.InlineEm(listOf(InlineNode.InlineText("斜"))),
            InlineNode.InlineStrikethrough(listOf(InlineNode.InlineText("删"))),
            InlineNode.InlineHighlight(listOf(InlineNode.InlineText("亮"))),
        )
        val s = buildRichInlineSpans(nodes, base, scheme)
        assertEquals("粗斜删亮", s.text)
        assertTrue(s.spanStyles.any { it.item.fontWeight == FontWeight.W700 })
        assertTrue(s.spanStyles.any { it.item.fontStyle == androidx.compose.ui.text.font.FontStyle.Italic })
        assertTrue(s.spanStyles.any { it.item.textDecoration == TextDecoration.LineThrough })
        assertTrue(s.spanStyles.any { it.item.background == scheme.secondaryContainer.copy(alpha = 0.5f) })
    }

    @Test
    fun `链接 primary 下划线不可点且 url 进不了可见文本`() {
        val nodes = listOf<InlineNode>(
            InlineNode.InlineLink(label = "官网", url = "https://a.com", autolink = false),
        )
        val s = buildRichInlineSpans(nodes, base, scheme)
        // 可见文本只含 label（url 由 MCP/块通道承载——数据无损防线在 runs 层，渲染侧不展示）
        assertEquals("官网", s.text)
        assertTrue(
            s.spanStyles.any {
                it.item.color == scheme.primary && it.item.textDecoration == TextDecoration.Underline
            },
        )
    }

    @Test
    fun `行内码与行内数学占位注册且替代文本入串`() {
        val nodes = listOf<InlineNode>(
            InlineNode.InlineCode("code"),
            InlineNode.InlineText("+"),
            InlineNode.InlineMath("x^2"),
        )
        val ids = mutableListOf<Pair<String, InlineNode>>()
        val s = buildRichInlineSpans(nodes, base, scheme) { id, node -> ids.add(id to node) }
        // 替代文本入串（无障碍/复制基线）；id 单遍分配 code0/math0
        assertEquals("code+x^2", s.text)
        assertEquals(listOf("code0", "math0"), ids.map { it.first })
    }
}
