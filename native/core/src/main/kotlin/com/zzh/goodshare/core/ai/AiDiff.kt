package com.zzh.goodshare.core.ai

/** 差异类型（ai-writeback-revert §7：Inline Diff 绿增 / 红删）。 */
enum class DiffKind { EQUAL, INSERT, DELETE }

/** 行内片段：一次 diff 的最小着色单元。 */
data class DiffSpan(val text: String, val kind: DiffKind)

/** 一行差异（含若干行内片段）。整行新增 / 删除时只有一片；「改」行由相邻的一删一增两行表达。 */
data class DiffLine(val spans: List<DiffSpan>, val kind: DiffKind)

/** diff 结果：行序列 + 变更概览统计 + 首个差异行下标（自动滚动定位用）。 */
data class AiDiffResult(
    val lines: List<DiffLine>,
    /** 新增 / 删除字符数（概览口径：整行变更按整行长计）。 */
    val added: Int,
    val deleted: Int,
    /** 首个差异行下标；-1 = 两侧完全一致。 */
    val firstDiff: Int,
) {
    val hasDiff: Boolean get() = firstDiff >= 0

    /** 变更概览（悬浮条统计用；无差异也给出明确说法，不静默留空）。 */
    val summary: String
        get() = if (hasDiff) "新增 $added 字 · 删除 $deleted 字" else "与你的版本一致"
}

/** LCS 单元格上限（性能防线）：行/词元级 LCS 是 O(n·m)，超限一律退化为
 *  「公共前后缀裁剪 + 整段替换」，数万字长文不会把 UI 卡死——与本项目
 *  「长文本不许有 O(n²) 交互路径」的口径一致。 */
const val AI_LCS_CELL_CAP = 250_000

/** 词元级行内 diff 的单行长度上限（超此值整行标变更，不细究行内）。 */
const val AI_INLINE_MAX_CHARS = 4_000

/** 一次 LCS 对齐的操作（保留文本，供上层组装）。 */
private data class DiffOp(val kind: DiffKind, val text: String)

/** 文本差异：`before`（基线）↔ `after`（当前）的行级 + 行内词元级 diff。
 *
 *  两阶段：先按行 LCS 对齐（行数少、代价低），再只对**成对的改动行**做
 *  词元级 LCS（中文按字切分，英文按词切分）——既给出可读的行内着色，
 *  又把最贵的运算圈在单行内。 */
fun computeAiDiff(before: String, after: String): AiDiffResult {
    val a = before.split("\n")
    val b = after.split("\n")
    val ops = lcsOps(a, b, cap = AI_LCS_CELL_CAP)
    val lines = mutableListOf<DiffLine>()
    var added = 0
    var deleted = 0
    var i = 0
    while (i < ops.size) {
        val op = ops[i]
        if (op.kind == DiffKind.EQUAL) {
            lines.add(DiffLine(listOf(DiffSpan(op.text, DiffKind.EQUAL)), DiffKind.EQUAL))
            i++
            continue
        }
        // 一段连续的删 + 一段连续的增：按行位置两两配对做行内 diff，剩余各自成行。
        val dels = mutableListOf<String>()
        val inss = mutableListOf<String>()
        while (i < ops.size && ops[i].kind == DiffKind.DELETE) {
            dels.add(ops[i].text)
            i++
        }
        while (i < ops.size && ops[i].kind == DiffKind.INSERT) {
            inss.add(ops[i].text)
            i++
        }
        val pairs = minOf(dels.size, inss.size)
        for (t in 0 until pairs) {
            val (delSpans, insSpans) = inlineDiff(dels[t], inss[t])
            lines.add(DiffLine(delSpans, DiffKind.DELETE))
            lines.add(DiffLine(insSpans, DiffKind.INSERT))
        }
        for (t in pairs until dels.size) {
            lines.add(DiffLine(listOf(DiffSpan(dels[t], DiffKind.DELETE)), DiffKind.DELETE))
        }
        for (t in pairs until inss.size) {
            lines.add(DiffLine(listOf(DiffSpan(inss[t], DiffKind.INSERT)), DiffKind.INSERT))
        }
        for (d in dels) {
            deleted += d.length
        }
        for (s in inss) {
            added += s.length
        }
    }
    return AiDiffResult(
        lines = lines,
        added = added,
        deleted = deleted,
        firstDiff = lines.indexOfFirst { it.kind != DiffKind.EQUAL },
    )
}

/** 通用 LCS diff：产出 equal/delete/insert 操作序列。
 *
 *  [cap] 超限（n·m 太大）时退化为公共前后缀裁剪 + 整段替换——保住了
 *  「不卡死」，代价是超长文本的 diff 粒度变粗（有界降级，非静默失败）。 */
private fun lcsOps(a: List<String>, b: List<String>, cap: Int): List<DiffOp> {
    val n = a.size
    val m = b.size
    // Dart int 是 64 位；Kotlin Int 乘积会溢出成负数误走 LCS 路径，对齐用 Long 判界。
    if (n.toLong() * m > cap) return coarseOps(a, b)
    val lcs = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            lcs[i][j] = if (a[i] == b[j]) lcs[i + 1][j + 1] + 1
            else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }
    }
    val ops = mutableListOf<DiffOp>()
    var i = 0
    var j = 0
    while (i < n && j < m) {
        when {
            a[i] == b[j] -> {
                ops.add(DiffOp(DiffKind.EQUAL, a[i]))
                i++
                j++
            }
            lcs[i + 1][j] >= lcs[i][j + 1] -> {
                ops.add(DiffOp(DiffKind.DELETE, a[i]))
                i++
            }
            else -> {
                ops.add(DiffOp(DiffKind.INSERT, b[j]))
                j++
            }
        }
    }
    while (i < n) {
        ops.add(DiffOp(DiffKind.DELETE, a[i]))
        i++
    }
    while (j < m) {
        ops.add(DiffOp(DiffKind.INSERT, b[j]))
        j++
    }
    return ops
}

/** 粗粒度降级：公共前后缀之外的部分整段判为「删 + 增」。 */
private fun coarseOps(a: List<String>, b: List<String>): List<DiffOp> {
    val short = minOf(a.size, b.size)
    var p = 0
    while (p < short && a[p] == b[p]) {
        p++
    }
    var s = 0
    while (s < short - p && a[a.size - 1 - s] == b[b.size - 1 - s]) {
        s++
    }
    val ops = mutableListOf<DiffOp>()
    for (i in 0 until p) ops.add(DiffOp(DiffKind.EQUAL, a[i]))
    for (i in p until a.size - s) ops.add(DiffOp(DiffKind.DELETE, a[i]))
    for (i in p until b.size - s) ops.add(DiffOp(DiffKind.INSERT, b[i]))
    for (i in 0 until s) ops.add(DiffOp(DiffKind.EQUAL, a[a.size - s + i]))
    return ops
}

/** 行内 diff：返回（删除侧片段, 新增侧片段）——两侧都保留 equal 部分，
 *  使红/绿两行各自都能通读，而不是只剩被改动的那几个字。 */
private fun inlineDiff(a: String, b: String): Pair<List<DiffSpan>, List<DiffSpan>> {
    if (a.isEmpty() || b.isEmpty() ||
        a.length > AI_INLINE_MAX_CHARS || b.length > AI_INLINE_MAX_CHARS
    ) {
        return listOf(DiffSpan(a, DiffKind.DELETE)) to listOf(DiffSpan(b, DiffKind.INSERT))
    }
    val ta = diffTokens(a)
    val tb = diffTokens(b)
    if (ta.size.toLong() * tb.size > AI_LCS_CELL_CAP) {
        return listOf(DiffSpan(a, DiffKind.DELETE)) to listOf(DiffSpan(b, DiffKind.INSERT))
    }
    val del = mutableListOf<DiffSpan>()
    val ins = mutableListOf<DiffSpan>()
    for (op in lcsOps(ta, tb, cap = AI_LCS_CELL_CAP)) {
        when (op.kind) {
            DiffKind.EQUAL -> {
                appendSpan(del, op.text, DiffKind.EQUAL)
                appendSpan(ins, op.text, DiffKind.EQUAL)
            }
            DiffKind.DELETE -> appendSpan(del, op.text, DiffKind.DELETE)
            DiffKind.INSERT -> appendSpan(ins, op.text, DiffKind.INSERT)
        }
    }
    if (del.isEmpty()) del.add(DiffSpan(a, DiffKind.DELETE))
    if (ins.isEmpty()) ins.add(DiffSpan(b, DiffKind.INSERT))
    return del to ins
}

private fun appendSpan(out: MutableList<DiffSpan>, text: String, kind: DiffKind) {
    if (text.isEmpty()) return
    val last = out.lastOrNull()
    if (last != null && last.kind == kind) {
        out[out.size - 1] = DiffSpan(last.text + text, kind)
        return
    }
    out.add(DiffSpan(text, kind))
}

/** 词元切分：CJK 逐字成词元（中文没有空格，整段成一元就退化成整行标红/绿），
 *  其余按连续非空白串 + 空白串切分。 */
private fun diffTokens(s: String): List<String> {
    val out = mutableListOf<String>()
    val buf = StringBuilder()
    fun flush() {
        if (buf.isNotEmpty()) {
            out.add(buf.toString())
            buf.clear()
        }
    }
    // Dart runes = code points；Kotlin codePoints 同口径（代理对合成码位）。
    for (r in s.codePoints().toArray()) {
        val ch = String(Character.toChars(r))
        if (isCjk(r) || ch == " " || ch == "\t") {
            flush()
            out.add(ch)
        } else {
            buf.append(ch)
        }
    }
    flush()
    return out
}

private fun isCjk(r: Int): Boolean =
    (r in 0x3400..0x9FFF) ||
        (r in 0xF900..0xFAFF) ||
        (r in 0x3000..0x303F) ||
        (r in 0xFF00..0xFFEF)
