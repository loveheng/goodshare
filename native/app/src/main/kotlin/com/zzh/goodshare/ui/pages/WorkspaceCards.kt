package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.Workspace
import com.zzh.goodshare.ui.components.ContentCard
import com.zzh.goodshare.ui.components.EmptyStateView
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import java.io.File

/**
 * 工作区卡片族（behavior/e4-workspace.md §3-§4 逐字对位）：列表网格 1.15 比例小卡
 * md12 圆角（区别于条目卡 xl20）+ 封面三分支（图片拼贴 take3 等宽裁切 cacheWidth480/
 * 首条文字预览 maxLines5/空区图标 40 outlineVariant 兜底）+ 区内瀑布流（同卡片语言）。
 */

@Composable
internal fun WorkspaceGrid(
    entries: List<Pair<Workspace, Int>>,
    covers: Map<String, List<InboxItem>>,
    onOpen: (Workspace) -> Unit,
    onLongPress: (Workspace, Int) -> Unit,
) {
    if (entries.isEmpty()) {
        // 像素对拍裁决（2026-11-23）：Center 版 diff 1.325% 优于清单 240gap 版 1.744%——
        // e4-workspace §3「顶部 240 空隙」与基线实测不符，按基线落 Center，清单偏差注记挂账
        Box(Modifier.fillMaxSize()) {
            EmptyStateView("还没有工作区\n点右下角 + 新建", modifier = Modifier.align(Alignment.Center))
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        verticalArrangement = Arrangement.spacedBy(Insets.sm.dp),
        horizontalArrangement = Arrangement.spacedBy(Insets.sm.dp),
        contentPadding = PaddingValues(
            start = Insets.sm.dp, top = Insets.sm.dp, end = Insets.sm.dp, bottom = 96.dp,
        ),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(entries, key = { it.first.id }) { (ws, count) ->
            WorkspaceCard(ws, count, covers[ws.id] ?: emptyList(), onOpen, onLongPress)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceCard(
    ws: Workspace,
    count: Int,
    items: List<InboxItem>,
    onOpen: (Workspace) -> Unit,
    onLongPress: (Workspace, Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.15f)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                onClick = { onOpen(ws) },
                onLongClick = {
                    // lightImpact 触感 = 弹层信号（触感映射表）
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress(ws, count)
                },
            ),
        shape = RoundedCornerShape(Radii.md.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Column(Modifier.padding(Insets.sm.dp)) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Cover(items)
            }
            Spacer(Modifier.height(Insets.xs.dp))
            Row {
                Text(
                    ws.name,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.width(Insets.xs.dp))
                Text(
                    "$count",
                    style = MaterialTheme.typography.bodySmall
                        .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                )
            }
        }
    }
}

/** 封面三分支：图片拼贴 take(3) 等宽裁切（cacheWidth 480 防大图过解码）
 *  → 首条文字预览 maxLines5 → 空区图标 40 outlineVariant 兜底居中。 */
@Composable
private fun Cover(items: List<InboxItem>) {
    val images = items.filter { it.isImage && it.hasAttachment }.mapNotNull { it.rawFilePath }
    when {
        images.isNotEmpty() -> Row(Modifier.fillMaxSize()) {
            for (path in images.take(3)) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(File(path))
                        .size(480)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(Radii.sm.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
            }
        }
        items.any { it.preview.isNotEmpty() } -> Text(
            items.first { it.preview.isNotEmpty() }.preview,
            maxLines = 5,
            style = MaterialTheme.typography.bodySmall
                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
        )
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Outlined.Workspaces,
                contentDescription = null,
                modifier = Modifier.height(40.dp),
                tint = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/** ②工作区内条目：瀑布流双列（与全部页同一套卡片语言/边距令牌）。 */
@Composable
internal fun WorkspaceItems(
    items: List<InboxItem>,
    selection: com.zzh.goodshare.ui.selection.SelectionController? = null,
    onOpenDetail: (String) -> Unit = {},
) {
    val view = androidx.compose.ui.platform.LocalView.current
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize()) {
            EmptyStateView("这个工作区还没有条目", modifier = Modifier.align(Alignment.Center))
        }
        return
    }
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        verticalItemSpacing = Insets.sm.dp,
        horizontalArrangement = Arrangement.spacedBy(Insets.sm.dp),
        contentPadding = PaddingValues(
            start = Insets.sm.dp, top = Insets.sm.dp, end = Insets.sm.dp, bottom = Insets.lg.dp,
        ),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(items.size, key = { items[it].id!! }) { i ->
            val id = items[i].id
            val sel = selection
            ContentCard(
                item = items[i],
                // 详情路由（T4.9 挂账顺手接）；选择模式中点按=toggle、长按=enter/toggle+light 信号
                onTap = {
                    if (sel?.active == true) id?.let(sel::toggle) else id?.let(onOpenDetail)
                },
                onLongPress = {
                    id?.let {
                        sel?.toggle(it)
                        if (sel?.active == true) {
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP.let { c ->
                                view.performHapticFeedback(c)
                            }
                        }
                    }
                },
                selected = id != null && (sel?.isSelected(id) ?: false),
            )
        }
    }
}
