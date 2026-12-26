package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.ItemCommand
import com.zzh.goodshare.core.action.CreateWorkspaceCommand
import com.zzh.goodshare.core.action.DeleteWorkspaceCommand
import com.zzh.goodshare.core.action.RenameWorkspaceCommand
import com.zzh.goodshare.core.data.listWorkspaceItems
import com.zzh.goodshare.core.data.listWorkspaces
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.Workspace
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.components.ErrorRetryView
import com.zzh.goodshare.ui.components.LoadingView
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.theme.Insets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 工作区页（behavior/e4-workspace.md §2-§6 逐字对位）：双层卡片化（D2 拍板）。
 * _selected 子态非路由；返回手势分层退出（选择 T4.3b2 > 内页 > 列表）；
 * 写路径全走命令（C4 消费面——Create/Rename/Delete :core E1 已落）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkspacePage(
    onNavigate: (String) -> Unit = {},
    onSelectionModeChanged: (Boolean) -> Unit = {},
) {
    var selected by remember { mutableStateOf<Workspace?>(null) }
    // T4.3b2 选择模式（e4-selection）：工作区内页动作集（+移出本工作区）
    val selection = remember { com.zzh.goodshare.ui.selection.SelectionController() }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.LaunchedEffect(selection.active) { onSelectionModeChanged(selection.active) }
    var entries by remember { mutableStateOf<List<Pair<Workspace, Int>>>(emptyList()) }
    var covers by remember { mutableStateOf<Map<String, List<InboxItem>>>(emptyMap()) }
    var items by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var formState by remember { mutableStateOf<WorkspaceFormState?>(null) }
    var sheetFor by remember { mutableStateOf<Pair<Workspace, Int>?>(null) }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch(Dispatchers.IO) {
            try {
                val list = AppGraph.repo.listWorkspaces()
                val coverItems = list.associate { ws -> ws.id to AppGraph.repo.listWorkspaceItems(ws.id) }
                entries = list.map { ws -> ws to (coverItems[ws.id]?.size ?: 0) }
                covers = coverItems
                selected?.let { sel -> items = coverItems[sel.id] ?: emptyList() }
                error = false
            } catch (e: Exception) {
                error = true
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    RepoReloadEffect { reload() }

    // 返回手势分层退出：工作区内页 > 列表（选择模式 T4.3b2 优先级更高，接线时前插）
    BackHandler(enabled = selected != null || selection.active) {
        if (selection.active) selection.exit() else selected = null
    }

    fun runCmd(cmd: ItemCommand, okMsg: String) {
        scope.launch(Dispatchers.IO) {
            try {
                val result = AppGraph.handler.execute(cmd)
                ToastManager.show(result.note ?: okMsg, ToastKind.SUCCESS)
                reload()
            } catch (e: ActionException) {
                // 失败要被感知：重名等 ActionException 原样 error Toast，不裸抛不静默
                ToastManager.show(e.message, ToastKind.ERROR)
            }
        }
    }

    Scaffold(
        bottomBar = {
            if (selection.active) {
                com.zzh.goodshare.ui.selection.SelectionActionBar(
                    controller = selection,
                    actions = com.zzh.goodshare.ui.selection.selectionBar(
                        inVaultView = false,
                        inWorkspaceView = selected != null,
                    ),
                    onExit = { selection.exit() },
                    onAction = { id ->
                        scope.launch {
                            com.zzh.goodshare.ui.selection.runSelectionBatch(
                                selection = selection,
                                items = items,
                                actionId = id,
                                vaultView = false,
                                workspaceId = selected?.id,
                                haptic = { c -> view.performHapticFeedback(c) },
                            )
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            // 新建 FAB：仅列表层（右下角 bottom=96 让位语言拍板）；Compose FAB 自带
            // navigationBars padding，96 让位语义由页面 contentPadding 承载
            if (selected == null) {
                FloatingActionButton(onClick = { formState = WorkspaceFormState.Create }, modifier = Modifier.offset(y = 2.dp)) { // 差值法：FAB 底 2661
                    Icon(Icons.Outlined.Add, contentDescription = "新建工作区")
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                reload()
            },
            modifier = Modifier.padding(padding),
        ) {
            // 基线物理锚（workspace_S1）：大标题主体 y≈120（titleLarge 直排，同 settings 页形态）
            Text(
                selected?.name ?: "工作区",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 4.2.dp, start = 16.dp, end = 16.dp), // 差值法 v2：标题主体 212
            )
            when {
                loading -> LoadingView()
                error -> ErrorRetryView(onRetry = { reload() })
                selected == null -> WorkspaceGrid(
                    entries = entries,
                    covers = covers,
                    onOpen = { selected = it },
                    onLongPress = { ws, count -> sheetFor = ws to count },
                )
                else -> WorkspaceItems(items, selection = selection, onOpenDetail = onNavigate)
            }
        }
    }

    // 长按管理弹层：重命名/删除（删除仅列表层可达——天然排除「正在浏览被删」）
    sheetFor?.let { (ws, count) ->
        ModalBottomSheet(onDismissRequest = { sheetFor = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                ListItem(
                    headlineContent = { Text("重命名「${ws.name}」") },
                    leadingContent = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    modifier = Modifier.clickable {
                        sheetFor = null
                        formState = WorkspaceFormState.Rename(ws.id, ws.name)
                    },
                )
                ListItem(
                    headlineContent = { Text("删除", color = MaterialTheme.colorScheme.error) },
                    leadingContent = {
                        Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    },
                    modifier = Modifier.clickable {
                        sheetFor = null
                        scope.launch {
                            // 守门 B 快捷删：空区轻确认；非空明示条数与去向
                            // （ackNonEmpty 只在人类确认后携带——动作层 AI 拒绝非空删除）
                            val ok = ConfirmDialogs.ask(
                                title = "删除工作区「${ws.name}」",
                                content = if (count > 0) {
                                    "这个工作区还有 $count 条内容。\n删除只解除归属，内容会保留在「全部」页。"
                                } else {
                                    null
                                },
                                confirmText = if (count > 0) "保留内容并删除" else "删除",
                                danger = true,
                            )
                            if (ok) runCmd(DeleteWorkspaceCommand(ws.id, ackNonEmpty = count > 0), "已删除")
                        }
                    },
                )
            }
        }
    }

    // 创建/重命名整页仪式（只产名称；写路径在本页命令）
    formState?.let { st ->
        WorkspaceForm(
            state = st,
            onSubmit = { name ->
            when (st) {
                is WorkspaceFormState.Create -> runCmd(CreateWorkspaceCommand(name), "已创建")
                is WorkspaceFormState.Rename -> {
                    if (name != st.initialName) {
                        runCmd(RenameWorkspaceCommand(st.workspaceId, name), "已重命名")
                    }
                }
            }
            formState = null
        },
            onClose = { formState = null },
        )
    }
}
