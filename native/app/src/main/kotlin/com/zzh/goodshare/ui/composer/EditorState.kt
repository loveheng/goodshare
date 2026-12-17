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

    /** 待补焦点（focusSeg 定位到新建段时，其 FocusRequester 尚未随组合注册——
     *  requestFocus 同步落空会导致全段失焦 IME 收起；组合完成后由 Editor 消费补拉）。
     *  三元组第三位=scroll 标记：出列拆出的尾段已在屏内，补拉不得触发滚动对齐。 */
    var pendingFocus by mutableStateOf<Triple<String, Int, Boolean>?>(null)

    /** 显式拉起软键盘（focusSeg 焦点回传时续项不丢 IME 连接——字段已聚焦时
     *  requestFocus 是 no-op，IME 被值替换打断后须显式 show）。 */
    var showKeyboard: (() -> Unit)? = null

    /** 段变更（结构+文字都回调，携带草稿行快照——宿主防抖落盘）。 */
    var onDirty: ((List<List<String>>) -> Unit)? = null

    /** 任意变更的轻量通知（宿主刷新内容感知 CTA）。 */
    var onChanged: (() -> Unit)? = null

    /** 标签编辑回调（null=标签按钮整体隐藏——详情页标签走独立区）。 */
    var onPendingTagsChanged: ((List<String>) -> Unit)? = null
    var pendingTags: List<String> = emptyList()

    /** 段值镜像（spans 即真相：text/selection 从引擎读）。
     *
     *  ⚠ 镜像层收敛评估（2026-12-16 评审留痕，待后续轮专项）：onSegValueChange 经 11-26→
     *  12-15 四轮 IME 竞态修复后已堆叠四层差异条件（退格路由/回车门 diff 锚/applyTextEdit/
     *  本镜像 when），每修一个 bug 加一个条件而非收敛单一真相源。已知漏网：①composition 期
     *  拆段分叉后 segValues 残留指向不存在区间的 compositionRange（文本一致跳过回写）；
     *  ②reflect 全量重刷所有存活段，他段若在 IME 组合期会被 mirrorOf 静默清 composition。
     *  收敛方向=引擎 EditOutcome 显式携带「本段需 UI 回写」标记（结构变更/程序化移光标置位），
     *  镜像层只按标记回写、不再靠文本/选区差异猜测；前置条件=app 侧镜像层测试面（当前零覆盖，
     *  12 个 composer 测试全在 :core 引擎层）。 */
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
        // 软键盘回车修复（2026-11-26 实测）：IME 把回车当 '\n' 文本提交，不经
        // onPreviewKeyEvent 按键门（segEnter）——直接 applyTextEdit 会丢列表续标记
        // （待办行换行后不出 `- [ ] `）。识别「纯换行插入」编辑，路由引擎
        // enterOnListLine（enterWithMarker：续同类型标记/空项出列/标记区只换行）；
        // 非列表行 gate 不接，落回原 applyTextEdit 路径（粘贴多行不受影响）。
        val oldPlain = seg.spans.plain
        // IME 退格路由（2026-12-15 系统性收口）：软键盘 DEL 不发按键事件，以文本变更到达——
        // 意图判定收口在引擎 imeBackspaceOutdentCaret（纯文本+run 事实，不依赖前置光标），
        // 命中改道 backspaceOutdentAt（与物理键盘按键门共享同一退格决策源：出列/整表解除/
        // 并回全在该函数）；未命中落回普通路径。
        if (new.composition == null && new.selection.start == new.selection.end) {
            val outdentCaret = doc.imeBackspaceOutdentCaret(
                seg,
                oldPlain,
                TextValue(
                    text = new.text,
                    selBase = new.selection.start,
                    selExtent = new.selection.end,
                    composingStart = -1,
                    composingEnd = -1,
                ),
            )
            if (outdentCaret != null && doc.backspaceOutdentAt(seg, outdentCaret)) {
                reflect(doc.consumeOutcome(), textEdited = true)
                return
            }
        }
        if (new.text.length == oldPlain.length + 1) {
            // 插入点取文本 diff（2026-12-15 系统性收口）：Gboard 内部光标会漂移，selection
            // 不可信——纯换行插入的锚点必须由文本 diff 推出（与退格路由同源同原则）。
            // ⚠ 以旧文本长度为界找首个失配位（行尾插入时失配位=旧文末尾，非 new.text.length）。
            val p = (0..oldPlain.length).firstOrNull { q ->
                q == oldPlain.length || new.text[q] != oldPlain[q]
            } ?: oldPlain.length
            if (p in 0..oldPlain.length && new.text.getOrNull(p) == '\n' &&
                new.text.startsWith(oldPlain.substring(0, p)) &&
                new.text.endsWith(oldPlain.substring(p))
            ) {
                val gate = doc.enterOnListLine(
                    seg,
                    TextValue(text = oldPlain, selBase = p, selExtent = p, composingStart = -1, composingEnd = -1),
                )
                if (gate == KeyGateResult.HANDLED) {
                    reflect(doc.consumeOutcome(), textEdited = true)
                    return
                }
            }
        }
        // ⑤ 格式退化自动恢复已移除（2026-11-26 用户两次实测）：IME 删除路径下恢复会把
        // 标记复活——软键盘退格不走按键门（segBackspaceAtStart 只拦 KeyEvent），删标记
        //  字符 → 行变 plain → 恢复重插 → 无限复活「退不出来」。空列表项的保留已由既有
        //  手势覆盖：空项退格就地出列 + 行首退格出列（backspaceOutdentAt，2026-12-15 拍板
        //  取代「并入上一项」口径：空项回车续空项，退出唯一路径=退格）。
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
        // ① 修订（2026-11-24）：打字不再收盘——面板随 IME 展开/收起与打字保持展开，
        // 仅拖动滚动/切后台/动作行等明确离场意图才收（悬浮球退隐对位已废弃）
        // IME 守卫：引擎文本与回写值一致时不覆写（保组合态）；引擎改写文本
        // （B+ 重编号/拆段）时从镜像回写（组合清空对位 ctrl.text 写语义）。
        // 2026-11-26 复验：元数据级差异（composition/selection）也不得整值覆写——
        // IME 提交帧整值回写会打断 BasicTextField 内部缓冲同步（paint 滞留空行，
        // 滚动才恢复）；文本一致时保持 IME 自身缓冲为真相，仅选区不同做纯选区同步。
        val mirrored = mirrorOf(seg)
        when {
            mirrored.text != new.text -> segValues[seg.id] = TextFieldValue(
                text = mirrored.text,
                selection = mirrored.selection,
                composition = null,
            )
            mirrored.selection != new.selection -> segValues[seg.id] = new.copy(selection = mirrored.selection)
        }
    }

    /** UI 可观测段序列快照：构造即播种，宿主首次组合即可渲染（LazyColumn 数据源），
     *  之后 reflect 刷新（doc.segs 非观测态，按 item key granular 更新无整树闪烁）。
     *  初值不可为空——构造后未显式 loadRows 的宿主（测试空壳、详情页首次进编辑态）
     *  若引用空快照，列表会渲染出 0 项且无法滚动。 */
    var segsView by mutableStateOf<List<NoteSeg>>(doc.segs.toList())
        internal set

    /** 渲染代数：每次 reflect 递增。EditorSegField 读它强制 BasicTextField 重算
     *  VisualTransformation——修复「引擎/镜像已更新但绘制层滞留旧内容，滚动才恢复」
     *  的 paint 滞后（2026-11-26 用户实测：列表行编辑后文字不渲染）。 */
    var renderTick by mutableStateOf(0)
        internal set

    /** 把引擎 [EditOutcome] 反射为 UI 副作用：重建（结构变更/撤销钮翻转）、焦点
     *  （经 segId 定位）、帧尾释放被移段、落盘/保存回调。 */
    fun reflect(out: EditOutcome?, textEdited: Boolean = false) {
        if (out == null) return
        if (out.clearActiveMarks) activeMarks = emptySet()
        canUndo = doc.canUndo
        canRedo = doc.canRedo
        // 渲染代数：驱动 VisualTransformation remember 键重算，修绘制层 paint 滞后
        renderTick++
        // UI 可观测段序列快照：LazyColumn 按 item key 增量 diff（替代整树销毁重建）
        segsView = doc.segs.toList()
        // 镜像全量重刷：结构变更/撤销重建后段对象全新（id 重编），旧 id 值态清掉。
        // 选区也纳入重刷条件（2026-12-15 系统性修复）：出列/回车等引擎程序化移光标后
        // 文本未变，若只按文本差异跳过回写，Compose 不会向 IME 推 updateSelection——
        // Gboard 内部光标与引擎失同步，后续 DEL 落在它以为的位置上（不可预期删除/吞事件）。
        val alive = doc.segs.filterIsInstance<NoteTextSeg>().map { it.id }.toSet()
        segValues.keys.retainAll(alive)
        for (seg in doc.segs.filterIsInstance<NoteTextSeg>()) {
            val fresh = mirrorOf(seg)
            val cur = segValues[seg.id]
            if (cur == null || cur.text != fresh.text || cur.selection != fresh.selection) {
                segValues[seg.id] = fresh
            }
        }
        val focusId = out.focusSegId
        if (focusId != null && out.focusCaret >= 0) {
            focusSeg(focusId, out.focusCaret, scroll = !out.noScroll)
        }
        onDirty?.invoke(doc.toRows())
        onChanged?.invoke()
    }
}
