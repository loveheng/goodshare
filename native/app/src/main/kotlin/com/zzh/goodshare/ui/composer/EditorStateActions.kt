package com.zzh.goodshare.ui.composer

import com.zzh.goodshare.core.composer.*

/** 焦点/格式/媒体动作（NoteComposerEditorState 扩展）。 */

/** 焦点拉回写作区（无焦点段时落最后一段文本——宿主展开面板等场景）。 */
fun NoteComposerEditorState.requestFocusFirst() {
    doc.activeText?.let { focusSeg(it.id, it.spans.selExtent) }
}

/** 焦点反射（经 segId 定位，绝不持 FocusNode/Requester 引用越界）。scroll=false 时不触发
 *  滚动对齐——空项出列拆出的尾段已在屏内，requestScrollToItem 会把它顶到视口首位，
 *  整页内容被滚出屏幕（真机 2026-11-29 用户报障「退格后当前行变屏幕第一行」）。 */
fun NoteComposerEditorState.focusSeg(segId: String, caret: Int = -1, scroll: Boolean = true) {
    val seg = doc.segs.firstOrNull { it is NoteTextSeg && it.id == segId } as? NoteTextSeg ?: return
    doc.activeSegId = seg.id // 焦点真相源同步（activeText 依赖，末段回退≠焦点段时格式应用会打错段）
    if (caret >= 0) {
        seg.spans.selBase = caret
        seg.spans.selExtent = caret
        segValues[segId] = mirrorOf(seg)
    }
    val requester = focusRequesters[segId]
    if (requester != null) {
        requester.requestFocus()
    } else {
        // 新建段尚未组合（FocusRequester 未注册）：挂 pendingFocus，组合完成后补拉——
        // 同步 requestFocus 落空会全段失焦、IME 收起（真机 2026-11-28 实证）。
        pendingFocus = Triple(segId, caret, scroll)
    }
    // 滚动交给焦点自身 bringIntoView 最小滚动：显式 requestScrollToItem 会把目标段
    // 顶到视口首位，焦点段在屏内/屏尾时整页内容被滚出屏幕（真机 2026-11-29 报障
    // 「新增列表整屏刷新」「退格后当前行变屏幕第一行」，scroll 参数保留作显式禁滚位）。
}

/** 行内 mark 开关（D5 口径放宽）：**有非折叠选区→直接套选中文字**（选区保持，可叠加
 *  B+I 嵌套）；**无选区→先选后打单选制**（B/I 互斥，新选替换旧选，再点同项关闭）。 */
fun NoteComposerEditorState.toggleMark(mark: InlineMark) {
    val seg = doc.activeText ?: return
    val composingActive = segValues[seg.id]?.composition?.let { it.start >= 0 && !it.collapsed } == true
    if (seg.spans.selBase != seg.spans.selExtent) {
        doc.applyMarkToSelection(seg, mark, composingActive)
        reflect(doc.consumeOutcome())
        focusSeg(seg.id, -1) // 选区套格式后保持段聚焦，可连续切多个 mark
        return
    }
    // 单选制：B/I 互斥——新选替换旧选，再点同项关闭
    activeMarks = if (mark in activeMarks) emptySet() else setOf(mark)
    focusSeg(seg.id, -1) // 焦点回写作区（键盘保持弹出）：选完格式即可接着打字
}

/** 浮层选块落地：BlockKind → LineKindTarget → 引擎 setLineKind（IME 守卫内建）。
 *  ⑥ 拍板修订（2026-11-24）：结构档选完**即收**（选档=意图完成）；B/I 开关型保持展开。 */
fun NoteComposerEditorState.applyBlockKind(kind: BlockKind) {
    val seg = doc.activeText ?: return
    val composingActive = segValues[seg.id]?.composition?.let { it.start >= 0 && !it.collapsed } == true
    doc.setLineKind(seg, kind.toTarget(), composingActive)
    reflect(doc.consumeOutcome())
    focusSeg(seg.id, -1)
    // ⑥ 修订：结构档选完即收（B/I 走 toggleMark 不经此路径，保持展开连点试错）
    closeFormatPanel()
}

/** 外部意图收盘（打字/拖动滚动/动作行/切后台——统一入口）。 */
fun NoteComposerEditorState.closeFormatPanel() {
    if (panelOpen) {
        android.util.Log.d("format-panel", "closeFormatPanel caller=\n" + Throwable().stackTrace.take(3).joinToString("|"))
        panelOpen = false
    }
}

fun NoteComposerEditorState.undo() {
    android.util.Log.d("format-panel", "undo tap stateCanUndo=$canUndo docCanUndo=${doc.canUndo}")
    doc.undo()
    val out = doc.consumeOutcome()
    android.util.Log.d("format-panel", "undo after docCanUndo=${doc.canUndo} segs=" + doc.segs.filterIsInstance<NoteTextSeg>().joinToString("§") { it.spans.plain })
    reflect(out)
}

fun NoteComposerEditorState.redo() {
    doc.redo()
    reflect(doc.consumeOutcome())
}

fun NoteComposerEditorState.insertMedia(url: String, kind: NoteMediaKind, label: String = "") {
    doc.insertMedia(url, kind, label)
    reflect(doc.consumeOutcome())
}

/** 媒体替换（详情页长按换文件/重录）：就地改写 url，撤销步引擎侧记账。 */
fun NoteComposerEditorState.replaceMedia(m: NoteMediaSeg, url: String, label: String? = null) {
    doc.replaceMedia(m, url, label)
    reflect(doc.consumeOutcome())
}

/** 移除媒体段：文件入回收站、相邻文本段合并、光标自动定位（引擎内部完成段序列变更
 *  与撤销记账，焦点经 EditOutcome 反射）。 */
fun NoteComposerEditorState.removeMedia(m: NoteMediaSeg) {
    doc.removeMedia(m)
    reflect(doc.consumeOutcome())
}

fun NoteComposerEditorState.toggleTodoAt(seg: NoteTextSeg, run: SpanListRun) {
    doc.toggleTodo(seg, run)
    reflect(doc.consumeOutcome())
}

/** 软换行（高困惑 #1/#3 统一入口）：移动端无 Shift 也能块内换行；列表项内自动续行
 *  并入同一项。 */
fun NoteComposerEditorState.softBreak() {
    val seg = doc.activeText ?: return
    val v = segValues[seg.id] ?: mirrorOf(seg)
    doc.softNewline(seg, toTextValue(v))
    reflect(doc.consumeOutcome(), textEdited = true)
}

/** md 导入（受控输入框显式触发；顺序红线在引擎 insertSeededFragment 内）。 */
fun NoteComposerEditorState.importMd(md: String) {
    val seg = doc.activeText ?: return
    doc.insertSeededFragment(seg, md)
    reflect(doc.consumeOutcome())
}

/** BlockKind → LineKindTarget 映射（面板选块 / ⑤格式退化恢复共用）。 */
fun BlockKind.toTarget(): com.zzh.goodshare.core.composer.LineKindTarget = when (this) {
    BlockKind.PLAIN -> com.zzh.goodshare.core.composer.LineKindTarget.PLAIN
    BlockKind.H1 -> com.zzh.goodshare.core.composer.LineKindTarget.H1
    BlockKind.H2 -> com.zzh.goodshare.core.composer.LineKindTarget.H2
    BlockKind.BULLET -> com.zzh.goodshare.core.composer.LineKindTarget.BULLET
    BlockKind.QUOTE -> com.zzh.goodshare.core.composer.LineKindTarget.QUOTE
    BlockKind.TODO -> com.zzh.goodshare.core.composer.LineKindTarget.TODO
}

internal fun NoteComposerEditorState.notifyChanged() {
    canUndo = doc.canUndo
    canRedo = doc.canRedo
    onChanged?.invoke()
}
