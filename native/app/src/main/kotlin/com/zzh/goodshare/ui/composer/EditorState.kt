package com.zzh.goodshare.ui.composer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.zzh.goodshare.core.composer.*
import com.zzh.goodshare.core.composer.ComposerDoc
import com.zzh.goodshare.core.composer.InlineMark
import com.zzh.goodshare.core.composer.NoteTextSeg

/** 编辑器状态中枢（NoteComposerEditorState 对位）：引擎 ComposerDoc + 段值镜像
 *  （segId → TextFieldValue）+ 行内激活集 + 浮层开关 + outcome 反射。
 *  引擎只认 segId+offset；本类持有 UI 引用面（FocusRequester/列表滚动），P1b 边界
 *  在 :app 侧闭合。 */
class NoteComposerEditorState(initialRows: List<List<String>>) {
    val doc = ComposerDoc(initialRows)

    /** 段值镜像：spans 即显示与光标真相源，UI 每帧从引擎读（活闭包随动，无陈旧窗口）。 */
    val segValues = mutableStateMapOf<String, TextFieldValue>()

    /** 行内格式激活集（先选后打，与详情页同拍板）：作用于激活段光标之后输入的文字。 */
    var activeMarks by mutableStateOf(emptySet<InlineMark>())

    /** 贴键浮层打样面板显隐。 */
    var panelOpen by mutableStateOf(false)

    /** 媒体/标签动作进行中（按钮禁用面）。 */
    var sending by mutableStateOf(false)

    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)

    internal val focusRequesters = mutableMapOf<String, FocusRequester>()
    internal var listScrollTo: ((Int) -> Unit)? = null

    /** 段变更（结构+文字都回调，携带草稿行快照——宿主防抖落盘）。 */
    var onDirty: ((List<List<String>>) -> Unit)? = null

    /** 任意变更的轻量通知（宿主刷新内容感知 CTA）。 */
    var onChanged: (() -> Unit)? = null

    /** 标签编辑回调（null=标签按钮整体隐藏——详情页标签走独立区）。 */
    var onPendingTagsChanged: ((List<String>) -> Unit)? = null
    var pendingTags: List<String> = emptyList()

    /** 段值镜像（spans 即真相：text/selection 从引擎读）。 */
    fun mirrorOf(seg: NoteTextSeg): TextFieldValue = TextFieldValue(
        text = seg.spans.plain,
        selection = TextRange(
            minOf(seg.spans.selBase, seg.spans.selExtent).coerceIn(0, seg.spans.plain.length),
            maxOf(seg.spans.selBase, seg.spans.selExtent).coerceIn(0, seg.spans.plain.length),
        ),
    )

    /** 文字变更点：文本变化交引擎；纯选择区变化（Compose onValueChange 也会触发）不进
     *  撤销记账，直写 spans.sel——selection 消费动作（角标/套格式）读到当前值。 */
    fun onSegValueChange(seg: NoteTextSeg, new: TextFieldValue) {
        val cur = segValues[seg.id]
        if (new.text == seg.spans.plain) {
            if (cur != new) segValues[seg.id] = new
            if (seg.spans.selBase != new.selection.start || seg.spans.selExtent != new.selection.end) {
                seg.spans.selBase = new.selection.start
                seg.spans.selExtent = new.selection.end
                notifyChanged()
            }
            return
        }
        val composing = new.composition
        // ⑤ 格式退化自动恢复：段首行结构标记被编辑冲掉（结构型→plain：删光重打/整体
        // 替换）自动恢复原结构型（如空列表项/空标题），防「格式静默丢失」；主动退出
        //（浮层选 plain/段首退格）不经此路径不误恢复。
        val beforeKind = lineKindOf(seg.spans.plain, 0)
        doc.applyTextEdit(
            seg,
            TextValue(
                text = new.text,
                selBase = new.selection.start,
                selExtent = new.selection.end,
                composingStart = composing?.start ?: -1,
                composingEnd = composing?.end ?: -1,
            ),
            activeMarks.toList(),
        )
        reflect(doc.consumeOutcome(), textEdited = true)
        if (beforeKind != BlockKind.PLAIN && lineKindOf(seg.spans.plain, 0) == BlockKind.PLAIN) {
            doc.setLineKind(seg, beforeKind.toTarget())
            reflect(doc.consumeOutcome())
        }
        // ① 修订（2026-11-24）：打字不再收盘——面板随 IME 展开/收起与打字保持展开，
        // 仅拖动滚动/切后台/动作行等明确离场意图才收（悬浮球退隐对位已废弃）
        // IME 守卫：引擎文本与回写值一致时不覆写（保组合态）；引擎改写文本
        // （B+ 重编号/拆段）时从镜像回写（组合清空对位 ctrl.text 写语义）。
        val mirrored = mirrorOf(seg)
        if (mirrored != new) {
            segValues[seg.id] = TextFieldValue(
                text = mirrored.text,
                selection = mirrored.selection,
                composition = null,
            )
        }
    }

    /** 把引擎 [EditOutcome] 反射为 UI 副作用：重建（结构变更/撤销钮翻转）、焦点
     *  （经 segId 定位）、帧尾释放被移段、落盘/保存回调。 */
    fun reflect(out: EditOutcome?, textEdited: Boolean = false) {
        if (out == null) return
        if (out.clearActiveMarks) activeMarks = emptySet()
        canUndo = doc.canUndo
        canRedo = doc.canRedo
        // 镜像全量重刷：结构变更/撤销重建后段对象全新（id 重编），旧 id 值态清掉
        val alive = doc.segs.filterIsInstance<NoteTextSeg>().map { it.id }.toSet()
        segValues.keys.retainAll(alive)
        for (seg in doc.segs.filterIsInstance<NoteTextSeg>()) {
            val fresh = mirrorOf(seg)
            val cur = segValues[seg.id]
            if (cur == null || cur.text != fresh.text) segValues[seg.id] = fresh
        }
        val focusId = out.focusSegId
        if (focusId != null && out.focusCaret >= 0) {
            focusSeg(focusId, out.focusCaret)
        }
        onDirty?.invoke(doc.toRows())
        onChanged?.invoke()
    }
}
