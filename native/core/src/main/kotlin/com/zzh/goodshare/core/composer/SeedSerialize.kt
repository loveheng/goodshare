package com.zzh.goodshare.core.composer

import com.zzh.goodshare.core.markdown.InlineNode
import com.zzh.goodshare.core.markdown.serializeInline

// S3 文本真相三件套（note-editor-source-of-truth.md §2/§6 唯一不可逆点；
// quick_note_text_actions.dart 同名函数逐字镜像）。

/** 播种·文本真相版：md 原文 → [QuickNoteSpans]。
 *  线级标记进文本（`- `/`# `/`- [x] ` 留在 plain），行内标记不进（`**`/`<u>` 等仍走
 *  runs 坐标模型，先选后打不变）：
 *  - plain = 原文剥行内标记（保留线级前缀）——文本、光标、runs、派生视图共用一个坐标系；
 *  - runs = 逐行剥线级前缀后 inlineSpansOf 的行内 run，平移到 plain 系（正文起点 = 线级
 *    markerEnd）；
 *  - levelRuns/listRuns/codeRuns = [deriveLineRuns] 派生视图。 */
fun seedTextTruth(source: String): QuickNoteSpans {
    val lines = source.split("\n")
    val plainLines = mutableListOf<String>()
    val runs = mutableListOf<InlineRun>()
    var plainPos = 0
    for (line in lines) {
        val shape = parseLine(line)
        val marker = line.substring(0, shape.markerEnd)
        val spans = inlineSpansOf(line.substring(shape.markerEnd))
        plainLines.add(marker + spans.plain)
        val bodyStart = plainPos + shape.markerEnd
        for (r in spans.runs) {
            runs.add(InlineRun(bodyStart + r.start, bodyStart + r.end, r.mark, r.url))
        }
        plainPos += shape.markerEnd + spans.plain.length + 1
    }
    val out = QuickNoteSpans(plain = plainLines.joinToString("\n"), runs = runs)
    deriveLineRuns(out)
    return out
}

/** 行级派生（就地重算）：逐行 parseLine → levelRuns/listRuns/codeRuns 视图。
 *  文本真相下的**唯一行级事实源**——任何文本变更后调用一次即完成「随动」（无坐标搬运）。
 *  标题与列表互斥、标题优先等口径全部内建于 parseLine（S0 原语）。
 *  ⚠ 凹槽「续行吞入」语义：多行列表项的续行（≥2 空格缩进）几何延伸到宿主 run 的 end
 *  （绝不新建 run——凹槽按 run 首行画）。 */
fun deriveLineRuns(s: QuickNoteSpans) {
    val lines = s.plain.split("\n")
    val levels = mutableListOf<SpanLevelRun>()
    val lists = mutableListOf<SpanListRun>()
    val codes = mutableListOf<SpanCodeRun>()
    var pos = 0
    var fenceStart = -1 // 开栏行首偏移；-1 = 不在围栏内
    for (line in lines) {
        val start = pos
        val end = pos + line.length
        pos = end + 1
        val shape = parseLine(line)
        // 围栏状态机优先（与解析器 _FenceSyntax 同语义：栏内一切行都是代码，
        // 不再认标题/列表/引用；合栏行收区域）
        if (fenceStart >= 0) {
            if (shape.isFence) {
                codes.add(SpanCodeRun(fenceStart, end)) // 合栏行含入区域
                fenceStart = -1
            }
            continue
        }
        if (shape.isFence) {
            fenceStart = start // 开栏行含入区域
            continue
        }
        if (shape.isHeading) {
            levels.add(SpanLevelRun(start, end, shape.level))
        } else if (shape.isList) {
            lists.add(SpanListRun(start, end, shape.listKind!!, shape.done))
        } else if (line.startsWith("  ") && line.trim().isNotEmpty() && lists.isNotEmpty()) {
            // 续行：几何延伸宿主 run 的 end（绝不新建 run——凹槽按 run 首行画）
            val last = lists.removeAt(lists.size - 1)
            lists.add(SpanListRun(last.start, end, last.kind, last.done))
        }
    }
    // 未合栏：区域延伸到文本末（与解析器「未闭合按到文末」同口径）
    if (fenceStart >= 0) {
        codes.add(SpanCodeRun(fenceStart, s.plain.length))
    }
    s.levelRuns.clear()
    s.levelRuns.addAll(levels)
    s.listRuns.clear()
    s.listRuns.addAll(lists)
    s.codeRuns.clear()
    s.codeRuns.addAll(codes)
}

/** 序列化·文本真相版：QuickNoteSpans → md。线级标记本就在 plain 里，只剩行内 runs 的
 *  序列化 + 有序组落盘规整。**线级前缀原样保留**（不是正文，绝不能进行内转义——
 *  `- [ ] ` 的 `[` 会被转成 `\[`），只有标记区之后的正文走行内节点树重建；runs 截取
 *  平移到正文系。 */
fun serializeTextTruthSpans(s: QuickNoteSpans): String {
    val lines = s.plain.split("\n")
    val out = mutableListOf<String>()
    var pos = 0
    for (line in lines) {
        val lineStart = pos
        val lineEnd = pos + line.length
        val shape = parseLine(line)
        val bodyStart = lineStart + shape.markerEnd
        val sub = s.runs.filter { it.end > bodyStart && it.start < lineEnd }.map { r ->
            InlineRun(
                if (r.start > bodyStart) r.start - bodyStart else 0,
                if (r.end < lineEnd) r.end - bodyStart else line.length - shape.markerEnd,
                r.mark,
                r.url,
            )
        }
        val body = line.substring(shape.markerEnd)
        val nodes: List<InlineNode> = inlineNodesOf(body, sub)
        val serialized = serializeInline(nodes)
        out.add(line.substring(0, shape.markerEnd) + serialized)
        pos = lineEnd + 1
    }
    return normalizeOrderedNumbers(out.joinToString("\n"))
}
