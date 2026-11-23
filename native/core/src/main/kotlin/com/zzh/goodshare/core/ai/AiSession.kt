package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.AiSessionCommand
import com.zzh.goodshare.core.action.AiSessionPhase
import com.zzh.goodshare.core.model.InboxItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 接管 settle 窗口（ai-writeback-revert §5 / §8.2 / §8.3）。
 *
 *  为什么要延迟：用户手滑多打的字，在窗口内删掉则会话毫发无损；`Ctrl+Z`
 *  也只需恢复文本，不必重建会话态。落库翻转延迟到「编辑停顿 1.5s」。 */
const val AI_SETTLE_WINDOW_MILLIS = 1500L

/** 库态 → 会话相位。
 *
 *  **§3.1 不变量的归一出口**：基线为空 ⟺ 无未关闭会话。即使外部把
 *  `ai_session_state` 写成了 pending 而基线为空（写坏 / 旧数据），这里也
 *  一律归一为 idle——宁可不挂悬浮条，也不挂一个「点了还原毫无变化」的
 *  空会话。 */
fun aiSessionPhaseOf(item: InboxItem): AiSessionPhase {
    val baseline = item.humanMdBaseline
    if (baseline == null || baseline.isEmpty()) return AiSessionPhase.idle
    return when (item.aiSessionState) {
        "restored" -> AiSessionPhase.restored
        "pending" -> AiSessionPhase.pending
        else -> AiSessionPhase.idle
    }
}

/** 接管判定（§8.2）：以**进入状态时的快照**为基准，`trim` 后比较。
 *
 *  - 纯首尾空格 / 换行误触不算接管（`trim` 已涵盖）；
 *  - 光标 / 选区移动不产生 onChanged，根本不会走到这里；
 *  - 手滑打字又删回原样 → 判定未接管，悬浮条保留、会话继续。 */
fun isAiTakeover(currentText: String, sessionStartText: String): Boolean =
    currentText.trim() != sessionStartText.trim()

/** AI 写回会话状态机（ai-writeback-revert §4/§5/§8）。
 *
 *  职责边界：**只管会话态与接管判定**，不管文本怎么渲染、不管编辑器怎么
 *  存盘——正文的读与写全由宿主经闭包注入（[readText] / [apply]），本类
 *  因此可脱离 Android 组件树与真实数据库单测（behavior/e4-ai-diff.md）。
 *
 *  三态迁移：
 *  ```text
 *  CLOSED(idle) --AI写回--> PENDING --点[还原]--> RESTORED
 *      ^                       |                     |
 *      |                    接管(手改)             接管(手改)
 *      +----------------------+---------------------+
 *  ```
 *  PENDING/RESTORED 下用户手动改字 → [noteUserEdit] 起 settle 计时器 →
 *  到期（或 [flush] 强制）以**实时库态 + 实时文本**判定是否真接管。 */
class AiSessionController(
    val itemId: String,
    /** 实时读条目（防竞态：判定一律以库里的最新态为准，§8.7）。 */
    private val readItem: suspend () -> InboxItem?,
    /** 读 ai_revisions 最新条快照（PENDING 的「AI 版」与 RESTORED 的恢复源）。 */
    private val readLatestAi: suspend () -> String?,
    /** 会话态落库（唯一写入口 = ItemActionHandler）。 */
    private val apply: suspend (AiSessionCommand) -> Any?,
    /** 读编辑器活文本（保存前的手改也必须计入接管判定）。 */
    private val readText: () -> String,
    /** settle 计时器宿主作用域（dispose 时随宿主取消；计时到期在此判定）。 */
    private val settleScope: CoroutineScope,
    private val settleMillis: Long = AI_SETTLE_WINDOW_MILLIS,
) {
    /** 接管闭环后回调（宿主弹 Toast：非阻断，恢复能力交给历史面板）。 */
    var onTakeover: (() -> Unit)? = null

    /** 相位 / 基线变化通知（宿主刷新悬浮条显隐与 summary；notifyListeners 对位）。 */
    var onChanged: (() -> Unit)? = null

    var phase: AiSessionPhase = AiSessionPhase.idle
        private set

    var baseline: String? = null
        private set

    /** 是否有「未关闭且可操作」的会话（悬浮条显隐依据）。 */
    val isOpen: Boolean
        get() = phase != AiSessionPhase.idle && !baseline.isNullOrEmpty()

    private var settleJob: Job? = null
    private var disposed = false

    /** 用最新条目快照对齐内存态（页面刷新 / 外部写回后调用）。
     *
     *  相位或基线发生变化时也取消 pending 的 settle 计时器：外部已改写了
     *  会话态，旧的接管判定基准随即失效（§8.7 同源口径）。 */
    fun sync(item: InboxItem) {
        val p = aiSessionPhaseOf(item)
        val b = item.humanMdBaseline
        if (p == phase && b == baseline) return
        phase = p
        baseline = b
        cancelSettleJob()
        onChanged?.invoke()
    }

    /** 用户在编辑器里改了字（宿主 onChanged 接入）：会话未开则完全无感，
     *  已开则**重置** settle 计时器（连续输入只在最后一次停顿后判定一次）。 */
    fun noteUserEdit() {
        if (phase == AiSessionPhase.idle) return
        restartSettle()
    }

    /** 显式操作优先（§8.7）：悬浮条任意按钮点击时第一时间取消 pending 计时器
     *  并阻断其落库回调，杜绝「点还原后计时器到期误判接管」的竞态。 */
    fun cancelSettle() = cancelSettleJob()

    /** 生命周期强制落定（§8.3）：编辑器 dispose / 路由离开 / 切后台时调用。
     *
     *  settle 把状态翻转延迟了 1.5s，期间若 App 被杀或切后台，DB 仍停在旧
     *  会话态而文本已是手改版 → 重开时状态/文本 mismatch。故这些点必须
     *  立即提交（含当前文本与状态翻转，缺一不可）。 */
    suspend fun flush() {
        cancelSettleJob()
        evaluate()
    }

    /** 还原到基线（AI 动笔前）。返回应灌回编辑器的正文，无会话则 null。 */
    suspend fun restore(): String? {
        cancelSettleJob()
        // 实时读（不依赖内存旧值）：悬浮条可能在库态已被别处改写后才被点到。
        val item = readItem() ?: return null
        val base = item.humanMdBaseline
        if (base == null || base.isEmpty()) return null
        apply(AiSessionCommand(itemId, phase = AiSessionPhase.restored))
        if (disposed) return base
        phase = AiSessionPhase.restored
        baseline = base
        onChanged?.invoke()
        return base
    }

    /** 换回 AI 版（恢复源 = `ai_revisions` 最新条，§3.2）。
     *  返回应灌回编辑器的正文，无快照则 null。 */
    suspend fun reapplyAi(): String? {
        cancelSettleJob()
        val ai = readLatestAi()
        if (ai == null || ai.isEmpty()) return null
        apply(AiSessionCommand(itemId, phase = AiSessionPhase.pending, humanMd = ai))
        if (disposed) return ai
        phase = AiSessionPhase.pending
        onChanged?.invoke()
        return ai
    }

    fun dispose() {
        disposed = true
        cancelSettleJob()
    }

    private fun cancelSettleJob() {
        settleJob?.cancel()
        settleJob = null
    }

    private fun restartSettle() {
        cancelSettleJob()
        settleJob = settleScope.launch {
            delay(settleMillis)
            // 已过 delay 进入判定后，cancel 不得掐断进行中的落库闭环（对齐 Dart
            // 「Timer.cancel 只阻断未触发的回调」语义）。
            withContext(NonCancellable) {
                evaluate()
            }
        }
    }

    /** 接管判定与闭环。**每次都以实时库态 + 实时文本为准**（§8.7）——
     *  绝不依赖计时器闭包捕获的旧相位 / 旧基线。 */
    private suspend fun evaluate() {
        val item = readItem() ?: return
        if (disposed) return
        val p = aiSessionPhaseOf(item)
        if (p == AiSessionPhase.idle) return
        val current = readText()
        // 进入状态时的快照：RESTORED=基线；PENDING=AI 版（取 ai_revisions 最新条，
        // 与 §3.2 同口径，不在 Meta 冗余存全文）。
        val start = if (p == AiSessionPhase.restored) {
            item.humanMdBaseline ?: ""
        } else {
            readLatestAi() ?: (item.humanMd ?: "")
        }
        if (!isAiTakeover(current, start)) return // 删回原样 → 未接管，会话保留
        close(text = current)
    }

    /** 接管闭环（§5）：基线置 null + 会话关闭 + 当前文本落库，一步事务完成。
     *
     *  被放弃的 AI 版无需在此重复追加 `ai_revisions`——它在写回时已由
     *  `apply_ai_result` 落过一条（§5 步骤 1 的持久留痕由此成立），此处只负责
     *  闭环与留好「可找回」的入口（Toast → 历史面板）。 */
    private suspend fun close(text: String) {
        apply(AiSessionCommand(itemId, phase = AiSessionPhase.idle, humanMd = text))
        if (disposed) return
        phase = AiSessionPhase.idle
        baseline = null
        onChanged?.invoke()
        onTakeover?.invoke()
    }
}
