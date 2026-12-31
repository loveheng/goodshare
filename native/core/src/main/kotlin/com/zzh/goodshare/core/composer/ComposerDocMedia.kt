package com.zzh.goodshare.core.composer

import java.io.File

/** 媒体结构操作与动作行格式按钮（ComposerDoc 扩展，composer_doc.dart 同名段镜像）。 */

/** 把媒体插入到光标处：焦点文本段按光标位拆成两段，媒体卡居中；无焦点则挂到末尾。
 *  插入后焦点落到媒体后的文本段（光标在段首）。 */
fun ComposerDoc.insertMedia(
    url: String,
    kind: NoteMediaKind,
    label: String = "",
    atSeg: NoteTextSeg? = null,
) {
    val active = atSeg ?: activeText
    val media = NoteMediaSeg(url, kind, label)
    if (active == null) {
        segs.add(media)
        ensureTrailingText()
        val last = segs.filterIsInstance<NoteTextSeg>().last()
        recordOp(StructureOp(last.id, "insertMedia", url))
        mergePending(
            EditOutcome(focusSegId = last.id, focusCaret = 0, needsRebuild = true, writeBackSegIds = setOf(last.id)),
        )
    } else {
        val idx = segs.indexOf(active)
        // 段状态按光标位拆分：runs 截断到各自侧、行级档位留上侧（与回车语义一致），
        // 媒体两侧文本各自成段、所见即所得态零丢失。
        val offset = active.spans.selExtent.coerceIn(0, active.spans.plain.length)
        val (left, right) = splitQuickNoteSpansAt(active.spans, offset)
        active.spans = left
        active.spans.selBase = left.plain.length
        active.spans.selExtent = left.plain.length
        segs.add(idx + 1, media)
        val tail = NoteTextSeg().also { it.spans = right }
        tail.spans.selBase = 0
        tail.spans.selExtent = 0
        segs.add(idx + 2, tail)
        recordOp(StructureOp(tail.id, "insertMedia", url))
        mergePending(
            EditOutcome(
                focusSegId = tail.id,
                focusCaret = 0,
                needsRebuild = true,
                writeBackSegIds = setOf(active.id, tail.id),
            ),
        )
    }
}

/** 媒体替换（长按换文件/重录，2026-10-04 拍板三类同口径）：就地改写 url（非 final）
 *  并重记撤销步；进本函数即已选定新源（选源取消在宿主层消化，不产生空操作步）。
 *  旧文件不做回收站入桶——产物/正文的媒体对账走 syncMediaFiles 既有口径。 */
fun ComposerDoc.replaceMedia(m: NoteMediaSeg, url: String, label: String? = null) {
    beginStructuralStep()
    m.url = url
    if (label != null) m.label = label
    // 撤销=快照制，StructureOp 仅进 opLog；媒体段无 seg id（文本段专属），空 id 回退同 removeMedia 兜底
    recordOp(StructureOp("", "replaceMedia", url))
    mergePending(EditOutcome(needsRebuild = true))
}

/** 移除媒体段：文件入回收站而非删除（延迟删除，撤销移除可还原文件）；相邻文本段合并
 *  回一体，光标自动定位到合并点（原媒体位置），不丢焦点。 */
fun ComposerDoc.removeMedia(m: NoteMediaSeg) {
    val i = segs.indexOf(m)
    if (i < 0) return
    beginStructuralStep()
    segs.removeAt(i)
    var caretSeg: NoteTextSeg? = null
    var caretOffset = 0
    val removed = mutableListOf<NoteSeg>()
    if (i > 0 && i < segs.size) {
        val a = segs[i - 1]
        val b = segs[i]
        if (a is NoteTextSeg && b is NoteTextSeg) {
            // 两侧段状态合并（b 侧 runs/levels 平移拼接），所见即所得态零丢失；
            // 光标落合并点（= 合并后左段末尾，原媒体所在处，续写直觉位）。
            mergeQuickNoteSpansInto(a.spans, b.spans)
            a.spans.selBase = a.spans.plain.length
            a.spans.selExtent = a.spans.plain.length
            caretOffset = a.spans.plain.length
            removed.add(b) // 被合并文本段：宿主帧尾释放
            segs.removeAt(i)
            caretSeg = a
        }
    }
    ensureTrailingText()
    if (caretSeg == null) caretSeg = segs.filterIsInstance<NoteTextSeg>().firstOrNull()
    val f = m.file
    if (f.exists()) {
        val stashed = mediaTrash.stash(f)
        if (stashed != null) {
            mediaTrashByPath[f.path] = stashed
        } else {
            // 入桶失败：文件保持原位成孤儿（可观测，不丢数据）
            println("[DEGRADE] note_media_trash_unavailable url=${m.url} path=${f.path}")
        }
    }
    recordOp(StructureOp(caretSeg?.id ?: "", "removeMedia", m.url))
    mergePending(
        EditOutcome(
            focusSegId = caretSeg?.id,
            focusCaret = caretOffset,
            needsRebuild = true,
            removedSegs = removed,
            writeBackSegIds = setOfNotNull(caretSeg?.id),
        ),
    )
}

/** 撤销/重做后的媒体文件对账（同步 IO，完成即渲染）：行内**恢复**的媒体（撤销移除）
 *  回收站有账且原位缺失 → 还原；行内**消失**的媒体（重做移除）原位文件还在且无账 →
 *  入回收站（与撤销移除对称，防「重做后文件滞留原位成孤儿」）。 */
internal fun ComposerDoc.syncMediaFiles(beforePaths: Set<String>) {
    val afterPaths = mediaPaths()
    for (p in afterPaths) {
        val trashed = mediaTrashByPath[p] ?: continue
        if (File(p).exists()) {
            mediaTrashByPath.remove(p) // 原位已在，账目作废
            continue
        }
        if (mediaTrash.restore(trashed, p)) {
            mediaTrashByPath.remove(p)
        }
    }
    for (p in beforePaths - afterPaths) {
        if (mediaTrashByPath.containsKey(p)) continue
        val f = File(p)
        if (!f.exists()) continue
        mediaTrash.stash(f)?.let { mediaTrashByPath[p] = it }
    }
}

/** IME 组合态强制落地守卫（#2 前置，浮层选块/勾选框等手势触发结构动作前调用）：
 *  用户拼音组合态（下划线挂着未上屏）时点击格式选块，若直接改写文本，Android
 *  InputConnection 遭内存突变→吞字或 IndexOutOfBounds 崩溃收起。故在第 0 毫秒先强制
 *  组合区落地（收拢选区到组合末），再执行原子置换。原生适配注记：Flutter 直接改写
 *  ctrl.value 清 composing 视觉；Compose 无控制器直写通道，引擎侧收拢选区、composing
 *  视觉清除经 UI 值同步（回写空 composition）完成。非组合态空操作，不影响打字链路。 */
internal fun ComposerDoc.finalizeComposing(seg: NoteTextSeg, composingActive: Boolean) {
    if (!composingActive) return
    val end = maxOf(seg.spans.selBase, seg.spans.selExtent).coerceIn(0, seg.spans.plain.length)
    seg.spans.selBase = end
    seg.spans.selExtent = end
    // 组合态被收拢 → 该段 UI 镜像必须整值回写（清 composition），即使后续动作早退无文本变更。
    mergePending(EditOutcome(writeBackSegIds = setOf(seg.id)))
}

/** 待办勾选切换（行属性版）：翻转行属性 run 的 done，文本零改动。 */
fun ComposerDoc.toggleTodo(seg: NoteTextSeg, target: SpanListRun, composingActive: Boolean = false) {
    finalizeComposing(seg, composingActive) // #2 IME 守卫：点击勾选框前强制拼音落地
    if (!toggleTodoAt(seg.spans, target.start)) return
    beginStructuralStep()
    recordOp(StructureOp(seg.id, "toggleTodo"))
    mergePending(EditOutcome(needsRebuild = true, clearActiveMarks = true, writeBackSegIds = setOf(seg.id)))
}

/** 档位选择（转盘标题扇区 H1/H2、正文直选）：光标行整行直设（0 回正文），选择区不丢；
 *  焦点拉回写作区。 */
fun ComposerDoc.setListLevel(seg: NoteTextSeg, level: Int, composingActive: Boolean = false) {
    finalizeComposing(seg, composingActive) // #2 IME 守卫：转盘档位切换前强制拼音落地
    val caret = seg.spans.selExtent
    val target = when (level) {
        1 -> LineKindTarget.H1
        2 -> LineKindTarget.H2
        else -> LineKindTarget.PLAIN
    }
    if (lineAttrSatisfied(seg.spans, caret, target)) return
    beginStructuralStep()
    setLineKindAt(seg.spans, caret, target)
    recordOp(StructureOp(seg.id, "setListLevel", level.toString()))
    mergePending(
        EditOutcome(
            focusSegId = seg.id,
            focusCaret = caret,
            needsRebuild = true,
            clearActiveMarks = true,
            writeBackSegIds = setOf(seg.id),
        ),
    )
}

/** 段类型直设（引导层·语义侧轨/浮层选块）：把光标行整行直设为 [kind] 语义
 *  （plain/H1/H2/bullet/quote/todo）。有序是列表自动派生变体，不由面板直设（有序走
 *  回车续号）。行属性真相：本操作只增删行属性 run（plain 零标记，文本零改动）；
 *  单步撤销 + op-log 记账；IME 组合态经 finalizeComposing 守卫。 */
fun ComposerDoc.setLineKind(seg: NoteTextSeg, kind: LineKindTarget, composingActive: Boolean = false) {
    finalizeComposing(seg, composingActive)
    val caret = seg.spans.selExtent
    if (lineAttrSatisfied(seg.spans, caret, kind)) return // 已是目标（不记撤销步）
    beginStructuralStep()
    setLineKindAt(seg.spans, caret, kind)
    recordOp(StructureOp(seg.id, "setLineKind", kind.name))
    // 方案 A（列表切正文不靠边）：多行段里把该行切回正文后，凹槽仍整段启用——plain 行
    // 被缩进「好像前面有符号」。拆段：按 caret 行界把本段拆成 [前列表行] [正文行] [后列表行]，
    // 正文行独立成段（无列表 run → 无凹槽自然靠左）；焦点落正文行原 caret。
    val focusTarget: Pair<String, Int>?
    if (kind == LineKindTarget.PLAIN && ntLines(seg.spans.plain) > 1) {
        focusTarget = splitSegmentAroundCaretLine(seg, caret)
    } else {
        focusTarget = null
    }
    val (focusId, focusCaret) = focusTarget ?: (seg.id to caret)
    mergePending(
        EditOutcome(
            focusSegId = focusId,
            focusCaret = focusCaret,
            needsRebuild = true,
            clearActiveMarks = true,
            writeBackSegIds = setOf(seg.id, focusId),
        ),
    )
}

private fun ntLines(text: String): Int = text.split("\n").size

/** 按当前 caret 行界拆段（setLineKind→PLAIN 专用）：caret 行独立成段，前后行各自成段。
 *  三段 run 视图全部重派生。返回焦点目标 (段id, caret) = 拆后 caret 行所在段及其内偏移。 */
internal fun ComposerDoc.splitSegmentAroundCaretLine(seg: NoteTextSeg, caret: Int): Pair<String, Int> {
    val plain = seg.spans.plain
    val li = plain.substring(0, caret.coerceIn(0, plain.length)).count { it == '\n' }
    if (li <= 0 && caret >= plain.length) return seg.id to caret // 单行段无拆分面
    val lines = plain.split("\n")
    var lineStart = 0
    for (i in 0 until li) lineStart += lines[i].length + 1
    val caretLineEnd = lineStart + lines[li].length
    val idx = segs.indexOf(seg)
    // 右拆：\n 本体不进任何段（materializeNewlines 同款两步）——left=[0,caretLineEnd)
    // 不含尾 \n；right 丢弃行首 \n 本体
    if (caretLineEnd < plain.length) {
        val (left, rest) = splitQuickNoteSpansAt(seg.spans, caretLineEnd)
        seg.spans = left
        val (_, right) = splitQuickNoteSpansAt(rest, 1) // 丢弃 \n 本体
        val afterSeg = NoteTextSeg().also { it.spans = right }
        segs.add(idx + 1, afterSeg)
    }
    // 左拆：\n 本体不进任何段——before=[0,lineStart-1) 不含尾 \n；caret 行丢弃行首 \n
    return if (li > 0) {
        val (before, rest0) = splitQuickNoteSpansAt(seg.spans, lineStart - 1)
        seg.spans = before
        val (_, caretPart) = splitQuickNoteSpansAt(rest0, 1) // 丢弃 \n 本体
        val caretSeg = NoteTextSeg().also {
            it.spans = caretPart
            it.spans.selBase = (caret - lineStart).coerceIn(0, caretPart.plain.length)
            it.spans.selExtent = it.spans.selBase
        }
        segs.add(idx + 1, caretSeg)
        recordOp(StructureOp(seg.id, "splitAroundCaretLine"))
        caretSeg.id to (caret - lineStart).coerceIn(0, caretPart.plain.length)
    } else {
        // caret 行本就在段首：原段=caret 行，无需左拆（右拆已做）
        recordOp(StructureOp(seg.id, "splitAroundCaretLine"))
        seg.id to caret
    }
}

/** 选区套格式（高困惑 #2 修复）：在选中区间上切换 [mark]。选区塌缩则无操作（调用方应
 *  回退到激活未来输入）。复用 toggleInlineMarkRuns 的坐标 run 数学；选区保持以便连续切
 *  多个 mark。 */
fun ComposerDoc.applyMarkToSelection(seg: NoteTextSeg, mark: InlineMark, composingActive: Boolean = false) {
    finalizeComposing(seg, composingActive) // #2 IME 守卫：划词套格式前强制拼音落地
    val base = seg.spans.selBase
    val extent = seg.spans.selExtent
    if (base == extent) return
    val s = minOf(base, extent).coerceIn(0, seg.spans.plain.length)
    val e = maxOf(base, extent).coerceIn(0, seg.spans.plain.length)
    if (e <= s) return
    beginStructuralStep()
    seg.spans.runs = toggleInlineMarkRuns(seg.spans.runs, mark, s, e).toMutableList()
    seg.spans.selBase = s
    seg.spans.selExtent = e
    recordOp(FormatRangeOp(seg.id, s, e, mark))
    mergePending(EditOutcome(needsRebuild = true, clearActiveMarks = true, writeBackSegIds = setOf(seg.id)))
}
