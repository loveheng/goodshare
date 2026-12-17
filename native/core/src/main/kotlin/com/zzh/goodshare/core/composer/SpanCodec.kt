package com.zzh.goodshare.core.composer

/** 光标所在行当前档位（0 正文 / 1 一级 / 2 二级）——胶囊「格式 · 二级标题」依据。 */
fun quickNoteLevelAt(s: QuickNoteSpans, caret: Int): Int {
    for (r in s.levelRuns) {
        if (r.level > 0 && caret >= r.start && caret <= r.end) return r.level
    }
    return 0
}

/** 光标所在行的区间 (start, end)（不含行尾 '\n'）；越界返回 null。行级动作（回车起新项 /
 *  行首退格出列 / 勾选翻转）共用同一「找行」口径，避免各写一遍造成行为漂移。 */
fun quickNoteLineRangeAt(s: QuickNoteSpans, caret: Int): Pair<Int, Int>? {
    if (caret < 0 || caret > s.plain.length) return null
    for (l in lineRanges(s.plain)) {
        if (caret >= l.start && caret <= l.end) return l.start to l.end
    }
    return null
}

/** 该行**首**是否有列表 run（行身份 = run 首行；续行被吞入既有 run，start 不落在本行
 *  故返回 null）。 */
fun quickNoteListRunAt(s: QuickNoteSpans, lineStart: Int): SpanListRun? =
    s.listRuns.firstOrNull { it.start == lineStart }

/** 在 [offset] 拆段（媒体插入用）：runs/levels/lists/codeRuns 按区间分配到两侧。
 *  行级 run 被拆时：档位留**上侧**（与回车语义一致）；offset 恰在行首 → 档位随原行（下侧）走。
 *  codeRuns 同维拆（行属性真相，与 merge/insert 同收——媒体往返围栏不丢域）。 */
fun splitQuickNoteSpansAt(s: QuickNoteSpans, offsetRaw: Int): Pair<QuickNoteSpans, QuickNoteSpans> {
    val offset = offsetRaw.coerceIn(0, s.plain.length)
    val leftLevels = mutableListOf<SpanLevelRun>()
    val rightLevels = mutableListOf<SpanLevelRun>()
    for (r in s.levelRuns) {
        when {
            // 行属性真相：run 行首恰在拆点 → run 整体随原行下移（不得丢失）
            r.end <= offset -> leftLevels.add(r)
            r.start >= offset -> rightLevels.add(SpanLevelRun(r.start - offset, r.end - offset, r.level))
            else -> {
                // run 横跨拆点：left=[r.start, offset)，right=[offset, r.end)
                if (r.start < offset) leftLevels.add(SpanLevelRun(r.start, offset, r.level))
                if (r.end > offset) rightLevels.add(SpanLevelRun(0, r.end - offset, r.level))
            }
        }
    }
    val leftLists = mutableListOf<SpanListRun>()
    val rightLists = mutableListOf<SpanListRun>()
    for (r in s.listRuns) {
        when {
            r.end <= offset -> leftLists.add(r)
            r.start >= offset -> rightLists.add(SpanListRun(r.start - offset, r.end - offset, r.kind, r.done))
            else -> {
                // 行属性 run 横跨拆点：left=[r.start, offset)，right=[offset, r.end)
                if (r.start < offset) leftLists.add(SpanListRun(r.start, offset, r.kind, r.done))
                if (r.end > offset) rightLists.add(SpanListRun(0, r.end - offset, r.kind, r.done))
            }
        }
    }
    val leftCodes = mutableListOf<SpanCodeRun>()
    val rightCodes = mutableListOf<SpanCodeRun>()
    for (r in s.codeRuns) {
        when {
            r.end <= offset -> leftCodes.add(r)
            r.start >= offset -> rightCodes.add(SpanCodeRun(r.start - offset, r.end - offset))
            else -> {
                if (r.start < offset) leftCodes.add(SpanCodeRun(r.start, offset))
                if (r.end > offset) rightCodes.add(SpanCodeRun(0, r.end - offset))
            }
        }
    }
    val left = QuickNoteSpans(
        plain = s.plain.substring(0, offset),
        runs = s.runs.filter { it.start < offset }.map { r ->
            InlineRun(r.start, minOf(r.end, offset), r.mark, r.url)
        }.toMutableList(),
        levelRuns = leftLevels,
        listRuns = leftLists,
        codeRuns = leftCodes,
    )
    val right = QuickNoteSpans(
        plain = s.plain.substring(offset),
        runs = s.runs.filter { it.end > offset }.map { r ->
            InlineRun(if (r.start > offset) r.start - offset else 0, r.end - offset, r.mark, r.url)
        }.toMutableList(),
        levelRuns = rightLevels,
        listRuns = rightLists,
        codeRuns = rightCodes,
    )
    return left to right
}

/** 相邻文本段拼接（删媒体合并用）：[b] 追加进 [a]，runs/levels/lists/codeRuns 平移 b 侧
 *  坐标。codeRuns 同维平移（行属性真相，split 侧已拆——合并侧必须同收，否则媒体往返后
 *  围栏区域坐标失效、serializeTextTruthSpans 围栏检测丢域）。 */
fun mergeQuickNoteSpansInto(a: QuickNoteSpans, b: QuickNoteSpans) {
    val d = a.plain.length
    a.plain += b.plain
    a.runs.addAll(b.runs.map { r -> InlineRun(r.start + d, r.end + d, r.mark, r.url) })
    a.levelRuns.addAll(b.levelRuns.map { r -> SpanLevelRun(r.start + d, r.end + d, r.level) })
    a.listRuns.addAll(b.listRuns.map { r -> SpanListRun(r.start + d, r.end + d, r.kind, r.done) })
    a.codeRuns.addAll(b.codeRuns.map { r -> SpanCodeRun(r.start + d, r.end + d) })
}

/** 把已解析的片段 [frag] 插入 [target]（替换 [at, replaceEnd) 区间），全维度合并
 *  runs/levels/lists/codeRuns 坐标——「导入 md」弹框专用：剪贴板文本 → seedTextTruth → 插入
 *  当前段光标处（或替换选区）。行级/列表 runs 按 old→new 文本全量重 snap；codeRuns 同窗
 *  随动（adjustQuickNoteCodeRuns）+ 片段侧平移并入（围栏是行属性真相，导入即须收口）。 */
fun insertSeededSpans(target: QuickNoteSpans, frag: QuickNoteSpans, at: Int, replaceEndRaw: Int = -1) {
    val replaceEnd = (if (replaceEndRaw < 0) at else replaceEndRaw).coerceIn(at, target.plain.length)
    val insertLen = frag.plain.length
    val newPlain = target.plain.replaceRange(at, replaceEnd, frag.plain)

    // 既有行内 runs 按窗 [at, replaceEnd) 随动（删窗内 / 移其后 / 交叠裁剪）
    val shiftedExisting = adjustRuns(target.runs, at, replaceEnd, insertLen)
    // 片段行内 runs 平移 at 后并入（落在插入区，不与既有重叠）
    val fragRuns = frag.runs.map { r -> InlineRun(r.start + at, r.end + at, r.mark, r.url) }
    target.runs.clear()
    target.runs.addAll(shiftedExisting)
    target.runs.addAll(fragRuns)

    // 行级/列表 runs 全量重 snap（oldText 必须在覆盖 plain 之前捕获）
    val existingLevels = adjustQuickNoteLevelRuns(target.levelRuns, target.plain, newPlain)
    val existingLists = adjustQuickNoteListRuns(target.listRuns, target.plain, newPlain)
    target.levelRuns.clear()
    target.levelRuns.addAll(existingLevels)
    target.levelRuns.addAll(frag.levelRuns.map { r -> SpanLevelRun(r.start + at, r.end + at, r.level) })
    target.listRuns.clear()
    target.listRuns.addAll(existingLists)
    target.listRuns.addAll(frag.listRuns.map { r -> SpanListRun(r.start + at, r.end + at, r.kind, r.done) })

    // codeRuns 同窗随动（既有围栏按 old→new 位移/延展）+ 片段围栏平移 at 并入
    val oldText = target.plain
    val existingCodes = adjustQuickNoteCodeRuns(target.codeRuns, oldText, newPlain)
    target.codeRuns.clear()
    target.codeRuns.addAll(existingCodes)
    target.codeRuns.addAll(frag.codeRuns.map { r -> SpanCodeRun(r.start + at, r.end + at) })
    target.plain = newPlain
}

/** 有序列表项的**序号表**（run 首行偏移 → 序号）：同一连续组从 1 递增，遇到非有序 run
 *  即断组归零——与详情页「每个 ListBlock 独立从 1 重排」同口径。
 *  ⚠ 必须按 **run**（而非文本行）推算：多行列表项的续行不产生 run，若按行扫描会在
 *  续行处误判断组，把后续项重新从 1 编起（`1. 甲 / 续行 / 2. 乙` 会退化成 `1. / 1.`）。 */
fun quickNoteOrderedOrdinals(runs: List<SpanListRun>): Map<Int, Int> {
    val sorted = runs.sortedBy { it.start }
    val out = mutableMapOf<Int, Int>()
    var n = 0
    for (r in sorted) {
        if (r.kind != SpanListKind.ORDERED) {
            n = 0 // 断组：下一个有序项重新开始
            continue
        }
        n++
        out[r.start] = n
    }
    return out
}
