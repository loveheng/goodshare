package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import android.view.HapticFeedbackConstants
import kotlin.coroutines.resume
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.data.ItemSort
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.capture.AddSheetHost
import com.zzh.goodshare.ui.capture.rememberDocScanFlow
import com.zzh.goodshare.ui.components.ContentCard
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.components.PoeticText
import com.zzh.goodshare.ui.components.SloganKeys
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.components.sloganFor
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import com.zzh.goodshare.wiring.AppLifecycleHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 下拉刷新指示器最小驻留（ms）：M3 指示器入场动画约 500ms，留余量取 800（2026-11-24 实证）。 */
private const val REFRESH_MIN_DWELL_MS = 800L

/**
 * 全部 · 主列表（2026-09-30 改版；behavior/e4-home.md §3 逐字对位）：唯一内容列表页。
 * v18 双查询双列表（置顶区 + 主瀑布流）；搜索走全屏纯关键词页（T4.5——chips 10-03 拍板移除），
 * 首页固定「全部 + 最新排序」；顶栏 floating+snap 对位 = TopAppBar enterAlways
 * （与列表同源联动，方向由滚动位置天然驱动）；查询走 IO 调度（主线程禁 JDBC）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InboxPage(
    vaultOnly: Boolean,
    onVaultOnlyChanged: (Boolean) -> Unit,
    onSelectionModeChanged: (Boolean) -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDetail: (String) -> Unit = {},
) {
    // 选择模式回调挂账：T4.3b2（长按批量 card-batch-selection）接线
    if (vaultOnly) {
        VaultView(onExit = { onVaultOnlyChanged(false) }, onOpenDetail = onOpenDetail)
    } else {
        HomeInbox(onOpenDrawer, onOpenSearch, onOpenDetail, onSelectionModeChanged)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeInbox(
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onSelectionModeChanged: (Boolean) -> Unit = {},
) {
    var pinned by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var items by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    // AddSheet 宿主态：open 与预选分离（null 预选=全网格；图片预选=拍照一步直达）
    var addSheetOpen by remember { mutableStateOf(false) }
    // T4.3b2 选择模式（e4-selection）：状态机+动作触发+让位矩阵上报
    val selection = remember { com.zzh.goodshare.ui.selection.SelectionController() }
    val view = androidx.compose.ui.platform.LocalView.current
    var wsCont by remember { mutableStateOf<kotlinx.coroutines.CancellableContinuation<String?>?>(null) }
    androidx.compose.runtime.LaunchedEffect(selection.active) { onSelectionModeChanged(selection.active) }
    var addSheetType by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            try {
                val p = AppGraph.repo.list(pinned = true, sort = ItemSort.PINNED_NEWEST, limit = 500)
                val it = AppGraph.repo.list(pinned = false, sort = ItemSort.NEWEST, limit = 500)
                pinned = p
                items = it
            } finally {
                loading = false
                // 下拉指示器最小驻留：M3 指示器入场动画约 500ms，查询 3ms 即回
                // isRefreshing=false 会让图标卡在半入场态不退场（2026-11-24 实证）。
                // 取 800ms 留入场动画余量；查询慢于该值时 delay 归 0、指示器立即退场
                // （查询耗时已覆盖驻留语义，无额外等待必要）。
                if (refreshing) {
                    val held = System.currentTimeMillis()
                    kotlinx.coroutines.delay(maxOf(0, REFRESH_MIN_DWELL_MS - (held - startedAt)))
                    refreshing = false
                }
            }
        }
    }

    // 扫描文档流（docscan GMS 前台相机流；e4-capture §7）
    val docScan = rememberDocScanFlow { reload() }
    RepoReloadEffect { reload() }

    androidx.activity.compose.BackHandler(enabled = selection.active) { selection.exit() }
    Scaffold(
        topBar = {
            if (selection.active) {
                com.zzh.goodshare.ui.selection.SelectionHeaderRow(selection) { selection.exit() }
            } else {
                TopAppBar(
                    // 基线物理锚（home_S1 精测 2026-11-22）：顶栏块顶=屏顶 246px=70.3dp。
                    modifier = Modifier.offset(y = (-4).dp), // 基线锚 home_S1：＋块顶物理 162
                    title = { TopBarRow(onOpenSearch = onOpenSearch, onOpenDrawer = onOpenDrawer, onAdd = { addMenu = true }) },
                    scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(),
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            }
        },
        bottomBar = {
            if (selection.active) {
                com.zzh.goodshare.ui.selection.SelectionActionBar(
                    controller = selection,
                    actions = com.zzh.goodshare.ui.selection.selectionBar(inVaultView = false),
                    onExit = { selection.exit() },
                    onAction = { id ->
                        scope.launch {
                            com.zzh.goodshare.ui.selection.runSelectionBatch(
                                selection = selection,
                                items = pinned + items,
                                actionId = id,
                                vaultView = false,
                                onPickWorkspace = { kotlinx.coroutines.suspendCancellableCoroutine<String?> { c -> wsCont = c } },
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
                items.isEmpty() && pinned.isEmpty() -> Column(Modifier.fillMaxSize()) {
                    // 基线锚 home_S1：口号主体 y=359（差值法 -21.4dp，含 PoeticText 行高留白）
                    // uiautomator 铁证（2026-11-23）：标题语义 y=585（-37.1dp 版）→基线目标 701，无 offset 位 715
                    EmptyView(vaultOnly = false, modifier = Modifier.fillMaxSize().offset(y = (-4).dp))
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
                    if (pinned.isNotEmpty()) {
                        item(span = StaggeredGridItemSpan.FullLine) {
                            Text(
                                "置顶",
                                style = MaterialTheme.typography.labelMedium
                                    .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                                modifier = Modifier.padding(start = Insets.md.dp, top = Insets.sm.dp),
                            )
                        }
                        // List 重载 + id 稳定 key：置顶迁移条目时按索引取值会撞上
                        // count(旧快照)×lambda(新快照) 错位 → IndexOutOfBounds（2026-11-24 全量回归实证）
                        items(pinned, key = { it.id!! }) { entry ->
                            GridCard(
                                entry,
                                onOpen = { onOpenDetail(entry.id!!) },
                                selected = selection.isSelected(entry.id!!),
                                onTapOverride = if (selection.active) ({ selection.toggle(entry.id!!) }) else null,
                                onLongPress = { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); selection.toggle(entry.id!!) },
                            )
                        }
                    }
                    items(items, key = { it.id!! }) { entry ->
                        GridCard(
                            entry,
                            onOpen = { onOpenDetail(entry.id!!) },
                            selected = selection.isSelected(entry.id!!),
                            onTapOverride = if (selection.active) ({ selection.toggle(entry.id!!) }) else null,
                            onLongPress = { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); selection.toggle(entry.id!!) },
                        )
                    }
                }
            }
        }
    }
    // 工作区选择器宿主（runSelectionBatch workspace 分支挂起桥）
    wsCont?.let { cont ->
        com.zzh.goodshare.ui.components.WorkspacePickerDialog(
            onPick = { cont.resume(it); wsCont = null },
            onDismiss = { cont.resume(null); wsCont = null },
        )
    }
    if (addMenu) {
        AddMenuSheet(
            onDismiss = { addMenu = false },
            onPhoto = {
                addSheetType = InboxItem.TYPE_IMAGE
                addSheetOpen = true
            },
            onScan = { docScan.launch() },
            onImport = {
                addSheetType = null
                addSheetOpen = true
            },
        )
    }
    if (addSheetOpen) {
        AddSheetHost(onDismiss = { addSheetOpen = false }, initialType = addSheetType)
    }
}

