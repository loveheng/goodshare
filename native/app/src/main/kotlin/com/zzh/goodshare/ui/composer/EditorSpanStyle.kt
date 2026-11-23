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
import com.zzh.goodshare.core.composer.parseLine
import com.zzh.goodshare.core.composer.QuickNoteSpans
import com.zzh.goodshare.core.composer.revealAt
import com.zzh.goodshare.core.composer.SpanLevelRun

/** span 样式渲染（span_text_controller.dart buildSpanTextSpan 的 Compose 对位）：
 *  由纯文本 + 样式维度构建带样式 AnnotatedString 注入 BasicTextField 渲染管线——
 *  文字/光标/选择柄/换行同一次排版，结构性消灭叠层位移（英文粗体字宽差不再累积偏移）。
 *  性能红线：纯内存映射，禁在此做正则/解析——runs 增量随动全在上游完成。
 *  IME 组合下划线不在此处理：Compose 默认组合装饰保留（未重写组合渲染面）。 */

/** 标记区隐藏区间（整段一次求值，O(文本)）：谓词 false 且该行有标记 → 隐藏
 *  [行首, markerEnd)，**透明占位**（保留宽度、不动字号，§4.5）。
 *  2026-10-08 拍板：标题标记回归隐藏态（faint 通道保留恒空，实然照录）；
 *  控制器侧显隐谓词恒非冻结（frozen:false 无 latch——实然）。 */
fun hiddenMarkerRanges(text: String, caret: Int): List<Pair<Int, Int>> {
    val hidden = mutableListOf<Pair<Int, Int>>()
    var pos = 0
    for (line in text.split("\n")) {
        val start = pos
        pos += line.length + 1
        if (line.isEmpty()) continue
        val shape = parseLine(line)
        if (shape.isPlain || shape.markerEnd <= 0) continue
        val c = caret.coerceIn(0, text.length)
        val revealed = revealAt(text, c, frozen = false, heldValue = false) && c in start..(start + line.length)
        if (revealed) continue
        hidden.add(start to (start + shape.markerEnd))
    }
    return hidden
}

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
 *  （行内 run / 行级档位 / 围栏代码 / 隐藏标记区间端点）排序后逐段合成样式
 *  （段数 = 边界数，不随文本长度线性铺内存）。重叠段样式合成优先级：行级档位
 *  （字号+w600）< 行内 mark < 隐藏（恒全透明占位保留宽度，§4.5）。 */
fun buildSpanAnnotatedString(
    plain: String,
    spans: QuickNoteSpans,
    caret: Int,
    scheme: ColorScheme,
    typography: Typography,
    baseStyle: TextStyle,
): AnnotatedString {
    if (plain.isEmpty()) return AnnotatedString(plain)
    // 隐藏掩码（2026-10-08 拍板：标题与列表同口径透明隐藏）
    val hidden = BooleanArray(plain.length)
    for ((s, e) in hiddenMarkerRanges(plain, caret)) {
        for (i in s until minOf(e, plain.length)) hidden[i] = true
    }
    // 边界集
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
    val base = baseStyle.toSpanStyle()
    return buildAnnotatedString {
        var i = 0
        while (i < boundaries.size - 1) {
            val s = boundaries[i]
            val e = boundaries[i + 1]
            if (e <= s) {
                i++
                continue
            }
            val text = plain.substring(s, e)
            val style = if (hidden[s]) {
                // 透明占位：保留宽度与字号，仅隐色（不动字号，R7）
                SpanStyle(color = Color.Transparent, textDecoration = TextDecoration.None, background = Color.Transparent)
            } else {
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
                seg
            }
            withStyle(style) { append(text) }
            i++
        }
    }
}
