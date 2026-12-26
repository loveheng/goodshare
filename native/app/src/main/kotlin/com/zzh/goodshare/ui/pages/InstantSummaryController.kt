package com.zzh.goodshare.ui.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zzh.goodshare.core.ai.OnDeviceHostUnavailable
import com.zzh.goodshare.core.ai.OnDeviceOutcome
import com.zzh.goodshare.core.mcp.InstantPrompts
import com.zzh.goodshare.core.mcp.InstantSummaryResult
import com.zzh.goodshare.core.mcp.InstantTools
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ⚡即时摘要编排器（P1-2：AI 编排自 SummaryCard 内联函数迁出——Composable 只调方法+收集状态）。
 *  状态机语义零变化：Idle → Running → Preview/Failed；DeferredPending = W6-a 冷态入池占位。
 *  端侧路径（behavior/e4-nav-vault.md §5.6；item_detail_page._runInstantOnDevice 对位）：
 *  allow_deferred=true 走宿主端侧算力（instruction/input = InstantPrompts 双消费 SSOT）。
 *  Immediate=温热态秒级直出（预览流程）；Deferred=登记占位，Pull 收敛归消费服务。
 *  错误语义：宿主未连入（环境态）→ 失败注记；宿主 error 帧（配额/拒绝）→ toast +
 *  失败注记（降级显式可知，不静默吞）。 */
internal class InstantSummaryController(private val scope: CoroutineScope) {

    var state: InstantSummaryState by mutableStateOf(InstantSummaryState.Idle)
        private set

    /** 摘要卡回到管线态（刷新/转后台/采用/忽略共用）。 */
    fun reset() {
        state = InstantSummaryState.Idle
    }

    suspend fun restorePending(itemId: String?) {
        if (!AppGraph.caps.onDeviceAsyncEnabled) return
        val pending = AppGraph.onDevice.service.tasksForItem(itemId ?: "")
        if (pending.isNotEmpty()) {
            state = InstantSummaryState.DeferredPending(pending.first().taskId)
        }
    }

    /** W6-a 终态事件收敛（DisposableEffect 生命周期由调用方管理）。 */
    fun observeEvents(itemId: String?): Job = scope.launch {
        AppGraph.onDevice.service.events.collect { ev ->
            if (ev.itemId != itemId) return@collect
            state = when {
                ev.isResult -> InstantSummaryState.Preview(ev.result ?: "", System.currentTimeMillis())
                else -> InstantSummaryState.Failed(ev.reason ?: "端侧分析失败")
            }
            if (ev.isResult) ToastManager.show("端侧分析完成，摘要可一键采用或忽略")
        }
    }

    fun runInstant(item: InboxItem) {
        if (state is InstantSummaryState.Running || state is InstantSummaryState.DeferredPending) return
        state = InstantSummaryState.Running
        scope.launch {
            // W6-a：开关开 → 端侧路径（冷态入池回占位）；关 → 既有 sampling 管线（零变化）。
            if (AppGraph.caps.onDeviceAsyncEnabled) {
                runInstantOnDevice(item)
                return@launch
            }
            val r = try {
                withContext(Dispatchers.IO) {
                    InstantTools.summarizeNowForUi(item) { p ->
                        AppGraph.mcpEngine.reverseRequest("sampling/createMessage", p)
                    }
                }
            } catch (e: Exception) {
                InstantSummaryResult("sampling_failed", null, e.message ?: "sampling 反向请求失败")
            }
            state = when {
                r.status == "ok" && !r.summaryMd.isNullOrBlank() ->
                    InstantSummaryState.Preview(r.summaryMd!!.trim(), System.currentTimeMillis())
                r.status == "ok" ->
                    InstantSummaryState.Failed("摘要无变化（可能内容过短或模型无新产出）")
                else -> InstantSummaryState.Failed(r.hint ?: r.status)
            }
        }
    }

    fun cancelInstantDeferred(taskId: String) {
        scope.launch {
            AppGraph.onDevice.service.dropTask(taskId)
            state = InstantSummaryState.Idle
        }
    }

    private suspend fun runInstantOnDevice(item: InboxItem) {
        val prev = item.summaryMd?.trim() ?: ""
        val body = item.bodyText
        try {
            val outcome = AppGraph.onDevice.service.complete(
                instruction = InstantPrompts.SYSTEM,
                input = InstantPrompts.userPrompt(item, body),
                allowDeferred = true,
            )
            state = when (outcome) {
                is OnDeviceOutcome.Immediate -> {
                    val text = outcome.text.trim()
                    when {
                        text.isEmpty() -> InstantSummaryState.Failed("宿主未产出内容")
                        text == prev ->
                            InstantSummaryState.Failed("摘要无变化（可能内容过短或模型无新产出）")
                        else -> {
                            ToastManager.show("已生成摘要，可一键采用或忽略")
                            InstantSummaryState.Preview(text, System.currentTimeMillis())
                        }
                    }
                }
                is OnDeviceOutcome.Deferred -> {
                    AppGraph.onDevice.service.registerDeferred(
                        taskId = outcome.taskId,
                        itemId = item.id!!,
                        bodyMd5 = InboxItem.bodyMd5(item.humanMd),
                        instruction = "即时摘要",
                        expiryMs = outcome.expiryMs,
                    )
                    ToastManager.show("已排队后台分析，结果自动回填")
                    InstantSummaryState.DeferredPending(outcome.taskId)
                }
            }
        } catch (e: OnDeviceHostUnavailable) {
            // 环境态（宿主未连入）：失败注记，与宿主失败帧区分
            state = InstantSummaryState.Failed(e.message ?: "宿主未连入")
        } catch (e: Exception) {
            // 宿主 error 帧（配额/拒绝）：toast + 失败注记（降级显式可知，不静默吞）
            ToastManager.show("端侧分析失败：${e.message}", ToastKind.ERROR)
            state = InstantSummaryState.Failed(e.message ?: "端侧分析失败")
        }
    }
}
