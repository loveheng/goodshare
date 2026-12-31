package com.zzh.goodshare.core.composer

/** 引擎编辑结果：State 据其反射焦点/重建/落盘/撤销钮态。引擎只认 segId + offset，
 *  绝不持有 UI 引用（composer_doc.dart EditOutcome 镜像）。 */
data class EditOutcome(
    val focusSegId: String? = null,
    val focusCaret: Int = -1,
    val needsRebuild: Boolean = false,
    val undoRedoChanged: Boolean = false,
    val textEdited: Boolean = false,
    val clearActiveMarks: Boolean = false,
    /** 焦点段已在屏内（如空项出列拆出的尾段）：宿主 focusSeg 不得触发滚动——
     *  默认的 requestScrollToItem 会把该段顶到视口首位，整页内容被滚出屏幕。 */
    val noScroll: Boolean = false,
    /** 已被引擎从序列移除、待宿主帧尾释放 UI 态的段（合并/媒体移除产生的孤立文本段）。 */
    val removedSegs: List<NoteSeg> = emptyList(),
    /** UI 镜像回写标记（收敛口径）：段文本/选区/spans 已被引擎主动改写（结构变更、
     *  程序化移光标、拆/合段、撤销重建等），宿主镜像层必须用引擎真相整值回写并清 IME
     *  组合态。行内打字（INLINE 路径）不置位——镜像保留 IME 自身缓冲（含 composition）。 */
    val writeBackSegIds: Set<String> = emptySet(),
) {
    fun merge(o: EditOutcome): EditOutcome = EditOutcome(
        focusSegId = o.focusSegId ?: focusSegId,
        focusCaret = if (o.focusSegId != null) o.focusCaret else focusCaret,
        needsRebuild = needsRebuild || o.needsRebuild,
        undoRedoChanged = undoRedoChanged || o.undoRedoChanged,
        textEdited = textEdited || o.textEdited,
        clearActiveMarks = clearActiveMarks || o.clearActiveMarks,
        noScroll = noScroll || o.noScroll,
        removedSegs = removedSegs + o.removedSegs,
        writeBackSegIds = writeBackSegIds + o.writeBackSegIds,
    )
}

/** 编辑操作日志（阶段二 ops 日志化蓄力）：把编辑动作显式化为纯操作序列，与撤销栈
 *  （快照制）解耦——增量审计流，恒追加、不参与撤销/重做、不改变任何行为（仅记录）。 */
sealed class EditOp {
    /** 操作作用的段 id（文本真相下段可增删；携带 segId 以便未来按段重放/对账）。 */
    abstract val segId: String
}

/** 纯文本插入（IME 拼音落定 / 打字 / 粘贴选区替换的插入段）。 */
data class InsertTextOp(override val segId: String, val pos: Int, val text: String) : EditOp()

/** 纯文本删除（退格 / 删键 / 选区替换的删除段）。 */
data class DeleteOp(override val segId: String, val start: Int, val end: Int) : EditOp()

/** 行内格式切换（选区加粗/斜体/下划线/代码/链接/删除线/高亮）。 */
data class FormatRangeOp(override val segId: String, val start: Int, val end: Int, val mark: InlineMark) : EditOp()

/** 结构操作（段拆分/合并/换档/勾选/媒体增删/软换行等离散动作）。 */
data class StructureOp(override val segId: String, val kind: String, val detail: String? = null) : EditOp()

/** 硬件键盘路由结果（段级按键门；Compose KeyEvent 映射在 :app UI 层）。 */
enum class KeyGateResult { HANDLED, IGNORED }

/** 轻量文本值（TextEditingValue 对位）：UI 层（Compose TextFieldValue）经此把
 *  「文本+选择区+IME 组合期」推给引擎；引擎只认 segId+offset 绝不持 UI 引用。 */
data class TextValue(
    val text: String,
    val selBase: Int,
    val selExtent: Int,
    val composingStart: Int = -1,
    val composingEnd: Int = -1,
) {
    /** IME 组合期（拼音未上屏，TextRange.isValid && !isCollapsed 对位）。 */
    val composingActive: Boolean
        get() = composingStart >= 0 && composingEnd >= 0 && composingStart != composingEnd

    val selectionCollapsed: Boolean get() = selBase == selExtent
}

/** 撤销快照：整编辑器草稿行 + 焦点段下标 + 光标偏移（快照制 undo/redo）。 */
internal class UndoEntry(val rows: List<List<String>>, val focusIndex: Int, val caret: Int)
