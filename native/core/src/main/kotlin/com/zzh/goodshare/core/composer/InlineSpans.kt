package com.zzh.goodshare.core.composer

/** 源 md 行内文本的样式化投影：[plain]（标记剥除后的纯文本）+ [runs]。
 *  markdown_subset.dart InlineSpans 镜像。 */
class InlineSpans(val plain: String, val runs: List<InlineRun>)

/** 行内解析事件：要么是一段行内码/数学，要么是一处正则命中。 */
private class InlineEvent(
    val start: Int,
    val end: Int,
    val code: String? = null,
    val match: MatchResult? = null,
    val math: String? = null,
)

/** 源 md 行内文本的样式化投影（markdown_subset.dart inlineSpansOf 逐字镜像）：
 *  [InlineSpans.plain] 必须与 inlineToPlain(parseInline(source)) 逐字符一致（同源护栏，
 *  单测锁定）——样式化编辑层的输入层与渲染层都以 [plain] 为唯一文本，两层零位移。
 *  分支顺序/转义/不闭合降级语义与 parseInline 镜像，改一处必改另一处。 */
fun inlineSpansOf(source: String): InlineSpans {
    val buf = StringBuilder()
    val runs = mutableListOf<InlineRun>()
    val active = LinkedHashSet<InlineMark>()

    fun emit(plain: String, url: String? = null) {
        if (plain.isEmpty()) return
        val start = buf.length
        buf.append(plain)
        for (m in active) {
            runs.add(InlineRun(start, buf.length, m, url))
        }
    }

    // 分支顺序与分组号与 parseInline 严格镜像（lesson：插分支必同步分组号）
    fun walk(text: String) {
        val codeSpans = extractCode(text)
        val mathSpans = extractMath(text)
        val events = mutableListOf<InlineEvent>()
        for (c in codeSpans) {
            events.add(InlineEvent(c.first, c.second, code = c.third))
        }
        for (m in mathSpans) {
            if (codeSpans.any { m.first < it.second && it.first < m.second }) continue
            events.add(InlineEvent(m.first, m.second, math = m.third))
        }
        for (m in inlinePattern.findAll(text)) {
            if (codeSpans.any { m.range.first < it.second && it.first < m.range.last + 1 }) continue
            if (mathSpans.any { m.range.first < it.second && it.first < m.range.last + 1 }) continue
            events.add(InlineEvent(m.range.first, m.range.last + 1, match = m))
        }
        events.sortBy { it.start }

        var pos = 0
        for (ev in events) {
            if (ev.start > pos) emit(text.substring(pos, ev.start))
            if (ev.math != null) {
                active.add(InlineMark.MATH)
                emit(ev.math)
                active.remove(InlineMark.MATH)
            } else if (ev.code != null) {
                active.add(InlineMark.CODE)
                emit(ev.code)
                active.remove(InlineMark.CODE)
            } else {
                val m = ev.match!!
                when {
                    m.groups[1] != null -> emit(m.groups[1]!!.value)
                    m.groups[2] != null -> {
                        active.add(InlineMark.LINK)
                        emit(m.groups[2]!!.value, m.groups[2]!!.value)
                        active.remove(InlineMark.LINK)
                    }
                    m.groups[4] != null -> {
                        active.add(InlineMark.BOLD)
                        active.add(InlineMark.ITALIC)
                        walk(m.groups[4]!!.value)
                        active.remove(InlineMark.ITALIC)
                        active.remove(InlineMark.BOLD)
                    }
                    m.groups[6] != null -> {
                        active.add(InlineMark.BOLD)
                        walk(m.groups[6]!!.value)
                        active.remove(InlineMark.BOLD)
                    }
                    m.groups[8] != null -> {
                        active.add(InlineMark.ITALIC)
                        walk(m.groups[8]!!.value)
                        active.remove(InlineMark.ITALIC)
                    }
                    m.groups[9] != null -> {
                        active.add(InlineMark.UNDERLINE)
                        walk(m.groups[9]!!.value)
                        active.remove(InlineMark.UNDERLINE)
                    }
                    m.groups[10] != null -> {
                        active.add(InlineMark.STRIKETHROUGH)
                        walk(m.groups[10]!!.value)
                        active.remove(InlineMark.STRIKETHROUGH)
                    }
                    m.groups[11] != null -> {
                        active.add(InlineMark.HIGHLIGHT)
                        walk(m.groups[11]!!.value)
                        active.remove(InlineMark.HIGHLIGHT)
                    }
                    m.groups[12] != null -> {
                        active.add(InlineMark.LINK)
                        emit(unescapeInline(m.groups[12]!!.value), m.groups[13]?.value ?: "")
                        active.remove(InlineMark.LINK)
                    }
                }
            }
            pos = ev.end
        }
        if (pos < text.length) emit(text.substring(pos))
    }

    walk(source)
    return InlineSpans(buf.toString(), runs)
}
