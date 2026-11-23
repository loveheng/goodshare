package com.zzh.goodshare.core.composer

/** 编辑器内容引擎（composer_doc.dart 镜像，拆解 P1b 边界逐位冻结）：段序列 + 撤销栈 +
 *  文本/结构编辑纯逻辑，独立于宿主的挂载 / 焦点 / 重建 / 落盘。引擎不操作焦点、不触发
 *  重建、不调宿主回调——宿主 State 据 [EditOutcome] 反射。结果累积进 pending，宿主经
 *  [consumeOutcome] 取走；重入场景靠 [EditOutcome.merge] 累积（OR），不会覆盖丢失。
 *  原生适配：段不持 ctrl/focus/key 活引用（方案 A 语义面冻结、宿主包袱不搬）——UI 层
 *  按段 id 镜像 TextFieldValue，spans 即显示与光标真相源；undo/文本/媒体/动作分文件
 *  扩展（同模块 internal 互通），源单文件逻辑不拆语义。 */
class ComposerDoc(initialRows: List<List<String>>, internal val now: () -> Long = System::currentTimeMillis) {
    val segs = mutableListOf<NoteSeg>()

    /** 活跃段 id（UI 注入的焦点真相源，替代 hasFocus 轮询）。 */
    var activeSegId: String? = null

    /** 编辑操作日志：环形保留最近 [OP_LOG_CAP] 条（恒追加、不参与撤销/重做）。 */
    val opLog = mutableListOf<EditOp>()

    internal val undoStack = mutableListOf<UndoEntry>()
    internal val redoStack = mutableListOf<UndoEntry>()
    internal var present: UndoEntry? = null
    internal var presentAt: Long = 0
    internal var presentWasTextEdit = false
    internal var pending: EditOutcome? = null

    /** 媒体回收站会话（移除媒体=入桶延迟删除，撤销移除还原文件）；账目=原绝对路径→回收站路径。 */
    internal val mediaTrash = MediaTrashSession()
    internal val mediaTrashByPath = mutableMapOf<String, String>()

    /** 草稿行快照缓存（P2 性能防线）：文字连击只重序列化变更段，未动段复用。 */
    internal val segRowsCache = HashMap<NoteSeg, List<String>>()

    /** 空项退列防误退 latch（中困惑 #C）：按 (段 id, 行首) 作用域隔离防跨段误触。 */
    internal var armedEmptyExit: Pair<String, Int>? = null

    init {
        rebuildSegs(initialRows)
        ensureTrailingText()
        present = snapshot()
        presentAt = now()
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /** 段层面是否「有东西」（媒体或非空文本；标签/待办等宿主级状态由宿主并）。 */
    val hasContent: Boolean
        get() = segs.any {
            it is NoteMediaSeg || (it is NoteTextSeg && it.spans.plain.trim().isNotEmpty())
        }

    /** 活跃段（无焦点态/装载后回退最后一段文本——与焦点轮询「无焦点=末段」语义一致）。 */
    val activeText: NoteTextSeg?
        get() {
            activeSegId?.let { id ->
                segs.firstOrNull { it is NoteTextSeg && it.id == id }?.let { return it as NoteTextSeg }
            }
            return segs.lastOrNull { it is NoteTextSeg } as? NoteTextSeg
        }

    /** 草稿行 → 段序列（初始/恢复共用）。装载重建：旧段 UI 态释放归宿主，活跃 id 失效
     *  ——清空后活跃段回退末段，焦点由 UI 后续注入。 */
    internal fun rebuildSegs(rows: List<List<String>>) {
        segs.clear()
        segs.addAll(rows.map { row ->
            when (row.firstOrNull()) {
                "i" -> NoteMediaSeg(row.getOrElse(1) { "" }, NoteMediaKind.IMAGE, row.getOrElse(2) { "" })
                "a" -> NoteMediaSeg(row.getOrElse(1) { "" }, NoteMediaKind.AUDIO, row.getOrElse(2) { "" })
                "v" -> NoteMediaSeg(row.getOrElse(1) { "" }, NoteMediaKind.VIDEO, row.getOrElse(2) { "" })
                else -> NoteTextSeg(text = row.getOrElse(1) { "" })
            }
        })
        activeSegId = null
        segRowsCache.clear()
    }

    /** 不变量：媒体段之后恒有文本段（用户在媒体后继续书写）。 */
    internal fun ensureTrailingText() {
        if (segs.isEmpty() || segs.last() is NoteMediaSeg) segs.add(NoteTextSeg())
    }

    /** 草稿行快照重建段序列（宿主草稿恢复用；不触发脏通知——装载不是用户变更）。撤销栈保留。 */
    fun loadRows(rows: List<List<String>>) {
        rebuildSegs(rows)
        ensureTrailingText()
    }

    /** 程序化整篇替换（AI 还原 / 恢复 AI 改动）：额外清空撤销/重做栈（程序化替换不是
     *  用户编辑，留栈会让 Ctrl+Z 退回被替换版产生 UI 态与文本 mismatch；代价=替换前
     *  历史一并丢弃，设计稿 §8.4 已知折损）。 */
    fun replaceAll(rows: List<List<String>>) {
        rebuildSegs(rows)
        ensureTrailingText()
        undoStack.clear()
        redoStack.clear()
        present = snapshot()
        presentAt = now()
        presentWasTextEdit = false
    }

    /** 释放回收站（宿主 dispose 调用；:core 无控制器可释放，UI 态归宿主）。 */
    fun disposeAll() {
        mediaTrash.purge()
    }

    /** 草稿行编码（changedSegId 命中则只重序列化该段，复用缓存）。 */
    fun toRows(changedSegId: String? = null): List<List<String>> {
        var changed: NoteTextSeg? = null
        if (changedSegId != null) {
            changed = segs.firstOrNull { it is NoteTextSeg && it.id == changedSegId } as? NoteTextSeg
        }
        if (changed == null) segRowsCache.clear()
        return segs.map { s ->
            if (s === changed) {
                val rows = noteSegsToDraftRows(listOf(s)).single()
                segRowsCache[s] = rows
                rows
            } else {
                segRowsCache.getOrPut(s) { noteSegsToDraftRows(listOf(s)).single() }
            }
        }
    }

    fun consumeOutcome(): EditOutcome? {
        val o = pending
        pending = null
        // 结构导入/替换等仅 beginStructuralStep 记账、无终态 mergePending 的路径，
        // 在此补刷 present=变更后态（与 mergePending 同口径）。
        present = snapshot()
        return o
    }

    internal fun mergePending(o: EditOutcome) {
        pending = pending?.merge(o) ?: o
        // 变更后刷新活态基线（present=变更后态）：撤销恢复 PRE、重做才能回到正确的 POST
        // ——文本真相下撤销/重做对称的关键。
        present = snapshot()
    }

    companion object {
        /** opLog 环形上限（composer_doc.dart kOpLogCap）。 */
        const val OP_LOG_CAP = 200
    }
}
