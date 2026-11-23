package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zzh.goodshare.core.ai.BlockKind
import com.zzh.goodshare.core.ai.CapabilityChain
import com.zzh.goodshare.core.ai.ReinjectTarget
import com.zzh.goodshare.core.ai.StepState
import com.zzh.goodshare.core.ai.blockKindLabel
import com.zzh.goodshare.core.ai.standaloneFor
import com.zzh.goodshare.ui.components.ConfirmDialogs
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.zzh.goodshare.ui.theme.Insets
import kotlinx.coroutines.launch

/** 能力页预览最大高度（首屏必须同现「查看区+操作区」——2026-10-04 真机取证修复）。 */
const val PREVIEW_MAX_HEIGHT_DP = 280

/** 区块三级能力页·条目级链式卡形态（detail-two-zone.md §5.4；e4-blocks §3）：
 *  预览限高居中裁切 + 单卡链式工作台 + 独立能力区。链=capabilitiesFor(kind) 全量按序
 *  编排（识别/转写→翻译→摘要），长按菜单层不复存在（单入口直进本页）。
 *  双轨口径（block-artifact-workflow.md §9 拍板 15 终态非过渡）：链式卡轨服务「无持久
 *  块」场景（文本块长按/未注入块通道的顶级媒体区）——产出落条目级字段，Reset 语义=
 *  归零卡内状态不碰条目数据（onReset 空实现是正确语义不是待补的债）。 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BlockCapabilityPage(
    kind: BlockKind,
    chain: CapabilityChain,
    executor: BlockExecutor,
    modifier: Modifier = Modifier,
    anchorLabel: String? = null,
    preview: (@Composable () -> Unit)? = null,
    onPreviewActivate: (() -> Unit)? = null,
    onExit: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var revision by remember { mutableIntStateOf(0) }
    var showEditor by remember { mutableStateOf(false) }
    var editRaw by remember { mutableStateOf<String?>(null) }
    val standalone = standaloneFor(kind)

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        if (preview != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Insets.lg.dp, vertical = Insets.md.dp)
                    // 限高只约束裁切框；居中裁切保留主体（子级按原纵横比渲染，超高被裁）
                    .height(PREVIEW_MAX_HEIGHT_DP.dp)
                    .clip(androidx.compose.ui.graphics.RectangleShape)
                    .clickable(enabled = onPreviewActivate != null) { onPreviewActivate?.invoke() },
                contentAlignment = Alignment.Center,
            ) { preview() }
        }
        // 卡头：来源锚点 + Reset（危险确认后清链）
        Row(
            Modifier.padding(horizontal = Insets.lg.dp, vertical = Insets.sm.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                anchorLabel ?: "区块能力",
                style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant),
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.IconButton(onClick = {
                scope.launch {
                    if (ConfirmDialogs.ask("清除本块全部产出？", danger = true)) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        chain.reset()
                        revision++
                    }
                }
            }) {
                Icon(Icons.Filled.Refresh, contentDescription = "清除结果重新解析", modifier = Modifier.size(18.dp))
            }
        }
        // 步骤链（纵向流转，产出原地替换）
        for (i in chain.steps.indices) {
            val step = chain.steps[i]
            val state = chain.statesView[i]
            val output = chain.outputsView[i]
            val isCurrent = i == chain.current && !chain.isFinished
            Row(Modifier.padding(horizontal = Insets.lg.dp, vertical = Insets.xs.dp), verticalAlignment = Alignment.CenterVertically) {
                when (state) {
                    StepState.done -> Icon(Icons.Filled.CheckCircle, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    StepState.running -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    StepState.failed -> Icon(Icons.Filled.ErrorOutline, null, tint = scheme.error, modifier = Modifier.size(20.dp))
                    else -> Icon(Icons.Filled.RadioButtonUnchecked, null, tint = if (isCurrent) scheme.primary else scheme.outline, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(Insets.sm.dp))
                Column(Modifier.weight(1f)) {
                    Text(step.label, style = MaterialTheme.typography.bodyMedium.copy(color = if (state == StepState.done || output != null) scheme.onSurface else scheme.onSurfaceVariant))
                    if (output != null) {
                        Text(
                            output.effective,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Row {
                            Text(
                                "编辑",
                                style = MaterialTheme.typography.labelLarge.copy(color = scheme.primary),
                                modifier = Modifier.clip(androidx.compose.ui.graphics.RectangleShape).clickable { editRaw = output.effective; showEditor = true }.padding(4.dp),
                            )
                            if (output.isEdited) {
                                Text(
                                    "显示原始识别结果",
                                    style = MaterialTheme.typography.labelLarge.copy(color = scheme.primary),
                                    modifier = Modifier.clip(androidx.compose.ui.graphics.RectangleShape).clickable { output.edited = null; revision++ }.padding(4.dp),
                                )
                            }
                        }
                    }
                }
                if ((isCurrent || state == StepState.failed) && state != StepState.running) {
                    androidx.compose.material3.TextButton(onClick = {
                        scope.launch {
                            if (state == StepState.failed) chain.retry()
                            chain.beginStep()
                            revision++
                            val raw = executor.runCapabilityStep(step)
                            if (!raw.isNullOrEmpty()) {
                                chain.completeStep(raw)
                            } else {
                                chain.failStep() // 完成但无产出不是静默成功（R3）：按失败停步
                            }
                            revision++
                        }
                    }) { Text(if (state == StepState.failed) "重试" else "开始") }
                }
            }
        }
        // 独立能力区（e4-blocks §3：standaloneFor(kind) chips，产出不回注）——
        // T4.14 借道接通：本页此前只声明未渲染（T4.10/T4.12 遗留缺口），标注/分类/
        // 条码/分析入口经此走 runStandalone（顶级 'item'，与 workflow 页同款）
        if (standalone.isNotEmpty()) {
            Text(
                "独立能力",
                style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant, letterSpacing = 2.sp),
                modifier = Modifier.padding(horizontal = Insets.lg.dp),
            )
            androidx.compose.foundation.layout.FlowRow(
                Modifier.padding(horizontal = Insets.lg.dp, vertical = Insets.sm.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Insets.sm.dp),
            ) {
                for (c in standalone) {
                    androidx.compose.material3.AssistChip(onClick = {
                        scope.launch {
                            executor.runStandalone(c.id, com.zzh.goodshare.wiring.AnnotationStore.TOP_LEVEL_KEY)
                            revision++ // 落定后回刷本页（2026-10-05 修失败盲区）
                        }
                    }, label = { Text(c.label) })
                }
            }
        }
        Spacer(Modifier.height(Insets.sm.dp))
}
}
