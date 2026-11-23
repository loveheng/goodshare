package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.ai.WorkflowSpec
import com.zzh.goodshare.core.ai.WorkflowStep
import com.zzh.goodshare.core.ai.WorkflowStepAvailability
import com.zzh.goodshare.core.ai.availabilityOf
import com.zzh.goodshare.core.ai.availableSources
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.ui.theme.Insets
import kotlinx.coroutines.launch

/** 工作流轨（workflow_track.dart §4 逐字镜像）：三级页主体区——全部步骤常显，
 *  未解锁步骤折叠紧凑单行（灰显+缺源标记）；完成步骤产物卡默认折叠摘要行。
 *  **纯视图纪律（§3.1 边界 5）**：状态唯一事实源是 block_artifacts——本组件
 *  done/ready/locked 由 [availabilityOf] 推导传入，不持状态。 */
@Composable
fun WorkflowTrack(
    spec: WorkflowSpec,
    existingKinds: Set<String>,
    artifacts: BlockArtifactsView,
    sourceKind: String?,
    onSourceKindChanged: (String) -> Unit,
    onRunStep: suspend (WorkflowStep, String?) -> Pair<Boolean, String?>,
    modifier: Modifier = Modifier,
    itemId: String? = null,
    onAnchorSwitch: ((String) -> Unit)? = null,
    onCueSeek: ((Int) -> Unit)? = null,
    onEditArtifact: (suspend (String, String) -> Boolean)? = null,
    onSaveCues: (suspend (List<com.zzh.goodshare.core.ai.AsrCue>) -> Boolean)? = null,
    onReset: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = Insets.lg.dp, vertical = Insets.sm.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "工作流",
                style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant, letterSpacing = 2.sp),
                modifier = Modifier.weight(1f),
            )
            if (onReset != null) {
                IconButton(onClick = { onReset() }) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = "清除本块全部产物", modifier = Modifier.size(18.dp))
                }
            }
        }
        Spacer(Modifier.height(Insets.xs.dp))
        for (i in spec.steps.indices) {
            StepRow(
                step = spec.steps[i],
                existingKinds = existingKinds,
                artifacts = artifacts,
                sourceKind = sourceKind,
                onSourceKindChanged = onSourceKindChanged,
                onRunStep = onRunStep,
                itemId = itemId,
                onAnchorSwitch = onAnchorSwitch,
                onCueSeek = onCueSeek,
                onEditArtifact = onEditArtifact,
                onSaveCues = onSaveCues,
            )
            if (i != spec.steps.size - 1) {
                HorizontalDivider(Modifier.padding(vertical = Insets.sm.dp), thickness = 1.dp, color = scheme.outlineVariant)
            }
        }
    }
}

/** 单步行（2026-10-05 骨架重做）：状态图标**内联**行首（拆掉左侧进度竖线 rail）；
 *  节点=完成中性色 check_circle（完成是状态不是动作——橘红纪律回收：强调色只留
 *  「开始/重试」动作与 segmented 选中态）/待执行 outline/锁定 outlineVariant 灰显。 */
@Composable
private fun StepRow(
    step: WorkflowStep,
    existingKinds: Set<String>,
    artifacts: BlockArtifactsView,
    sourceKind: String?,
    onSourceKindChanged: (String) -> Unit,
    onRunStep: suspend (WorkflowStep, String?) -> Pair<Boolean, String?>,
    itemId: String?,
    onAnchorSwitch: ((String) -> Unit)?,
    onCueSeek: ((Int) -> Unit)?,
    onEditArtifact: (suspend (String, String) -> Boolean)?,
    onSaveCues: (suspend (List<com.zzh.goodshare.core.ai.AsrCue>) -> Boolean)?,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var running by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var showSubtitleExport by remember { mutableStateOf(false) }

    val availability = availabilityOf(step, existingKinds)
    val locked = availability == WorkflowStepAvailability.locked
    val hasArtifact = step.produces.isNotEmpty() && step.produces.all { existingKinds.contains(it) }
    val currentStep = step.produces.firstOrNull { artifacts.kinds.contains(it) }

    fun run() {
        if (running) return
        scope.launch {
            running = true
            error = null
            expanded = true
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) // lightImpact 对位
            // 多备选源（翻译）当前生效选源：绑定值 ∈ 备选集，否则取首个已有源
            val options = availableSources(step, existingKinds)
            val effective = if (options.isEmpty()) null else if (sourceKind != null && options.contains(sourceKind)) sourceKind else options.first()
            val (ok, note) = onRunStep(step, effective)
            if (!ok) {
                // 任务 note 优先（「未识别出任何语音内容…」/引擎错误），无 note 才回退通用文案
                error = note?.trim()?.takeIf { it.isNotEmpty() } ?: "未产出结果，可重试"
            }
            running = false
            revision++
        }
    }
    // 步骤行 UI（detail-two-zone §5.4 与 BlockCapabilityPage 步骤链同语言）：
    // 状态图标内联行首 + 标签 + 开始/重试 动作；完成步骤点行展开/收起产物卡。
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        when {
            running -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            availability == WorkflowStepAvailability.done || hasArtifact -> Icon(
                Icons.Filled.CheckCircle, null,
                tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp),
            )
            availability == WorkflowStepAvailability.locked -> Icon(
                Icons.Filled.RadioButtonUnchecked, null,
                tint = scheme.outlineVariant, modifier = Modifier.size(20.dp),
            )
            else -> Icon(
                Icons.Filled.RadioButtonUnchecked, null,
                tint = scheme.primary, modifier = Modifier.size(20.dp),
            )
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = Insets.sm.dp)
                .clickable(enabled = hasArtifact) { expanded = !expanded },
        ) {
            Text(
                step.label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = if (locked) scheme.outlineVariant else scheme.onSurface,
                ),
            )
            if (!locked && availability == WorkflowStepAvailability.ready && step.consumes.isNotEmpty()) {
                Text(
                    "需先完成：${step.consumes.joinToString("、") { artifactKindLabel(it) }}",
                    style = MaterialTheme.typography.labelSmall.copy(color = scheme.outlineVariant),
                )
            }
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall.copy(color = scheme.error))
            }
        }
        if (!locked && !running && availability == WorkflowStepAvailability.ready) {
            androidx.compose.material3.TextButton(onClick = { run() }) { Text("开始") }
        }
    }
    // 展开态产物卡（拍板 16：字幕产物卡「导出」= exportSubtitles 唯一入口；
    // audio_file 文件产物「导出」= 系统分享直出）
    if (expanded && hasArtifact && currentStep != null) {
        val kind = currentStep
        ArtifactCard(
            kind = kind,
            text = artifacts.text[kind] ?: "",
            meta = artifacts.meta[kind],
            filePath = artifacts.filePath[kind],
            cues = artifacts.cues[kind],
            revised = artifacts.revisedKinds.contains(kind),
            expanded = expanded,
            onToggle = { expanded = !expanded },
            onExport = when {
                kind == BlockArtifactKind.SUBTITLE && itemId != null -> {
                    { showSubtitleExport = true }
                }
                artifacts.filePath[kind] != null -> {
                    { shareArtifactFile(artifacts.filePath[kind]!!) }
                }
                else -> null
            },
            onAnchorSwitch = if (kind == BlockArtifactKind.AUDIO_FILE) {
                onAnchorSwitch?.let { cb -> { cb("audio") } }
            } else null,
            onCueSeek = onCueSeek,
            onEditArtifact = onEditArtifact,
            onSaveCues = onSaveCues,
        )
    }
    if (showSubtitleExport && itemId != null) {
        com.zzh.goodshare.ui.media.SubtitleExportSheet(itemId = itemId, onDismiss = { showSubtitleExport = false })
    }
}
