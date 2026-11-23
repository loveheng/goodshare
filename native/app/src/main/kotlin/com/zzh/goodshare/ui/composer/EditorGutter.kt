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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.composer.NoteTextSeg
import com.zzh.goodshare.core.composer.SpanListKind
import com.zzh.goodshare.core.composer.quickNoteOrderedOrdinals
import com.zzh.goodshare.ui.theme.Insets

/** 列表凹槽（kListGutterWidth=28，仅含列表行文本段启用——无列表段排版零变化）：
 *  逐逻辑行单独 TextMeasurer 量行顶/行高（与输入框整体排版等价）后定位 todo 勾选框
 *  （可点翻勾）/有序实时序号（增删中项自动重排）/bullet 8dp 圆点；行盒内垂直居中
 *  top=行顶+Insets.xs（校平依赖文本框 contentPadding 纵向值）。 */
@Composable
internal fun ListGutter(seg: NoteTextSeg, state: NoteComposerEditorState, baseStyle: TextStyle) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val lines = seg.spans.plain.split("\n")
    // 行高镜像：逐行量（同风格下行高一致；Flutter 版逐逻辑行单独 TextPainter 对位）
    val lineLayouts = lines.map { l ->
        measurer.measure(
            AnnotatedString(l),
            TextStyle(fontSize = baseStyle.fontSize, lineHeight = baseStyle.lineHeight, fontFamily = baseStyle.fontFamily, fontWeight = baseStyle.fontWeight),
            maxLines = 1,
            softWrap = false,
        )
    }
    val tops = ArrayList<Float>(lineLayouts.size)
    val heights = ArrayList<Float>(lineLayouts.size)
    var probe = 0f
    for (p in lineLayouts) {
        tops.add(probe)
        heights.add(p.size.height.toFloat())
        probe += p.size.height
    }
    val ords = quickNoteOrderedOrdinals(seg.spans.listRuns)
    Box(
        Modifier
            .width(28.dp)
            .height(with(density) { probe.toDp() }),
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
                }
            }
        }
    }
}
