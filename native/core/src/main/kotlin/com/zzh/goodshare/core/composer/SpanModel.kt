package com.zzh.goodshare.core.composer

import com.zzh.goodshare.core.markdown.InlineNode

/** 行内样式种类（rich_text.dart InlineMark 逐字镜像；嵌套优先级 = 枚举声明顺序）。 */
enum class InlineMark { BOLD, ITALIC, CODE, UNDERLINE, LINK, STRIKETHROUGH, HIGHLIGHT, MATH }

/** 一个样式 run：纯文本坐标 [start, end)（标记字符已剥除）。
 *  嵌套（如粗体含于下划线）以重叠 run 表达——渲染侧按字符合成样式。
 *  仅 LINK run 携带 url 载荷（plain 只含 label，url 由 run 保全——数据无损防线）。 */
data class InlineRun(val start: Int, val end: Int, val mark: InlineMark, val url: String? = null)

/** 行级档位 run（速记所见即所得的行标题）：纯文本坐标 [start, end)，恒与实际整行对齐。 */
data class SpanLevelRun(val start: Int, val end: Int, val level: Int)

/** 列表/引用行种类（行属性真相）。有序序号不由 run 存储——始终由所处连续有序组实时推算。 */
enum class SpanListKind { BULLET, TODO, ORDERED, QUOTE }

/** 行属性 run：[start, end) 覆盖一整行（不含行尾 \n）；多行列表项续行（≥2 空格缩进）
 *  几何延伸进 end 仍算一个列表项（凹槽只按首行画一次）。标题与列表互斥（标题优先）。
 *  行属性真相（2026-11-28 拍板）：plain 零标记，本 run 是行身份唯一事实源——不再从
 *  文本 parseLine 反解。QUOTE 行属性驱动序列化（`> ` 前缀），编辑器无凹槽无圆点。 */
data class SpanListRun(val start: Int, val end: Int, val kind: SpanListKind, val done: Boolean = false)

/** 围栏代码块区域 run（S4 派生视图）：[start, end) 含两道围栏行本体；未合栏到文本末。
 *  坐标随文本派生，永不手写。 */
data class SpanCodeRun(val start: Int, val end: Int)

/** 速记所见即所得文本段模型（quick_note_span_codec.dart QuickNoteSpans 镜像）。
 *  plain = 编辑区唯一文本（含线级标记，无行内 md 标记）；选择区 base/extent 纯 int。 */
class QuickNoteSpans(
    var plain: String = "",
    var runs: MutableList<InlineRun> = mutableListOf(),
    var levelRuns: MutableList<SpanLevelRun> = mutableListOf(),
    var listRuns: MutableList<SpanListRun> = mutableListOf(),
    var codeRuns: MutableList<SpanCodeRun> = mutableListOf(),
    var selBase: Int = 0,
    var selExtent: Int = 0,
)

/** 文本变更区间（旧坐标）：最长公共前/后缀夹出「删旧 + 插新」窗口。 */
fun spanChangeRange(oldText: String, newText: String): Pair<Int, Int> {
    var p = 0
    while (p < oldText.length && p < newText.length && oldText[p] == newText[p]) p++
    var sOld = oldText.length
    var sNew = newText.length
    while (sOld > p && sNew > p && oldText[sOld - 1] == newText[sNew - 1]) {
        sOld--
        sNew--
    }
    return p to sOld
}

/** 文字变更时 run 随动（纯函数）：删除区裁剪、其后位移、run 内插入延展。
 *  重叠模型下不做合并——渲染按字符合成，语义即正确。
 *
 *  ⚠ 修实现对齐（源 rich_text.dart adjustRuns 潜伏 bug，2026-11-22 dart run 实证钉样）：
 *  源第三子分支 `(e - start).clamp(0, start - s)` 在 run 严格包含于删除窗（s > start 且
 *  e < oldEnd）时 clamp 下界 0 > 上界负数 → Dart num.clamp 抛 ArgumentError（删除选区
 *  严格包含 styled run 即崩，源无测试覆盖无 lesson）；窄带（s < start、e < oldEnd 且
 *  e - start < start - s）欠裁剪（[0,3) 窗 [2,5) → [0,1)，违背源注释声明的「裁到窗起点
 *  [0,2)」）。本镜像按源注释声明语义收口：尾部在窗内一律裁到窗起点、窗内整段删空。
 *  Flutter 侧同款修复挂 (候)（rich_text 包迁移期冻结，见 todos）。 */
fun adjustRuns(runs: List<InlineRun>, start: Int, oldEnd: Int, insertLen: Int): List<InlineRun> {
    val delta = insertLen - (oldEnd - start)
    val out = mutableListOf<InlineRun>()
    for (r in runs) {
        var s = r.start
        var e = r.end
        if (e <= start) {
            // 完全在变更区前：不动（含「插入点=run 末尾」——边界不延续，新文字是否入格式由激活态决定）
        } else if (s >= oldEnd) {
            // 完全在变更区后（含「插入点=run 起点」）：整体位移
            s += delta
            e += delta
        } else if (start == oldEnd) {
            // 纯插入且严格位于 run 内部：延展
            if (s < start) e += insertLen
        } else {
            // 删除/替换：横跨（或触及）替换窗的 run 涵盖插入段（字级替换不打断样式连续性），
            // 尾部在窗内的 run 裁掉窗内部分；完全在窗内的 run 删空（见上方修实现对齐注记）。
            val ns = if (s < start) s else start
            val ne = if (e >= oldEnd) start + insertLen + (e - oldEnd) else minOf(e, start)
            s = ns
            e = ne
            if (e <= s) continue // run 被删空
        }
        out.add(InlineRun(s, e, r.mark, r.url))
    }
    return out
}

/** 选区套格式（编辑态样式化层）：在 [start, end) 上切换 [mark]。
 *  重叠模型：先按边界切分跨 start/end 的 mark run，整段已覆盖则摘掉、否则清掉重叠部分后
 *  整段盖上——纯函数，供 ComposerDoc.applyMarkToSelection 复用。 */
fun toggleInlineMarkRuns(runs: List<InlineRun>, mark: InlineMark, start: Int, end: Int): List<InlineRun> {
    if (end <= start) return runs
    // 1. 边界切分：把跨 start/end 的 mark run 断开，避免局部覆盖残留
    val split = mutableListOf<InlineRun>()
    for (r in runs) {
        if (r.mark != mark) {
            split.add(r)
            continue
        }
        if (r.start < start && start < r.end) {
            split.add(InlineRun(r.start, start, mark, r.url))
            split.add(InlineRun(start, r.end, mark, r.url))
            continue
        }
        if (r.start < end && end < r.end) {
            split.add(InlineRun(r.start, end, mark, r.url))
            split.add(InlineRun(end, r.end, mark, r.url))
            continue
        }
        split.add(r)
    }
    // 2. 区间内 mark 覆盖度判定
    val intervals = mutableListOf<Pair<Int, Int>>()
    for (r in split) {
        if (r.mark != mark) continue
        val s = r.start.coerceIn(start, end)
        val e = r.end.coerceIn(start, end)
        if (e > s) intervals.add(s to e)
    }
    intervals.sortBy { it.first }
    var covered = start
    for ((s, e) in intervals) {
        if (s > covered) break
        if (e > covered) covered = e
    }
    val fullyCovered = covered >= end
    // 3. 清掉区间内 mark run（无论开/关都先清，避免重叠残留）
    val cleared = split.filter { !(it.mark == mark && it.end > start && it.start < end) }.toMutableList()
    if (fullyCovered) return cleared
    cleared.add(InlineRun(start, end, mark))
    return cleared
}

/** runs + plain → 行内节点树（slice-4 序列化回写与块重建的唯一出口）。
 *  重叠 run 按字符合成标记集合，相邻同集合（含同 link url）段合并；
 *  嵌套优先级固定为枚举顺序（bold > italic > code > underline > link…）。
 *  link run 的 url 从载荷还原——编辑链接文字不丢 url（数据无损防线）。 */
fun inlineNodesOf(plain: String, runs: List<InlineRun>): List<InlineNode> {
    val sets = Array(plain.length) { LinkedHashSet<InlineMark>() }
    val urls = arrayOfNulls<String>(plain.length)
    for (r in runs) {
        var i = r.start
        while (i < r.end && i < plain.length) {
            sets[i].add(r.mark)
            if (r.mark == InlineMark.LINK) urls[i] = r.url
            i++
        }
    }
    fun styled(text: String, marks: Set<InlineMark>, url: String?): InlineNode {
        var n: InlineNode = InlineNode.InlineText(text)
        for (m in InlineMark.entries) {
            if (m !in marks) continue
            n = when (m) {
                InlineMark.BOLD -> InlineNode.InlineStrong(listOf(n))
                InlineMark.ITALIC -> InlineNode.InlineEm(listOf(n))
                InlineMark.CODE -> InlineNode.InlineCode(text)
                InlineMark.UNDERLINE -> InlineNode.InlineUnderline(listOf(n))
                InlineMark.LINK -> InlineNode.InlineLink(label = text, url = url ?: "", autolink = false)
                InlineMark.STRIKETHROUGH -> InlineNode.InlineStrikethrough(listOf(n))
                InlineMark.HIGHLIGHT -> InlineNode.InlineHighlight(listOf(n))
                InlineMark.MATH -> InlineNode.InlineMath(text)
            }
        }
        return n
    }
    val out = mutableListOf<InlineNode>()
    var i = 0
    while (i < plain.length) {
        var j = i + 1
        while (j < plain.length && sets[j].size == sets[i].size && sets[j].containsAll(sets[i]) && urls[j] == urls[i]) {
            j++
        }
        out.add(styled(plain.substring(i, j), sets[i], urls[i]))
        i = j
    }
    return out
}
