package com.zzh.goodshare.ui.quicknote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.action.CollectCommand
import com.zzh.goodshare.core.composer.noteHasMedia
import com.zzh.goodshare.core.composer.noteTitleOf
import com.zzh.goodshare.core.composer.serializeNoteMd
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.composer.NoteComposerEditor
import com.zzh.goodshare.ui.composer.NoteComposerEditorState
import com.zzh.goodshare.ui.composer.hasContent
import com.zzh.goodshare.ui.composer.loadRows
import com.zzh.goodshare.ui.composer.toNoteSegments
import com.zzh.goodshare.ui.components.GoodshareFilledButton
import com.zzh.goodshare.ui.components.TagEditorSheet
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.wiring.AppLifecycleHub

private const val CONTENT_FADE_START = 0.35f

/** 草稿三口 flush（退后台/dispose 口径；收合在门控回调内；防抖在 onDirty 调度器）。 */
@Composable
internal fun QuickNoteDraftEffects(expanded: Boolean) {
    LaunchedEffect(Unit) {
        AppLifecycleHub.onBackgrounded.collect { persistDraft(expanded, flush = true) }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { persistDraft(expanded, flush = true) }
    }
}

/** 收合拉手（静止树）：surfaceContainerHighest + outlineVariant 1.5 top 边。 */
@Composable
internal fun PeekHandle() {
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            "记点什么…",
            style = MaterialTheme.typography.bodyMedium
                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            maxLines = 1,
            modifier = Modifier.align(Alignment.CenterStart),
        )
    }
}

/** 形变中间态：内容淡入 0.35 起上移 24 + 拉手文字 0→0.2 先死后生（同名禁同屏）；
 *  内容层禁命中（吞触摸——淡入中按钮位置不可信，幽灵点按防线）。 */
@Composable
internal fun MorphBody(t: Float, editorState: NoteComposerEditorState) {
    val contentOpacity = ((t - CONTENT_FADE_START) / (1 - CONTENT_FADE_START)).coerceIn(0f, 1f)
    val peekTextOpacity = (1f - t / 0.2f).coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - contentOpacity).coerceIn(0f, 1f) },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                "记点什么…",
                style = MaterialTheme.typography.bodyMedium
                    .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                modifier = Modifier.padding(horizontal = 16.dp).graphicsLayer { alpha = peekTextOpacity },
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = contentOpacity
                    translationY = (1f - t) * 24f
                }
                // 中间态内容禁命中：吞全部触摸（淡入中按钮位置不可信）
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    }
                },
        ) {
            ExpandedPanelWithState(onCollapse = {}, editorState = editorState)
        }
    }
}

/** 展开态面板：顶栏（收起·今日日期·内容感知保存 CTA）+ 统一作曲编辑器（与详情页
 *  编辑态同一实现，编辑器统一拍板）。内容感知 CTA：空=实色禁用（禁 M3 半透明罩），
 *  有内容=点亮橘红；刷新经编辑器 onChanged 局部重评（打字不整壳 setState 对位）。
 *  保存路由 T4.13 落装（含媒体 CollectCommand scatter 永不并链/纯文本 TextCollector 合并窗口）。 */
@Composable
internal fun ExpandedPanelWithState(onCollapse: () -> Unit, editorState: NoteComposerEditorState) {
    var revision by remember { mutableIntStateOf(0) }
    var showTagEditor by remember { mutableStateOf(false) }

    LaunchedEffect(editorState) {
        editorState.onDirty = { rows ->
            QuickNoteCache.rows = rows
            scheduleDraftSave()
        }
        editorState.onChanged = { revision++ }
        editorState.pendingTags = QuickNoteCache.tags
        editorState.onPendingTagsChanged = { tags ->
            QuickNoteCache.tags = tags
            editorState.pendingTags = tags
            revision++
        }
        revision++
    }

    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCollapse) {
                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "收起（内容保留在便签）")
            }
            Text(
                todayLabel(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.titleSmall
                    .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                modifier = Modifier.weight(1f),
            )
            // 内容感知 CTA（用户拍板）：空=实色禁用（无 M3 半透明罩——onSurface@12% 罩
            // 叠面板即「脏」的来源）；有内容=点亮（橘红仅动作与选中正向应用）
            // ⚠ 订阅红线（2026-12-28 真机复现修复）：revision 必须无条件读取。旧写法
            // `… && revision >= 0` 把订阅藏在 && 短路尾——空内容时左侧 false 短路，
            // revision 不被读取 → 快照观察器不订阅本作用域 → onChanged 的 revision++
            // 无失效对象，打字时 CTA 恒灰且点击无效（唯收起/展开全新组合才重评点亮）。
            // Flutter 原版 ValueListenableBuilder(_ctaRevision) 显式订阅无此坑。
            val revisionTick = revision // 无条件读=本作用域订阅锚（禁移回短路表达式内）
            val ready = (editorState.hasContent() || QuickNoteCache.tags.isNotEmpty()) && revisionTick >= 0
            GoodshareFilledButton(
                onClick = {
                    val segments = editorState.toNoteSegments()
                    val body = serializeNoteMd(segments)
                    if (body.isEmpty()) {
                        ToastManager.show("先写点什么吧", ToastKind.ERROR)
                    } else {
                        // 保存路由（「媒体不分散保存 + 含媒体豁免合并」拍板；quick_note_bar.dart _save 对位）：
                        // 含媒体直发 CollectCommand（itemType=note、mode=scatter 永不并链）；
                        // 纯文本走 TextCollector（合并窗口/纯 URL 拆分既有逻辑不变）
                        try {
                            val tags = QuickNoteCache.tags.takeIf { it.isNotEmpty() }
                            if (noteHasMedia(segments)) {
                                AppGraph.handler.execute(
                                    CollectCommand(
                                        itemType = InboxItem.TYPE_NOTE,
                                        sourceApp = "笔记",
                                        rawContent = body,
                                        humanTitle = noteTitleOf(segments), // 无一级标题不写 title → 详情落时间标题
                                        tags = tags,
                                    ),
                                )
                            } else {
                                AppGraph.collector.collectText(body, sourceApp = "笔记", tags = tags)
                            }
                            // 成功三清：编辑器/热缓存/持久草稿（面板保持张开可连续记）
                            editorState.loadRows(emptyList())
                            QuickNoteCache.rows = emptyList()
                            QuickNoteCache.tags = emptyList()
                            editorState.pendingTags = emptyList()
                            deletePersistedDraft()
                            ToastManager.show("已记下", ToastKind.SUCCESS)
                        } catch (e: Exception) {
                            // 失败原因原样告知（R1）；内容与草稿保留可重试
                            ToastManager.show("保存失败：$e", ToastKind.ERROR)
                        }
                    }
                },
                enabled = ready,
            ) { Text("保存") }
        }
        Spacer(Modifier.height(4.dp))
        // 统一作曲编辑器（与详情页编辑态同一实现；标签按钮随 pendingTags 回调启用）
        NoteComposerEditor(
            state = editorState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            showTags = true,
            onTags = { showTagEditor = true },
        )
    }
    if (showTagEditor) {
        TagEditorSheet(
            initial = QuickNoteCache.tags,
            onClose = { tags ->
                showTagEditor = false
                if (tags != null) {
                    QuickNoteCache.tags = tags
                    editorState.pendingTags = tags
                    scheduleDraftSave()
                }
            },
        )
    }
}

/** 「yyyy年M月d日 周X」今日标签（逐字对位 _todayLabel）。 */
internal fun todayLabel(): String {
    val now = java.util.Calendar.getInstance()
    val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val dow = now.get(java.util.Calendar.DAY_OF_WEEK)
    val wd = weekdays[if (dow == java.util.Calendar.SUNDAY) 6 else dow - 2]
    return "${now.get(java.util.Calendar.YEAR)}年${now.get(java.util.Calendar.MONTH) + 1}月${now.get(java.util.Calendar.DAY_OF_MONTH)}日 $wd"
}
