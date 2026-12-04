package com.zzh.goodshare.ui.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.composer.InlineMark
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/** 贴键浮层打样面板（引导层 Step 3）：锚在工具层上沿、软键盘上方，绝不挤占正文；
 *  横向滚动容 6 档（331dp 窄屏需横滚）；档位序=语义层级不按频次（正文→标题→列表→
 *  待办→引用；正文作回退档置首=错误预防）：[plain h1 h2] + 细分隔 + [B I] + 细分隔 +
 *  [bullet todo quote]；瓦片=22dp badge 块 + resolveStyle 样例文字（所见即所选）；
 *  当前档 primaryContainer 高亮；结构档选完即收（⑥拍板 2026-11-24 修订）；B/I 开关型保持展开。 */
@Composable
internal fun BlockFormatPanel(state: NoteComposerEditorState, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val seg = state.doc.activeText
    val current = if (seg == null) {
        BlockKind.PLAIN
    } else {
        lineKindOf(seg.spans, seg.spans.selExtent.coerceIn(0, seg.spans.plain.length))
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Insets.sm.dp),
        // 注：旧锚点时代的 bottom=TOOL_LAYER 内让位已删——贴行偏移统一由调用侧
        // 锚点 modifier 承担，双重让位会使卡片悬空脱离工具行（2026-11-27 真机实证）
        shape = RoundedCornerShape(Radii.md.dp),
        color = scheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        Box {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(Insets.sm.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (k in listOf(BlockKind.PLAIN, BlockKind.H1, BlockKind.H2)) {
                    BlockTile(k, k == current, state)
                }
                TileDivider(scheme)
                for (m in listOf(InlineMark.BOLD, InlineMark.ITALIC)) {
                    MarkTile(m, state.activeMarks.contains(m), state)
                }
                TileDivider(scheme)
                for (k in listOf(BlockKind.BULLET, BlockKind.TODO, BlockKind.QUOTE)) {
                    BlockTile(k, k == current, state)
                }
            }
            // 右缘渐隐：单排横滚的可供性提示（视口外还有档位，可拖动查看）
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(16.dp)
                        .align(Alignment.CenterEnd)
                        .background(
                            Brush.horizontalGradient(
                                listOf(scheme.surfaceContainerHigh.copy(alpha = 0f), scheme.surfaceContainerHigh),
                            ),
                        ),
                )
            }
        }
    }
}

@Composable
private fun TileDivider(scheme: androidx.compose.material3.ColorScheme) {
    Box(
        Modifier
            .padding(horizontal = Insets.xs.dp)
            .width(1.dp)
            .height(22.dp)
            .background(scheme.outlineVariant),
    )
}

/** 单档打样瓦片：徽标 + 用统一规约渲染的样例文字（所见即所选），选中高亮 primaryContainer。 */
@Composable
private fun BlockTile(kind: BlockKind, selected: Boolean, state: NoteComposerEditorState) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val spec = blockPresentationOf(kind)
    val style = when (kind) {
        BlockKind.H1 -> typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = scheme.primary)
        BlockKind.H2 -> typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = scheme.primary)
        BlockKind.QUOTE -> typography.bodyLarge.copy(
            fontStyle = FontStyle.Italic,
            color = scheme.onSurfaceVariant,
        )
        else -> typography.bodyLarge
    }
    Surface(
        shape = RoundedCornerShape(Radii.md.dp),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHighest,
        modifier = Modifier
            .padding(end = 2.dp)
            .clickable { state.applyBlockKind(kind) },
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(22.dp)
                    .height(22.dp)
                    .background(
                        scheme.surfaceContainerHigh,
                        RoundedCornerShape(Radii.sm.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    spec.badge,
                    maxLines = 1,
                    style = typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurfaceVariant,
                    ),
                )
            }
            Text(blockSample(kind), style = style, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
        }
    }
}

/** 行内格式瓦片（B/I）：字母本体即样式预览；开关型保持展开可连点试错/再点关闭；
 *  单选制互斥（先选后打语义受 D5 约束）。 */
@Composable
private fun MarkTile(mark: InlineMark, active: Boolean, state: NoteComposerEditorState) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val letter = if (mark == InlineMark.BOLD) "B" else "I"
    Surface(
        shape = RoundedCornerShape(Radii.md.dp),
        color = if (active) scheme.primaryContainer else scheme.surfaceContainerHighest,
        modifier = Modifier
            .padding(end = 2.dp)
            .clickable { state.toggleMark(mark) },
    ) {
        Text(
            letter,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            style = typography.titleMedium.copy(
                fontWeight = if (mark == InlineMark.BOLD) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (mark == InlineMark.ITALIC) FontStyle.Italic else FontStyle.Normal,
                color = if (active) scheme.onPrimaryContainer else scheme.onSurface,
            ),
        )
    }
}
