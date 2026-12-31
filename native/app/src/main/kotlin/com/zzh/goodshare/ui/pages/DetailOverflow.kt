package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.Routes
import com.zzh.goodshare.core.action.DeleteItemCommand
import com.zzh.goodshare.core.action.ReprocessCommand
import com.zzh.goodshare.core.action.SetAiEditableCommand
import com.zzh.goodshare.core.action.SetAiVisibleCommand
import com.zzh.goodshare.core.action.SetVaultCommand
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.WorkspacePickerDialog
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.components.OverflowItem
import com.zzh.goodshare.ui.components.OverflowSheet
import com.zzh.goodshare.ui.components.ToastManager
import android.util.Log
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.wiring.PrefsPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** ⋯ mymind 升起面板（ItemActions.overflowSheet 词汇表收口；SSOT：behavior/e4-detail.md §5）。
 *
 *  收录顺序（条件项过滤）：**删除（红字 danger 首位）→ 工作区 → 重新处理（条件）→
 *  [grouped] 保险箱 → 对AI可见 → 允许AI编辑 → 机器态（条件）**。条件规则在动作层
 *  词汇表收口，页面只按规则收录；全部动作经 commands 统一出口（成功触感+note toast）。 */
@Composable
internal fun DetailOverflowSheet(
    item: InboxItem,
    commands: DetailCommands,
    /** 宿主页面作用域：面板点击先 dismiss 再执行动作，sheet 自身 rememberCoroutineScope 会被
     *  立即取消（删除确认/保险箱/可见性等挂起动作永不落库）——必须由仍存活的宿主页持有。 */
    scope: CoroutineScope,
    onClose: () -> Unit,
    onDeleteDone: () -> Unit,
    onNavigate: (String) -> Unit,
    shareInspiration: Boolean = false,
    onShareInspiration: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    var showWorkspaceDialog by remember { mutableStateOf(false) }
    val machineMode = remember { PrefsPort.getBoolean("machine_mode_enabled") ?: false } // 默认关——普通人无入口

    val items = buildList {
        add(
            OverflowItem(
                Icons.Outlined.DeleteOutline,
                "删除",
                onClick = {
                    scope.launch {
                    // danger 确认（heavyImpact 由 ConfirmDialogs danger 档附）
                        if (ConfirmDialogs.ask("删除这条收集？", "删除后 30 天内可在『设置 → 最近删除』恢复。", danger = true)) {
                            commands.run(DeleteItemCommand(item.id!!))
                            ToastManager.show("已删除（30 天内可恢复）")
                            onDeleteDone()
                        }
                    }
                },
                danger = true,
            ),
        )
        add(OverflowItem(Icons.Outlined.Workspaces, "工作区", onClick = { showWorkspaceDialog = true }))
        add(
            OverflowItem(
                Icons.Outlined.ContentCopy,
                "复制全文",
                onClick = { copyFullText(context, com.zzh.goodshare.core.markdown.RichTextNative.markdownToPlain(item.bodyText)) },
            ),
        )
        // 重新处理：仅 image/url/chatlog 三类型收录（音/视频走专用「转写」入口、便签/文档收录即死项）
        if (item.itemType in REPROCESS_TYPES) {
            add(
                OverflowItem(
                    Icons.Outlined.RestartAlt,
                    "重新处理",
                    onClick = {
                        scope.launch {
                            if (ConfirmDialogs.ask(
                                    "重新处理这条？",
                                    "将重置为原文并重新执行 AI 处理，当前的 AI 产出与正文修改会被覆盖。",
                                    danger = true,
                                )
                            ) {
                                commands.run(ReprocessCommand(item.id!!))
                            }
                        }
                    },
                ),
            )
        }
        // grouped 连接组（Vault 进出拒/放规则在动作层；UI 不预过滤）
        add(
            OverflowItem(
                if (item.isVault) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                if (item.isVault) "移出保险箱" else "移入保险箱",
                onClick = {
                    scope.launch { commands.run(SetVaultCommand(item.id!!, !item.isVault), vaultContext = true) }
                },
                grouped = true,
            ),
        )
        // 分享时附带灵感区（方案 A：从分享范围勾选面迁移至此，运行时记住本次选择）
        add(
            OverflowItem(
                Icons.Outlined.AutoAwesome,
                "分享时附带灵感区（${if (shareInspiration) "已开" else "已关"}）",
                onClick = { onShareInspiration(!shareInspiration) },
                checked = shareInspiration,
                grouped = true,
            ),
        )
        add(
            OverflowItem(
                Icons.Outlined.Visibility,
                "对AI可见（${if (item.aiVisible) "已开" else "已关"}）",
                onClick = {
                    // author=ai 条目不收录（AI 自身笔记恒可见）——收录时即非 ai
                    scope.launch { commands.run(SetAiVisibleCommand(item.id!!, !item.aiVisible)) }
                },
                checked = item.aiVisible,
                grouped = true,
            ),
        )
        add(
            OverflowItem(
                Icons.Outlined.EditNote,
                "允许AI编辑（${if (item.aiEditable) "已开" else "已关"}）",
                onClick = {
                    scope.launch { commands.run(SetAiEditableCommand(item.id!!, !item.aiEditable)) }
                },
                checked = item.aiEditable,
                grouped = true,
            ),
        )
        // 机器态：设置「机器码」开关开启才收录（P1-5：独立二级页，不再切换读态正文）
        if (machineMode) {
            add(
                OverflowItem(Icons.Outlined.Code, "机器态", onClick = {
                    onNavigate(Routes.machine(item.id!!))
                }),
            )
        }
    }

    // 面板壳（点按 = 先 pop 再执行——OverflowSheet 内部处理 dismiss）
    OverflowSheet(items = items, onDismiss = onClose)

    if (showWorkspaceDialog) {
        WorkspacePickerDialog(
            onPick = { wsId ->
                showWorkspaceDialog = false
                scope.launch { commands.run(com.zzh.goodshare.core.action.AddToWorkspaceCommand(workspaceId = wsId, itemId = item.id!!)) }
            },
            onDismiss = { showWorkspaceDialog = false },
        )
    }
}

/** 复制（纯文本口径：调用方负责剥壳，与分享 PDF 同源）；统一剪贴板出口带保险箱敏感标记。 */
internal fun copyFullText(context: android.content.Context, text: String, toast: String = "已复制全文") {
    com.zzh.goodshare.wiring.VaultSecureGate.copyText(context, text)
    ToastManager.show(toast)
}

/** 重新处理收录类型（条件规则对位：image/url/chatlog 三类型）。 */
internal val REPROCESS_TYPES = setOf("image", "url", "chatlog")

