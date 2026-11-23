package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zzh.goodshare.core.ai.AsrCue
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import kotlinx.coroutines.launch

/** 产物卡（三段式 §4 拍板；workflow_track.dart _ArtifactCard 逐字镜像）：
 *  折叠 = 类型胶囊 + 摘要行；展开 = 全文预览 + 操作 chips。拍板 18 双视图：
 *  「字幕时间轴」（默认，cue 行可点句跳帧、点行编辑文本）/「纯文本」（只读）
 *  经 SegmentedButton 切换。卡头 = 类型 + 耗时 + 已存/已修订角标（中性配色——
 *  完成/修订都是状态不是动作）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArtifactCard(
    kind: String,
    text: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    filePath: String? = null,
    elapsedMs: Int? = null,
    revised: Boolean = false,
    cues: List<AsrCue>? = null,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopy: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    onAnchorSwitch: (() -> Unit)? = null,
    onCueSeek: ((Int) -> Unit)? = null,
    onEditArtifact: (suspend (String, String) -> Boolean)? = null,
    onSaveCues: (suspend (List<AsrCue>) -> Boolean)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var timelineView by remember { mutableStateOf(true) }
    var editingCue by remember { mutableIntStateOf(-1) }
    val dualView = expanded && !cues.isNullOrEmpty() && onSaveCues != null
    // 空 meta 不占位：回落到首行预览才是对的（空白中部坑）
    val summary = if (!meta.isNullOrEmpty()) meta else (if (text.isEmpty()) "（无文本）" else text.split("\n").first())
    val elapsedLabel = formatElapsed(elapsedMs)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = Insets.xs.dp)
            .background(scheme.surfaceContainer, RoundedCornerShape(Radii.md.dp))
            .clickable { onToggle() }
            .padding(Insets.sm.dp),
    ) {
        // 卡头（§4 三段式）：类型胶囊 + 耗时 + 状态角标；步骤名由上方轨节点行承载
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                artifactKindLabel(kind),
                style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSecondaryContainer),
                modifier = Modifier
                    .background(scheme.secondaryContainer, RoundedCornerShape(50))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
            if (elapsedLabel != null) {
                Text(
                    elapsedLabel,
                    style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant),
                    modifier = Modifier.padding(start = Insets.xs.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(scheme.surfaceContainerHighest, RoundedCornerShape(50))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Icon(if (revised) Icons.Filled.Edit else Icons.Filled.Check, null, tint = scheme.onSurfaceVariant, modifier = Modifier.height(12.dp).width(12.dp))
                Text(
                    if (revised) "已修订" else "已存",
                    style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant),
                    modifier = Modifier.padding(start = 2.dp),
                )
            }
            Spacer(Modifier.width(Insets.xs.dp))
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = scheme.onSurfaceVariant, modifier = Modifier.height(18.dp))
        }
        Spacer(Modifier.height(Insets.xs.dp))
        // 中部预览（§4 按 kind 分化）：双视图 = 分段切换；其余 = 折叠摘要/展开全文
        if (dualView) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
                SegmentedButton(
                    selected = timelineView,
                    onClick = { timelineView = true },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    label = { Text("字幕时间轴", maxLines = 1, fontSize = 11.sp) },
                )
                SegmentedButton(
                    selected = !timelineView,
                    onClick = { timelineView = false },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    label = { Text("纯文本", maxLines = 1, fontSize = 11.sp) },
                )
            }
            Spacer(Modifier.height(Insets.xs.dp))
            if (timelineView) {
                for ((i, c) in (cues ?: emptyList()).withIndex()) {
                    if (editingCue == i) {
                        CueEditRow(c) { newText ->
                            editingCue = -1
                            val t = newText?.trim() ?: ""
                            if (t.isNotEmpty() && t != c.text.trim()) {
                                val next = cues!!.toMutableList().also { it[i] = c.copy(text = t) }
                                scope.launch {
                                    val ok = onSaveCues?.invoke(next) ?: false
                                    if (ok) ToastManager.show("已保存", ToastKind.SUCCESS)
                                }
                            }
                        }
                    } else {
                        CueRow(c,
                            onClick = if (onSaveCues != null) { { editingCue = i } } else if (onCueSeek != null) { { onCueSeek(i) } } else null,
                            onSeek = onCueSeek?.let { { it(i) } },
                        )
                    }
                }
            } else {
                Text(
                    text.ifEmpty { "（无文本）" },
                    maxLines = 12,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurface),
                )
            }
        } else {
            Text(
                if (expanded) (text.ifEmpty { "（无文本）" }) else summary,
                maxLines = if (expanded) 12 else 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurface),
            )
        }
        // 底部操作区：编辑/导出/以此继续处理/复制（双视图卡编辑走逐 cue 行内编辑）
        if (expanded) {
            Spacer(Modifier.height(Insets.xs.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Insets.sm.dp)) {
                if (onEditArtifact != null) {
                    AssistChip(onClick = { scope.launch { onEditArtifact(kind, text) } }, label = { Text("编辑") })
                }
                if (onExport != null) AssistChip(onClick = { onExport() }, label = { Text("导出") })
                if (onAnchorSwitch != null) AssistChip(onClick = { onAnchorSwitch() }, label = { Text("以此继续处理") })
                if (onCopy != null) AssistChip(onClick = { onCopy() }, label = { Text("复制") })
            }
        }
    }
}
