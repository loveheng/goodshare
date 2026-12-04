package com.zzh.goodshare.ui.composer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.composer.NoteTextSeg
import com.zzh.goodshare.core.composer.SpanListKind
import com.zzh.goodshare.core.composer.quickNoteOrderedOrdinals
import com.zzh.goodshare.ui.theme.Insets

/** 列表凹槽（kListGutterWidth=28，仅含列表行文本段启用——无列表段排版零变化）：
 *  行几何优先取字段真实排版 [layout]（onTextLayout 逐行 getLineTop/Bottom）——
 *  TextMeasurer 估算行高与实际行距存在逐行累积偏差，多行时子弹标整体上飘
 *  （真机 2026-11-29 实证：第 4 行起圆点飘进行间空隙=用户报障「第二行没格式」）；
 *  排版未就绪时回退等宽估算。todo 勾选框（可点翻勾）/有序实时序号（增删中项自动
 *  重排）/bullet 8dp 圆点；行盒内垂直居中 top=行顶+Insets.xs。 */
@Composable
internal fun ListGutter(
    seg: NoteTextSeg,
    state: NoteComposerEditorState,
    baseStyle: TextStyle,
    layout: TextLayoutResult?,
) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val lines = seg.spans.plain.split("\n")
    val tops = ArrayList<Float>(lines.size)
    val heights = ArrayList<Float>(lines.size)
    var total = 0f
    if (layout != null && layout.lineCount >= lines.size) {
        for (i in lines.indices) {
            val t = layout.getLineTop(i).toFloat()
            tops.add(t)
            heights.add(layout.getLineBottom(i).toFloat() - t)
        }
        total = layout.getLineBottom(lines.size - 1).toFloat()
    } else {
        // 行高镜像回退：逐行量（同风格下行高一致；Flutter 版逐逻辑行单独 TextPainter 对位）
        var probe = 0f
        for (l in lines) {
            val p = measurer.measure(
                AnnotatedString(l),
                TextStyle(fontSize = baseStyle.fontSize, lineHeight = baseStyle.lineHeight, fontFamily = baseStyle.fontFamily, fontWeight = baseStyle.fontWeight),
                maxLines = 1,
                softWrap = false,
            )
            tops.add(probe)
            heights.add(p.size.height.toFloat())
            probe += p.size.height
        }
        total = probe
    }
    val ords = quickNoteOrderedOrdinals(seg.spans.listRuns)
    Box(
        Modifier
            .width(28.dp)
            .height(with(density) { total.toDp() }),
    ) {
        for (r in seg.spans.listRuns) {
            val logical = '\n'.let { nl -> seg.spans.plain.substring(0, r.start.coerceIn(0, seg.spans.plain.length)).count { ch -> ch == nl } }
            if (logical >= tops.size) continue
            Box(
                Modifier
                    .offset(y = with(density) { (tops[logical] + Insets.xs.dp.value * density.density).toDp() })
                    .height(with(density) { heights[logical].toDp() })
                    .fillMaxWidth(),
                contentAlignment = Alignment.CenterEnd,
            ) {
                when (r.kind) {
                    SpanListKind.TODO -> IconButton(
                        onClick = { state.toggleTodoAt(seg, r) },
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            if (r.done) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                            contentDescription = if (r.done) "标记未完成" else "标记完成",
                            tint = if (r.done) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    SpanListKind.ORDERED -> Text(
                        "${ords[r.start] ?: 1}.",
                        style = baseStyle.copy(color = scheme.onSurfaceVariant),
                    )
                    SpanListKind.BULLET -> Icon(
                        Icons.Filled.FiberManualRecord,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(8.dp),
                    )
                    SpanListKind.QUOTE -> Unit // 引用行无凹槽图标（正文对齐）
                }
            }
        }
    }
}
