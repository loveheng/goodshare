package com.zzh.goodshare.core.composer

import com.zzh.goodshare.core.markdown.InlineNode
import com.zzh.goodshare.core.markdown.serializeInline

/** 播种·行属性版：md 原文 → [QuickNoteSpans]。
 *  - plain = 剥线级标记后的正文（零标记——正文永不携带 `- `/`# ` 等前缀）；
 *  - runs = 逐行 inlineSpansOf 的行内 run，平移到 plain 系；
 *  - levelRuns/listRuns/codeRuns = 行属性真相（权威，非派生视图）：由 parseLine 一次性
 *    建账，此后所有文本编辑仅做坐标随动（SpanAdjust）+ 续行延伸（extendListContinuations），
 *    行身份只经显式动作变更。
 *  围栏行（```）视为内容行保留字面，围栏区域以 codeRuns 单区域表达（开栏到合栏）。 */
fun seedTextTruth(source: String): QuickNoteSpans {
    val lines = source.split("\n")
    val plainLines = mutableListOf<String>()
    val runs = mutableListOf<InlineRun>()
    val levelRuns = mutableListOf<SpanLevelRun>()
    val listRuns = mutableListOf<SpanListRun>()
    val codeRuns = mutableListOf<SpanCodeRun>()
    var plainPos = 0
    var fenceStart = -1
    for (line in lines) {
        val start = plainPos
        val lineEnd = plainPos + line.length
        // 围栏状态机优先：栏内一切行都是内容行（围栏行本体字面保留）
        if (fenceStart >= 0) {
            plainLines.add(line)
            if (shapeIsFence(line)) {
                codeRuns.add(SpanCodeRun(fenceStart, lineEnd)) // 合栏：单区域收口
                fenceStart = -1
            }
            plainPos = lineEnd + 1
            continue
        }
        if (shapeIsFence(line)) {
            plainLines.add(line)
            fenceStart = start
            plainPos = lineEnd + 1
            continue
        }
        val shape = parseLine(line)
        val body = line.substring(shape.markerEnd)
        val spans = inlineSpansOf(body)
        plainLines.add(spans.plain)
        val bodyStart = plainPos
        val bodyEnd = bodyStart + spans.plain.length
        for (r in spans.runs) {
            runs.add(InlineRun(bodyStart + r.start, bodyStart + r.end, r.mark, r.url))
        }
        when {
            shape.isHeading -> levelRuns.add(SpanLevelRun(bodyStart, bodyEnd, shape.level))
            shape.isList -> listRuns.add(SpanListRun(bodyStart, bodyEnd, shape.listKind!!, shape.done))
            shape.isQuote -> listRuns.add(SpanListRun(bodyStart, bodyEnd, SpanListKind.QUOTE))
        }
        plainPos = bodyEnd + 1
    }
    // 未合栏：区域延伸到文末（与解析器「未闭合按到文末」同口径）
    if (fenceStart >= 0) {
        codeRuns.add(SpanCodeRun(fenceStart, plainLines.joinToString("\n").length))
    }
    val out = QuickNoteSpans(plain = plainLines.joinToString("\n"), runs = runs)
    out.levelRuns.addAll(levelRuns)
    out.listRuns.addAll(listRuns)
    out.codeRuns.addAll(codeRuns)
    extendListContinuations(out)
    return out
}

private fun shapeIsFence(line: String): Boolean = line.startsWith("```")

/** 序列化·行属性版：QuickNoteSpans → md。逐行按行属性再生线级标记（`#×level `、
 *  `- `/`- [x] `/`N. `/`> `），正文走行内节点树重建；有序组序号实时推算（1 起按同组
 *  连续递增，非有序行断组归零）——不再有字面序号规整（Renumber 退役）。
 *  围栏区域内行原样输出（不走行内转义，``` 字面保留）。 */
fun serializeTextTruthSpans(s: QuickNoteSpans): String {
    val lines = s.plain.split("\n")
    val out = mutableListOf<String>()
    var pos = 0
    var ordinal = 0 // 连续有序组实时序号；非有序行断组归零
    var inFence = false
    for (line in lines) {
        val lineStart = pos
        val lineEnd = pos + line.length
        val codeRun = s.codeRuns.firstOrNull { it.start <= lineStart && lineEnd <= it.end }
        if (inFence) {
            out.add(line)
            if (shapeIsFence(line)) inFence = false
            pos = lineEnd + 1
            continue
        }
        if (codeRun != null && shapeIsFence(line)) {
            inFence = true
            out.add(line)
            pos = lineEnd + 1
            continue
        }
        val run = s.listRuns.firstOrNull { it.start == lineStart }
        val level = s.levelRuns.firstOrNull { it.start == lineStart }
        val prefix = when {
            run != null && run.kind == SpanListKind.QUOTE -> "> "
            run != null && run.kind == SpanListKind.TODO -> if (run.done) "- [x] " else "- [ ] "
            run != null && run.kind == SpanListKind.ORDERED -> {
                ordinal++
                "$ordinal. "
            }
            run != null && run.kind == SpanListKind.BULLET -> {
                ordinal = 0
                "- "
            }
            else -> {
                ordinal = 0
                level?.let { "${"#".repeat(it.level)} " } ?: ""
            }
        }
        val sub = s.runs.filter { it.end > lineStart && it.start < lineEnd }.map { r ->
            InlineRun(
                (r.start - lineStart).coerceAtLeast(0),
                (r.end - lineStart).coerceAtMost(line.length),
                r.mark,
                r.url,
            )
        }
        val nodes: List<InlineNode> = inlineNodesOf(line, sub)
        out.add(prefix + serializeInline(nodes))
        pos = lineEnd + 1
    }
    return out.joinToString("\n")
}
