package com.zzh.goodshare.core.composer

/** 单行形状种类（quick_note_line_shape.dart LineKind 镜像）。 */
enum class LineKind { PLAIN, HEADING, LIST, QUOTE, FENCE }

/** 单行解析结果（纯值对象）：一行只有一种身份（标题 ⊻ 列表 ⊻ 引用 ⊻ 围栏 ⊻ 正文）。
 *  [markerEnd] = 标记区末端（含尾随空白）= 正文起点 bodyStart（0 = 无标记）。 */
data class LineShape(
    val kind: LineKind,
    val level: Int = 0,
    val listKind: SpanListKind? = null,
    val done: Boolean = false,
    val markerEnd: Int = 0,
) {
    val isPlain get() = kind == LineKind.PLAIN
    val isHeading get() = kind == LineKind.HEADING
    val isList get() = kind == LineKind.LIST
    val isQuote get() = kind == LineKind.QUOTE
    val isFence get() = kind == LineKind.FENCE

    /** 正文起点（= markerEnd；纯文本行 0）。 */
    val bodyStart get() = markerEnd
}

// 与解析器同源正则（quick_note_line_shape.dart S0 纯搬迁，正则文本未改）。
val headingRe = Regex("^(#{1,6})\\s+")
val quoteRe = Regex("^\\s*>\\s?")
val fenceRe = Regex("^```(\\w*)\\s*\$")

/** 行首列表标记：无序 `[-*] ` 起手；有序 `<数字>[.)] ` 起手；勾选框 `[ ]`/`[x]`/`[X]`
 *  可裸写（2026-10-07 拍板）。三个捕获组全可选——由 [listMarkerOf] 补「三者至少命中一个」校验。 */
val listRe = Regex(
    "^\\s*(?:(?<bullet>[-*])[ \\t]+|(?<ord>\\d+)[.)][ \\t]+)?" +
        "(?<cb>\\[[ xX]\\])?[ \\t]*",
)

/** 剥骨架：[listRe] → 语义化标记；无标记返回 null。
 *  ⚠ done 只能来自尚未转换的行文本；转换完成后 done 只存活于上层状态，重扫必须自
 *  既有状态继承，禁止再从文本反推。 */
fun listMarkerOf(line: String): ListMarker? {
    val m = listRe.find(line) ?: return null
    val cb = m.groups["cb"]?.value
    val ord = m.groups["ord"]?.value
    val bullet = m.groups["bullet"]?.value
    // 三者全空 = 零宽匹配（普通行/空行）→ 不是列表标记
    if (cb == null && ord == null && bullet == null) return null
    // 优先级：勾选框 > 有序 > 无序（`1. [ ] 甲` 混合写法取待办，与详情页同源）
    val kind = when {
        cb != null -> SpanListKind.TODO
        ord != null -> SpanListKind.ORDERED
        else -> SpanListKind.BULLET
    }
    return ListMarker(kind, cb == "[x]" || cb == "[X]", m.range.last + 1)
}

/** 行首列表标记的解析结果：[end] = 需剥离的前缀长度（含尾随空白）。 */
data class ListMarker(val kind: SpanListKind, val done: Boolean, val end: Int)

/** 单行解析原语：文本行 → 结构形状。L1（活跃行即时层）与 L2（全局渲染层）必须共用
 *  本函数，禁止任何旁路正则。优先级：**标题优先**——标题行不再认列表（标题与列表互斥）。 */
fun parseLine(line: String): LineShape {
    headingRe.find(line)?.let { h ->
        return LineShape(
            kind = LineKind.HEADING,
            level = h.groupValues[1].length.coerceIn(1, 6),
            markerEnd = h.range.last + 1,
        )
    }
    listMarkerOf(line)?.let { mk ->
        return LineShape(kind = LineKind.LIST, listKind = mk.kind, done = mk.done, markerEnd = mk.end)
    }
    quoteRe.find(line)?.let { q ->
        return LineShape(kind = LineKind.QUOTE, markerEnd = q.range.last + 1)
    }
    fenceRe.find(line)?.let { f ->
        return LineShape(kind = LineKind.FENCE, markerEnd = f.range.last + 1)
    }
    return LineShape(kind = LineKind.PLAIN)
}
