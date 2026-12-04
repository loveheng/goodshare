package com.zzh.goodshare.ui.composer

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import com.zzh.goodshare.core.composer.InlineMark
import com.zzh.goodshare.core.composer.QuickNoteSpans
import com.zzh.goodshare.core.composer.SpanLevelRun

/** span 样式渲染（span_text_controller.dart buildSpanTextSpan 的 Compose 对位）：
 *  由纯文本 + 样式维度构建带样式 AnnotatedString 注入 BasicTextField 渲染管线——
 *  文字/光标/选择柄/换行同一次排版，结构性消灭叠层位移（英文粗体字宽差不再累积偏移）。
 *  性能红线：纯内存映射，禁在此做正则/解析——runs 增量随动全在上游完成。
 *  IME 组合下划线不在此处理：Compose 默认组合装饰保留（未重写组合渲染面）。
 *  行属性真相（2026-11-28 拍板）：plain 零标记——无隐藏区间、无显隐偏移补偿，渲染恒等映射。 */

/** 维度→SpanStyle（逐 mark 照录，与阅读态同源口径）。 */
fun spanStyleFor(mark: InlineMark, scheme: ColorScheme): SpanStyle = when (mark) {
    InlineMark.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
    InlineMark.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
    InlineMark.UNDERLINE -> SpanStyle(textDecoration = TextDecoration.Underline)
    InlineMark.CODE -> SpanStyle(fontFamily = FontFamily.Monospace, background = scheme.surfaceContainerHighest)
    InlineMark.LINK -> SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline)
    InlineMark.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
    InlineMark.HIGHLIGHT -> SpanStyle(background = scheme.secondaryContainer.copy(alpha = 0.5f))
    // 编辑态数学保持等宽源码渲染（不内嵌 Widget 预览，与 code 同质感）
    InlineMark.MATH -> SpanStyle(fontFamily = FontFamily.Monospace, background = scheme.surfaceContainerHighest)
}

/** 逐行档位字号（与详情页标题块同字级 token，不写裸字号 R7）。 */
fun levelFontSize(level: Int, typography: Typography) = when (level) {
    1 -> typography.titleLarge.fontSize
    2 -> typography.titleMedium.fontSize
    else -> null
}

/** 纯文本 + 样式维度 → 带样式 AnnotatedString：边界分段法——收集全部样式边界
 *  （行内 run / 行级档位 / 围栏代码）排序后逐段合成样式（段数 = 边界数，不随文本
 *  长度线性铺内存）。行属性真相：无隐藏区间（plain 零标记，无需显隐补偿）。 */
fun buildSpanAnnotatedString(
    plain: String,
    spans: QuickNoteSpans,
    scheme: ColorScheme,
    typography: Typography,
    baseStyle: TextStyle,
): AnnotatedString {
    if (plain.isEmpty()) return AnnotatedString(plain)
    val base = baseStyle.toSpanStyle()
    val cuts = sortedSetOf(0, plain.length)
    for (r in spans.runs) {
        cuts.add(r.start.coerceIn(0, plain.length)); cuts.add(r.end.coerceIn(0, plain.length))
    }
    for (r in spans.levelRuns) {
        if (r.level == 0) continue
        cuts.add(r.start.coerceIn(0, plain.length)); cuts.add(r.end.coerceIn(0, plain.length))
    }
    for (c in spans.codeRuns) {
        cuts.add(c.start.coerceIn(0, plain.length)); cuts.add(c.end.coerceIn(0, plain.length))
    }
    val boundaries = cuts.toList()
    return buildAnnotatedString {
        var i = 0
        while (i < boundaries.size - 1) {
            val s = boundaries[i]
            val e = boundaries[i + 1]
            if (e <= s) {
                i++
                continue
            }
            var seg = base
            for (l in spans.levelRuns) {
                if (l.level == 0 || l.start > s || l.end < e) continue
                val fontSize = levelFontSize(l.level, typography)
                if (fontSize != null) {
                    seg = seg.merge(SpanStyle(fontSize = fontSize, fontWeight = FontWeight.SemiBold))
                }
            }
            for (r in spans.runs) {
                if (r.start > s || r.end < e) continue
                seg = seg.merge(spanStyleFor(r.mark, scheme))
            }
            for (c in spans.codeRuns) {
                if (c.start > s || c.end < e) continue
                seg = seg.merge(spanStyleFor(InlineMark.CODE, scheme))
            }
            withStyle(seg) { append(plain.substring(s, e)) }
            i++
        }
    }
}
