package com.zzh.goodshare.ui.pages

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.action.DeleteForeverCommand
import com.zzh.goodshare.core.action.RestoreCommand
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.components.EmptyStateView
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.components.LoadingView
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 最近删除（behavior/e4-nav-vault.md §2 逐字对位；lib/pages/recent_deleted_page.dart 实然冻结）：
 * 保留期内恢复或手动彻底删除；30 天启动自动物理清理（AppGraph.init 补挂）。
 * 清空胶囊 = 右下拇指区悬浮（破坏性动作离开顶栏高频区拍板），滚动方向隐显
 * （下滑浏览隐藏、上滑回看/静止显示，无手写阈值防抖）；出口 = 显式 ×。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecentDeletedPage(onExit: () -> Unit) {
    var items by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch(Dispatchers.IO) {
            try {
                items = AppGraph.handler.listDeleted()
            } finally {
                loading = false
            }
        }
    }

    // 首帧 + 外部写入（MCP/AI 管线）+ resume 兜底重读（RepoAutoReload 对位）
    RepoReloadEffect { reload() }

    // 写动作统一薄出口（R1：失败必须被感知）：Toast 弹原因，成功按需提示。
    suspend fun runAction(action: suspend () -> Unit, doneText: String) {
        try {
            withContext(Dispatchers.IO) { action() }
            ToastManager.show(doneText, kind = ToastKind.SUCCESS)
        } catch (e: ActionException) {
            ToastManager.show(e.message ?: "操作失败", kind = ToastKind.ERROR)
        }
        reload()
    }

    suspend fun confirmClearAll() {
        if (items.isEmpty()) return
        val ok = ConfirmDialogs.ask(
            "清空最近删除？",
            "将立即彻底删除全部 ${items.size} 条，不可恢复。",
            confirmText = "清空",
            danger = true,
        )
        if (ok) runAction({ AppGraph.handler.purgeAllDeleted() }, "已清空")
    }

    suspend fun confirmDeleteForever(it: InboxItem) {
        val ok = ConfirmDialogs.ask(
            "彻底删除这条？",
            "立即物理删除（含附件），不可恢复。",
            confirmText = "删除",
            danger = true,
        )
        if (ok) runAction({ AppGraph.handler.execute(DeleteForeverCommand(it.id!!)) }, "已彻底删除")
    }

    // 清空胶囊滚动隐显：滚动方向天然驱动（向列表尾滚=浏览→隐藏；回滚/静止→显示）。
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val clearVisible by remember {
        derivedStateOf {
            !listState.isScrollInProgress || !listState.lastScrolledForward
        }
    }
    val fabOpacity by animateFloatAsState(
        targetValue = if (clearVisible && items.isNotEmpty()) 1f else 0f,
        animationSpec = tween(150),
        label = "clearFabOpacity",
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GoodshareIconButton(onClick = onExit) {
                            Icon(Icons.Outlined.Close, contentDescription = "关闭")
                        }
                        Text("最近删除")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            // 右下悬浮胶囊（danger 实底；空态禁用——opacity 0 + 点击禁用双保险，IgnorePointer 对位）
            FloatingActionButton(
                onClick = { if (fabOpacity > 0.5f) scope.launch { confirmClearAll() } },
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
                modifier = Modifier
                    .alpha(fabOpacity),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Icon(Icons.Outlined.ClearAll, contentDescription = null)
                    Text(
                        "清空全部（${items.size}）",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                loading -> Box(Modifier.fillMaxSize()) { LoadingView() }
                items.isEmpty() -> Box(Modifier.fillMaxSize()) {
                    EmptyStateView("没有可恢复的条目", modifier = Modifier.align(Alignment.Center))
                }
                else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(items, key = { it.id ?: "" }) { it ->
                        DeletedTile(
                            item = it,
                            onRestore = { scope.launch { runAction({ AppGraph.handler.execute(RestoreCommand(it.id!!)) }, "已恢复") } },
                            onDeleteForever = { scope.launch { confirmDeleteForever(it) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeletedTile(item: InboxItem, onRestore: () -> Unit, onDeleteForever: () -> Unit) {
    val deletedAt = item.deletedAt?.let {
        java.util.Date(it).toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
    }
    ListItem(
        headlineContent = {
            Text(
                if (item.preview.isEmpty()) "（无文本内容）" else item.preview,
                maxLines = 1,
            )
        },
        supportingContent = {
            Text(
                if (deletedAt == null) {
                    "已删除"
                } else {
                    "删除于 %d-%02d %02d:%02d".format(deletedAt.monthValue, deletedAt.dayOfMonth, deletedAt.hour, deletedAt.minute)
                },
            )
        },
        leadingContent = {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = null)
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRestore) { Text("恢复") }
                IconButton(onClick = onDeleteForever) {
                    Icon(Icons.Outlined.DeleteForever, contentDescription = "彻底删除")
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
