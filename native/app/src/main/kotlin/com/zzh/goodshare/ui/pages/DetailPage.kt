package com.zzh.goodshare.ui.pages

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.AiSessionCommand
import com.zzh.goodshare.core.ai.AiSessionController
import com.zzh.goodshare.core.ai.computeAiDiff
import com.zzh.goodshare.core.ai.isAiTakeover
import com.zzh.goodshare.ui.components.ToastAction
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.SupervisorJob
import com.zzh.goodshare.core.action.AiSessionPhase
import com.zzh.goodshare.core.action.CommandResult
import com.zzh.goodshare.core.action.DeleteItemCommand
import com.zzh.goodshare.core.action.ItemCommand
import com.zzh.goodshare.core.action.UnlockEditCommand
import com.zzh.goodshare.core.action.UpdateItemCommand
import com.zzh.goodshare.core.markdown.RichBlock
import com.zzh.goodshare.core.markdown.RichTextNative
import com.zzh.goodshare.core.markdown.inlineToPlain
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.TodoMark
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.wiring.VaultSecureGate
import com.zzh.goodshare.core.composer.noteMdToDraftRows
import com.zzh.goodshare.core.composer.serializeNoteMd
import com.zzh.goodshare.ui.blocks.BlockCapabilityPage
import com.zzh.goodshare.ui.blocks.BlockExecutor
import com.zzh.goodshare.ui.blocks.BlockWorkflowPage
import com.zzh.goodshare.ui.blocks.LocalBlockExecutor
import com.zzh.goodshare.ui.components.richtext.LocalMediaBlockActions
import com.zzh.goodshare.ui.components.richtext.LocalMediaImageFullScreen
import com.zzh.goodshare.ui.components.richtext.LocalMediaItemId
import com.zzh.goodshare.ui.components.richtext.LocalMediaVideoOpener
import com.zzh.goodshare.ui.blocks.OpenBlockRequest
import com.zzh.goodshare.ui.blocks.playbackSrc
import com.zzh.goodshare.ui.composer.NoteComposerEditor
import com.zzh.goodshare.ui.composer.NoteComposerEditorState
import com.zzh.goodshare.ui.composer.requestFocusFirst
import com.zzh.goodshare.ui.composer.toNoteSegments
import com.zzh.goodshare.ui.components.ConfirmDialogs
import com.zzh.goodshare.ui.components.ErrorRetryView
import com.zzh.goodshare.ui.components.PoeticText
import com.zzh.goodshare.ui.components.SloganKeys
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.components.richtext.RichTextView
import com.zzh.goodshare.ui.components.richtext.richBlockItems
import com.zzh.goodshare.ui.components.sloganFor
import androidx.compose.runtime.CompositionLocalProvider
import com.zzh.goodshare.ui.media.AudioPlaybackController
import com.zzh.goodshare.ui.media.LocalAudioPlayback
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import android.util.Log
import com.zzh.goodshare.wiring.AppLifecycleHub
import com.zzh.goodshare.wiring.MediaPaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 页面命令统一出口（_run 对位）：execute + 成功触感（mediumImpact 对位）+ 命令层
 *  回传 note toast 优先 + 失败 error toast；reload 由 RepoReloadEffect 仓库广播驱动。 */
internal interface DetailCommands {
    suspend fun run(cmd: ItemCommand, vaultContext: Boolean = false, toastNote: Boolean = true): CommandResult?
}

/** 详情页（T4.9 骨架与公共区；SSOT：behavior/e4-detail.md 逐节照录）。
 *
 *  路由形态：pushed 路由页无返回箭头（系统返回天然 pop，Routes.DETAIL 口径①）。
 *  类型专属文档流（模板族七类型/播放器/OG 卡）= T4.10；编辑器内核 = T4.11
 *  （本节点 = 门面状态机 + 占位编辑面）；块能力页/行内媒体块 = T4.12。
 *  无像素基线组 → 结构断言 + 真机走查（评估 §9 分区域判据）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailPage(itemId: String, onNavigate: (String) -> Unit, onExit: () -> Unit) {
    var item by remember { mutableStateOf<InboxItem?>(null) }
    var tasks by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }

    fun reload() {
        // includeVault=true：保险箱条目详情合法路径（与下方 readItem 同口径）——
        // 缺省过滤会把 is_vault 条目滤成 null →「加载失败」（2026-11-24 实证修复）
        item = AppGraph.repo.byId(itemId, includeVault = true)
        tasks = try {
            AppGraph.repo.recentTasksOf(itemId, 20)
        } catch (e: Exception) {
            // DEGRADE: 任务快照读取失败按无任务渲染（顶栏微进度/状态行失效）——留痕防静默
            Log.w("DetailPage", "[DEGRADE] tasks_load_failed item=$itemId", e)
            emptyList()
        }
    }
    RepoReloadEffect(::reload)

    val current = item
    if (current == null) {
        // 条目不存在/已删：错误态可感知可重试（R1，禁红屏）
        ErrorRetryView(onRetry = ::reload, modifier = Modifier.fillMaxSize())
        return
    }
    DetailContent(current, tasks, onNavigate, onExit)
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    item: InboxItem,
    tasks: List<Map<String, Any?>>,
    onNavigate: (String) -> Unit,
    onExit: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    val topBarBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    // 保险箱安全域详情层数（VaultSecureGate §4）：isVault 条目详情进出计数——
    // 详情页 dispose 不会提前解除视面维度状态（叠加计数口径，禁绑 tab 索引）。
    DisposableEffect(item.isVault) {
        if (item.isVault) com.zzh.goodshare.wiring.VaultSecureGate.enterVaultDetail()
        onDispose {
            if (item.isVault) com.zzh.goodshare.wiring.VaultSecureGate.exitVaultDetail()
        }
    }

    // ── 状态面 ──
    var cueSeekMs by remember { mutableLongStateOf(0L) }
    // 块能力执行作用域（T4.12）：Executor（块通道四回调/条目级链）——渲染深处的
    // 块经 CompositionLocal 取用（BlockCapabilityExecutor 对位）
    val blockExecutor = remember(item.id) {
        BlockExecutor(vaultContext = { item.isVault }).apply { currentItem = item }
    }
    var workflowBlock by remember { mutableStateOf<OpenBlockRequest?>(null) }
    var videoFull by remember { mutableStateOf<Triple<String, String?, String?>?>(null) }
    var imageFullSrc by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }                  // 编辑态门面（内核 T4.11）
    var editorText by remember(item.id) { mutableStateOf(item.bodyText) }
    var editingTitle by remember { mutableStateOf(false) }             // 标题原地内联编辑
    var titleField by remember { mutableStateOf(TextFieldValue("")) }
    var showOverflow by remember { mutableStateOf(false) }
    // 方案 A（2026-11-24）：分享范围勾选面删除——分享直连采集→系统分享；
    // 附录改内容感知胶囊（有条目产物才出现），灵感区开关迁移至 ⋯ 溢出菜单
    var shareScope by remember { mutableStateOf<DetailShareScope?>(null) }
    var shareAppendix by remember { mutableStateOf(false) }
    var shareInspiration by remember { mutableStateOf(false) }
    var hasAppendix by remember { mutableStateOf(false) }
    LaunchedEffect(item.id) { hasAppendix = item.id?.let { topLevelAppendixText(it).isNotBlank() } == true }
    var capturing by remember { mutableStateOf(false) }
    var contentSize by remember { mutableStateOf(IntSize.Zero) }
    var scrollShowBar by remember { mutableStateOf(true) }
    var imageFullScreen by remember { mutableStateOf<InboxItem?>(null) }
    // 标注编辑宿主回调接线（T4.14；annotate 宿主回调=T4.12 挂账兑现）：
    // Dialog 本地态形态（e4-annotation §1 默认建议——BlockTextPage/videoFull 先例，
    // Flutter 实然进程杀不恢复编辑页导航态，本地态精确同构）
    val annotateTarget = remember(item.id) { mutableStateOf<AnnotateTarget?>(null) }
    val annotateCallbacks = remember(item.id) {
        object : com.zzh.goodshare.ui.blocks.BlockExecutor.UiCallbacks {
            override suspend fun invokeAnnotate(target: InboxItem, blockKey: String?) {
                // 块图片路径：顶级 'item' 回退 rawFilePath；行内 local:// 解析（Flutter
                // resolveBlockMediaPath 对位，开页前解析）
                val path = if (blockKey != null && blockKey != com.zzh.goodshare.wiring.AnnotationStore.TOP_LEVEL_KEY) {
                    com.zzh.goodshare.wiring.MediaPaths.resolveLocalMediaSrc(blockKey)
                } else null
                annotateTarget.value = AnnotateTarget(target, blockKey, path)
            }

            override suspend fun invokeClipEditor(target: InboxItem, blockKey: String?) {
                // 切片编辑器原生面未落装（T4.12 后挂账，非 T4.14 域）——静默等价于
                // 现 uiCallbacks=null 死分支（无反馈），不假成功
            }

            override fun invokeSnack(msg: String) {
                com.zzh.goodshare.ui.components.ToastManager.show(msg)
            }
        }
    }
    blockExecutor.uiCallbacks = annotateCallbacks
    val imeVisible = WindowInsets.isImeVisible
    val captureLayer = rememberCaptureLayer()

    val commands = remember(item.id) {
        object : DetailCommands {
            override suspend fun run(cmd: ItemCommand, vaultContext: Boolean, toastNote: Boolean): CommandResult? {
                // 保险箱条目操作需 vaultContext（UI 已见 vault 条目即保险箱页口径——进出拒/放仍在动作层）
                val vctx = vaultContext || item.isVault
                val r = try {
                    withContext(Dispatchers.IO) { AppGraph.handler.execute(cmd, vaultContext = vctx) }
                } catch (e: ActionException) {
                    ToastManager.show(e.message ?: "操作失败", ToastKind.ERROR)
                    return null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // 组合离组等正常取消不是业务失败：向上传播中止，不得伪造「操作失败」toast
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("vault-detail-bug", "command failed", e)
                    ToastManager.show("操作失败：${e.message}", ToastKind.ERROR)
                    return null
                }
                if (toastNote) r.note?.let { ToastManager.show(it) }
                haptic.performHapticFeedback(HapticFeedbackType.LongPress) // mediumImpact 对位
                return r
            }
        }
    }

    // ── 底栏方向感知（读态）：读更深（firstVisible 增）藏 / 回看（减）现 / 静止保持 ──
    LaunchedEffect(listState, editing) {
        if (editing) return@LaunchedEffect
        var prev = listState.firstVisibleItemIndex
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { idx ->
                if (idx > prev) scrollShowBar = false else if (idx < prev) scrollShowBar = true
                prev = idx
            }
    }
    LaunchedEffect(editing) { if (editing) scrollShowBar = true }

    // ── AI 写回会话态状态机（T4.16；:core AiSessionController 纯件，SSOT=behavior/e4-ai-diff.md）──
    // settle 1.5s / 接管判定（trim 比较，未接管保留）/ §8.7 显式操作竞态全在控制器；
    // 相位/基线非 Compose state，经 onChanged 强制重组（ListenableBuilder 对位）。
    var aiSessionTick by remember { mutableIntStateOf(0) }
    var programmaticEditTick by remember { mutableIntStateOf(0) } // 程序化整篇替换重建 composer（replaceAll+清撤销栈对位 §8.4）
    var aiDiffSheet by remember { mutableStateOf<Pair<String, String>?>(null) } // 基线↔当前（只读）
    var aiRevisionSheet by remember { mutableStateOf<String?>(null) }           // ai_revisions 最新条（MVP 复制/插入）
    val aiSettleScope = remember(item.id) { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    val aiSession = remember(item.id) {
        AiSessionController(
            itemId = item.id ?: "",
            readItem = { AppGraph.repo.byId(item.id!!, includeDeleted = true, includeVault = true) },
            readLatestAi = { AppGraph.repo.latestAiRevision(item.id!!) },
            apply = { cmd ->
                withContext(Dispatchers.IO) { AppGraph.handler.execute(cmd, vaultContext = item.isVault) }
            },
            readText = { editorText },
            settleScope = aiSettleScope,
        ).also { c ->
            c.onChanged = { aiSessionTick++ }
            c.onTakeover = {
                // 接管 Toast（§7：3s 非阻断、绝不弹确认框）——恢复能力交给历史面板
                ToastManager.show(
                    "已切换手动编辑",
                    action = ToastAction("查看 AI 历史") {
                        scope.launch {
                            aiRevisionSheet = withContext(Dispatchers.IO) {
                                AppGraph.repo.latestAiRevision(item.id!!)
                            }
                        }
                    },
                )
            }
            c.sync(item)
        }
    }
    // 会话态与最新快照同源（AI 可能在页面打开期间又写回了一次；_reload sync 对位）
    LaunchedEffect(item) { aiSession.sync(item) }
    DisposableEffect(item.id) { onDispose { aiSession.dispose(); aiSettleScope.cancel() } }
    val latestItem by rememberUpdatedState(item)
    // flush 失败兜底草稿 id（条目专属）：接管闭环写库失败时未落盘文本的唯一幸存者通道。
    fun aiFlushDraftId(): String = "ai_flush_${item.id}"
    /** flush 失败兜底判定（只读）：会话开启且当前文本相对接管快照有改 → 返回待救文本，
     *  否则 null（未接管/会话已关 = 无手改可丢，不必兜底）。与 AiSessionController.evaluate
     *  同口径：PENDING 基线=ai_revisions 最新条、RESTORED 基线=humanMdBaseline。 */
    fun aiSessionTextFor(it: InboxItem): String? {
        if (!aiSession.isOpen) return null
        val current = editorText
        val start = if (aiSession.phase == AiSessionPhase.restored) {
            it.humanMdBaseline ?: ""
        } else {
            runCatching { AppGraph.repo.latestAiRevision(it.id!!) }.getOrNull() ?: (it.humanMd ?: "")
        }
        return if (isAiTakeover(current, start)) current else null
    }
    fun flushAiSession() {
        // 退场强制落定（§8.3）：evaluate 以实时库态+实时文本判定——未接管（删回原样）
        // 会话保留、idle 相位空转；T4.9 简化版（pending 无条件闭环）由此退役。
        CoroutineScope(Dispatchers.IO).launch {
            try {
                aiSession.flush()
            } catch (e: Exception) {
                Log.w("DetailPage", "[DEGRADE] ai_session_flush_failed item=${latestItem.id}", e)
                // flush 失败 ≠ 可丢：手改文本可能从未落库（DB 停旧 AI 版本，重读兜不住）。
                // ① 重试接管闭环（与 AiSessionController.close 同语义：idle + 当前文本落库）
                val text = latestItem?.let { aiSessionTextFor(it) }
                var ok = false
                if (text != null && latestItem != null) {
                    try {
                        AppGraph.handler.execute(
                            AiSessionCommand(latestItem.id!!, phase = AiSessionPhase.idle, humanMd = text),
                            vaultContext = latestItem.isVault,
                        )
                        ok = true
                    } catch (e2: Exception) {
                        Log.w("DetailPage", "[DEGRADE] ai_session_flush_retry_failed item=${latestItem.id}", e2)
                    }
                }
                // ② 重试也失败（或无会话态可判）→ 条目专属草稿兜底，进编辑态时恢复提示
                if (!ok && text != null && latestItem != null) {
                    try {
                        AppGraph.drafts.save(aiFlushDraftId(), latestItem.id!!, text)
                    } catch (e3: Exception) {
                        Log.e("DetailPage", "[DEGRADE] ai_flush_draft_save_failed item=${latestItem.id}", e3)
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { AppLifecycleHub.onBackgrounded.collect { flushAiSession() } }
    DisposableEffect(Unit) { onDispose { flushAiSession() } }

    // ── AI 会话动作面（还原/恢复/查看对比/历史面板；落库后 item 经仓库广播 reload，sync 由 LaunchedEffect(item) 驱动）──
    fun currentBodyText(): String = if (editing) editorText else item.bodyText
    fun pushProgrammatic(md: String) {
        if (editing) {
            editorText = md
            programmaticEditTick++ // 重建 composer state = replaceAll + 清撤销栈（§8.4）；读态无编辑器只落库
        }
    }
    fun aiViewDiff() {
        val base = aiSession.baseline ?: ""
        if (base.isEmpty()) return
        aiDiffSheet = base to currentBodyText()
    }
    fun aiRestore() {
        scope.launch {
            val base = try {
                aiSession.restore()
            } catch (e: ActionException) {
                ToastManager.show(e.message ?: "操作失败", ToastKind.ERROR)
                return@launch
            }
            if (base == null) {
                ToastManager.show("没有可还原的 AI 改动")
                return@launch
            }
            pushProgrammatic(base)
        }
    }
    fun aiReapply() {
        scope.launch {
            val ai = try {
                aiSession.reapplyAi()
            } catch (e: ActionException) {
                ToastManager.show(e.message ?: "操作失败", ToastKind.ERROR)
                return@launch
            }
            if (ai == null) {
                ToastManager.show("AI 版本已不可恢复")
                return@launch
            }
            pushProgrammatic(ai)
        }
    }
    fun insertAiText(ai: String) {
        // 历史面板「插入」= 追加到正文末尾（MVP 口径）。接管后会话已关闭，插入是
        // 「取回内容」而非「还原」，不重建会话态。
        val cur = currentBodyText()
        val next = if (cur.trim().isEmpty()) ai else cur.trimEnd() + "\n\n" + ai
        pushProgrammatic(next)
        scope.launch { commands.run(UpdateItemCommand(id = item.id!!, humanMd = next), toastNote = false) }
    }
    // 面板渲染（ModalBottomSheet 在独立 dialog 窗口，组合位置无关）
    aiDiffSheet?.let { (before, after) ->
        AiDiffSheet(before = before, after = after, onDismiss = { aiDiffSheet = null })
    }
    aiRevisionSheet?.let { text ->
        AiRevisionSheet(
            text = text,
            editing = editing,
            onInsert = { insertAiText(text) },
            onDismiss = { aiRevisionSheet = null },
        )
    }

    // ── 动作面（命令经统一出口；reload 由仓库广播驱动）──
    suspend fun unlockIfLocked(): Boolean {
        val it = item
        if (!it.editLocked) return true
        if (!ConfirmDialogs.ask("解除编辑锁定？")) return false
        commands.run(UnlockEditCommand(it.id!!))
        return !item.editLocked // 仍锁定即止步不进编辑器
    }

    fun enterEdit() {
        scope.launch {
            if (!unlockIfLocked()) return@launch
            editorText = item.bodyText
            // flush 失败兜底草稿恢复（§8.3 数据一致性）：接管闭环曾写库失败，未落盘手改版
            // 存于条目专属草稿——恢复进编辑态并明示，防「重开只见旧 AI 版本」静默丢失。
            val rescue = try { AppGraph.drafts.load(aiFlushDraftId()) } catch (_: Exception) { null }
            if (rescue != null && rescue != item.bodyText) {
                AppGraph.drafts.delete(aiFlushDraftId())
                editorText = rescue
                ToastManager.show("已恢复未保存的编辑内容", ToastKind.INFO)
            }
            editing = true
        }
    }

    fun commitEdit() {
        val it = item
        scope.launch {
            if (editorText == it.bodyText) {
                // 无改动明说，不假装成功
                ToastManager.show("无改动")
                editing = false
                return@launch
            }
            val r = commands.run(UpdateItemCommand(id = it.id!!, humanMd = editorText), toastNote = false)
            if (r != null) {
                // 落库成功即清 flush 失败兜底草稿（内容已进正库，草稿使命完成）
                try { AppGraph.drafts.delete(aiFlushDraftId()) } catch (e: Exception) {
                    Log.w("DetailPage", "[DEGRADE] flush_fallback_draft_delete_failed（残留草稿待下次 flush 覆盖）: $e")
                }
                ToastManager.show("已保存")
                editing = false
            }
        }
    }

    fun startTitleEdit() {
        scope.launch {
            if (editingTitle || editing) return@launch
            if (!unlockIfLocked()) return@launch
            val plain = RichTextNative.titleToPlain(item.humanTitle ?: "")
            titleField = TextFieldValue(plain, selection = TextRange(0, plain.length)) // autofocus+全选
            editingTitle = true
        }
    }

    fun commitTitle() {
        val it = item
        if (!editingTitle) return
        editingTitle = false
        val t = titleField.text.trim()
        if (t == (it.humanTitle ?: "")) return // 无变化不落库
        if (t.isEmpty()) return // 清空视为取消（标题回退时间题注），禁落空库
        scope.launch { commands.run(UpdateItemCommand(id = it.id!!, title = t), toastNote = false) }
    }

    fun toggleTodo(text: String, done: Boolean) {
        val it = item
        scope.launch {
            val texts = withContext(Dispatchers.IO) { RichTextNative.scanTodoTexts(it.bodyText) }
            val uniq = LinkedHashSet(texts).toList() // 同文多行共享一条状态
            val target = TodoMark.hashOf(text)
            if (uniq.none { TodoMark.hashOf(it) == target }) return@launch // 目标行不在正文：不写（防孤儿/误勾他行）
            val now = System.currentTimeMillis()
            val marks = uniq.map { t ->
                val h = TodoMark.hashOf(t)
                val prev = it.todoState.firstOrNull { x -> x.hash == h }
                if (h == target) TodoMark(h, done, if (done) now else null)
                else prev ?: TodoMark(h, false, null)
            }
            // 全量重算快照（GC=只保留当前正文存在的待办行，孤儿自动丢弃）+ 乐观锁防 AI/编辑互踩
            commands.run(UpdateItemCommand(id = it.id!!, todoState = marks, expectedVersion = it.version), toastNote = false)
        }
    }

    fun doShare(selected: DetailShareScope) {
        val it = item
        scope.launch {
            ToastManager.show("正在准备分享内容…")
            val saved = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            shareScope = selected // build 按勾选收起不分享分区
            capturing = true
            try {
                delayForCapture()
                val dir = File(context.cacheDir, "share").apply { mkdirs() }
                val appendix = if (selected.appendix) topLevelAppendixText(it.id!!) else ""
                val product = if (it.itemType == "audio" || it.itemType == "video") {
                    // 音/视频直接 PDF（分流判据按条目类型而非行内媒体块——quirk 照录）
                    pdfOf(it, selected, appendix, dir) to "application/pdf"
                } else {
                    try {
                        val renderer = BodyScreenshotRenderer(listState, captureLayer, contentSize.height)
                        val bmp = renderer.render()
                        val f = File(dir, "share_${it.id}.png")
                        withContext(Dispatchers.IO) {
                            f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                        }
                        bmp.recycle()
                        f to "image/png"
                    } catch (e: TooTallException) {
                        pdfOf(it, selected, appendix, dir) to "application/pdf"
                    }
                }
                shareFile(context, product.first, product.second)
            } catch (e: Exception) {
                ToastManager.show("分享失败：${e.message}", ToastKind.ERROR)
            } finally {
                capturing = false
                shareScope = null
                listState.scrollToItem(saved.first, saved.second) // 还原滚动位置
            }
        }
    }

    fun share() {
        val it = item
        if (it.bodyText.trim().isEmpty()) {
            ToastManager.show("没有可分享的文本内容")
            return
        }
        doShare(DetailShareScope(appendix = hasAppendix && shareAppendix, inspiration = shareInspiration))
    }

    val blocks = remember(item.bodyText) { RichTextNative.parseRichBlocks(item.bodyText) }
    // ── 待办 lookup（字面 [x] 兜底：todoState 无记录时显示解析器 done——宿主 lookup 优先）──
    // 与 blocks 同源派生：此前此处对同一 bodyText 独立二次 parseRichBlocks——长文双份
    // 同步主线程解析撞帧预算（滚动/AI 写回路径卡顿源之一，2026-12-20 滑动优化）
    val todoLiteral = remember(blocks) {
        val m = mutableMapOf<String, Boolean>()
        fun walk(bs: List<RichBlock>) {
            for (b in bs) when (b) {
                is RichBlock.ListBlock -> for (li in b.items) {
                    val d = li.done
                    if (d != null) {
                        m[TodoMark.hashOf(li.lines.joinToString("\n") { inlineToPlain(it) })] = d
                    }
                }
                is RichBlock.QuoteBlock -> walk(b.children)
                else -> {}
            }
        }
        walk(blocks)
        m
    }

    val hasActiveTask = tasks.any {
        (it["status"] as? String) == "pending" || (it["status"] as? String) == "processing"
    }
    val barVisible = editing || (scrollShowBar && !imeVisible)

    // 编辑态返回拦截：侧滑/物理返回不得直接退页，降级为放弃确认
    // （无实际改动=直接退出，不弹「放弃未保存的改动？」——脏判断与 commitEdit 同口径）
    BackHandler(enabled = editing) {
        if (editorText == item.bodyText) {
            editing = false
        } else {
            scope.launch {
                if (ConfirmDialogs.ask("放弃未保存的改动？", danger = true)) editing = false
            }
        }
    }

    // 页面级音频播放服务（单实例红线）：controller 随页面持有，离开释放
    val audioController = remember(item.id) { AudioPlaybackController(context) }
    DisposableEffect(item.id) { onDispose { audioController.dispose() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 阅读宽度封顶（ui-design §2：~600dp 居中，手机不受影响平板生效）
        val bodyInset = maxOf(Insets.lg.dp, (maxWidth - 600.dp) / 2)
        val bodyPadding = PaddingValues(start = bodyInset, end = bodyInset, top = 12.dp, bottom = 0.dp)

        Scaffold(
            topBar = {
                // 编辑态整条隐藏：DetailTitleBar 已 Spacer 隐藏，空 TopAppBar 仍占位
                // （状态栏+64dp ≈ 288px），首行上方形成大片空白（2026-12-07 用户报障）。
                // 保存/返回动作在底部 DetailActionBar，不受影响。
                if (!editing) {
                    Box {
                        TopAppBar(
                            title = {
                                DetailTitleBar(item, editing, editingTitle, titleField, { titleField = it }, ::commitTitle, ::startTitleEdit)
                            },
                            scrollBehavior = topBarBehavior,
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                        )
                        // 顶栏微进度：active 任务 2dp 恒可见（M3 TopAppBar 不塌缩，钉顶语义等价）
                        if (hasActiveTask) {
                            LinearProgressIndicator(
                                Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = Color.Transparent,
                            )
                        }
                    }
                }
            },
            bottomBar = {
                Column(Modifier.navigationBarsPadding().imePadding()) {
                    AnimatedVisibility(
                        visible = barVisible && !capturing,
                        enter = expandVertically(tween(200, easing = EaseOut), expandFrom = Alignment.Bottom),
                        exit = shrinkVertically(tween(200, easing = EaseOut), shrinkTowards = Alignment.Bottom),
                    ) {
                        Column {
                            val aiTick = aiSessionTick // 相位/基线变化经 onChanged 驱动重组
                            if (aiSession.isOpen) {
                                AiSessionBar(
                                    phase = aiSession.phase,
                                    summary = remember(aiSession.baseline, currentBodyText(), aiTick) {
                                        computeAiDiff(
                                            before = aiSession.baseline ?: "",
                                            after = currentBodyText(),
                                        ).summary
                                    },
                                    onViewDiff = { aiViewDiff() },
                                    onRestore = { aiRestore() },
                                    onReapply = { aiReapply() },
                                )
                            }
                            // 内容感知附录胶囊（方案 A）：仅条目确有 OCR/转写产物时出现
                            if (hasAppendix) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier
                                            .padding(horizontal = Insets.lg.dp, vertical = Insets.xs.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            if (shareAppendix) "将附带识别与转写文本" else "附带识别与转写文本",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                            if (shareAppendix) Icons.Outlined.CheckCircle else Icons.Outlined.Circle,
                                            contentDescription = null,
                                            tint = if (shareAppendix) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .clickable { shareAppendix = !shareAppendix }
                                                .padding(Insets.xs.dp),
                                        )
                                    }
                                }
                            }
                            DetailActionBar(
                                item = item,
                                editing = editing,
                                capturing = capturing,
                                onEdit = { if (editing) commitEdit() else enterEdit() },
                                onShare = ::share,
                                onMore = { showOverflow = true },
                            )
                        }
                    }
                }
            },
        ) { inner ->
            Box(
                Modifier
                    .padding(inner)
                    .fillMaxSize()
                    .onSizeChanged { contentSize = it }
                    .captureDraw(capturing, captureLayer)
                    // 点外清焦（Compose ≠ Flutter 不自动失焦；标题失焦即存依赖此口）
                    .pointerInput(Unit) { detectTapGestures(onTap = { focusManager.clearFocus() }) },
            ) {
                // 块能力执行作用域（T4.12）：Executor（块通道四回调/条目级链）+
                // 三通道（长按入口/图片全屏/视频全屏播放口）——渲染深处的块经
                // CompositionLocal 取用（BlockCapabilityExecutor 对位）
                CompositionLocalProvider(
                    LocalAudioPlayback provides audioController,
                    LocalBlockExecutor provides blockExecutor,
                    LocalMediaItemId provides item.id,
                    LocalMediaBlockActions provides { kind, blockKey, anchor, preview ->
                        workflowBlock = OpenBlockRequest(kind, blockKey, anchor, preview)
                    },
                    LocalMediaImageFullScreen provides { src -> imageFullSrc = src },
                    LocalMediaVideoOpener provides { url, label, bk -> videoFull = Triple(url, label, bk) },
                ) {
                if (editing) {
                    // 编辑态门面：正文 slivers 换统一作曲编辑器（编辑器统一拍板——
                    // 与速记条同一实现；e4-detail §9：noteMdToDraftRows 一次转换进态）
                    val detailEditor = remember(item.id, programmaticEditTick) {
                        // tick=0 进态初始（editorText=item.bodyText）；tick>0=程序化整篇替换后的 editorText
                        NoteComposerEditorState(noteMdToDraftRows(editorText))
                    }
                    LaunchedEffect(detailEditor) {
                        detailEditor.requestFocusFirst() // 进态自动聚焦末段（§9）
                        detailEditor.onChanged = {
                            // 编辑器活文本镜像（AI 接管判定/flush/commit 共用；序列化出口后移）
                            editorText = serializeNoteMd(detailEditor.toNoteSegments())
                        }
                        detailEditor.onChanged?.invoke()
                    }
                    Column(
                        Modifier.fillMaxSize().padding(
                            // 编辑态顶部零内边距：正文首行贴状态栏（2026-12-07 用户报障「首行上空白大」）
                            PaddingValues(start = bodyInset, end = bodyInset, top = 0.dp, bottom = 0.dp),
                        ),
                    ) {
                        NoteComposerEditor(
                            state = detailEditor,
                            modifier = Modifier.weight(1f),
                            // 媒体替换钩子（长按换文件/重录）：非空即启用编辑器内替换流
                            // （e4-typing §144：详情注入、速记不传）
                            onMediaReplace = {},
                            hintText = "记点什么…",
                            contentTopPadding = 0.dp, // 首行贴状态栏（用户拍板零间隙）
                        )
                    }
                } else {
                    // 原生选区（方案 A 2026-12-15 拍板）：长按进选区 + 拖拽手柄 + 系统工具条
                    // 复制。保险箱语境禁用——选区复制走系统工具条，绕不开统一剪贴板出口的
                    // 敏感标记（VaultSecureGate.copyText 口径）。
                    val readBody: @Composable () -> Unit = {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().nestedScroll(topBarBehavior.nestedScrollConnection),
                        contentPadding = bodyPadding,
                    ) {
                        // 正文 = 类型专属区（ItemViewRegistry.resolve 分派；behavior/e4-detail-types.md）
                        detailTypedBody(
                            TypedArgs(
                                item = item,
                                blocks = blocks,
                                onOpenImageFullScreen = { img -> imageFullScreen = img },
                                onTodoToggle = ::toggleTodo,
                                todoDone = { t ->
                                    item.todoState.firstOrNull { it.hash == TodoMark.hashOf(t) }?.done
                                        ?: (todoLiteral[TodoMark.hashOf(t)] ?: false)
                                },
                            ),
                        )
                        // 页面级 item 稳定 key：条件项（附件行/译文附录）出现消失时，
                        // 后续项不再按位置重绑全量重组（2026-12-20 滑动卡顿优化）
                        attachmentLine(item)?.let { line ->
                            item(key = "attachment") { AttachmentLine(line) }
                        }
                        // 灵感区（AI 产出区+灵感输入）；分享采集期按勾选收起灵感卡
                        item(key = "inspiration") { InspirationSection(item, tasks, commands, hideInspiration = shareScope?.inspiration == false) }
                        if (item.hasTranslation) {
                            item(key = "translation") { TranslationAppendix(item) } // 译文附录（无框，P0-1 不进骑框签卡）
                        }
                        item(key = "taskStatus") { TaskStatusLine(tasks) }
                        item(key = "source") { SourceLine(item) }
                        item(key = "footer") {
                            Column(
                                Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                PoeticText(sloganFor(SloganKeys.DETAIL_FOOTER), large = false, align = TextAlign.Center)
                            }
                        }
                    }
                    }
                    if (VaultSecureGate.isSecured) {
                        readBody()
                    } else {
                        SelectionContainer { readBody() }
                    }
                }
                }
            }
        }
    }

    // ── 弹出面 ──
    if (showOverflow) {
        DetailOverflowSheet(
            item = item,
            commands = commands,
            onClose = { showOverflow = false },
            onDeleteDone = onExit,
            onNavigate = onNavigate,
            shareInspiration = shareInspiration,
            onShareInspiration = { shareInspiration = it },
        )
    }

    // ── 块能力弹出宿主（T4.12）──
    workflowBlock?.let { req ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { workflowBlock = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                if (req.blockKey.startsWith("local://")) {
                    BlockWorkflowPage(
                        kind = req.kind,
                        blockKey = req.blockKey,
                        executor = blockExecutor,
                        anchorLabel = req.anchorLabel,
                        preview = req.preview,
                        itemId = item.id,
                        onCueSeek = { bk, i ->
                            // §3.5 跳帧联动：cue 点句 → 全屏播放器定位该句起点
                            scope.launch {
                                val cues = blockExecutor.loadBlockSubtitles(bk)
                                val startMs = cues?.getOrNull(i)?.let { (it.start * 1000).toLong() } ?: 0L
                                videoFull = Triple(playbackSrc(bk, item), "视频", bk)
                                // startAt 经 videoFull 第三位不承载——cue seek 直开带起点
                                cueSeekMs = startMs
                            }
                        },
                        onEditArtifact = { bk, k, cur ->
                            val edited = withContext(Dispatchers.Main) { null } // 编辑页=BlockTextDialog（工作流轨内承载）
                            false
                        },
                        onSaveCues = { bk, cues -> blockExecutor.saveBlockCues(bk, cues) },
                    )
                } else {
                    val chain = com.zzh.goodshare.core.ai.CapabilityChain(com.zzh.goodshare.core.ai.capabilitiesFor(req.kind)).apply { init() }
                    BlockCapabilityPage(
                        kind = req.kind,
                        chain = chain,
                        executor = blockExecutor,
                        anchorLabel = req.anchorLabel,
                        preview = req.preview,
                        onExit = { workflowBlock = null },
                    )
                }
            }
        }
    }
    videoFull?.let { (url, label, _) ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { videoFull = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            com.zzh.goodshare.ui.blocks.VideoFullScreenDialog(
                url = url,
                label = label,
                startAtMs = if (url == (videoFull?.first ?: "")) cueSeekMs else 0,
                cues = null,
                onDismiss = { videoFull = null },
            )
        }
    }
    imageFullSrc?.let { src ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { imageFullSrc = null }) {
            com.zzh.goodshare.ui.pages.ImageFullScreenDialog(java.io.File(src), onDismiss = { imageFullSrc = null })
        }
    }
    imageFullScreen?.let { img ->
        val f = remember(img.rawFilePath) {
            MediaPaths.resolve(img.rawFilePath!!)?.takeIf { it.exists() } ?: File(img.rawFilePath!!)
        }
        ImageFullScreenDialog(
            file = f,
            itemId = img.id,
            blockKey = com.zzh.goodshare.wiring.AnnotationStore.TOP_LEVEL_KEY, // 常态标注叠加（实然=仅此入口带 itemId）
            onDismiss = { imageFullScreen = null },
        )
    }
    // 标注编辑页（T4.14）：全屏 Dialog 形态 + 关闭后计数重读（_reload 对位）
    annotateTarget.value?.let { t ->
        com.zzh.goodshare.ui.annotation.AnnotationEditorDialog(
            item = t.item,
            blockKey = t.blockKey,
            imagePath = t.imagePath,
            onDismiss = {
                annotateTarget.value = null
                blockExecutor.annotationCountRev++
            },
        )
    }
}

/** 标注编辑开页参数（blockKey 决定落盘文件；imagePath=块图片绝对路径）。 */
private data class AnnotateTarget(
    val item: InboxItem,
    val blockKey: String?,
    val imagePath: String?,
)

// ── 内部小件 ────────────────────────────────────────────────────────────────

private suspend fun delayForCapture() {
    delay(250) // 底栏退场动画（200ms）走出画面再采集
    withFrameNanos { }
    withFrameNanos { }
}

private suspend fun pdfOf(item: InboxItem, scope: DetailShareScope, appendix: String, dir: File): File =
    withContext(Dispatchers.IO) {
        ItemPdfExporter.export(item, scope, appendix, File(dir, "share_${item.id}.pdf"))
    }

/** 顶栏标题（AppBar 内非内容区）：humanTitle 剥行内标记（速记一级标题派生存量 `# ` 前缀
 *  同剥——顶栏不承载下划线）；空 → 绝对短格式时间题注（**严禁相对时间**——标题位会过期）；
 *  编辑态隐藏（正文首行已进编辑器，顶栏再显一份即重复）。 */
@Composable
private fun DetailTitleBar(
    item: InboxItem,
    editing: Boolean,
    editingTitle: Boolean,
    titleField: TextFieldValue,
    onTitleChange: (TextFieldValue) -> Unit,
    commitTitle: () -> Unit,
    startTitleEdit: () -> Unit,
) {
    if (editing) {
        Spacer(Modifier.size(0.dp)) // 编辑态隐藏
        return
    }
    if (editingTitle) {
        val focusRequester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        // 失焦提交守卫：onFocusChanged 首挂载即发 isFocused=false（真机实录 2026-11-22——
        // 无守卫 = 编辑框出现即被「失焦提交」回滚），须先聚焦过才允许失焦即存
        var focusedOnce by remember { mutableStateOf(false) }
        LaunchedEffect(editingTitle) {
            focusRequester.requestFocus() // autofocus+全选（选区由 titleField 初值带入）
            keyboard?.show()
        }
        BasicTextField(
            value = titleField,
            onValueChange = onTitleChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commitTitle() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { st ->
                    if (st.isFocused) focusedOnce = true
                    else if (focusedOnce && editingTitle) commitTitle() // 失焦即存
                },
        )
        return
    }
    val plain = remember(item.humanTitle, item.createdAt) {
        item.humanTitle?.takeIf { it.isNotBlank() }?.let { RichTextNative.titleToPlain(it) } ?: absShortTime(item.createdAt)
    }
    Text(
        plain,
        style = MaterialTheme.typography.titleLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(item.id) {
                Log.w("DetailPage", "[probe] pointerInput await start")
                detectTapGestures(onLongPress = { startTitleEdit() })
            }
            .semantics { contentDescription = "标题，长按可修改标题" }, // Semantics(button) 对位
    )
}

/** 绝对短格式：同年 M月d日 HH:mm；跨年带年份。 */
internal fun absShortTime(ms: Long): String {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = ms
    val now = java.util.Calendar.getInstance()
    val sameYear = cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)
    val pattern = if (sameYear) "M月d日 HH:mm" else "yyyy年M月d日 HH:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ms))
}

/** 附件状态行（R1：引用中/失效必须明示，不给破图图标了事；可达 owned 态不渲染）。 */
internal data class AttachLine(val icon: ImageVector, val text: String)

internal fun attachmentLine(item: InboxItem): AttachLine? {
    val p = item.rawFilePath ?: return null
    if (p.isEmpty()) return null
    val reachable = try {
        MediaPaths.resolve(p)?.exists() == true
    } catch (e: Exception) {
        false
    }
    return when {
        item.attachState == InboxItem.ATTACH_LOST -> AttachLine(Icons.Outlined.BrokenImage, "附件文件已失效")
        item.attachState == InboxItem.ATTACH_REF ->
            if (reachable) AttachLine(Icons.Outlined.LinkOff, "附件为外部引用，由来源应用管理")
            else AttachLine(Icons.Outlined.LinkOff, "外部附件已失效")
        else -> if (reachable) null else AttachLine(Icons.Outlined.BrokenImage, "附件文件已失效")
    }
}

@Composable
private fun AttachmentLine(line: AttachLine) {
    Row(Modifier.fillMaxWidth().padding(top = Insets.md.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(line.icon, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
        Text(
            line.text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(start = Insets.sm.dp),
        )
    }
}

/** 译文附录（无框：轻分隔线 + labelMedium 微标题 + 正文同款渲染）。 */
@Composable
private fun TranslationAppendix(item: InboxItem) {
    Column(Modifier.fillMaxWidth().padding(top = Insets.lg.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
        Text(
            "译文",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Insets.md.dp, bottom = Insets.sm.dp),
        )
        RichTextView(markdown = item.translatedMd ?: "", shrinkWrap = true)
    }
}

/** AI 任务状态行：active → 处理中；failed → 失败原因（last_note 给人看 2026-09-28 决策）。 */
@Composable
private fun TaskStatusLine(tasks: List<Map<String, Any?>>) {
    val active = tasks.firstOrNull { (it["status"] as? String) == "pending" || (it["status"] as? String) == "processing" }
    val failed = tasks.firstOrNull { (it["status"] as? String) == "failed" }
    if (active != null) {
        Text(
            "AI 处理中…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(top = Insets.md.dp),
        )
    } else if (failed != null) {
        Text(
            "上次处理失败：${failed["last_note"] ?: "未知原因"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth().padding(top = Insets.md.dp),
        )
    }
}

/** 来源行（末尾「来自 XXX · 时间」小字）。 */
@Composable
private fun SourceLine(item: InboxItem) {
    Text(
        "来自 ${item.sourceApp ?: "未知来源"} · ${absShortTime(item.createdAt)}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = Insets.lg.dp),
    )
}

/** 底栏 3 格操作条（mymind 连接胶囊：icon22 + labelMedium 横排，三等分，无分隔线；
 *  固定操作条严禁自适应折行）。单元定义（label=实际行为拍板）：编辑/保存（锁定态换
 *  「解锁」标签）、分享、⋯（fg onSurfaceVariant，本条 3 格无 danger 项）。 */
@Composable
private fun DetailActionBar(
    item: InboxItem,
    editing: Boolean,
    capturing: Boolean,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = Insets.md.dp, vertical = Insets.sm.dp)) {
            Surface(
                shape = RoundedCornerShape(Radii.lg.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radii.lg.dp)),
            ) {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    BarTile(
                        modifier = Modifier.weight(1f),
                        icon = when {
                            editing -> Icons.Outlined.Save
                            item.editLocked -> Icons.Outlined.LockOpen
                            else -> Icons.Outlined.Edit
                        },
                        label = when {
                            editing -> "保存"
                            item.editLocked -> "解锁"
                            else -> "编辑"
                        },
                        onClick = onEdit,
                    )
                    BarTile(Modifier.weight(1f), Icons.Outlined.Share, "分享", onShare, enabled = !capturing)
                    BarTile(Modifier.weight(1f), Icons.Outlined.MoreHoriz, null, onMore)
                }
            }
        }
    }
}

@Composable
private fun BarTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String?,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val fg = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier
            .testTag(if (label == null) "detail-more" else "detail-action-$label")
            .fillMaxHeight()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = label ?: "更多", tint = fg, modifier = Modifier.size(22.dp))
            if (label != null) {
                Spacer(Modifier.size(8.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
            }
        }
    }
}

/** 编辑态占位编辑面（门面）：纯文本直编（bodyText 原文），段模型/格式转盘/贴键浮层
 *  = NoteComposerEditor 内核（T4.11 落装替换本面——装配锚）。 */
@Composable
private fun EditFacadeEditor(text: String, onTextChange: (String) -> Unit, modifier: Modifier = Modifier) {
    BasicTextField(
        value = text,
        onValueChange = onTextChange,
        modifier = modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
    )
}
