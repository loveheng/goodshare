package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.zzh.goodshare.core.data.ItemSort
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.theme.Insets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 保险箱视面（「全部」tab 子态；behavior/e4-home.md §3 逐字）：
 * 返回手势整段拦截（先退选择→再退视图；canPop true 会穿透根 Navigator 退 App——
 * 「进保险箱回不到全部」实录）；↓ 显式退出与返回手势双出口防呆；静态 AppBar
 * 不参与隐显；单列表不拆置顶区（置顶仅全部页拍板）；底栏由 HomeShell 隐藏。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VaultView(onExit: () -> Unit, onOpenDetail: (String) -> Unit = {}) {
    var items by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch(Dispatchers.IO) {
            try {
                items = AppGraph.repo.list(vault = true, limit = 500)
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    RepoReloadEffect { reload() }
    // T4.3b2 选择模式（e4-selection）：保险箱视图动作集（去置顶/工作区+移出文案）
    val selection = remember { com.zzh.goodshare.ui.selection.SelectionController() }
    val view = androidx.compose.ui.platform.LocalView.current
    // 返回手势分层：先退选择模式 → 再退视图回「全部」（e4-home §3 双出口拍板）
    BackHandler(enabled = true) { if (selection.active) selection.exit() else onExit() }

    Scaffold(
        topBar = {
            // 单层 AppBar（2026-10-05 拍板：藏底栏后双层顶栏合并）
            if (selection.active) {
                com.zzh.goodshare.ui.selection.SelectionHeaderRow(selection) { selection.exit() }
            } else {
                TopAppBar(
                    title = {
                        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                            GoodshareIconButton(onClick = onExit) {
                                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "退出保险箱")
                            }
                            Text("保险箱")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface,
                    ),
                )
            }
        },
        bottomBar = {
            if (selection.active) {
                com.zzh.goodshare.ui.selection.SelectionActionBar(
                    controller = selection,
                    actions = com.zzh.goodshare.ui.selection.selectionBar(inVaultView = true),
                    onExit = { selection.exit() },
                    onAction = { id ->
                        scope.launch {
                            com.zzh.goodshare.ui.selection.runSelectionBatch(
                                selection = selection,
                                items = items,
                                actionId = id,
                                vaultView = true,
                                haptic = { c -> view.performHapticFeedback(c) },
                            )
                        }
                    },
                )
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
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                items.isEmpty() -> Box(Modifier.fillMaxSize()) {
                    EmptyView(vaultOnly = true, modifier = Modifier.align(Alignment.Center))
                }
                else -> LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    verticalItemSpacing = Insets.sm.dp,
                    horizontalArrangement = Arrangement.spacedBy(Insets.sm.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = Insets.sm.dp, top = Insets.sm.dp, end = Insets.sm.dp, bottom = 96.dp,
                    ),
                ) {
                    items(items.size, key = { items[it].id!! }) { i ->
                        val id = items[i].id
                        com.zzh.goodshare.ui.components.ContentCard(
                            item = items[i],
                            onTap = if (selection.active) {
                                { id?.let(selection::toggle) }
                            } else {
                                { id?.let(onOpenDetail) }
                            },
                            onLongPress = {
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                id?.let(selection::toggle)
                            },
                            selected = id != null && selection.isSelected(id),
                        )
                    }
                }
            }
        }
    }
}
