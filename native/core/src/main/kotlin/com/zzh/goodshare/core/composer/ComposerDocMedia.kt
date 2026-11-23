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
        mergePending(EditOutcome(focusSegId = last.id, focusCaret = 0, needsRebuild = true))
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
        mergePending(EditOutcome(focusSegId = tail.id, focusCaret = 0, needsRebuild = true))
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
}

/** 待办勾选切换（文本真相）：改写行内 `[ ]`/`[x]` 字面，不动坐标 run。 */
fun ComposerDoc.toggleTodo(seg: NoteTextSeg, target: SpanListRun, composingActive: Boolean = false) {
    finalizeComposing(seg, composingActive) // #2 IME 守卫：点击勾选框前强制拼音落地
    val r = toggleTodo(seg.spans.plain, target.start) ?: return
    beginStructuralStep()
    seg.spans.plain = r.text
    seg.spans.selBase = r.caret
    seg.spans.selExtent = r.caret
    deriveLineRuns(seg.spans)
    recordOp(StructureOp(seg.id, "toggleTodo"))
    mergePending(EditOutcome(needsRebuild = true, clearActiveMarks = true))
}

/** 档位选择（转盘标题扇区 H1/H2、正文直选）：光标行整行直设（0 回正文），选择区不丢；
 *  焦点拉回写作区。 */
fun ComposerDoc.setListLevel(seg: NoteTextSeg, level: Int, composingActive: Boolean = false) {
    finalizeComposing(seg, composingActive) // #2 IME 守卫：转盘档位切换前强制拼音落地
    val caret = seg.spans.selExtent
    val r = setLineLevel(seg.spans.plain, caret, level) ?: return
    beginStructuralStep()
    seg.spans.plain = r.text
    seg.spans.selBase = r.caret
    seg.spans.selExtent = r.caret
    deriveLineRuns(seg.spans)
    recordOp(StructureOp(seg.id, "setListLevel", level.toString()))
    mergePending(
        EditOutcome(focusSegId = seg.id, focusCaret = r.caret, needsRebuild = true, clearActiveMarks = true),
    )
}

/** 段类型直设（引导层·语义侧轨/浮层选块）：把光标行整行直设为 [kind] 语义
 *  （plain/H1/H2/bullet/quote/todo）。有序是列表自动派生变体，不由面板直设（有序走
 *  回车续号）；待办建行走本方法写 `- [ ] `，翻勾选仍走 [toggleTodo]。复用 parseLine
 *  markerEnd 原子替换行首标记区，单步撤销 + op-log 记账；IME 组合态经 finalizeComposing 守卫。 */
fun ComposerDoc.setLineKind(seg: NoteTextSeg, kind: LineKindTarget, composingActive: Boolean = false) {
    finalizeComposing(seg, composingActive)
    val caret = seg.spans.selExtent
    val r = setLineKindAction(seg.spans.plain, caret, kind) ?: return // 已是目标（不记撤销步）
    beginStructuralStep()
    seg.spans.plain = r.text
    seg.spans.selBase = r.caret
    seg.spans.selExtent = r.caret
    deriveLineRuns(seg.spans)
    recordOp(StructureOp(seg.id, "setLineKind", kind.name))
    mergePending(
        EditOutcome(focusSegId = seg.id, focusCaret = r.caret, needsRebuild = true, clearActiveMarks = true),
    )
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
    mergePending(EditOutcome(needsRebuild = true, clearActiveMarks = true))
}
