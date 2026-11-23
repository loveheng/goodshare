package com.zzh.goodshare.ui.blocks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.zzh.goodshare.core.ai.BlockKind
import com.zzh.goodshare.core.ai.standaloneFor
import com.zzh.goodshare.core.ai.workflowFor
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.model.ClipSegment
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.theme.Insets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 块工作流页（block_workflow_page.dart §4 v21 逐字镜像）：行内媒体块长按的
 *  三级页**工作流形态**——结构保留只换芯（拍板 9）：骨架（预览限高 + 主体 +
 *  独立能力）不动，主体区从链式卡换为 WorkflowTrack。产物读写全走
 *  block_artifacts（§3.3 续跑语义：打开页时装载已有产物→可执行性由
 *  availabilityOf 推导）。 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun BlockWorkflowPage(
    kind: BlockKind,
    blockKey: String,
    executor: BlockExecutor,
    modifier: Modifier = Modifier,
    anchorLabel: String? = null,
    preview: (@Composable () -> Unit)? = null,
    onPreviewActivate: (() -> Unit)? = null,
    itemId: String?,
    onCueSeek: (blockKey: String, cueIndex: Int) -> Unit = { _, _ -> },
    onEditArtifact: (suspend (blockKey: String, kind: String, current: String) -> Boolean)? = null,
    onSaveCues: (suspend (blockKey: String, cues: List<com.zzh.goodshare.core.ai.AsrCue>) -> Boolean)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var artifacts by remember { mutableStateOf(BlockArtifactsView()) }
    var clips by remember { mutableStateOf<List<ClipSegment>>(emptyList()) }
    var sourceKind by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    // §3.6 锚点切换（拍板 2026-10-05）：audio_file 卡「以此继续处理」→ 锚点切到
    // 该产物（spec 换 audioSpec、页头「来自：提取的音频」）；切换不删前步产物
    //（同一 blockKey 产物集共享——锚点只是视图编排，数据源不变）。
    var anchorAudio by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }

    LaunchedEffect(blockKey, revision) {
        artifacts = executor.loadBlockArtifacts(blockKey)
        clips = executor.loadBlockClips(blockKey)
        loading = false
    }

    val spec = if (anchorAudio) workflowFor(BlockKind.audio) else workflowFor(kind)
    val anchorLabelText = if (anchorAudio) "来自：提取的音频" else (anchorLabel ?: "媒体块")

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        if (preview != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Insets.lg.dp, vertical = Insets.md.dp)
                    .height(PREVIEW_MAX_HEIGHT_DP.dp)
                    .clip(androidx.compose.ui.graphics.RectangleShape)
                    .clickable(enabled = onPreviewActivate != null) { onPreviewActivate?.invoke() },
                contentAlignment = Alignment.Center,
            ) { preview() }
        }
        // 来源锚点（§3.6 锚点切换时文案更新，已切换提供切回入口——返回栈深度不变）
        Row(Modifier.padding(horizontal = Insets.lg.dp, vertical = Insets.sm.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                anchorLabelText,
                style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant),
                modifier = Modifier.weight(1f),
            )
            if (anchorAudio) {
                Text(
                    "切回${anchorLabel ?: "视频块"}",
                    style = MaterialTheme.typography.labelSmall.copy(color = scheme.primary),
                    modifier = Modifier.clickable { anchorAudio = false },
                )
            }
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            WorkflowTrack(
                spec = spec,
                existingKinds = artifacts.kinds,
                artifacts = artifacts,
                sourceKind = sourceKind,
                onSourceKindChanged = { sourceKind = it },
                itemId = itemId,
                onRunStep = { step, src ->
                    val (ok, note) = executor.runWorkflowStep(step, blockKey, src)
                    revision++ // 成败都重载（失败无新产物）
                    if (!ok) {
                        // note 红字展示在步骤行；toast 只补短因（完整原因在步骤行，
                        // R1 同一份状态不重复造提示）
                        com.zzh.goodshare.ui.components.ToastManager.show(
                            note?.trim()?.takeIf { it.isNotEmpty() }
                                ?: "任务未产出结果，可重试或到任务队列查看原因",
                            com.zzh.goodshare.ui.components.ToastKind.ERROR,
                        )
                    }
                    ok to note
                },
                // §3.6「以此继续处理」：只在确实存在 audio_file 产物时给入口
                //（audio_file 由「提取音频」步骤产出；切锚点后转写改用音轨省一次解码）
                onAnchorSwitch = if (kind == BlockKind.video && artifacts.kinds.contains(BlockArtifactKind.AUDIO_FILE)) {
                    { anchorAudio = true }
                } else {
                    null
                },
                // §3.5 跳帧联动：cue 点句 → 宿主打开播放器定位播放
                onCueSeek = { i -> onCueSeek(blockKey, i) },
                // §4 文本产物可编辑：宿主编辑页 + upsert 回表
                onEditArtifact = onEditArtifact?.let { cb -> { k, cur -> cb(blockKey, k, cur) } },
                // 拍板 18③ 逐 cue 行编辑保存：宿主重算 SRT/VTT + transcript 落库
                onSaveCues = onSaveCues?.let { cb -> { cues -> cb(blockKey, cues) } },
                onReset = {
                    scope.launch { resetBlockWithConfirm(blockKey, artifacts, executor, haptic); revision++ }
                },
            )
            // 独立能力（标注/分类/识别条码统一块级化 2026-10-05）：顶级 'item' 与
            // 行内 local:// 同走 onRunStandalone，结果「已识别结果」展示
            val standalone = standaloneFor(kind)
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
                                executor.runStandalone(c.id, blockKey)
                                revision++ // 落定后回刷本页（2026-10-05 修失败盲区）
                            }
                        }, label = { Text(c.label) })
                    }
                }
            }
            // 切片区间展示面（2026-10-06 补）：块级切片此前只落 clips_json 无展示位
            //——保存标记后三级页就地可见（区间/状态/note 与切片编辑器同口径）
            WorkflowClipsSection(clips, scheme)
            StandaloneResults(artifacts, executor, blockKey)
            Spacer(Modifier.height(Insets.xl.dp))
        }
    }
}

private suspend fun resetBlockWithConfirm(blockKey: String, artifacts: BlockArtifactsView, executor: BlockExecutor, haptic: androidx.compose.ui.hapticfeedback.HapticFeedback) {
    // 拍板 18⑤：产物含人工修订时 Reset 文案明示「修订将一并清除」（零静默损失）
    val hasRevised = artifacts.revisedKinds.isNotEmpty()
    if (ConfirmDialogs.ask(
            if (hasRevised) {
                "已生成的识别/转写结果将被删除，其中含人工修订的内容（已修订角标），清除后需重新转写才能恢复，且修订无法找回。"
            } else {
                "已生成的识别/转写结果将被删除，重新解析需再次消耗算力。"
            },
            danger = true,
        )
    ) {
        // §3.3 Reset 口径：危险二次确认 + 触觉（清产物是不可逆算力损失，与「开始」
        // 的 lightImpact 区分强度档）
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        executor.resetBlock(blockKey)
    }
}
