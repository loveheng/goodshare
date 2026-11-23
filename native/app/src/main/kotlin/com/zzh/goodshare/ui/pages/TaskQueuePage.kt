package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.components.EmptyStateView
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.components.LoadingView
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AI 任务队列（behavior/e4-nav-vault.md §3 逐字对位；lib/pages/task_queue_page.dart 实然冻结）：
 * 端侧 AI 处理任务状态可见 + 管理（启动/暂停/删除，删除**不删条目**）。
 * 任务状态变化不经过条目通知（Repository 只在条目变更时广播），页面可见期间 3s 轮询
 * + 手动下拉刷新；出口 = 显式 ×（去箭头拍板的完整形态）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskQueuePage(onExit: () -> Unit) {
    var tasks by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun reload(onDone: (() -> Unit)? = null) {
        scope.launch(Dispatchers.IO) {
            try {
                tasks = AppGraph.repo.listTasks()
            } finally {
                loading = false
                refreshing = false
                onDone?.invoke()
            }
        }
    }

    // 首帧 + 页面可见期 3s 轮询（任务状态变化不经过条目广播——实然照录）
    LaunchedEffect(Unit) {
        reload()
        while (true) {
            delay(3000)
            reload()
        }
    }

    fun snack(message: String) = ToastManager.show(message)

    // 暂停：仅对「等待」中的任务生效（已在 processing 的不打断）。
    fun pause(taskId: String) {
        scope.launch(Dispatchers.IO) {
            val ok = AppGraph.repo.pauseTask(taskId)
            withContext(Dispatchers.Main) {
                snack(if (ok) "已暂停，不再自动处理" else "只有「等待」中的任务能暂停")
            }
            reload()
        }
    }

    // 启动：把暂停/失败/已取消的任务重新放回队列。
    fun resume(taskId: String) {
        scope.launch(Dispatchers.IO) {
            val ok = AppGraph.repo.resumeTask(taskId)
            withContext(Dispatchers.Main) {
                snack(if (ok) "已启动，重新排队" else "该任务当前状态无法启动")
            }
            reload()
        }
    }

    fun confirmDelete(taskId: String) {
        scope.launch {
            val ok = ConfirmDialogs.ask(
                "删除这个任务？",
                "仅从队列移除，不会删除对应条目。",
                confirmText = "删除",
                danger = true,
            )
            if (!ok) return@launch
            withContext(Dispatchers.IO) { AppGraph.repo.deleteTask(taskId) }
            snack("已删除任务")
            reload()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GoodshareIconButton(onClick = onExit) {
                            Icon(Icons.Outlined.Close, contentDescription = "关闭")
                        }
                        Text("AI 任务队列")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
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
            when {
                loading -> Box(Modifier.fillMaxSize()) { LoadingView() }
                tasks.isEmpty() -> Box(Modifier.fillMaxSize()) {
                    // 空态顶部 200 垫（Flutter SizedBox(height:200) 对位）；下拉空态也能拉起
                    // （PullToRefreshBox 空内容仍可刷新，AlwaysScrollable 对位）。
                    EmptyStateView("暂无任务", modifier = Modifier.fillMaxSize().padding(top = 200.dp))
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(tasks, key = { (it["task_id"] as? String) ?: "" }) { t ->
                        TaskTile(
                            task = t,
                            onPause = ::pause,
                            onResume = ::resume,
                            onDelete = ::confirmDelete,
                        )
                    }
                }
            }
        }
    }
}

/** 状态 → 中文标签 + 语义色（语义槽位禁调色板字面量，mymind 基准）。 */
internal fun taskStatusStyle(status: String, scheme: androidx.compose.material3.ColorScheme): Pair<String, Color> = when (status) {
    "pending" -> "等待" to scheme.outline
    "processing" -> "处理中" to scheme.primary
    "paused" -> "已暂停" to scheme.onSurfaceVariant
    "completed" -> "完成" to scheme.secondary
    "failed" -> "失败" to scheme.error
    "cancelled" -> "已取消" to scheme.outline
    else -> status to scheme.outline
}

private fun statusIcon(status: String): ImageVector = when (status) {
    "completed" -> Icons.Outlined.CheckCircleOutline
    "failed" -> Icons.Outlined.ErrorOutline
    "processing" -> Icons.Outlined.Sync
    "paused" -> Icons.Outlined.PauseCircleOutline
    else -> Icons.Outlined.Schedule
}

@Composable
private fun TaskTile(
    task: Map<String, Any?>,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val status = task["status"] as? String ?: "?"
    val (label, color) = taskStatusStyle(status, scheme)
    val action = task["task_action"] as? String
    val itemType = task["item_type"] as? String
    val title = (task["human_title"] as? String)?.trim()
    val itemId = task["item_id"] as? String ?: ""
    val ts = (task["updated_at"] as? Number)?.toLong()
    val time = ts?.let { java.util.Date(it).toInstant().atZone(java.time.ZoneId.systemDefault()).toLocalDateTime() }
    val note = task["last_note"] as? String

    val parts = buildList {
        if (!itemType.isNullOrEmpty()) add(itemType)
        // 人类可读任务名（不把 template_apply:<uuid> 裸串丢给用户）
        add(aiTaskActionLabel(action))
        if (time != null) {
            add("%d-%02d %02d:%02d".format(time.monthValue, time.dayOfMonth, time.hour, time.minute))
        }
    }
    val subtitleLines = buildList {
        add(parts.joinToString(" · "))
        if (!note.isNullOrEmpty()) add("原因：$note")
        if (itemId.isNotEmpty()) add("条目 ${itemId.take(8)}")
    }

    var menuOpen by remember { mutableStateOf(false) }

    ListItem(
        headlineContent = {
            Text(
                if (title.isNullOrEmpty()) "（无标题条目）" else title,
                maxLines = 1,
            )
        },
        supportingContent = {
            Text(
                subtitleLines.joinToString("\n"),
                style = if (!note.isNullOrEmpty() && status == "failed") {
                    MaterialTheme.typography.bodySmall.copy(color = scheme.error)
                } else {
                    null
                } ?: MaterialTheme.typography.bodySmall,
            )
        },
        leadingContent = {
            Icon(statusIcon(status), contentDescription = null, tint = color)
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .background(color.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(label, style = MaterialTheme.typography.labelSmall.copy(color = color))
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "任务操作")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (status == "pending") {
                            DropdownMenuItem(text = { Text("暂停") }, onClick = { menuOpen = false; onPause(taskId(task)) })
                        }
                        if (status == "paused" || status == "failed" || status == "cancelled") {
                            DropdownMenuItem(text = { Text("启动") }, onClick = { menuOpen = false; onResume(taskId(task)) })
                        }
                        DropdownMenuItem(text = { Text("删除") }, onClick = { menuOpen = false; onDelete(taskId(task)) })
                    }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

private fun taskId(task: Map<String, Any?>): String = (task["task_id"] as? String) ?: ""
