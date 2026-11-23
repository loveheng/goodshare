package com.zzh.goodshare.ui.blocks

import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.ExtractAudioCommand
import com.zzh.goodshare.core.action.ItemCommand
import com.zzh.goodshare.core.action.OcrCommand
import com.zzh.goodshare.core.action.SummarizeCommand
import com.zzh.goodshare.core.action.TranscribeCommand
import com.zzh.goodshare.core.action.TranslateCommand
import com.zzh.goodshare.core.ai.AiCapabilities
import com.zzh.goodshare.core.ai.detectSourceLanguage
import com.zzh.goodshare.core.ai.languageLabel
import com.zzh.goodshare.core.ai.usableCues
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.BlockArtifactStore
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.ui.media.SubtitleSave
import com.zzh.goodshare.core.model.DartJson
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.mcp.AppGraph
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 区块能力执行作用域实现（item_detail_page Executor 回调族逐字镜像）：
 *  组装真命令入队（与 UI 顶级按钮/MCP 同源 R2）→ 等任务落定 → 按产物判产出。
 *  详情页构造后经 [LocalBlockExecutor] 下传（渲染深处的块拿不到页面参数）。 */
class BlockExecutor(internal val vaultContext: () -> Boolean = { false }) {
    internal val repo: Repository get() = AppGraph.repo
    internal val handler get() = AppGraph.handler
    internal val artifacts: BlockArtifactStore get() = AppGraph.repo.blockArtifacts
    internal val caps: AiCapabilities get() = AppGraph.caps

    /** 当前条目快照（宿主注入；编辑/保存命令后由仓库广播驱动刷新）。 */
    var currentItem: InboxItem? = null

    /** 宿主 UI 回调（标注编辑页/切片编辑器/Toast——Compose 页面注入）。 */
    var uiCallbacks: UiCallbacks? = null

    /** 标注计数刷新钟（编辑页关闭后 bump → 三级页「N 处」重读；_reload 对位）。 */
    var annotationCountRev: Int by mutableStateOf(0)

    interface UiCallbacks {
        suspend fun invokeAnnotate(item: InboxItem, blockKey: String?)
        suspend fun invokeClipEditor(item: InboxItem, blockKey: String?)
        fun invokeSnack(msg: String)
    }

    // ---- 块通道（block-artifact-workflow.md §4 四回调）----

    suspend fun loadBlockArtifacts(blockKey: String): BlockArtifactsView = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext BlockArtifactsView()
        BlockArtifactsView.load(artifacts, item.id!!, blockKey)
    }

    /** 执行工作流步骤：入队前翻译预检（引擎不可用/同文不入队空耗——**原因一律进
     *  note 回传** 2026-10-08）→ 命令入队 → 等任务落定 → 产物未落库同样算未产出
     *  （completed ≠ 有产出：空转写/同文翻译兜底等，R1 同一份状态不留白）。 */
    suspend fun runWorkflowStep(step: com.zzh.goodshare.core.ai.WorkflowStep, blockKey: String, sourceKind: String?): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext false to "条目快照缺失"
        val id = item.id!!
        val head = "block_${step.id}"
        if (step.id == "translate") {
            if (!caps.translationEnabled) return@withContext false to "翻译已关闭：设置 → 翻译 可开启"
            caps.router?.reset()
            if (!caps.checkTranslationAvailable()) {
                val reason = caps.translationUnavailableReason()
                return@withContext false to "无法翻译：${reason ?: "无可用翻译引擎"}（设置 → 翻译 可下载语言包）"
            }
            val sourceText = sourceKind?.let { blockArtifactText(blockKey, it) }
            if (sourceText != null && detectSourceLanguage(sourceText) == caps.targetLang) {
                return@withContext false to "源文本已是${languageLabel(caps.targetLang)}，无须翻译（想要译文就到「设置 → 翻译」把目标语言换成别的语言）"
            }
        }
        val command: ItemCommand = when (step.id) {
            "ocr" -> OcrCommand(id, blockKey = blockKey)
            "transcribe" -> TranscribeCommand(id, blockKey = blockKey)
            "translate" -> TranslateCommand(id, blockKey = blockKey, sourceKind = sourceKind)
            "summarize" -> SummarizeCommand(id, blockKey = blockKey)
            "extract_audio" -> ExtractAudioCommand(id, blockKey = blockKey)
            else -> return@withContext false to "工作流步骤「${step.id}」未接入（spec 未覆盖）"
        }
        try {
            handler.execute(command, vaultContext = vaultContext())
        } catch (e: ActionException) {
            return@withContext false to e.message // 拒绝原因进步骤行
        }
        val (ok, note) = waitForBlockTask(id, head, blockKey)
        if (!ok) return@withContext false to (note ?: "任务未落定（等待超时或未找到对应任务），可到任务队列查看进度")
        if (step.produces.isNotEmpty()) {
            val kinds = artifacts.listForItem(id, blockKey = blockKey).map { it.kind }.toSet()
            if (step.produces.any { it !in kinds }) return@withContext false to note
        }
        true to note
    }

    suspend fun resetBlock(blockKey: String) = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext
        artifacts.deleteBlock(item.id!!, blockKey)
    }

    /** 块字幕装载（SubtitleScope 数据源）：查 subtitle 产物 → 读文件反解析。 */
    suspend fun loadBlockSubtitles(blockKey: String): List<com.zzh.goodshare.core.ai.AsrCue>? = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext null
        val sub = artifacts.listForItem(item.id!!, blockKey = blockKey)
            .firstOrNull { it.kind == BlockArtifactKind.SUBTITLE } ?: return@withContext null
        val f = sub.filePath?.let { java.io.File(it) } ?: return@withContext null
        if (!f.exists()) return@withContext null
        com.zzh.goodshare.core.ai.parseSrtVtt(f.readText()).ifEmpty { null }
    }

    /** §3.5 跳帧联动播放源解析：顶级 'item' 用条目 rawFilePath（无 local:// 前缀可剥
     *  ——此前被当路径传进播放器必然加载失败）；行内块剥前缀。 */
    fun playbackUrlFor(blockKey: String, item: InboxItem): String? {
        if (blockKey == BlockArtifactKind.TOP_LEVEL_KEY) {
            return item.rawFilePath?.takeIf { it.isNotEmpty() }
        }
        return if (blockKey.startsWith("local://")) blockKey.substring("local://".length) else blockKey
    }

    /** §4 文本产物修订：只改 text——filePath/metaJson 原样回传防文件失同步。 */
    suspend fun editBlockArtifact(blockKey: String, kind: String, edited: String): Boolean = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext false
        val old = artifacts.get(item.id!!, blockKey, kind) ?: return@withContext false
        artifacts.upsertAll(item.id!!, blockKey, listOf(BlockArtifactInput(kind, text = edited, filePath = old.filePath, metaJson = old.metaJson)))
        true
    }

    /** 拍板 18③ 逐 cue 行编辑保存（subtitle 双视图事实源）：重算 SRT/VTT 文件 +
     *  transcript text 行——一处编辑三处生效（页面双视图/播放器字幕轨/导出文件）。 */
    suspend fun saveBlockCues(blockKey: String, cues: List<com.zzh.goodshare.core.ai.AsrCue>): Boolean = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext false
        val id = item.id!!
        val oldSub = artifacts.get(id, blockKey, BlockArtifactKind.SUBTITLE) ?: return@withContext false
        val oldTr = artifacts.get(id, blockKey, BlockArtifactKind.TRANSCRIPT)
        try {
            SubtitleSave.saveBlock(id, blockKey, cues)
        } catch (e: Exception) {
            return@withContext false
        }
        // usableCues 口径与 AsrReconstructor 对齐（丢纯标点 cue，保 cueIndex 与跳帧联动不错位）
        val text = usableCues(cues).joinToString("\n") { it.text.trim() }
        val oldMeta = BlockArtifactMeta.decode(oldSub.metaJson)
        artifacts.upsertAll(
            id, blockKey,
            listOf(
                BlockArtifactInput(
                    BlockArtifactKind.SUBTITLE, text = text, filePath = oldSub.filePath,
                    metaJson = BlockArtifactMeta.encode(cues = cues.size, mode = oldMeta.mode, revised = true),
                ),
                BlockArtifactInput(
                    BlockArtifactKind.TRANSCRIPT, text = text,
                    metaJson = BlockArtifactMeta.encode(cues = cues.size),
                ),
            ),
        )
        true
    }

    suspend fun loadAnnotationCount(blockKey: String): Int = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext 0
        com.zzh.goodshare.wiring.AnnotationStore.load(item.id!!, blockKey).size
    }

    suspend fun loadBlockClips(blockKey: String): List<com.zzh.goodshare.core.model.ClipSegment> = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext emptyList()
        com.zzh.goodshare.core.model.parseClipsJson(item.clipsJson).filter { it.blockKey == blockKey }
    }
}
