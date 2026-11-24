package com.zzh.goodshare.ui.composer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.composer.KeyGateResult
import com.zzh.goodshare.core.composer.NoteTextSeg
import com.zzh.goodshare.ui.theme.Insets
import androidx.compose.ui.text.font.FontWeight

/** 文本段输入框（无边界，段间自然衔接；首段空态给提示语）：左列 24dp 语义角标 +
 *  列表凹槽（仅含列表行文本段启用 28dp）+ BasicTextField（VisualTransformation 注入
 *  span 所见即所得）。段级按键门挂祖先（onPreviewKeyEvent 先于 TextField 内部处理，
 *  与 Flutter Focus-ancestor 同源口径——真机+测试双证）。 */
@Composable
fun EditorSegField(seg: NoteTextSeg, state: NoteComposerEditorState, showHint: Boolean, hintText: String) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val baseStyle = typography.bodyLarge
    val focusRequester = androidx.compose.runtime.remember(seg.id) {
        androidx.compose.ui.focus.FocusRequester().also { state.focusRequesters[seg.id] = it }
    }
    val value = state.segValues.getOrPut(seg.id) { state.mirrorOf(seg) }

    Column(Modifier.fillMaxWidth().padding(vertical = Insets.xs.dp)) {
        Row(
            Modifier
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.Enter, Key.NumPadEnter -> {
                            val r = state.segEnter(seg, e.isShiftPressed)
                            r == KeyGateResult.HANDLED
                        }
                        Key.Backspace -> state.segBackspaceAtStart(seg)
                        else -> false
                    }
                },
        ) {
            FocusBadge(seg, state)
            if (seg.spans.listRuns.isEmpty()) {
                EditorTextField(seg, state, value, focusRequester, showHint, hintText, baseStyle, scheme, typography, Modifier.weight(1f))
            } else {
                Row(Modifier.weight(1f)) {
                    ListGutter(seg, state, baseStyle)
                    EditorTextField(seg, state, value, focusRequester, showHint = false, hintText, baseStyle, scheme, typography, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun EditorTextField(
    seg: NoteTextSeg,
    state: NoteComposerEditorState,
    value: androidx.compose.ui.text.input.TextFieldValue,
    focusRequester: androidx.compose.ui.focus.FocusRequester,
    showHint: Boolean,
    hintText: String,
    baseStyle: androidx.compose.ui.text.TextStyle,
    scheme: androidx.compose.material3.ColorScheme,
    typography: androidx.compose.material3.Typography,
    modifier: Modifier,
) {
    // caret 依赖的显隐（revealAt 当帧求值禁跨帧缓存）：读 value 驱动重变换
    val caret = value.selection.start.coerceIn(0, value.text.length)
    val transformation = remember(value.text, caret, seg.id, seg.spans) {
        VisualTransformation { src ->
            TransformedText(
                buildSpanAnnotatedString(src.toString(), seg.spans, caret, scheme, typography, baseStyle),
                OffsetMapping.Identity,
            )
        }
    }
    androidx.compose.foundation.layout.Box(modifier) {
        if (showHint && value.text.isEmpty()) {
            Text(
                hintText,
                style = baseStyle.copy(color = scheme.onSurfaceVariant),
                maxLines = 1,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = { state.onSegValueChange(seg, it) },
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            textStyle = baseStyle.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            visualTransformation = transformation,
            maxLines = Int.MAX_VALUE,
        )
    }
}

/** 聚焦段语义角标（引导层 Step 1，兼浮层入口）：24dp 弱化徽标，失焦 opacity 0.32
 *  常驻入口（①拍板：避免完全隐身找不到格式入口）、聚焦实色；内容=光标所在行
 *  BlockKind 的 badge；点角标=浮层开关 toggle（关→锁定活跃段+聚焦+开）。 */
@Composable
internal fun FocusBadge(seg: NoteTextSeg, state: NoteComposerEditorState) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val kind = lineKindOf(seg.spans.plain, seg.spans.selExtent.coerceIn(0, seg.spans.plain.length))
    val spec = blockPresentationOf(kind)
    val alpha = if (state.doc.activeSegId == seg.id) 1f else 0.32f
    Box(
        Modifier
            .testTag("composer-format-badge")
            .width(24.dp)
            .height(24.dp)
            .clickable {
                if (state.panelOpen) {
                    state.closeFormatPanel()
                } else {
                    state.doc.activeSegId = seg.id
                    state.requestFocusFirst()
                    state.panelOpen = true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            spec.badge,
            maxLines = 1,
            style = typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                color = scheme.onSurfaceVariant,
            ),
            modifier = Modifier.alpha(alpha),
        )
    }
}
