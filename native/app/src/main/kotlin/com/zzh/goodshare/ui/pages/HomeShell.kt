package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.quicknote.QuickNoteBar
import com.zzh.goodshare.ui.theme.goodshareNavigationBarItemColors
import kotlinx.coroutines.launch

/**
 * 主壳（2026-09-30 改版；behavior/e4-home.md §2 逐字对位）：底部 3 tab
 * （全部/工作区/设置）+ 底部常驻速记条 + 侧边栏（低频/隐私入口）。
 *
 * IndexedStack 保态对位 = SaveableStateHolder（切 tab 页面级状态幸存）。
 * 保险箱视图 = 「全部」tab 子态（非路由）；底栏隐藏矩阵：vaultOnly / 选择模式。
 */
@Composable
fun HomeShell(onNavigate: (String) -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var vaultOnly by rememberSaveable { mutableStateOf(false) }
    // 选择模式让位矩阵（card-batch-selection §2.1）：T4.3b2 续作，本节点恒 false 装配锚
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    // 速记展开态（2026-11-26 拍板）：面板展开=真全屏，底部三 tab 隐藏
    var quickNoteExpanded by rememberSaveable { mutableStateOf(false) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val stateHolder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()

    // 保险箱安全域：FLAG_SECURE + Recents 品牌 splash 兜底（VaultSecureGate §4）
    LaunchedEffect(vaultOnly) {
        com.zzh.goodshare.wiring.VaultSecureGate.setVaultViewVisible(vaultOnly)
    }

    ModalNavigationDrawer(drawerState = drawerState, drawerContent = {
        HomeDrawer(
            drawerState = drawerState,
            onOpenVault = {
                scope.launch { drawerState.close() }
                index = 0
                vaultOnly = true
            },
            onNavigate = { route ->
                scope.launch { drawerState.close() }
                onNavigate(route)
            },
        )
    }) {
        Column(Modifier.fillMaxSize()) {
            // 页面层（body 高度 = 底栏以上——Flutter Scaffold body 同构）
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (index) {
                    0 -> stateHolder.SaveableStateProvider("inbox") {
                        InboxPage(
                            vaultOnly = vaultOnly,
                            onVaultOnlyChanged = { vaultOnly = it },
                            onSelectionModeChanged = { selectionMode = it },
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                            onOpenSearch = { onNavigate(com.zzh.goodshare.Routes.SEARCH) },
                            onOpenDetail = { id -> onNavigate(com.zzh.goodshare.Routes.detail(id)) },
                        )
                    }
                    1 -> stateHolder.SaveableStateProvider("workspace") {
                        WorkspacePage(
                            onNavigate = onNavigate,
                            onSelectionModeChanged = { selectionMode = it },
                        )
                    }
                    else -> stateHolder.SaveableStateProvider("settings") {
                        SettingsPage(onNavigate = onNavigate)
                    }
                }
                // 速记条显示矩阵：仅「全部」tab、非选择模式、非保险箱视图；
                // 全尺寸覆盖 + 组件内部 Align bottom（unbounded flex 陷阱由显式布局规避）
                if (index == 0 && !selectionMode && !vaultOnly) {
                    QuickNoteBar(
                        modifier = Modifier.fillMaxSize(),
                        onExpandedChanged = { quickNoteExpanded = it },
                    )
                }
            }
            // 底栏隐藏矩阵：vaultOnly（安全域沉浸 2026-10-05 拍板）/选择模式/速记展开态（真全屏）
            if (!selectionMode && !vaultOnly && !quickNoteExpanded) {
                val itemColors = goodshareNavigationBarItemColors()
                val labelStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.W500)
                // 基线物理口径修正（2026-11-23）：基线帧底=2716=nav bar 区上沿，底栏让位 84px
                // ——T4.3「insets 零」系帧内错口径产物，恢复 M3 默认底部 systemBars 让位
                NavigationBar {
                    tabItems().forEach { (icon, label, i) ->
                        NavigationBarItem(
                            selected = index == i,
                            onClick = {
                                index = i
                                if (i != 0) selectionMode = false
                                vaultOnly = false // 切 tab 即退保险箱子态
                            },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label, style = labelStyle) },
                            colors = itemColors,
                        )
                    }
                }
            }
        }
    }
}

private fun tabItems(): List<Triple<ImageVector, String, Int>> = listOf(
    Triple(Icons.Outlined.Inbox, "全部", 0),
    Triple(Icons.Outlined.Workspaces, "工作区", 1),
    Triple(Icons.Outlined.Settings, "设置", 2),
)

/** 抽屉：低频/隐私入口（不承担分类导航——搜索页=纯关键词，类型浏览归「全部」tab）。 */
@Composable
private fun HomeDrawer(drawerState: DrawerState, onOpenVault: () -> Unit, onNavigate: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    Column(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        // Header：primaryContainer 底「拾贝 goodshare」+「低频与隐私入口」
        Box(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(16.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column {
                Text("拾贝 goodshare", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                Text("低频与隐私入口", style = MaterialTheme.typography.bodySmall)
            }
        }
        // 安全域：带锁图标，与普通入口视觉区分
        ListItem(
            headlineContent = { Text("保险箱") },
            supportingContent = { Text("不进备份、MCP 不可见") },
            leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null) },
            modifier = Modifier.clickable {
                scope.launch { drawerState.close() }
                onOpenVault()
            },
        )
        HorizontalDivider()
        ListItem(
            headlineContent = { Text("最近删除") },
            supportingContent = { Text("30 天内可恢复 / 彻底删除") },
            leadingContent = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null) },
            modifier = Modifier.clickable {
                scope.launch { drawerState.close() }
                onNavigate(com.zzh.goodshare.Routes.RECENT_DELETED)
            },
        )
        ListItem(
            headlineContent = { Text("AI 任务队列") },
            supportingContent = { Text("查看 OCR / 转写任务状态") },
            leadingContent = { Icon(Icons.Outlined.TaskAlt, contentDescription = null) },
            modifier = Modifier.clickable {
                scope.launch { drawerState.close() }
                onNavigate(com.zzh.goodshare.Routes.TASK_QUEUE)
            },
        )
    }
}
