package com.zzh.goodshare.core.composer

internal class LineRange(val start: Int, val end: Int)

/** 行表：每行 [start, end)（不含行尾 '\n'），与 split('\n') 逐行对应。 */
internal fun lineRanges(t: String): List<LineRange> {
    val out = mutableListOf<LineRange>()
    var s = 0
    for (i in t.indices) {
        if (t[i] == '\n') {
            out.add(LineRange(s, i))
            s = i + 1
        }
    }
    out.add(LineRange(s, t.length))
    return out
}

/** 行级 runs 随动（quick_note_span_codec.dart adjustQuickNoteLevelRuns 镜像）：文本变更 →
 *  每档行按锚点重新吸附到变更后整行。窗（spanChangeRange 的删旧插新窗 [start, oldEnd)，
 *  winEnd = start + insertLen）与整行按四种位置关系处置：
 *  - 窗在整行**前**（winEnd < 行首，或恰同行首且非负 delta）→ 整行位移 delta；
 *  - 窗在整行**后**（start > 行尾）→ 不动；
 *  - 窗**吞掉整行**（行首行尾都在窗内）→ 行身份消亡，档位删；
 *  - 窗与行**交叠** → 档位随行首字符重 snap：行首未动取原行首为锚点（回车拆行时前半
 *    留档、新行回正文）；行首被窗消费取窗尾 winEnd 为锚点（行首回车 → 档位随原行下移）。 */
fun adjustQuickNoteLevelRuns(
    runs: List<SpanLevelRun>,
    oldText: String,
    newText: String,
): List<SpanLevelRun> {
    if (runs.isEmpty()) return emptyList()
    val (start, oldEnd) = spanChangeRange(oldText, newText)
    val insertLen = newText.length - oldText.length + (oldEnd - start)
    val winEnd = start + insertLen
    val delta = insertLen - (oldEnd - start)
    val oldLines = lineRanges(oldText)
    val newLines = lineRanges(newText)

    val out = mutableListOf<SpanLevelRun>()
    for (r in runs) {
        val li = oldLines.indexOfFirst { r.start >= it.start && r.start <= it.end }
        if (li < 0) continue
        val l = oldLines[li]

        if (winEnd < l.start || (winEnd == l.start && delta >= 0)) {
            // 窗在本行前（未吞本行前导 '\n'）：整行位移
            val d = if (l.start >= oldEnd) delta else 0
            out.add(SpanLevelRun(l.start + d, l.end + d, r.level))
            continue
        }
        if (start > l.end) {
            // 窗在本行后：不动
            out.add(r)
            continue
        }
        if (l.start == l.end) {
            // 空行挂档（旧 setQuickNoteLevel 语义）：identity 是行位置而非区间——若套用
            // 「窗吞掉整行→身份消亡」，在空行敲下第一个字的瞬间档位就丢。故按锚点落到
            // 新行、宽度贴合整行。
            val anchor = if (oldEnd < l.start) l.start + delta else if (oldEnd == l.start) l.start else winEnd
            val li2 = newLines.indexOfFirst { anchor >= it.start && anchor <= it.end }
            if (li2 < 0) continue
            out.add(SpanLevelRun(newLines[li2].start, newLines[li2].end, r.level))
            continue
        }
        if (start <= l.start && l.end <= oldEnd) {
            // 窗吞掉整行（整行替换/删除）：行身份消亡，档位删
            continue
        }
        // 窗与行交叠：行首字符未动 → 锚点原行首；行首被窗消费 → 锚点窗尾
        val anchor = if (l.start >= start) winEnd else l.start
        val li2 = newLines.indexOfFirst { anchor >= it.start && anchor <= it.end }
        if (li2 < 0) continue
        out.add(SpanLevelRun(newLines[li2].start, newLines[li2].end, r.level))
    }
    return out
}

/** 列表 runs 随动（与 [adjustQuickNoteLevelRuns] 同款按行重 snap；2026-10-06）：
 *  列表是行属性，处置关系完全一致，仅保留 kind/done。 */
fun adjustQuickNoteListRuns(
    runs: List<SpanListRun>,
    oldText: String,
    newText: String,
): List<SpanListRun> {    if (runs.isEmpty()) return emptyList()
    val (start, oldEnd) = spanChangeRange(oldText, newText)
    val insertLen = newText.length - oldText.length + (oldEnd - start)
    val winEnd = start + insertLen
    val delta = insertLen - (oldEnd - start)
    val oldLines = lineRanges(oldText)
    val newLines = lineRanges(newText)

    val out = mutableListOf<SpanListRun>()
    for (r in runs) {
        val li = oldLines.indexOfFirst { r.start >= it.start && r.start <= it.end }
        if (li < 0) continue
        val l = oldLines[li]

        if (winEnd < l.start || (winEnd == l.start && delta >= 0)) {
            val d = if (l.start >= oldEnd) delta else 0
            out.add(SpanListRun(l.start + d, l.end + d, r.kind, r.done))
            continue
        }
        if (start > l.end) {
            out.add(r)
            continue
        }
        if (l.start == l.end) {
            // 空项占位（刚落定的 `- ` / 回车起的新项 / 播种的空列表行）：identity 是行
            // 位置——空项里敲下第一个字的瞬间 run 不能蒸发。按锚点落到新行、宽度贴合该整行。
            val anchor = if (oldEnd < l.start) l.start + delta else if (oldEnd == l.start) l.start else winEnd
            val li2 = newLines.indexOfFirst { anchor >= it.start && anchor <= it.end }
            if (li2 < 0) continue
            out.add(SpanListRun(newLines[li2].start, newLines[li2].end, r.kind, r.done))
            continue
        }
        if (start <= l.start && l.end <= oldEnd) {
            continue
        }
        val anchor = if (l.start >= start) winEnd else l.start
        val li2 = newLines.indexOfFirst { anchor >= it.start && anchor <= it.end }
        if (li2 < 0) continue
        out.add(SpanListRun(newLines[li2].start, newLines[li2].end, r.kind, r.done))
    }
    return out
}

/** 围栏区域随动（行属性真相版）：变更窗在区域前/后 → 位移；变更落在区域内 → 区域延展
 *  （围栏内打字/删除，区域端点随文本伸缩）。 */
fun adjustQuickNoteCodeRuns(
    runs: List<SpanCodeRun>,
    oldText: String,
    newText: String,
): List<SpanCodeRun> {
    if (runs.isEmpty()) return emptyList()
    val (start, oldEnd) = spanChangeRange(oldText, newText)
    val delta = newText.length - oldText.length
    val out = mutableListOf<SpanCodeRun>()
    for (r in runs) {
        val s: Int
        val e: Int
        when {
            r.end <= start -> { s = r.start; e = r.end }
            r.start >= oldEnd -> { s = r.start + delta; e = r.end + delta }
            else -> { s = minOf(r.start, start); e = maxOf(r.end, oldEnd) + delta }
        }
        out.add(SpanCodeRun(s, e))
    }
    return out
}
