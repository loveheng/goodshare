package com.zzh.goodshare.ui.selection

import android.view.HapticFeedbackConstants
import kotlin.coroutines.resume
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.DeleteItemCommand
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.action.PinCommand
import com.zzh.goodshare.core.action.RemoveFromWorkspaceCommand
import com.zzh.goodshare.core.action.SetVaultCommand
import com.zzh.goodshare.core.action.AddToWorkspaceCommand
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.WorkspacePickerDialog
import kotlinx.coroutines.launch

/** 批量执行收口（e4-selection §2 BatchActionExecutor）：全部动作走
 *  [ItemActionHandler.executeAll] 事务；UI 只组装命令 + 呈现结果反馈。
 *  部分失败由动作层整体回滚，异常消息原样上屏（消息即 UI 友好文案契约）。 */
class BatchActionExecutor(private val handler: ItemActionHandler) {

    /** 执行并弹反馈；返回是否全部成功。调用方据此退出选择模式。 */
    suspend fun run(
        selected: List<InboxItem>,
        build: (InboxItem) -> com.zzh.goodshare.core.action.ItemCommand,
        successMsg: String,
        vaultContext: Boolean = false,
        haptic: (Int) -> Unit,
    ): Boolean {
        if (selected.isEmpty()) return false
        return try {
            handler.executeAll(
                selected.map { build(it) },
                vaultContext = vaultContext,
            )
            // 成功落库触感（ui-design §6.0 触感映射：medium=成功落库）
            haptic(HapticFeedbackConstants.VIRTUAL_KEY)
            ToastManager.show("${successMsg}（${selected.size} 条）", kind = ToastKind.SUCCESS)
            true
        } catch (e: ActionException) {
            ToastManager.show(e.message, kind = ToastKind.ERROR)
            false
        }
    }
}

/** 列表批量动作统一执行（e4-selection §3，组合E 各列表面共用；动作集规则在
 *  [selectionBar]，执行语义在此收口）：
 *  - 置顶：混合态整批置顶（拍板「混合态只显示置顶」——任一未置顶→整批置顶）；
 *  - 保险箱：列表 = 整批移入；保险箱视图 = 整批移出（vaultContext）；
 *  - 工作区：选择器 → 整批加入（Vault 条目动作层拒绝，事务整体回滚不拆单）；
 *  - 移出本工作区：仅工作区内页，整批解除归属回「全部」，**不删条目**——文案与
 *    「删除」严格分开（轻动作无确认）；
 *  - 删除：确认弹窗只报数量（拍板），软删 30 天兜底。
 *  成功即退出选择模式（列表刷新由各页 RepoReloadEffect 承担）。 */
suspend fun runSelectionBatch(
    selection: SelectionController,
    items: List<InboxItem>,
    actionId: String,
    vaultView: Boolean,
    workspaceId: String? = null,
    onPickWorkspace: suspend () -> String? = { null },
    haptic: (Int) -> Unit,
) {
    val selected = items.filter { selection.isSelected(it.id!!) }
    val executor = BatchActionExecutor(AppGraph.handler)
    when (actionId) {
        "set_pin" -> {
            val anyUnpinned = selected.any { !it.isPinned }
            val ok = executor.run(
                selected,
                build = { PinCommand(it.id!!, anyUnpinned) },
                successMsg = if (anyUnpinned) "已置顶" else "已取消置顶",
                haptic = haptic,
            )
            if (ok) selection.exit()
        }
        "set_vault" -> {
            val ok = executor.run(
                selected,
                build = { SetVaultCommand(it.id!!, !vaultView) },
                successMsg = if (vaultView) "已移出保险箱" else "已移入保险箱",
                vaultContext = vaultView,
                haptic = haptic,
            )
            if (ok) selection.exit()
        }
        "workspace" -> {
            val chosen = onPickWorkspace()
            if (chosen.isNullOrEmpty()) return
            val ok = executor.run(
                selected,
                build = { AddToWorkspaceCommand(chosen, it.id!!) },
                successMsg = "已加入工作区",
                haptic = haptic,
            )
            if (ok) selection.exit()
        }
        "remove_from_workspace" -> {
            // §3.3 移除语义：解除归属回「全部」、不删条目——轻动作无确认，文案明示去与留。
            if (workspaceId.isNullOrEmpty()) return
            val ok = executor.run(
                selected,
                build = { RemoveFromWorkspaceCommand(workspaceId, it.id!!) },
                successMsg = "已移出工作区（条目保留在「全部」）",
                haptic = haptic,
            )
            if (ok) selection.exit()
        }
        "delete" -> {
            val confirmed = ConfirmDialogs.ask(
                title = "删除 ${selected.size} 条收集？",
                content = "删除后 30 天内可在「设置 → 最近删除」恢复。",
                confirmText = "删除",
                danger = true,
            )
            if (!confirmed) return
            val ok = executor.run(
                selected,
                build = { DeleteItemCommand(it.id!!) },
                successMsg = "已删除",
                // 保险箱视图删除同样需要 Vault 上下文，否则动作层按不可见拒绝（「条目不存在」）。
                vaultContext = vaultView,
                haptic = haptic,
            )
            if (ok) selection.exit()
        }
    }
}

/** light 触感（长按进模式=模式信号，ui-design §6.0）。 */
fun lightHaptic(view: android.view.View) {
    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}
