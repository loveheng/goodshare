package com.zzh.goodshare.ui.pages

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.AiSessionCommand
import com.zzh.goodshare.core.action.AiSessionPhase
import com.zzh.goodshare.core.action.UpdateItemCommand
import com.zzh.goodshare.core.ai.AiSessionController
import com.zzh.goodshare.core.ai.isAiTakeover
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.ToastAction
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 详情页 AI 写回会话编排器（P1-2 切片二：自 DetailContent 内联迁出——Composable 只调
 *  方法+收集状态；:core AiSessionController 纯件，SSOT=behavior/e4-ai-diff.md）。
 *  settle 1.5s / 接管判定（trim 比较，未接管保留）/ §8.7 显式操作竞态全在控制器；
 *  相位/基线非 Compose state，经 onChanged→tick 强制重组（ListenableBuilder 对位）。 */
internal class DetailAiSessionController(
    private val scope: CoroutineScope,
    item: InboxItem,
    private val commands: DetailCommands,
    /** flush 失败兜底草稿 id（条目专属；编辑态恢复 enterEdit 共用同一键）。 */
    private val flushDraftId: String,
    private val isEditing: () -> Boolean,
    private val readEditorText: () -> String,
    private val writeEditorText: (String) -> Unit,
) {
    var tick by mutableStateOf(0)
        private set
    var programmaticEditTick by mutableStateOf(0) // 程序化整篇替换重建 composer（replaceAll+清撤销栈对位 §8.4）
        private set
    var diffSheet by mutableStateOf<Pair<String, String>?>(null) // 基线↔当前（只读）
        private set
    var revisionSheet by mutableStateOf<String?>(null) // ai_revisions 最新条（MVP 复制/插入）
        private set

    /** 会话态与最新快照同源（sync(item) 随条目刷新；flush 重试以其为事实源）。 */
    private var latest: InboxItem = item

    private val settleScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val session: AiSessionController = AiSessionController(
        itemId = item.id ?: "",
        readItem = { AppGraph.repo.byId(item.id!!, includeDeleted = true, includeVault = true) },
        readLatestAi = { AppGraph.repo.latestAiRevision(item.id!!) },
        apply = { cmd ->
            withContext(Dispatchers.IO) { AppGraph.handler.execute(cmd, vaultContext = item.isVault) }
        },
        readText = { readEditorText() },
        settleScope = settleScope,
    ).also { c ->
        c.onChanged = { tick++ }
        c.onTakeover = {
            // 接管 Toast（§7：3s 非阻断、绝不弹确认框）——恢复能力交给历史面板
            ToastManager.show(
                "已切换手动编辑",
                action = ToastAction("查看 AI 历史") {
                    scope.launch {
                        revisionSheet = withContext(Dispatchers.IO) {
                            AppGraph.repo.latestAiRevision(item.id!!)
                        }
                    }
                },
            )
        }
        c.sync(item)
    }

    /** 会话态与最新快照同源（AI 可能在页面打开期间又写回了一次；_reload sync 对位）。 */
    fun sync(item: InboxItem) {
        latest = item
        session.sync(item)
    }

    fun dispose() {
        session.dispose()
        settleScope.cancel()
    }

    /** 退场强制落定（§8.3）：evaluate 以实时库态+实时文本判定——未接管（删回原样）
     *  会话保留、idle 相位空转；T4.9 简化版（pending 无条件闭环）由此退役。 */
    fun flush() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                session.flush()
            } catch (e: Exception) {
                Log.w("DetailPage", "[DEGRADE] ai_session_flush_failed item=${latest.id}", e)
                // flush 失败 ≠ 可丢：手改文本可能从未落库（DB 停旧 AI 版本，重读兜不住）。
                // ① 重试接管闭环（与 AiSessionController.close 同语义：idle + 当前文本落库）
                val text = aiSessionTextFor(latest)
                var ok = false
                if (text != null) {
                    try {
                        AppGraph.handler.execute(
                            AiSessionCommand(latest.id!!, phase = AiSessionPhase.idle, humanMd = text),
                            vaultContext = latest.isVault,
                        )
                        ok = true
                    } catch (e2: Exception) {
                        Log.w("DetailPage", "[DEGRADE] ai_session_flush_retry_failed item=${latest.id}", e2)
                    }
                }
                // ② 重试也失败（或无会话态可判）→ 条目专属草稿兜底，进编辑态时恢复提示
                if (!ok && text != null) {
                    try {
                        AppGraph.drafts.save(flushDraftId, latest.id!!, text)
                    } catch (e3: Exception) {
                        Log.e("DetailPage", "[DEGRADE] ai_flush_draft_save_failed item=${latest.id}", e3)
                    }
                }
            }
        }
    }

    /** flush 失败兜底判定（只读）：会话开启且当前文本相对接管快照有改 → 返回待救文本，
     *  否则 null（未接管/会话已关 = 无手改可丢，不必兜底）。与 AiSessionController.evaluate
     *  同口径：PENDING 基线=ai_revisions 最新条、RESTORED 基线=humanMdBaseline。 */
    private fun aiSessionTextFor(it: InboxItem): String? {
        if (!session.isOpen) return null
        val current = readEditorText()
        val start = if (session.phase == AiSessionPhase.restored) {
            it.humanMdBaseline ?: ""
        } else {
            runCatching { AppGraph.repo.latestAiRevision(it.id!!) }.getOrNull() ?: (it.humanMd ?: "")
        }
        return if (isAiTakeover(current, start)) current else null
    }

    private fun currentBodyText(): String = if (isEditing()) readEditorText() else latest.bodyText

    private fun pushProgrammatic(md: String) {
        if (isEditing()) {
            writeEditorText(md)
            programmaticEditTick++ // 重建 composer state = replaceAll + 清撤销栈（§8.4）；读态无编辑器只落库
        }
    }

    fun viewDiff() {
        val base = session.baseline ?: ""
        if (base.isEmpty()) return
        diffSheet = base to currentBodyText()
    }

    fun restore() {
        scope.launch {
            val base = try {
                session.restore()
            } catch (e: ActionException) {
                ToastManager.show(e.message ?: "操作失败", ToastKind.ERROR)
                return@launch
            }
            if (base == null) {
                ToastManager.show("没有可还原的 AI 改动")
                return@launch
            }
            pushProgrammatic(base)
        }
    }

    fun reapply() {
        scope.launch {
            val ai = try {
                session.reapplyAi()
            } catch (e: ActionException) {
                ToastManager.show(e.message ?: "操作失败", ToastKind.ERROR)
                return@launch
            }
            if (ai == null) {
                ToastManager.show("AI 版本已不可恢复")
                return@launch
            }
            pushProgrammatic(ai)
        }
    }

    fun insertAiText(ai: String) {
        // 历史面板「插入」= 追加到正文末尾（MVP 口径）。接管后会话已关闭，插入是
        // 「取回内容」而非「还原」，不重建会话态。
        val cur = currentBodyText()
        val next = if (cur.trim().isEmpty()) ai else cur.trimEnd() + "\n\n" + ai
        pushProgrammatic(next)
        scope.launch { commands.run(UpdateItemCommand(id = latest.id!!, humanMd = next), toastNote = false) }
    }

    fun dismissDiff() {
        diffSheet = null
    }

    fun dismissRevision() {
        revisionSheet = null
    }
}
