package com.zzh.goodshare.ui.quicknote

import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.model.QuickNoteDraft
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.composer.NoteComposerEditorState
import com.zzh.goodshare.ui.composer.loadRows
import com.zzh.goodshare.ui.components.GoodshareFilledButton
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.wiring.AppLifecycleHub

/**
 * 底部常驻速记条——面板外壳（lib/ui/quick_note_bar.dart 逐字移植；
 * behavior/e4-home.md §4）：收合拉手 52dp + 跟手渐展（方案 A「跟手渐展」拍板）+
 * 草稿三口 flush。编辑器内核（作曲层/媒体卡/格式转盘）= **T4.11 装配锚**（占位容器）；
 * 保存路由 T4.13 落装（QuickNotePanels 消费：含媒体 CollectCommand/纯文本 TextCollector）。
 *
 * 形变语义逐字（260ms easeOutCubic 补间/snap 跟手/双静止树/中间态禁命中/先死后生）：
 * 详见 behavior/e4-home.md §4 与 QuickNotePanels.kt 同族件。速度矢量（fling −120）
 * 随 T4.11 全量补满，本节点按 lifted 与累计位移判据（装配注记）。
 */
@Composable
fun QuickNoteBar(
    modifier: Modifier = Modifier,
    // 展开态外抛（2026-11-26 拍板）：宿主据此隐藏底部三 tab——编辑面板展开=真全屏
    onExpandedChanged: (Boolean) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(QuickNoteCache.expanded) }
    LaunchedEffect(expanded) { onExpandedChanged(expanded) }
    var dragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current

    // 目标态：拖动中 = 实时 dragProgress（snap 跟手）；松手/点按 = 0/1（260ms 补间接力）
    val target = if (dragging) dragProgress else if (expanded) 1f else 0f
    val t by animateFloatAsState(
        targetValue = target,
        animationSpec = if (dragging) snap() else tween(260, easing = EaseOutCubic),
        label = "quickNoteMorph",
    )

    // 编辑器状态（跨收合/形变周期持有；首挂载播种=静态热缓存，静态空→磁盘草稿恢复
    // 两条路径不竞速——静态空才走磁盘，quick-note-draft.md §2.3）
    val editorState = remember {
        NoteComposerEditorState(QuickNoteCache.rows)
    }
    LaunchedEffect(Unit) {
        if (QuickNoteCache.rows.isEmpty()) {
            val draft = restoreDraftFromDisk()
            if (draft != null && draft.segs.isNotEmpty()) {
                QuickNoteCache.rows = draft.segs
                QuickNoteCache.tags = draft.tags
                editorState.loadRows(draft.segs)
                editorState.pendingTags = draft.tags
            }
        } else {
            editorState.loadRows(QuickNoteCache.rows)
            editorState.pendingTags = QuickNoteCache.tags
        }
        editorState.onChanged?.invoke()
    }

    QuickNoteDraftEffects(expanded)

    BoxWithConstraints(
        modifier
            .statusBarsPadding()
            // 基线物理口径修正（2026-11-23）：HomeShell Scaffold content 已让位底栏（bottomBar 顶=2436
            // 与基线同构），此处再 navigationBarsPadding 即双让位（拉手顶多抬 84px 实证）——删
            // OneNote 式键盘口径（2026-11-25 用户拍板；2026-11-26 全局 adjustNothing 覆盖式）：
            // 根容器不挂 imePadding——面板恒高不被键盘压缩；工具行/作曲层在编辑器内部
            // 自贴键盘上沿（随键盘出收，宿主侧 inset 扣盒底偏移）
            .fillMaxSize()
            .padding(horizontal = Insets.sm.dp), // 与内容区同宽语言（Flutter SafeArea+sm 对位）
    ) {
        val maxH = with(density) { maxHeight.toPx() }
        val peekPx = with(density) { PEEK_DP.dp.toPx() }
        val travel = (maxH - peekPx).coerceAtLeast(with(density) { 120.dp.toPx() })

        val panelHeightDp = with(density) { (peekPx + (maxH - peekPx) * t).toDp() }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(panelHeightDp)
                .shadow(
                    if (t > 0.999f) 20.dp else 6.dp,
                    RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                    ambientColor = Color.Black,
                    spotColor = Color.Black,
                )
                .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(
                    1.5.dp,
                    if (t > 0.999f) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                )
                // 收合/中间态：拖拽跟手（cancel 不坍缩——竞技场落败门控教训）+
                // 点按展开；展开态手势整体交还内部（编辑器 T4.11）
                .then(
                    if (t > 0.999f) {
                        // 展开态面板容器挂 no-op 点击消费：容器自身无 clickable，顶栏空白/
                        // 编辑器空白区的点击会穿透到下层主页（搜索框/卡片，2026-12-15 用户
                        // 实录：点编辑区最上部穿透到搜索）。子件（文本框/按钮）先命中不受影响。
                        Modifier.pointerInput(Unit) {
                            detectTapGestures { }
                        }
                    } else {
                        Modifier
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        dragging = true
                                        dragProgress = t
                                    },
                                    onDragEnd = {
                                        dragging = false
                                        val lifted = dragProgress > peekPx / travel
                                        expanded = lifted || dragProgress > 0.5f
                                        QuickNoteCache.expanded = expanded
                                        persistDraft(expanded, flush = true)
                                    },
                                    onDragCancel = { dragging = false },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        dragProgress = (dragProgress - dragAmount / travel).coerceIn(0f, 1f)
                                    },
                                )
                            }
                            .pointerInput(Unit) {
                                detectTapGestures {
                                    expanded = true
                                    QuickNoteCache.expanded = true
                                    persistDraft(true, flush = true)
                                }
                            }
                    },
                ),
        ) {
            when {
                t <= 0f -> PeekHandle()
                t >= 0.999f -> ExpandedPanelWithState(
                    editorState = editorState,
                    onCollapse = {
                        expanded = false
                        QuickNoteCache.expanded = false
                        persistDraft(false, flush = true)
                    },
                )
                else -> MorphBody(t, editorState)
            }
        }
    }
}

