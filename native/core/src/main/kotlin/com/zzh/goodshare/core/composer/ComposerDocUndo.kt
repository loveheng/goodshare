package com.zzh.goodshare.core.composer

/** 撤销/重做（快照制）与变更点记账（ComposerDoc 扩展，composer_doc.dart 同名段镜像）。 */

/** 撤销：恢复 PRE 快照（含媒体文件对账）。 */
fun ComposerDoc.undo() = applyFrom(undoStack, redoStack)

/** 重做：恢复 POST 快照（含媒体文件对账）。 */
fun ComposerDoc.redo() = applyFrom(redoStack, undoStack)

private fun ComposerDoc.applyFrom(from: MutableList<UndoEntry>, to: MutableList<UndoEntry>) {
    val p = present
    if (from.isEmpty() || p == null) {
        mergePending(EditOutcome())
        return
    }
    val entry = from.removeAt(from.size - 1)
    to.add(p)
    present = entry
    presentAt = now()
    presentWasTextEdit = false // 恢复后下一次输入恒开新步
    val beforePaths = mediaPaths()
    rebuildSegs(entry.rows)
    ensureTrailingText()
    syncMediaFiles(beforePaths) // 媒体文件对账（撤销移除还原/重做移除入桶）
    val i = entry.focusIndex
    var focusSegId: String? = null
    var focusCaret = 0
    if (i >= 0 && i < segs.size) {
        val s = segs[i]
        if (s is NoteTextSeg) {
            focusCaret = entry.caret.coerceIn(0, s.spans.plain.length)
            s.spans.selBase = focusCaret
            s.spans.selExtent = focusCaret
            focusSegId = s.id
        }
    }
    // 撤销/重做恒重建 + 媒体对账可能改文件；重建后全段文本真相须回写镜像（新段 id）
    mergePending(
        EditOutcome(
            focusSegId = focusSegId,
            focusCaret = focusCaret,
            needsRebuild = true,
            writeBackSegIds = segs.filterIsInstance<NoteTextSeg>().map { it.id }.toSet(),
        ),
    )
}

/** 变更点记账：textEdit=文字连击（可合并），否则结构步（恒独立入栈）。 */
internal fun ComposerDoc.trackUndo(textEdit: Boolean) {
    val t = now()
    val coalesce = textEdit && present != null && presentWasTextEdit &&
        (t - presentAt) < UNDO_COALESCE_MS
    val wasUndoEmpty = undoStack.isEmpty()
    val wasRedoEmpty = redoStack.isEmpty()
    if (!coalesce) {
        present?.let {
            undoStack.add(it)
            if (undoStack.size > UNDO_CAP) undoStack.removeAt(0)
            redoStack.clear()
        }
    }
    present = snapshot()
    presentAt = t
    presentWasTextEdit = textEdit
    val undoRedoChanged = undoStack.isEmpty() != wasUndoEmpty || redoStack.isEmpty() != wasRedoEmpty
    mergePending(EditOutcome(undoRedoChanged = undoRedoChanged))
}

/** 结构操作（媒体增删/段合并/换档/替换媒体）在**变更前**调用：把当前活态（含真实焦点/
 *  光标）压入撤销栈。文字路径不能用——文字变更点时变更已应用，活态快照=变更后；而结构步
 *  的焦点段可能随变更离场（段首退格合并），必须趁其在场时取快照。
 *  [asTextEdit]：回车拆段并入打字连击窗（连打带敲回车=一步撤销）。 */
internal fun ComposerDoc.beginStructuralStep(asTextEdit: Boolean = false) {
    val t = now()
    val coalesce = asTextEdit && present != null && presentWasTextEdit &&
        (t - presentAt) < UNDO_COALESCE_MS
    val wasUndoEmpty = undoStack.isEmpty()
    val wasRedoEmpty = redoStack.isEmpty()
    if (!coalesce) {
        undoStack.add(snapshot())
        if (undoStack.size > UNDO_CAP) undoStack.removeAt(0)
        redoStack.clear()
    }
    present = snapshot() // 此刻尚未变更，present=变更前活态
    presentAt = t
    presentWasTextEdit = asTextEdit // 连击链延续
    val undoRedoChanged = undoStack.isEmpty() != wasUndoEmpty || redoStack.isEmpty() != wasRedoEmpty
    mergePending(EditOutcome(undoRedoChanged = undoRedoChanged))
}

/** ops 记录（环形裁剪；undo 不清 opLog——opLog 独立于撤销栈）。 */
internal fun ComposerDoc.recordOp(op: EditOp) {
    opLog.add(op)
    if (opLog.size > ComposerDoc.OP_LOG_CAP) opLog.removeAt(0)
}

internal fun ComposerDoc.mediaPaths(): Set<String> =
    segs.filterIsInstance<NoteMediaSeg>().map { it.file.path }.toSet()

/** 撤销快照：整编辑器草稿行 + 焦点段下标 + 光标偏移（快照制 undo/redo 的活态基线）。 */
internal fun ComposerDoc.snapshot(): UndoEntry {
    var focusIndex = -1
    var fallback = -1
    var caret = 0
    for ((i, s) in segs.withIndex()) {
        if (s !is NoteTextSeg) continue
        if (fallback < 0) fallback = i
        if (activeSegId != null && s.id == activeSegId) {
            focusIndex = i
            caret = if (s.spans.selBase == s.spans.selExtent) {
                s.spans.selExtent.coerceIn(0, s.spans.plain.length)
            } else {
                0
            }
            break
        }
    }
    if (focusIndex < 0) focusIndex = fallback
    return UndoEntry(noteSegsToDraftRows(segs), focusIndex, caret)
}
