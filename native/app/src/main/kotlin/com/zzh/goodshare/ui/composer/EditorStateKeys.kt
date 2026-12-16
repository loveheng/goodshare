package com.zzh.goodshare.ui.composer

import androidx.compose.ui.text.input.TextFieldValue
import com.zzh.goodshare.core.composer.*
import com.zzh.goodshare.core.composer.EditOutcome
import com.zzh.goodshare.core.composer.NoteTextSeg

/** 硬件键盘路由（段级按键门；KeyEvent 解读在 SegField 的 onPreviewKeyEvent）。 */

internal fun toTextValue(v: TextFieldValue) = TextValue(
    text = v.text,
    selBase = v.selection.start,
    selExtent = v.selection.end,
    composingStart = v.composition?.start ?: -1,
    composingEnd = v.composition?.end ?: -1,
)

/** 回车门：Shift+Enter 块内软换行；无修饰回车=列表行就地起新项（空项续空项——Keep
 *  口径 2026-12-08 拍板），非列表行返回 null 放行拆段（applyTextEdit splitLines）。 */
fun NoteComposerEditorState.segEnter(seg: NoteTextSeg, shift: Boolean): KeyGateResult? {
    val v = segValues[seg.id] ?: mirrorOf(seg)
    if (shift) {
        doc.shiftEnter(seg, toTextValue(v))
        reflect(doc.consumeOutcome(), textEdited = true)
        return KeyGateResult.HANDLED
    }
    val r = doc.enterOnListLine(seg, toTextValue(v))
    if (r == KeyGateResult.HANDLED) reflect(doc.consumeOutcome())
    return r
}

/** 段首退格：行首出列（backspaceOutdentAt）→ 不中则并入上一文本段（拦截从严：
 *  有选区/组合期/首段放行；上一段是媒体卡不拦——退格顺手删录音/照片文件太危险，
 *  移除走卡片按钮与回收站语义同源）。返回是否已处理。 */
fun NoteComposerEditorState.segBackspaceAtStart(seg: NoteTextSeg): Boolean {
    val v = segValues[seg.id] ?: mirrorOf(seg)
    val caret = v.selection.start
    val composing = v.composition?.let { it.start >= 0 && !it.collapsed } == true
    if (v.selection.start != v.selection.end || composing) return false
    val atLineStart = caret == 0 || v.text.getOrNull(caret - 1) == '\n'
    if (atLineStart && doc.backspaceOutdentAt(seg, caret)) {
        reflect(doc.consumeOutcome())
        return true
    }
    if (caret != 0) return false
    val i = doc.segs.indexOf(seg)
    if (i <= 0) return false // 首段无处可并
    val prev = doc.segs[i - 1]
    if (prev !is NoteTextSeg) return false // 上一段是媒体卡：放行原生行为
    doc.mergeIntoPrev(seg, prev)
    reflect(doc.consumeOutcome())
    return true
}

/** 段层面是否「有东西」（媒体或非空文本；标签/待办等宿主级状态由宿主并）。 */
fun NoteComposerEditorState.hasContent(): Boolean = doc.hasContent

/** 保存用段模型（序列化出口后移唯一收口；勿持有跨帧引用）。 */
fun NoteComposerEditorState.toNoteSegments() = com.zzh.goodshare.core.composer.noteSegsToNoteSegments(doc.segs)

/** 草稿行快照重建（宿主草稿恢复/保存后清空用；旧段 UI 态随镜像清空，不触发脏通知
 *  ——装载不是用户变更）。 */
fun NoteComposerEditorState.loadRows(rows: List<List<String>>) {
    doc.loadRows(rows)
    reflect(EditOutcome(needsRebuild = true))
}
