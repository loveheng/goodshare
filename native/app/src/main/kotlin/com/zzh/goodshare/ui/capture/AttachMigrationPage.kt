package com.zzh.goodshare.ui.capture

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.CopyAll
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.service.AttachMigrationService
import com.zzh.goodshare.core.share.Attach
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.share.AndroidSharePorts
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.pages.RepoReloadEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 附件迁移清单页（lib/pages/attach_migration_page.dart + attach_migration_service.dart
 * 逐字对位；content-pipeline §7 引用模式兜底；behavior/e4-capture.md §11）。
 * 列出所有 attach_state=ref 条目，一键/单条迁移为本地持有（owned）。
 * 三态分组：可迁移（原件当前可达）/ 失效（原件已不可访问）/ 已迁移成功（本次会话即时反馈）。
 * 单条失败不中断批量，逐条上报结果；锁外大文件复制 + 锁内持有态交换两段编排归服务。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AttachMigrationPage(onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val service = remember { AttachMigrationService(AppGraph.handler) }
    val ports = remember { AndroidSharePorts(context.applicationContext) }
    val copy: (String) -> String? = { src -> ports.copyToAppDir(src) }
    // 可达性判定：content/file 走平台探针（保守兜底语义见 checkReachable），纯路径 File.exists
    val reachable: (InboxItem) -> Boolean = { item -> Attach.reachable(item) { uri -> ports.checkReachable(uri) } }

    var refs by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var migrating by remember { mutableStateOf(false) }
    var doneCount by remember { mutableIntStateOf(0) }
    var totalCount by remember { mutableIntStateOf(0) }
    val migrated = remember { mutableStateListOf<String>() }
    val failed = remember { mutableStateMapOf<String, String>() } // id → 原因

    fun load() {
        scope.launch(Dispatchers.IO) {
            val r = AppGraph.repo.listRefs()
            withContext(Dispatchers.Main) {
                refs = r
                loading = false
            }
        }
    }
    RepoReloadEffect { load() }

    fun migrateAll() {
        if (migrating || refs.isEmpty()) return
        migrating = true
        doneCount = 0
        totalCount = refs.size
        migrated.clear()
        failed.clear()
        scope.launch(Dispatchers.IO) {
            // 逐条结果即时回填（2026-10-05 修）：批量失败与单条失败同口径进 failed——
            // 此前批量路径只清不填，失败条目悄悄回到「可迁移」组
            val items = refs.toList()
            // Compose 快照态跨线程直写（snapshot 系统线程安全）；回调为普通 lambda 禁挂起
            val succeeded = service.migrateAll(items, copy, reachable) { done, _, item, r ->
                doneCount = done
                if (r.ok) {
                    migrated.add(item.id!!)
                    failed.remove(item.id)
                } else {
                    failed[item.id!!] = r.message
                }
            }
            load()
            withContext(Dispatchers.Main) {
                migrating = false
                ToastManager.show(
                    if (succeeded == items.size) "迁移完成：$succeeded 条全部成功"
                    else "迁移完成：成功 $succeeded / 失败 ${items.size - succeeded}",
                    if (succeeded == items.size) ToastKind.SUCCESS else ToastKind.INFO,
                )
            }
        }
    }

    fun migrateOne(item: InboxItem) {
        if (migrating) return
        migrating = true
        scope.launch(Dispatchers.IO) {
            val r = service.migrateOne(item, copy, reachable)
            withContext(Dispatchers.Main) {
                migrating = false
                if (r.ok) {
                    migrated.add(item.id!!)
                    failed.remove(item.id)
                } else {
                    failed[item.id!!] = r.message
                }
            }
            if (r.ok) load()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("附件迁移") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        if (loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (refs.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Outlined.TaskAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("没有需要迁移的引用附件")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "分享收集的附件已全部本地持有，或均已完成迁移。",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
        } else {
            val pending = refs.filter { it.id !in migrated && !(it.isRef && failed.containsKey(it.id)) }
            val lost = refs.filter { it.isRef && failed.containsKey(it.id) }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
            ) {
                if (!migrating && pending.isNotEmpty()) {
                    item {
                        FilledTonalButton(
                            onClick = { migrateAll() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.CopyAll, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text("一键迁移全部（${pending.size}）")
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
                if (migrating) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                            LinearProgressIndicator(
                                progress = { if (totalCount > 0) doneCount.toFloat() / totalCount else 0f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "迁移中 $doneCount/$totalCount…",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (pending.isNotEmpty()) {
                    item { GroupHeader("可迁移（原件当前可达）") }
                    items(pending.size, key = { pending[it].id!! }) { i ->
                        RefCard(pending[i], failed[pending[i].id], migrating) { migrateOne(pending[i]) }
                    }
                }
                if (lost.isNotEmpty()) {
                    item { GroupHeader("失效（原件已不可访问）") }
                    items(lost.size, key = { lost[it].id!! }) { i ->
                        RefCard(lost[i], failed[lost[i].id], migrating) { migrateOne(lost[i]) }
                    }
                }
                if (migrated.isNotEmpty()) {
                    item { GroupHeader("本次已迁移（${migrated.size}）") }
                    item {
                        Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                            ListItem(
                                leadingContent = {
                                    Icon(
                                        Icons.Outlined.CheckCircleOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                headlineContent = { Text("已迁移为本地持有") },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

@Composable
private fun RefCard(item: InboxItem, failedReason: String?, migrating: Boolean, onMigrate: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        ListItem(
            headlineContent = {
                Text(
                    item.humanTitle ?: item.rawFilePath?.substringAfterLast('/') ?: item.id ?: "",
                    maxLines = 1,
                )
            },
            supportingContent = {
                Text(
                    failedReason ?: Attach.statusText(item.attachState) ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failedReason != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            trailingContent = {
                if (!migrating) {
                    IconButton(onClick = onMigrate) {
                        Icon(Icons.Outlined.CopyAll, contentDescription = "迁移为本地持有")
                    }
                }
            },
        )
    }
}
