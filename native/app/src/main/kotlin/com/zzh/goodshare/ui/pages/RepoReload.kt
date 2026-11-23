package com.zzh.goodshare.ui.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.wiring.AppLifecycleHub

/**
 * 仓库变更双通道订阅（RepoAutoReload 对位；behavior/e4-wiring.md §3）：
 * ①repo changeListeners 实时（MCP/AI 管线写入后前台同步刷）
 * ②onResumed 兜底重读（Flutter 时代防 Binder isolate 不通知；原生化后单进程
 *   直达，防御性保留）。unload 退订托管，杜绝漏退订。
 */
@Composable
internal fun RepoReloadEffect(onReload: () -> Unit) {
    DisposableEffect(Unit) {
        val listener: () -> Unit = { onReload() }
        AppGraph.repo.changeListeners.add(listener)
        onReload()
        onDispose { AppGraph.repo.changeListeners.remove(listener) }
    }
    LaunchedEffect(Unit) {
        AppLifecycleHub.onResumed.collect { onReload() }
    }
}
