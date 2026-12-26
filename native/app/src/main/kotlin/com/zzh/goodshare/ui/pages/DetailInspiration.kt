@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.zzh.goodshare.ui.pages

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.EaseOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.selection.SelectionContainer
import com.zzh.goodshare.core.ai.OnDeviceHostUnavailable
import com.zzh.goodshare.core.ai.OnDeviceOutcome
import com.zzh.goodshare.core.action.ExtractTagsCommand
import com.zzh.goodshare.core.action.ItemCommand
import com.zzh.goodshare.core.action.SummarizeCommand
import com.zzh.goodshare.core.action.TemplateApplyCommand
import com.zzh.goodshare.core.data.byIdTemplate
import com.zzh.goodshare.core.data.listTemplates
import com.zzh.goodshare.core.action.UpdateItemCommand
import android.util.Log
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.mcp.InstantPrompts
import com.zzh.goodshare.core.mcp.InstantSummaryResult
import com.zzh.goodshare.core.mcp.InstantTools
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.components.richtext.RichTextView
import com.zzh.goodshare.ui.components.TagEditorSheet
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 灵感区（AI 产出区 + 灵感输入，骑框签语言；SSOT：behavior/e4-detail.md §7 逐条照录）。
 *
 *  拆解修正照录：摘要/标签**平行并置**（2026-10-01 拍板，无切换器）；**无呼吸灯**
 *  （即时摘要 = 骨架条 + 轮换文案，非流式）；摘要卡名统一「摘要」（无独立 TLDR 卡）。
 *  W6-a「后台分析中」占位卡已随 T4.15 数据面（:core OnDeviceAsyncService）落装接线
 *  （开关门控 + 占位恢复 + 终态事件收敛，behavior/e4-nav-vault.md §5.6）。 */

/** ⚡即时摘要状态机（页面级）：idle → running → preview / failed；预览不落库。 */
internal sealed interface InstantSummaryState {
    data object Idle : InstantSummaryState
    data object Running : InstantSummaryState
    data class Preview(val md: String, val at: Long) : InstantSummaryState
    data class Failed(val hint: String) : InstantSummaryState

    /** W6-a 冷态入池占位（Deferred）：宿主 queued/running 在途，Pull 收敛归
     *  OnDeviceAsyncService（回前台拉一次+前台 30s 周期；取消=dropTask 本地摘登记）。 */
    data class DeferredPending(val taskId: String) : InstantSummaryState
}

/** 远程任务动作集（形态 B 判据域；memory SSOT：端侧 LLM 语义走宿主远程任务面）。 */
internal val REMOTE_TASK_ACTIONS =
    setOf(TaskActionCodec.TASK_LLM_SUMMARIZE, TaskActionCodec.TASK_LLM_TAGS, TaskActionCodec.TASK_TEMPLATE_APPLY)

/** 形态 B 触发阈值：pending >10s 未认领（判据=时间阈值非通道探测，updated_at 推算）。 */
internal const val FORM_B_THRESHOLD_MS = 10_000L

/** 签名式分区骑框签卡（SectionLegendCard 对位）：lg16 圆角卡 + 左上骑框小签
 *  （大写宽字距小签语言，签底 = 页面 surface 使框线呈「被签骑住」形态）。 */
@Composable
internal fun SectionLegendCard(
    title: String,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().padding(top = 10.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radii.lg.dp))
                .background(scheme.surfaceContainerLow)
                .padding(start = Insets.lg.dp, end = Insets.lg.dp, top = 20.dp, bottom = Insets.lg.dp),
        ) {
            actions?.let {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = Insets.sm.dp),
                    horizontalArrangement = Arrangement.End,
                ) { it() }
            }
            content()
        }
        Text(
            title,
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.5.sp, fontWeight = FontWeight.Medium),
            color = scheme.onSurfaceVariant,
            modifier = Modifier
                .padding(start = Insets.md.dp)
                .background(scheme.surface)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/** 灵感区总装（摘要卡 → 标签卡 → 模板产出卡 → 灵感卡，平行并置）。
 *  [hideInspiration] = 分享采集期按勾选收起灵感卡（shareScope.inspiration=false）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InspirationSection(
    item: InboxItem,
    tasks: List<Map<String, Any?>>,
    commands: DetailCommands,
    hideInspiration: Boolean = false,
) {
    Column(Modifier.fillMaxWidth().padding(top = Insets.md.dp), verticalArrangement = Arrangement.spacedBy(Insets.md.dp)) {
        SummaryCard(item, tasks, commands)
        TagsCard(item, commands)
        TemplateOutputCard(item, commands)
        if (!hideInspiration) InspirationCard(item, commands)
    }
}

// ── 摘要卡 ──────────────────────────────────────────────────────────────────

/** 卡内摘要五态 + 动作行（刷新 / ⚡ / spinner / 形态 B 徽标）。 */
@Composable
private fun SummaryCard(item: InboxItem, tasks: List<Map<String, Any?>>, commands: DetailCommands) {
    var instant by remember(item.id) { mutableStateOf<InstantSummaryState>(InstantSummaryState.Idle) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val canProcess = item.bodyText.trim().isNotEmpty()

    // 形态 B 判据：仅远程任务、status=pending、updated_at 距今 >10s（时间阈值非通道探测）
    val pendingRemote = tasks.filter {
        (it["status"] as? String) == "pending" && REMOTE_TASK_ACTIONS.contains(it["task_action"] as? String)
    }
    var tick by remember { mutableStateOf(0L) }
    // 5s 心跳仅在途供电：无 pending 远程任务时 formB 恒 false，停表防摘要卡
    // 空转周期性重组撞滚动（2026-12-20 滑动卡顿优化）
    LaunchedEffect(tasks, pendingRemote.isEmpty()) {
        if (pendingRemote.isEmpty()) return@LaunchedEffect
        while (true) {
            tick = System.currentTimeMillis()
            delay(5000)
        }
    }
    val formB = pendingRemote.any {
        val at = (it["updated_at"] as? Number)?.toLong() ?: 0L
        tick - at > FORM_B_THRESHOLD_MS
    }
    // 卡内 spinner：summarize 任务 active（pending/processing）
    val summarizeRunning = tasks.any {
        val s = it["status"] as? String
        (s == "pending" || s == "processing") && it["task_action"] == TaskActionCodec.TASK_LLM_SUMMARIZE
    }

    /** W6-a 端侧路径（behavior/e4-nav-vault.md §5.6；item_detail_page._runInstantOnDevice 对位）：
     *  allow_deferred=true 走宿主端侧算力（instruction/input = InstantPrompts 双消费 SSOT）。
     *  Immediate=温热态秒级直出（预览流程）；Deferred=登记占位，Pull 收敛归消费服务。
     *  错误语义：宿主未连入（环境态）→ 失败注记；宿主 error 帧（配额/拒绝）→ toast +
     *  失败注记（降级显式可知，不静默吞）。 */
    suspend fun runInstantOnDevice(item: InboxItem) {
        val prev = item.summaryMd?.trim() ?: ""
        val body = item.bodyText
        try {
            val outcome = AppGraph.onDevice.service.complete(
                instruction = InstantPrompts.SYSTEM,
                input = InstantPrompts.userPrompt(item, body),
                allowDeferred = true,
            )
            instant = when (outcome) {
                is OnDeviceOutcome.Immediate -> {
                    val text = outcome.text.trim()
                    when {
                        text.isEmpty() -> InstantSummaryState.Failed("宿主未产出内容")
                        text == prev ->
                            InstantSummaryState.Failed("摘要无变化（可能内容过短或模型无新产出）")
                        else -> {
                            ToastManager.show("已生成摘要，可一键采用或忽略")
                            InstantSummaryState.Preview(text, System.currentTimeMillis())
                        }
                    }
                }
                is OnDeviceOutcome.Deferred -> {
                    AppGraph.onDevice.service.registerDeferred(
                        taskId = outcome.taskId,
                        itemId = item.id!!,
                        bodyMd5 = com.zzh.goodshare.core.model.InboxItem.bodyMd5(item.humanMd),
                        instruction = "即时摘要",
                        expiryMs = outcome.expiryMs,
                    )
                    ToastManager.show("已排队后台分析，结果自动回填")
                    InstantSummaryState.DeferredPending(outcome.taskId)
                }
            }
        } catch (e: OnDeviceHostUnavailable) {
            // 环境态（宿主未连入）：失败注记，与宿主失败帧区分
            instant = InstantSummaryState.Failed(e.message ?: "宿主未连入")
        } catch (e: Exception) {
            // 宿主 error 帧（配额/拒绝）：toast + 失败注记（降级显式可知，不静默吞）
            ToastManager.show("端侧分析失败：${e.message}", ToastKind.ERROR)
            instant = InstantSummaryState.Failed(e.message ?: "端侧分析失败")
        }
    }

    /** 取消 deferred 占位：摘本地登记（宿主侧 queued 撤销接口未开放，
     *  摘除后结果到达无人认领，宿主到期清账兜底）。 */
    fun cancelInstantDeferred(taskId: String) {
        scope.launch {
            AppGraph.onDevice.service.dropTask(taskId)
            instant = InstantSummaryState.Idle
        }
    }

    fun runInstant() {
        if (instant is InstantSummaryState.Running || instant is InstantSummaryState.DeferredPending) return
        instant = InstantSummaryState.Running
        scope.launch {
            // W6-a：开关开 → 端侧路径（冷态入池回占位）；关 → 既有 sampling 管线（零变化）。
            if (AppGraph.caps.onDeviceAsyncEnabled) {
                runInstantOnDevice(item)
                return@launch
            }
            val r = try {
                withContext(Dispatchers.IO) {
                    InstantTools.summarizeNowForUi(item) { p ->
                        AppGraph.mcpEngine.reverseRequest("sampling/createMessage", p)
                    }
                }
            } catch (e: Exception) {
                InstantSummaryResult("sampling_failed", null, e.message ?: "sampling 反向请求失败")
            }
            instant = when {
                r.status == "ok" && !r.summaryMd.isNullOrBlank() ->
                    InstantSummaryState.Preview(r.summaryMd!!.trim(), System.currentTimeMillis())
                r.status == "ok" ->
                    InstantSummaryState.Failed("摘要无变化（可能内容过短或模型无新产出）")
                else -> InstantSummaryState.Failed(r.hint ?: r.status)
            }
        }
    }

    // W6-a 终态事件收敛 + 在途占位恢复（占位跨页面切换/App 重启持久——实然照录）
    LaunchedEffect(item.id) {
        if (!AppGraph.caps.onDeviceAsyncEnabled) return@LaunchedEffect
        val pending = AppGraph.onDevice.service.tasksForItem(item.id ?: "")
        if (pending.isNotEmpty()) {
            instant = InstantSummaryState.DeferredPending(pending.first().taskId)
        }
    }
    DisposableEffect(item.id) {
        val job = scope.launch {
            AppGraph.onDevice.service.events.collect { ev ->
                if (ev.itemId != item.id) return@collect
                instant = when {
                    ev.isResult -> InstantSummaryState.Preview(ev.result ?: "", System.currentTimeMillis())
                    else -> InstantSummaryState.Failed(ev.reason ?: "端侧分析失败")
                }
                if (ev.isResult) ToastManager.show("端侧分析完成，摘要可一键采用或忽略")
            }
        }
        onDispose { job.cancel() }
    }

    SectionLegendCard(
        title = "摘要",
        actions = {
            if (summarizeRunning && instant !is InstantSummaryState.Running) {
                if (formB) {
                    // 形态 B 徽标替换 spinner：等待 Goodhub 启动 → host_launch（未安装 toast 兜底不误报）
                    Surface(
                        shape = RoundedCornerShape(Radii.sm.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.clickable {
                            scope.launch {
                                if (ConfirmDialogs.ask("等待 Goodhub 启动", "前往启动 Goodhub 以消费该后台任务？")) {
                                    if (com.zzh.goodshare.wiring.HostLauncher.launch(context)) {
                                        ToastManager.show("已发起宿主拉起", com.zzh.goodshare.ui.components.ToastKind.INFO)
                                    } else {
                                        ToastManager.show("未安装 Goodhub", com.zzh.goodshare.ui.components.ToastKind.ERROR)
                                    }
                                }
                            }
                        },
                    ) {
                        Text(
                            "等待 Goodhub 启动",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Insets.sm.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            } else {
                IconButton(onClick = { runInstant() }, enabled = canProcess, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Outlined.Bolt,
                        contentDescription = "即时摘要",
                        tint = if (canProcess) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline,
                    )
                }
            }
            IconButton(
                onClick = {
                    scope.launch {
                        // 刷新 = SummarizeCommand（note「已开始生成摘要」经 _run 统一出口 toast）
                        commands.run(SummarizeCommand(item.id!!))
                        // 转后台：即时预览/骨架态收起，回到管线态（卡内 spinner 接管）
                        if (instant !is InstantSummaryState.Idle) instant = InstantSummaryState.Idle
                    }
                },
                enabled = canProcess,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Outlined.Refresh,
                    contentDescription = "刷新摘要",
                    tint = if (canProcess) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline,
                )
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().animateContentSize(tween(200, easing = EaseOut), alignment = Alignment.TopCenter)) {
            when (val s = instant) {
                is InstantSummaryState.DeferredPending -> DeferredPendingRow(
                    onCancel = { cancelInstantDeferred(s.taskId) },
                )
                is InstantSummaryState.Running -> InstantSkeleton(onToQueue = {
                    scope.launch {
                        commands.run(SummarizeCommand(item.id!!))
                        instant = InstantSummaryState.Idle
                    }
                })
                is InstantSummaryState.Failed -> FailedSummaryRow(
                    hint = s.hint,
                    onRetry = { runInstant() },
                    onToQueue = {
                        scope.launch {
                            commands.run(SummarizeCommand(item.id!!))
                            ToastManager.show("已开始生成摘要")
                            instant = InstantSummaryState.Idle
                        }
                    },
                )
                is InstantSummaryState.Preview -> InstantPreviewCard(item, s, commands) { instant = InstantSummaryState.Idle }
                InstantSummaryState.Idle -> NormalSummaryBody(item)
            }
        }
    }
}

/** 即时摘要骨架（6 圆角条宽度比例 [0.9,0.7,0.95,0.6,0.8,0.5] + 轮换文案 + 转后台）。 */
@Composable
private fun InstantSkeleton(onToQueue: () -> Unit) {
    val proportions = listOf(0.9f, 0.7f, 0.95f, 0.6f, 0.8f, 0.5f)
    val texts = listOf("正在生成摘要…", "大模型推理中…", "马上就好…")
    var idx by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            idx = (idx + 1) % texts.size
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Insets.sm.dp)) {
        proportions.forEach { p ->
            Box(
                Modifier
                    .fillMaxWidth(p)
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(texts[idx], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(Insets.md.dp))
            TextButton(onClick = onToQueue) { Text("转后台处理") }
        }
    }
}

/** 失败/无变化结果行（info 图标 + note + 转后台 + 重试）。 */
@Composable
private fun FailedSummaryRow(hint: String, onRetry: () -> Unit, onToQueue: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Text(
            hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Insets.sm.dp).weight(1f),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onToQueue) { Text("转后台处理") }
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

/** W6-a「后台分析中」占位行（Flutter deferred 占位对位）：取消 = dropTask 本地摘登记，
 *  结果到达经 events 收敛回填预览；宿主到期清账兜底。 */
@Composable
private fun DeferredPendingRow(onCancel: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Insets.xs.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(
            "端侧后台分析中，结果自动回填",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .padding(start = Insets.sm.dp),
        )
        TextButton(onClick = onCancel) { Text("取消") }
    }
}

/** 即时预览描边框卡（outline 边 8dp 圆角 + RichTextView + 生成于 + 忽略/采用）。 */
@Composable
private fun InstantPreviewCard(
    item: InboxItem,
    s: InstantSummaryState.Preview,
    commands: DetailCommands,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .padding(Insets.md.dp),
    ) {
        RichTextView(markdown = s.md, shrinkWrap = true)
        Text(
            "生成于 ${fmt.format(Date(s.at))}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Insets.sm.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onClose) { Text("忽略") }
            Button(onClick = {
                scope.launch {
                    // 采用：套动作层同口径回写（摘要打码 + 正文指纹版本锚）
                    val r = commands.run(
                        UpdateItemCommand(
                            id = item.id!!,
                            summaryMd = s.md,
                            summaryAnchor = InboxItem.bodyMd5(item.humanMd ?: ""),
                        ),
                    )
                    if (r != null) ToastManager.show("已采用即时摘要")
                    onClose()
                }
            }) { Text("采用") }
        }
    }
}

/** 常态正文：summary_md 非空 → RichTextView；human_tldr 兜底；空态文案（P0-3 卡名统一）。 */
@Composable
private fun NormalSummaryBody(item: InboxItem) {
    val md = item.summaryMd?.trim().orEmpty()
    when {
        md.isNotEmpty() -> RichTextView(markdown = md, shrinkWrap = true)
        !item.humanTldr.isNullOrBlank() -> Text(item.humanTldr!!, style = MaterialTheme.typography.bodyMedium)
        else -> Text(
            "尚未生成摘要",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ── 标签卡 ──────────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsCard(item: InboxItem, commands: DetailCommands) {
    val scope = rememberCoroutineScope()
    var showEditor by remember { mutableStateOf(false) }
    SectionLegendCard(
        title = "标签",
        actions = {
            IconButton(onClick = { showEditor = true }, modifier = Modifier.size(28.dp).testTag("detail-edit-tags")) {
                Icon(Icons.Outlined.Add, contentDescription = "编辑标签", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(
                onClick = {
                    scope.launch {
                        // note「已开始提取标签」经 _run 统一出口 toast（只增不删并集合并）
                        commands.run(ExtractTagsCommand(item.id!!))
                    }
                },
                enabled = item.bodyText.trim().isNotEmpty(),
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Outlined.Refresh,
                    contentDescription = "提取标签",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) {
        if (item.tags.isEmpty()) {
            Text("暂无标签", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Insets.sm.dp), verticalArrangement = Arrangement.spacedBy(Insets.sm.dp)) {
                item.tags.forEach { t ->
                    Surface(shape = RoundedCornerShape(Radii.md.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            t,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Insets.md.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
    if (showEditor) {
        TagEditorSheet(
            initial = item.tags,
            draftStore = AppGraph.drafts,
            onClose = { list ->
                showEditor = false
                if (list != null) {
                    // 整表替换 = 用户权威快照（空表即清空）
                    scope.launch { commands.run(UpdateItemCommand(id = item.id!!, tags = list)) }
                }
            },
        )
    }
}

// ── 模板产出卡 ──────────────────────────────────────────────────────────────

@Composable
private fun TemplateOutputCard(item: InboxItem, commands: DetailCommands) {
    val scope = rememberCoroutineScope()
    var showSelector by remember { mutableStateOf(false) }
    val output = item.templateOutput?.trim().orEmpty()
    val templateName = remember(item.templateId) {
        item.templateId?.let { try { AppGraph.repo.byIdTemplate(it)?.name } catch (e: Exception) { null } }
    }

    if (output.isEmpty()) {
        // 无产出 → 一行轻入口（渐进披露规约）
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radii.md.dp))
                .clickable { showSelector = true }
                .padding(horizontal = Insets.md.dp, vertical = Insets.sm.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Text(
                "按模板处理",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = Insets.sm.dp).weight(1f),
            )
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    } else {
        SectionLegendCard(title = "模板产出") {
            if (templateName != null) {
                Text(
                    "按『$templateName』生成",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { showSelector = true },
                    modifier = Modifier
                        .size(28.dp)
                        .semantics { contentDescription = if (item.isTemplateOutputStale) "正文已修改，重新按模板处理" else "按模板重新处理" },
                ) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (item.isTemplateOutputStale) {
                    Text(
                        "正文已修改，产出可能过期",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = Insets.sm.dp),
                    )
                }
            }
            RichTextView(markdown = output, shrinkWrap = true, modifier = Modifier.padding(top = Insets.sm.dp))
        }
    }

    if (showSelector) {
        TemplateSelectorSheet(item = item, commands = commands, onClose = { showSelector = false })
    }
}

/** 模板选择器（名称+描述+origin 徽标+页脚固定「原文不会被修改」；已有产出先覆盖确认）。 */
@Composable
private fun TemplateSelectorSheet(item: InboxItem, commands: DetailCommands, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val templates = remember {
        // DEGRADE: 模板清单读取失败按空态渲染——留痕防静默
        try { AppGraph.repo.listTemplates() } catch (e: Exception) {
            Log.w("DetailInspiration", "[DEGRADE] templates_load_failed", e); emptyList()
        }
    }
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(start = Insets.lg.dp, end = Insets.lg.dp, bottom = Insets.xl.dp)) {
            if (templates.isEmpty()) {
                Text("暂无模板（在『工作区』里为空间新建模板）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(
                    Modifier.height(320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Insets.sm.dp),
                ) {
                    templates.forEach { t ->
                        Surface(
                            shape = RoundedCornerShape(Radii.md.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        if (item.templateOutput?.trim()?.isNotEmpty() == true) {
                                            if (!ConfirmDialogs.ask("覆盖确认", "已有模板产出，重新处理将覆盖现有产出。")) return@launch
                                        }
                                        commands.run(TemplateApplyCommand(id = item.id!!, templateId = t.id))
                                        onClose()
                                    }
                                }
                                .padding(Insets.md.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text(
                                    t.origin,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(4.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            t.description?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Text(
                "原文不会被修改",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = Insets.md.dp),
            )
        }
    }
}

// ── 灵感卡 ──────────────────────────────────────────────────────────────────

@Composable
private fun InspirationCard(item: InboxItem, commands: DetailCommands) {
    val scope = rememberCoroutineScope()
    var showSheet by remember { mutableStateOf(false) }
    var rewriting by remember { mutableStateOf(false) }
    var rewritePreview by remember { mutableStateOf<String?>(null) }
    var generating by remember { mutableStateOf(false) }
    var genPreview by remember { mutableStateOf<String?>(null) }
    val text = item.inspirationMd?.trim().orEmpty()

    SectionLegendCard(title = "灵感", actions = {
        TextButton(
            onClick = {
                if (!generating) {
                    generating = true
                    scope.launch {
                        val r = try {
                            withContext(Dispatchers.IO) {
                                InstantTools.generateInspirationForUi(item) { p ->
                                    AppGraph.mcpEngine.reverseRequest("sampling/createMessage", p)
                                }
                            }
                        } catch (e: Exception) {
                            InstantSummaryResult("sampling_failed", null, e.message ?: "sampling 反向请求失败")
                        }
                        generating = false
                        when {
                            r.status == "ok" && !r.summaryMd.isNullOrBlank() ->
                                genPreview = r.summaryMd!!.trim()
                            else -> ToastManager.show(r.hint ?: "生成失败", ToastKind.ERROR)
                        }
                    }
                }
            },
            enabled = !generating,
        ) { Text(if (generating) "生成中…" else "生成灵感") }
        if (text.isNotEmpty()) {
            TextButton(
                onClick = {
                    if (!rewriting) {
                        rewriting = true
                        scope.launch {
                            val r = try {
                                withContext(Dispatchers.IO) {
                                    InstantTools.rewriteByRemarkForUi(text, item) { p ->
                                        AppGraph.mcpEngine.reverseRequest("sampling/createMessage", p)
                                    }
                                }
                            } catch (e: Exception) {
                                InstantSummaryResult("sampling_failed", null, e.message ?: "sampling 反向请求失败")
                            }
                            rewriting = false
                            when {
                                r.status == "ok" && !r.summaryMd.isNullOrBlank() ->
                                    rewritePreview = r.summaryMd!!.trim()
                                else -> ToastManager.show(r.hint ?: "改写失败", ToastKind.ERROR)
                            }
                        }
                    }
                },
                enabled = !rewriting,
            ) { Text(if (rewriting) "改写中…" else "改写正文") }
            IconButton(onClick = { showSheet = true }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Outlined.Edit, contentDescription = "编辑灵感", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }) {
        if (text.isEmpty()) {
            Text(
                "写点灵感…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radii.md.dp))
                    .clickable { showSheet = true }
                    .padding(vertical = Insets.sm.dp),
            )
        } else {
            SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    rewritePreview?.let { preview ->
        ModalBottomSheet(onDismissRequest = { rewritePreview = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Insets.lg.dp)
                    .padding(bottom = Insets.xl.dp),
            ) {
                Text("按灵感改写正文（预览）", style = MaterialTheme.typography.titleSmall)
                RichTextView(markdown = preview, shrinkWrap = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { rewritePreview = null }) { Text("忽略") }
                    Button(onClick = {
                        scope.launch {
                            // NonCancellable：灵感卡在 LazyColumn 中可随滚动离组取消 scope——用户已显式确认采用，写库必须完成
                            withContext(kotlinx.coroutines.NonCancellable) {
                                // 采用：update_item 回写正文（与 MCP update_item 同 patch 通道，乐观锁由动作层兜）
                                val r = commands.run(UpdateItemCommand(id = item.id!!, humanMd = preview))
                                if (r != null) ToastManager.show("已按灵感改写正文")
                                rewritePreview = null
                            }
                        }
                    }) { Text("采用") }
                }
            }
        }
    }
    genPreview?.let { preview ->
        ModalBottomSheet(onDismissRequest = { genPreview = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Insets.lg.dp)
                    .padding(bottom = Insets.xl.dp),
            ) {
                Text("AI 生成灵感（预览）", style = MaterialTheme.typography.titleSmall)
                Text(preview, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { genPreview = null }) { Text("忽略") }
                    Button(onClick = {
                        scope.launch {
                            // 采用：inspirationMd 回写（已有灵感时确认后覆盖；写库 NonCancellable——确认过的写不随卡片离组丢失）
                            withContext(kotlinx.coroutines.NonCancellable) {
                                val r = commands.run(UpdateItemCommand(id = item.id!!, inspirationMd = preview))
                                if (r != null) ToastManager.show("已生成灵感")
                                genPreview = null
                            }
                        }
                    }) { Text("采用") }
                }
            }
        }
    }
    if (showSheet) {
        InspirationSheet(initial = item.inspirationMd.orEmpty(), onClose = { value ->
            showSheet = false
            if (value != null && value != item.inspirationMd.orEmpty()) {
                // 未改动不落库（不空耗乐观锁版本）
                scope.launch { commands.run(UpdateItemCommand(id = item.id!!, inspirationMd = value)) }
            }
        })
    }
}

/** 灵感输入面（isScrollControlled 键盘跟随 + **保存显式按钮**；取消/点外部不落）。 */
@Composable
private fun InspirationSheet(initial: String, onClose: (String?) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    ModalBottomSheet(onDismissRequest = { onClose(null) }) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(start = Insets.lg.dp, end = Insets.lg.dp, bottom = Insets.xl.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().height(160.dp),
                placeholder = { Text("写点灵感…") },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onClose(null) }) { Text("取消") }
                Button(onClick = { onClose(text) }) { Text("保存") }
            }
        }
    }
}
