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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
    // renderTick 订阅（挂分支判定之前）：行属性 run 是普通可变列表的原位变更（文本不变、
    // 非快照态），不订阅则 isEmpty 分支判定滞留旧态——待办/列表应用后复选框/凹槽不出现
    // （真机 2026-11-29 用户报障「待办功能不能用了」）。
    state.renderTick
    // 字段真实排版结果：凹槽逐行定位的事实源（估算行高会逐行漂移，见 ListGutter 注释）
    val textLayout = remember(seg.id) {
        mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null)
    }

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
            // 方案 A（2026-11-27 拍板）：FocusBadge 双入口退役，格式开关唯一化到工具行 Aa 钮
            if (seg.spans.listRuns.isEmpty()) {
                EditorTextField(seg, state, value, focusRequester, showHint, hintText, baseStyle, scheme, typography, Modifier.weight(1f), onTextLayout = { textLayout.value = it })
            } else {
                Row(Modifier.weight(1f)) {
                    // renderTick 订阅：摘属性等「文本不变」的引擎变更也要强制凹槽重绘，
                    // 否则零宽 run 摘除后子弹标残留旧态（真机 2026-11-29 实证）
                    key(state.renderTick) { ListGutter(seg, state, baseStyle, textLayout.value) }
                    EditorTextField(seg, state, value, focusRequester, showHint = false, hintText, baseStyle, scheme, typography, Modifier.weight(1f), onTextLayout = { textLayout.value = it })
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
    onTextLayout: (androidx.compose.ui.text.TextLayoutResult) -> Unit = {},
) {
    // 行属性真相（2026-11-28 拍板）：plain 零标记——无显隐、无偏移补偿，渲染恒等映射。
    // renderTick 读数=reflect 后强制重算（paint 滞后根因修复的伴生保险）。
    val transformation = remember(state.renderTick, value.text, seg.id, seg.spans) {
        VisualTransformation { src ->
            TransformedText(
                buildSpanAnnotatedString(src.toString(), seg.spans, scheme, typography, baseStyle),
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
            onTextLayout = onTextLayout,
            modifier = Modifier.fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { st ->
                    // 焦点真相源同步：doc.activeSegId 不随用户点行更新，activeText 恒回退
                    // 「最后一个文本段」——多段草稿下格式面板会应用到文档末尾空段而非
                    // 用户看着的行（真机 2026-11-29 报障「待办功能不能用了」）。
                    if (st.isFocused) state.doc.activeSegId = seg.id
                },
            textStyle = baseStyle.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            visualTransformation = transformation,
            maxLines = Int.MAX_VALUE,
        )
    }
}

