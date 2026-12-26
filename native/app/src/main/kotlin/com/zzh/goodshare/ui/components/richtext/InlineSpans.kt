package com.zzh.goodshare.ui.components.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.markdown.InlineNode

/** 行内节点 → AnnotatedString + InlineTextContent（rich_text_view.dart `_span` 逐字对位）。
 *
 *  行内码/行内数学走 InlineTextContent（对位 Flutter WidgetSpan）：占位尺寸经
 *  TextMeasurer 实测（InlineTextContent 须定值占位）。**构件池注记（2026-11-22）**：
 *  本机构件池 androidx.compose.ui:ui-text 缺 InlineTextContent 类（官方 1.7.6 直拉同缺，
 *  疑镜像分发不完整），真身在 `androidx.compose.foundation.text.InlineTextContent`——
 *  占位对齐枚举同缺 TextMiddle，用 TextCenter（居中对齐语义最近邻，WidgetSpan middle
 *  对位）。行内码 Tag 形态（§3.5 定标）：surfaceContainerHighest 底 + 圆角 4dp +
 *  水平内边距 3dp 垂直 1dp + monospace + primary 文字；无 tap，区别于链接。链接：
 *  primary 色 + 下划线，**不可点**（不引 url_launcher 口径；per-range semanticsLabel
 *  Compose 无直对位——丢失点注记清单项）。下划线/删除线装饰：Flutter「装饰必须下发
 *  到叶 span」是 Flutter 引擎 quirk（2026-10-04 真机实证）；Compose SpanStyle 按区间
 *  生效天然覆盖子树，语义等价（携带文字的区间直接持有装饰）。行内数学降级底线 =
 *  monospace 源码原样（降级铁律：不崩不丢内容），JLatexMath 升级面见 MathRender.kt。 */

/** 行内渲染模型：正文串 + 行内内容表（单遍同构构建，id 天然对位防漂移）。 */
@Immutable
class RichInlineModel(
    val text: AnnotatedString,
    val content: Map<String, InlineTextContent>,
)

/** 纯函数面：行内串构建 + 行内内容回调（同遍同 id 分配）。渲染结构断言（护栏③）
 *  直接断言本函数产物的 SpanStyle 结构（onInline 传 null 即纯串面，JVM 无字体管线可跑）。 */
fun buildRichInlineSpans(
    nodes: List<InlineNode>,
    base: TextStyle,
    scheme: ColorScheme,
    onInline: ((id: String, node: InlineNode) -> Unit)? = null,
): AnnotatedString {
    var codeIdx = 0
    var mathIdx = 0
    return buildAnnotatedString {
        fun appendNodes(list: List<InlineNode>) {
            for (n in list) {
                when (n) {
                    is InlineNode.InlineText -> append(n.text)

                    is InlineNode.InlineStrong -> {
                        pushStyle(SpanStyle(fontWeight = FontWeight.W700))
                        appendNodes(n.children)
                        pop()
                    }

                    is InlineNode.InlineEm -> {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        appendNodes(n.children)
                        pop()
                    }

                    is InlineNode.InlineUnderline -> {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                        appendNodes(n.children)
                        pop()
                    }

                    is InlineNode.InlineStrikethrough -> {
                        pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                        appendNodes(n.children)
                        pop()
                    }

                    is InlineNode.InlineHighlight -> {
                        pushStyle(
                            SpanStyle(background = scheme.secondaryContainer.copy(alpha = 0.5f)),
                        )
                        appendNodes(n.children)
                        pop()
                    }

                    is InlineNode.InlineCode -> {
                        val id = "code${codeIdx++}"
                        onInline?.invoke(id, n)
                        appendInlineContent(id, n.code)
                    }

                    is InlineNode.InlineLink -> {
                        pushStyle(
                            SpanStyle(
                                color = scheme.primary,
                                textDecoration = TextDecoration.Underline,
                            ),
                        )
                        append(n.label)
                        pop()
                    }

                    is InlineNode.InlineMath -> {
                        val id = "math${mathIdx++}"
                        onInline?.invoke(id, n)
                        appendInlineContent(id, n.source)
                    }
                }
            }
        }
        appendNodes(nodes)
    }
}

/** 跨离组行内模型注册表（2026-12-20 滑动手感优化 A）：rememberRichInline 重建时对
 *  每个行内码/数学节点跑 TextMeasurer.measure（完整文本布局，毫秒级）——LazyColumn
 *  离组 dispose 摧毁 remember，回滚=可见块全量重测量（长文滑动跟手差的主因之一）。
 *  锚 nodes 列表（解析块在 bodyText 生命周期内稳定；模型是内容纯函数，结构化等值
 *  键安全）跨离组存活；base 结构化等值 + scheme 实例同一双校验，主题切换自动失效
 *  重建。WeakHashMap 随块生命周期回收；组合主线程独占访问，无需加锁。 */
private class InlineModelEntry(val base: TextStyle, val scheme: ColorScheme, val model: RichInlineModel)

private val inlineModelRegistry = java.util.WeakHashMap<List<InlineNode>, InlineModelEntry>()

@Composable
fun rememberRichInline(nodes: List<InlineNode>, base: TextStyle): RichInlineModel {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(nodes, base, scheme) {
        val cached = inlineModelRegistry[nodes]
        if (cached != null && cached.base == base && cached.scheme === scheme) {
            cached.model
        } else {
            val content = mutableMapOf<String, InlineTextContent>()
            val text = buildRichInlineSpans(nodes, base, scheme) { id, node ->
                content[id] = makeInlineContent(node, base, scheme, measurer, density)
            }
            val model = RichInlineModel(text, content)
            inlineModelRegistry[nodes] = InlineModelEntry(base, scheme, model)
            model
        }
    }
}

private fun makeInlineContent(
    node: InlineNode,
    base: TextStyle,
    scheme: ColorScheme,
    measurer: TextMeasurer,
    density: Density,
): InlineTextContent = when (node) {
    is InlineNode.InlineCode -> {
        val layout = measurer.measure(
            AnnotatedString(node.code),
            TextStyle(fontFamily = FontFamily.Monospace, fontSize = base.fontSize),
        )
        val w = with(density) { (layout.size.width + 6.dp.roundToPx()).toSp() }
        val h = with(density) { (layout.size.height + 2.dp.roundToPx()).toSp() }
        InlineTextContent(Placeholder(w, h, PlaceholderVerticalAlign.TextCenter)) {
            Box(
                Modifier
                    .background(scheme.surfaceContainerHighest, RoundedCornerShape(4.dp))
                    .padding(horizontal = 3.dp, vertical = 1.dp),
            ) {
                Text(
                    node.code,
                    style = base.copy(fontFamily = FontFamily.Monospace, color = scheme.primary),
                )
            }
        }
    }

    is InlineNode.InlineMath -> {
        val layout = measurer.measure(
            AnnotatedString(node.source),
            TextStyle(fontFamily = FontFamily.Monospace, fontSize = base.fontSize),
        )
        val w = with(density) { layout.size.width.toSp() }
        val h = with(density) { layout.size.height.toSp() }
        InlineTextContent(Placeholder(w, h, PlaceholderVerticalAlign.TextCenter)) {
            Text(
                node.source,
                style = base.copy(
                    fontFamily = FontFamily.Monospace,
                    color = scheme.onSurfaceVariant,
                ),
            )
        }
    }

    else -> throw IllegalStateException("非行内内容节点: $node")
}
