package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ExtractAudioCommand
import com.zzh.goodshare.core.action.ItemCommand
import com.zzh.goodshare.core.action.OcrCommand
import com.zzh.goodshare.core.action.SummarizeCommand
import com.zzh.goodshare.core.action.TranslateCommand
import com.zzh.goodshare.core.action.TranscribeCommand
import com.zzh.goodshare.core.data.BlockArtifactKind

/** 区块类型（能力适用域的粒度）：正文富文本块 + 顶级媒体区。
 *  编译期封闭集合（detail-two-zone.md §5.2）——出现第五种块再升级注册表。 */
enum class BlockKind { text, image, audio, video }

/** 工作流模型（lib/ai/workflow.dart 逐字移植，2026-10-05 v21，SSOT：block-artifact-workflow.md §3）。
 *  把「有什么能力、什么顺序」从页面游离的 if 升格为按块类型的声明式 spec。
 *
 *  与既有抽象的关系（§3.1 实现参考边界）：
 *  - 能力对象不废：[WorkflowStep.command] 出口构造的仍是既有 ItemCommand——与 MCP 工具同源（R2 红线）；
 *  - 执行不经 spec：spec 只声明「点按钮产生什么命令」，入队 → 队列 FIFO → 重建器 → block_artifacts
 *    落库走既有管线（禁止页内直跑）；
 *  - 状态判定唯一事实源是 block_artifacts：done/ready/locked 由已有产物集合推导（[availabilityOf]）。
 *
 *  缓办注记：Dart WorkflowStep 无 UI 字段（label 纯文案已移植）；页面级 Icons 装饰归 E4。 */
class WorkflowStep(
    /** 步骤标识（'ocr' / 'transcribe' / 'translate' / 'summarize' / 'extract_audio'）。 */
    val id: String,
    /** 轨上展示文案。 */
    val label: String,
    /** 依赖的源产物 kind 集合——**任一存在即满足**；空 = 以块本体为源。 */
    val consumes: Set<String>,
    /** 产出的产物 kind 集合（转写 = transcript + subtitle 双产物）；空 = 无块产物（textSpec）。 */
    val produces: Set<String>,
    /** 随生但不计入 done 判定的产物（拍板 16 补齐方案Ⅰ；现役 spec 全空——video 转写已摘 audio_file）。 */
    val extraKinds: Set<String> = emptySet(),
    /** 命令化出口（R2）：组装既有 ItemCommand 入队。[sourceKind] 仅翻译类步骤需要。 */
    val command: (itemId: String, blockKey: String, sourceKind: String?) -> ItemCommand,
)

/** 按块类型的工作流定义（编译期封闭）。 */
class WorkflowSpec(val kind: BlockKind, val steps: List<WorkflowStep>)

/** 步骤可用性（由已有产物集合推导，§3.3 正式语义）。 */
enum class WorkflowStepAvailability {
    /** 消费源不满足（灰显，标明缺什么）。 */
    locked,

    /** 消费源满足，可执行（含已完成步骤的重跑——重算即覆盖是既有拍板）。 */
    ready,

    /** 全部产物已存在（仍可重跑覆盖）。 */
    done,
}

/** 步骤可用性判定：done = produces 全部存在；ready = consumes 任一存在；locked = 消费源缺失。
 *  produces 为空的条目级步骤（textSpec）恒 ready。 */
fun availabilityOf(step: WorkflowStep, existingKinds: Set<String>): WorkflowStepAvailability {
    if (step.produces.isNotEmpty() && step.produces.all { it in existingKinds }) {
        return WorkflowStepAvailability.done
    }
    if (step.consumes.isEmpty() || step.consumes.any { it in existingKinds }) {
        return WorkflowStepAvailability.ready
    }
    return WorkflowStepAvailability.locked
}

/** 翻译类步骤的可选源（消费源 ∩ 已有产物）——三级页 segmented control 的选项集。 */
fun availableSources(step: WorkflowStep, existingKinds: Set<String>): List<String> =
    step.consumes.filter { it in existingKinds }

// ───────────────────────────── 命令出口（R2：与 MCP 工具同源） ─────────────────────────────

private fun ocrCommand(itemId: String, blockKey: String, @Suppress("UNUSED_PARAMETER") sourceKind: String?): ItemCommand =
    OcrCommand(itemId, blockKey = blockKey)

private fun transcribeCommand(itemId: String, blockKey: String, @Suppress("UNUSED_PARAMETER") sourceKind: String?): ItemCommand =
    TranscribeCommand(itemId, blockKey = blockKey)

/** 块产物翻译：sourceKind 必带（动作层校验源产物存在非空）。 */
private fun translateCommand(itemId: String, blockKey: String, sourceKind: String?): ItemCommand =
    TranslateCommand(itemId, blockKey = blockKey, sourceKind = sourceKind)

private fun summarizeCommand(itemId: String, blockKey: String, @Suppress("UNUSED_PARAMETER") sourceKind: String?): ItemCommand =
    SummarizeCommand(itemId, blockKey = blockKey)

/** 块提取音频（视频块）：源为块视频文件，产 audio_file 产物。 */
private fun extractAudioCommand(itemId: String, blockKey: String, @Suppress("UNUSED_PARAMETER") sourceKind: String?): ItemCommand =
    ExtractAudioCommand(itemId, blockKey = blockKey)

/** 条目级命令（textSpec：划词文本是选区不是持久块，走现行条目级回注，无块产物）。 */
private fun entryTranslate(itemId: String, @Suppress("UNUSED_PARAMETER") blockKey: String, @Suppress("UNUSED_PARAMETER") sourceKind: String?): ItemCommand =
    TranslateCommand(itemId)

private fun entrySummarize(itemId: String, @Suppress("UNUSED_PARAMETER") blockKey: String, @Suppress("UNUSED_PARAMETER") sourceKind: String?): ItemCommand =
    SummarizeCommand(itemId)

// ───────────────────────────── 四类块 spec（§3.2 用户设想定稿） ─────────────────────────────

private val IMAGE_SPEC = WorkflowSpec(
    kind = BlockKind.image,
    steps = listOf(
        WorkflowStep(
            id = "ocr", label = "识别文字",
            consumes = emptySet(), produces = setOf(BlockArtifactKind.OCR_TEXT),
            command = ::ocrCommand,
        ),
        WorkflowStep(
            id = "translate", label = "翻译",
            consumes = setOf(BlockArtifactKind.OCR_TEXT), produces = setOf(BlockArtifactKind.TRANSLATION),
            command = ::translateCommand,
        ),
        WorkflowStep(
            id = "summarize", label = "摘要",
            // 摘要源=识别文字（2026-10-06 拍板：识别文字最准，译文不作源）
            consumes = setOf(BlockArtifactKind.OCR_TEXT), produces = setOf(BlockArtifactKind.SUMMARY),
            command = ::summarizeCommand,
        ),
    ),
)

private val AUDIO_SPEC = WorkflowSpec(
    kind = BlockKind.audio,
    steps = listOf(
        WorkflowStep(
            id = "transcribe", label = "转写",
            consumes = emptySet(), produces = setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE),
            command = ::transcribeCommand,
        ),
        WorkflowStep(
            id = "translate", label = "翻译",
            consumes = setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE), produces = setOf(BlockArtifactKind.TRANSLATION),
            command = ::translateCommand,
        ),
        WorkflowStep(
            id = "summarize", label = "摘要",
            consumes = setOf(BlockArtifactKind.TRANSCRIPT), produces = setOf(BlockArtifactKind.SUMMARY),
            command = ::summarizeCommand,
        ),
    ),
)

/** 视频 = **提取音频（独立步骤）→ 转写 → 翻译 → 摘要**（2026-10-05 按用户草图重排）：
 *  抽音轨升回为轨内独立首步骤（产 audio_file「音轨」卡）；audio_file 由该步骤独占产出，
 *  转写不再顺带抽音轨。 */
private val VIDEO_SPEC = WorkflowSpec(
    kind = BlockKind.video,
    steps = listOf(
        WorkflowStep(
            id = "extract_audio", label = "提取音频",
            consumes = emptySet(), produces = setOf(BlockArtifactKind.AUDIO_FILE),
            command = ::extractAudioCommand,
        ),
        WorkflowStep(
            id = "transcribe", label = "转写",
            consumes = emptySet(), produces = setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE),
            command = ::transcribeCommand,
        ),
        WorkflowStep(
            id = "translate", label = "翻译",
            consumes = setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE), produces = setOf(BlockArtifactKind.TRANSLATION),
            command = ::translateCommand,
        ),
        WorkflowStep(
            id = "summarize", label = "摘要",
            consumes = setOf(BlockArtifactKind.TRANSCRIPT), produces = setOf(BlockArtifactKind.SUMMARY),
            command = ::summarizeCommand,
        ),
    ),
)

/** 文本块：无块产物（选区非持久块），走现行条目级回注；produces 空 = 纯视图态。 */
private val TEXT_SPEC = WorkflowSpec(
    kind = BlockKind.text,
    steps = listOf(
        WorkflowStep(id = "translate", label = "翻译", consumes = emptySet(), produces = emptySet(), command = ::entryTranslate),
        WorkflowStep(id = "summarize", label = "摘要", consumes = emptySet(), produces = emptySet(), command = ::entrySummarize),
    ),
)

val K_WORKFLOW_SPECS = listOf(IMAGE_SPEC, AUDIO_SPEC, VIDEO_SPEC, TEXT_SPEC)

/** 按块类型取工作流（查表；BlockKind 封闭集合内恒命中）。 */
fun workflowFor(kind: BlockKind): WorkflowSpec = K_WORKFLOW_SPECS.first { s -> s.kind == kind }
