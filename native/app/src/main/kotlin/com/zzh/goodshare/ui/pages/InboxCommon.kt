package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.ui.components.ContentCard
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.components.PoeticText
import com.zzh.goodshare.ui.components.SloganKeys
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.components.sloganFor
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/** 卡片接线：常态点按开详情（T4.9 路由）；长按进选择模式（T4.3b2 消费）。 */
@Composable
internal fun GridCard(
    item: InboxItem,
    onOpen: () -> Unit,
    selected: Boolean = false,
    onTapOverride: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    ContentCard(
        item = item,
        onTap = onTapOverride ?: onOpen,
        onLongPress = onLongPress,
        selected = selected,
    )
}

/** 顶栏一体块 44dp（mymind 同款；全部页与 vault 静态 AppBar 共用）。 */
@Composable
internal fun TopBarRow(onOpenSearch: () -> Unit, onOpenDrawer: () -> Unit, onAdd: () -> Unit) {
    // 平台承载补偿：M3 TopAppBar title 默认内距 ≠ Flutter titleSpacing 12dp——offset 对齐像素基线
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.offset(x = (-9).dp).padding(end = 3.dp)) {
        Box(
            Modifier
                .weight(1f)
                .height(44.dp)
                .clip(RoundedCornerShape(Radii.md.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable(onClick = onOpenSearch),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GoodshareIconButton(onClick = onOpenDrawer, modifier = Modifier.width(48.dp).height(44.dp)) {
                    Icon(Icons.Outlined.Menu, contentDescription = "菜单")
                }
                Text(
                    "搜索",
                    style = MaterialTheme.typography.bodyMedium
                        .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                )
                Spacer(Modifier.width(Insets.md.dp))
            }
        }
        Spacer(Modifier.width(Insets.sm.dp))
        Box(
            Modifier
                .size(44.dp)
                .testTag("topbar-add")
                .clip(RoundedCornerShape(Radii.md.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Add, contentDescription = "添加", tint = Color.White)
        }
    }
}

/** ＋ 菜单 BottomSheet 三项（拍照→AddSheet 预选图片 / 扫描文档→docscan 流 / 导入资源→AddSheet 全网格）。
 *  e4-capture §5：拍照一步直达=跳过类型网格落图片分支仍见两钮（实然照录）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddMenuSheet(
    onDismiss: () -> Unit,
    onPhoto: () -> Unit,
    onScan: () -> Unit,
    onImport: () -> Unit,
) {
    // 形态对齐基线 add_sheet_S1（精测 2026-11-23）：无拖动手柄区 + 项高 56dp（sheet 高≈190dp）
    ModalBottomSheet(onDismissRequest = onDismiss, dragHandle = null, contentWindowInsets = { WindowInsets(0, 0, 0, 0) }) {
        Column(Modifier.padding(bottom = 24.dp)) {
            ListItem(
                headlineContent = { Text("拍照") },
                leadingContent = { Icon(Icons.Outlined.PhotoCamera, contentDescription = null) },
                modifier = Modifier.height(56.dp).clickable {
                    onDismiss()
                    onPhoto()
                },
            )
            ListItem(
                headlineContent = { Text("扫描文档") },
                leadingContent = { Icon(Icons.Outlined.DocumentScanner, contentDescription = null) },
                modifier = Modifier.height(56.dp).clickable {
                    onDismiss()
                    onScan()
                },
            )
            ListItem(
                headlineContent = { Text("导入资源") },
                leadingContent = { Icon(Icons.Outlined.FileOpen, contentDescription = null) },
                modifier = Modifier.height(56.dp).clickable {
                    onDismiss()
                    onImport()
                },
            )
        }
    }
}

/** 空态（全部页与 vault 视面共用）：衬线口号 + 图标 + 标题 + 副文案。 */
@Composable
internal fun EmptyView(vaultOnly: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        // 基线锚（home_S1）：空态=顶栏 sliver 下流式排列（非垂直居中），节奏见下方 Spacer
    ) {
        PoeticText(
            sloganFor(if (vaultOnly) SloganKeys.EMPTY else SloganKeys.SPLASH),
            modifier = Modifier.fillMaxWidth(),
            large = false,
            align = TextAlign.Center,
        )
        // 节奏=home_S1 基线精测（2026-11-22），首轮复拍残差修正：口号→16dp→图标→12dp→标题→3dp→副文
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.Icon(
            if (vaultOnly) androidx.compose.material.icons.Icons.Outlined.Lock else androidx.compose.material.icons.Icons.Outlined.NoteAdd,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.outlineVariant,
        )
        Spacer(Modifier.height(12.dp))
        Text(if (vaultOnly) "保险箱是空的" else "还没有任何收集", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(3.dp))
        Text(
            if (vaultOnly) "把条目移入保险箱后会出现在这里" else "用底部输入条记下第一条",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
