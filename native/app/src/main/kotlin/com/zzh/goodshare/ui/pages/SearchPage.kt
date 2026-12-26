package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.data.ItemSort
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.components.LoadingView
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 全屏搜索页（behavior/e4-search.md 逐字对位；2026-10-03 拍板终态）：纯关键词实时搜索——
 * 类型 chips 已移除（10-03 拍板「去掉分类的筛选」，搜索回归纯关键词）、
 * 排序固定最新（09-30 出生拍板「不要排序切换」）；保险箱不进搜索（MCP 同口径隐私隔离）。
 * 出口三口：× 无字 / 结果区空白点按 / 系统返回；× 有字=清空重搜。
 * 查询每键击实时触发（composing 中间态亦触发，禁防抖——实然照录）；查询走 IO 调度。
 * 选择模式 = T4.3b2 续作装配锚（本节点不接长按，卡片钩子经 GridCard 预留）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchPage(onExit: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // T4.3b2 选择模式（e4-selection）：全量四动作
    val selection = remember { com.zzh.goodshare.ui.selection.SelectionController() }
    val view = androidx.compose.ui.platform.LocalView.current
    var items by remember { mutableStateOf<List<InboxItem>?>(null) }
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    // 逐词最新覆盖（本地库毫秒级，与 Flutter unawaited future 同构——实然照录）
    fun reload() {
        scope.launch(Dispatchers.IO) {
            items = AppGraph.repo.list(
                query = query.trim(),
                vault = false,
                sort = ItemSort.NEWEST,
                limit = 500,
            )
        }
    }

    // 首帧 + 外部写入（MCP/AI 管线）+ resume 兜底重读（RepoAutoReload 对位）
    RepoReloadEffect { reload() }

    // autofocus：进页即弹键盘（Flutter TextField autofocus 对位）
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboard?.show()
    }

    Scaffold(
        topBar = {
            if (selection.active) {
                com.zzh.goodshare.ui.selection.SelectionHeaderRow(selection) { selection.exit() }
            } else {
            TopAppBar(
                // 基线物理锚（*_S1 精测 2026-11-22）：20dp = 挖孔机状态栏 inset 抬高补偿
                // 合成值（PLQ110 inset 40.3dp vs 基线采集态 24dp），复拍迭代锚非语义常量
                modifier = Modifier.offset(y = (-5.7).dp), // 基线锚 search_S1：框顶物理 213（差值法 2026-11-23）
                title = {
                    // Flutter titleSpacing=sm(8)：M3 title 默认内距 16 → offset 补偿（TopBarRow 同法）
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.offset(x = (-8).dp)) {
                        SearchField(
                            query = query,
                            onQueryChanged = {
                                query = it
                                reload()
                            },
                            onClear = {
                                if (query.isEmpty()) onExit() else { query = ""; reload() }
                            },
                            focusRequester = focusRequester,
                            modifier = Modifier.weight(1f),
                        )
                    }
                },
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
                                items = items ?: emptyList(),
                                actionId = id,
                                vaultView = false,
                                haptic = { c -> view.performHapticFeedback(c) },
                            )
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            HorizontalDivider(thickness = 1.dp)
            // 点结果区空白返回首页（「点空白回到全部」拍板）；卡片自身点按不冒泡。
            // 选择模式中点空白=退模式（T4.3b2 消费：模式出口优先于页面出口）。
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onExit,
                    ),
            ) {
                val current = items
                when {
                    current == null -> LoadingView()
                    query.trim().isEmpty() -> SearchEmptyHint(Modifier.align(Alignment.Center))
                    current.isEmpty() -> Text(
                        "没有匹配的条目",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    else -> LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        verticalItemSpacing = Insets.sm.dp,
                        horizontalArrangement = Arrangement.spacedBy(Insets.sm.dp),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(Insets.md.dp),
                    ) {
                        items(current.size, key = { current[it].id!! }) { i ->
                            val id = current[i].id
                            GridCard(
                                current[i],
                                onOpen = {},
                                selected = id != null && selection.isSelected(id),
                                onTapOverride = if (selection.active) ({ id?.let(selection::toggle) }) else null,
                                onLongPress = {
                                    view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                    id?.let(selection::toggle)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}


/** 搜索输入条 44dp（一体块对位：xl20 去胶囊 + filled surfaceContainerHighest + suffix ×）。 */
@Composable
private fun SearchField(
    query: String,
    onQueryChanged: (String) -> Unit,
    onClear: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(Radii.xl.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    "搜索标题 / 正文 / 标签",
                    style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    maxLines = 1,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .testTag("search-input")
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            )
        }
        GoodshareIconButton(onClick = onClear, modifier = Modifier.width(48.dp).height(44.dp)) {
            Icon(Icons.Filled.Close, contentDescription = "清空 / 关闭")
        }
    }
}

/** 空查询态（非筛选空态）：search icon 48dp + md 间距 + 提示文案（基线帧形态）。 */
@Composable
private fun SearchEmptyHint(modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.outlineVariant,
        )
        Spacer(Modifier.height(Insets.md.dp))
        Text("输入关键词搜索", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}
