@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.CopyAll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.zzh.goodshare.core.ai.AiDiffResult
import com.zzh.goodshare.core.ai.DiffKind
import com.zzh.goodshare.core.ai.DiffLine
import com.zzh.goodshare.core.ai.computeAiDiff
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/** AI 写回会话的 Inline Diff 只读面板与 AI 历史 MVP 面板（ai-writeback-revert
 *  §7/§8.6/§9 拍板 1；SSOT=behavior/e4-ai-diff.md）。 */

/** AI 动笔前 ↔ 当前版本（只读）。
 *
 *  **只读是本组件的硬约束**：对比态若允许直接打字接管，覆盖保存会把 diff
 *  的着色语义一并写进 `human_md` 污染 Markdown——故本组件不挂任何输入框，
 *  要接管必须先退出对比回到纯 Markdown 渲染态。 */
@Composable
internal fun AiDiffSheet(before: String, after: String, onDismiss: () -> Unit) {
    val result = remember(before, after) { computeAiDiff(before = before, after = after) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.72f),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = Insets.lg.dp, top = Insets.lg.dp, end = Insets.lg.dp, bottom = Insets.sm.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.CompareArrows,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(Insets.sm.dp))
                Text(
                    "AI 动笔前 ↔ 当前版本",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    result.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "对比为只读：要改动请先关闭本面板。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Insets.lg.dp),
            )
            Spacer(Modifier.height(Insets.md.dp))
            HorizontalDivider()
            AiDiffView(result, Modifier.weight(1f))
        }
    }
}

/** 行序列只读视图：绿增 / 红删、删除行删除线；展开即滚动到首个差异段落。 */
@Composable
private fun AiDiffView(result: AiDiffResult, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    // 展开即平滑滚动到首个差异段落（中长篇里手动翻找差异是不可接受）——
    // 首帧布局完成后才有几何可滚（ensureVisible 对位；alignment 0.15 在
    // LazyColumn 无逐像素对位面，顶对齐 + 300ms 近似曲线注记）。
    LaunchedEffect(result) {
        // Compose LazyListState.animateScrollToItem 无 animationSpec 参数（平滑滚 300ms
        // 无对位 API）——瞬时顶对齐定位，动效意图降级如实注记（behavior 清单 §动效）。
        if (result.hasDiff) {
            listState.scrollToItem(index = result.firstDiff)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(
            start = Insets.lg.dp,
            top = Insets.sm.dp,
            end = Insets.lg.dp,
            bottom = Insets.xxl.dp,
        ),
    ) {
        itemsIndexed(result.lines) { i, line ->
            DiffRow(line)
        }
    }
}

@Composable
private fun DiffRow(line: DiffLine) {
    val scheme = MaterialTheme.colorScheme
    val bg = when (line.kind) {
        DiffKind.INSERT -> Color.Green.copy(alpha = 0.22f)
        DiffKind.DELETE -> Color.Red.copy(alpha = 0.20f)
        DiffKind.EQUAL -> null
    }
    val annotated = remember(line) { buildDiffAnnotated(line) }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp)
            .clip(RoundedCornerShape(Radii.sm.dp))
            .background(bg ?: Color.Transparent)
            .padding(horizontal = Insets.sm.dp, vertical = 3.dp),
    ) {
        Text(
            annotated,
            style = MaterialTheme.typography.bodyMedium.copy(
                lineHeight = 1.5.em,
                color = scheme.onSurface,
                // 等宽非必需（对比态追求可读性），但删除侧加删除线更直观
                textDecoration = if (line.kind == DiffKind.DELETE) TextDecoration.LineThrough else null,
            ),
        )
    }
}

private fun buildDiffAnnotated(line: DiffLine) = buildAnnotatedString {
    for (s in line.spans) {
        when (s.kind) {
            DiffKind.INSERT -> withStyle(
                SpanStyle(
                    background = Color.Green.copy(alpha = 0.45f),
                    fontWeight = FontWeight.SemiBold,
                ),
            ) { append(s.text) }
            DiffKind.DELETE -> withStyle(
                SpanStyle(
                    background = Color.Red.copy(alpha = 0.40f),
                    textDecoration = TextDecoration.LineThrough,
                ),
            ) { append(s.text) }
            DiffKind.EQUAL -> append(s.text)
        }
    }
}

/** AI 历史 MVP 面板：只展示刚被接管覆盖的那 1 条（ai_revisions 最新条），带
 *  「复制 / 插入」。完整历史列表属 Roadmap——后端照常全量写，前端只在接管
 *  Toast 里给这一个入口。[onInsert] 为空（读态）时只给复制；编辑态才给「插入」。 */
@Composable
internal fun AiRevisionSheet(
    text: String,
    editing: Boolean,
    onInsert: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.6f),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = Insets.lg.dp, top = Insets.lg.dp, end = Insets.lg.dp, bottom = Insets.sm.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(Insets.sm.dp))
                Text("上次 AI 版本", style = MaterialTheme.typography.titleSmall)
            }
            Text(
                "这是你接管前 AI 给出的版本，可复制或插入正文。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Insets.lg.dp),
            )
            Spacer(Modifier.height(Insets.md.dp))
            HorizontalDivider()
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(Insets.lg.dp),
            ) {
                SelectionContainer {
                    Text(
                        if (text.isEmpty()) "（空）" else text,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 1.6.em),
                    )
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = Insets.lg.dp, top = Insets.sm.dp, end = Insets.lg.dp, bottom = Insets.lg.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(text))
                        onDismiss()
                        ToastManager.show("AI 版本已复制", ToastKind.SUCCESS)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.CopyAll, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Insets.sm.dp))
                    Text("复制")
                }
                if (editing) {
                    Spacer(Modifier.width(Insets.md.dp))
                    Button(onClick = onInsert, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.AddComment, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Insets.sm.dp))
                        Text("插入正文")
                    }
                }
            }
        }
    }
}
