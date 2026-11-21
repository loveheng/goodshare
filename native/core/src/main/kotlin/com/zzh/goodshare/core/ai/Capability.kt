package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.CommandResult
import com.zzh.goodshare.core.action.ItemCommand
import com.zzh.goodshare.core.action.OcrCommand
import com.zzh.goodshare.core.action.SummarizeCommand
import com.zzh.goodshare.core.action.TranslateCommand
import com.zzh.goodshare.core.action.TranscribeCommand
import com.zzh.goodshare.core.model.InboxItem

/** 能力输入：链的后续步骤消费上一步产出（如翻译消费 OCR 文本）。
 *  lib/ai/capability.dart 逐字移植。 */
class CapabilityInput(val text: String? = null)

/** 能力执行结果：有中间产出的能力（OCR/转写）捕获文本，无中间产出的（翻译写回译文段）返回 null text。 */
class CapabilityResult(val text: String? = null) {
    val hasOutput: Boolean get() = text != null && text!!.trim().isNotEmpty()
}

/** 产出回注目标（detail-two-zone.md §5.3 显式回注，不自动写回）：追加为从属块（默认）/ 替换原块（仅文本块）/ 发送灵感区。 */
enum class ReinjectTarget { append, replace, inspiration }

/** 动作层执行引用：避免能力层直接依赖完整 Handler（只暴露 execute）。 */
interface ItemActionHandlerRef {
    fun execute(command: ItemCommand): CommandResult?
}

/** 用户/AI 可触达的内容能力（detail-two-zone.md §5.2）。
 *
 *  Human-AI 对称性（R2）：[command] 出口对接既有命令层——UI 按钮与 MCP 工具同源；
 *  链步骤经命令层自动进 ai_task_queue FIFO 串行（多链互斥=队列化，禁止绕过队列自建并发）。 */
abstract class ContentCapability {
    abstract val id: String

    /** 适用块类型自声明——页面/Host 不写类型判断，只问「你适用吗」。 */
    abstract val appliesTo: List<BlockKind>

    /** 菜单/卡内展示文案。 */
    abstract val label: String

    /** 命令化出口：组装既有 ItemCommand（唯一写入口，R2）。 */
    abstract fun command(itemId: String, input: CapabilityInput? = null): ItemCommand

    /** 执行并捕获中间产出。默认实现：命令入队即返回（队列异步消费，产出经 Repository 通知回流）。 */
    open fun capture(handler: ItemActionHandlerRef, itemId: String, input: CapabilityInput? = null): CapabilityResult {
        handler.execute(command(itemId, input))
        return CapabilityResult()
    }
}

/** 翻译：文本/图片 OCR 产出/音视频转写产出的下游通用能力。 */
class TranslateCapability : ContentCapability() {
    override val id = "translate"
    override val appliesTo = listOf(BlockKind.text, BlockKind.image, BlockKind.audio, BlockKind.video)
    override val label = "翻译"
    override fun command(itemId: String, input: CapabilityInput?): ItemCommand = TranslateCommand(itemId)
}

/** OCR：仅图片块。链首（OCR→翻译）。 */
class OcrCapability : ContentCapability() {
    override val id = "ocr"
    override val appliesTo = listOf(BlockKind.image)
    override val label = "识别文字"
    override fun command(itemId: String, input: CapabilityInput?): ItemCommand = OcrCommand(itemId)
}

/** 转写：音频/视频块。链首（转写→摘要）。 */
class TranscribeCapability : ContentCapability() {
    override val id = "transcribe"
    override val appliesTo = listOf(BlockKind.audio, BlockKind.video)
    override val label = "转写"
    override fun command(itemId: String, input: CapabilityInput?): ItemCommand = TranscribeCommand(itemId)
}

/** 摘要：全块类型（链尾或独立触发）。 */
class SummarizeCapability : ContentCapability() {
    override val id = "summarize"
    override val appliesTo = listOf(BlockKind.text, BlockKind.image, BlockKind.audio, BlockKind.video)
    override val label = "摘要"
    override fun command(itemId: String, input: CapabilityInput?): ItemCommand = SummarizeCommand(itemId)
}

/** 能力静态清单（四能力，均已有命令层实现）。查询入口：Host 按 appliesTo 过滤，页面零类型判断。 */
val K_CONTENT_CAPABILITIES: List<ContentCapability> = listOf(
    OcrCapability(), TranscribeCapability(), TranslateCapability(), SummarizeCapability(),
)

/** 按块类型取适用能力（保清单序）。**即三级能力页的链编排**——2026-10-01 拍板不再有预编排子链。 */
fun capabilitiesFor(kind: BlockKind): List<ContentCapability> =
    K_CONTENT_CAPABILITIES.filter { kind in it.appliesTo }

/** 独立能力（detail-two-zone.md §5.2 改版 2026-10-01）：**链外单发**，不走产出回注——
 *  分类/条码/文本分析写 facets 标注，切片为媒体工具流。执行经执行作用域 onRunStandalone(id) 分发。
 *
 *  2026-10-05 视频三级页 IA：媒体类两项不再列独立 chip（提取音轨升为工作流首步骤；
 *  字幕导出并入字幕产物卡）——音 / 视频独立能力 = **切片**一项（音频块/音频条目同享）。
 *  Dart 侧 icon 字段（IconData）为 UI 装饰面，E4 渲染轮落位，本端口不携带。 */
class StandaloneCapability(
    val id: String,
    val label: String,
    val appliesTo: List<BlockKind>,
)

val K_STANDALONE_CAPABILITIES = listOf(
    StandaloneCapability("annotate", "图片标注", listOf(BlockKind.image)),
    StandaloneCapability("classify", "识别分类", listOf(BlockKind.image)),
    StandaloneCapability("scan_barcode", "识别条码", listOf(BlockKind.image)),
    // 分析文本（analyze_text）无人类 chip（2026-10-05 拍板）：facets 是机器维度（MCP 消费），
    // 命令与管线保留供 MCP（analyze_text_item）。
    StandaloneCapability("clip", "切片", listOf(BlockKind.video, BlockKind.audio)),
)

/** 按块类型取适用独立能力（保清单序）。 */
fun standaloneFor(kind: BlockKind): List<StandaloneCapability> =
    K_STANDALONE_CAPABILITIES.filter { kind in it.appliesTo }

/** 块类型 → 展示名（三级能力页标题栏）。 */
fun blockKindLabel(kind: BlockKind): String = when (kind) {
    BlockKind.image -> "图片"
    BlockKind.audio -> "音频"
    BlockKind.video -> "视频"
    BlockKind.text -> "文本"
}

/** inbox item_type → BlockKind（顶层媒体区/正文块共用）。 */
fun blockKindOfItemType(itemType: String): BlockKind = when (itemType) {
    InboxItem.TYPE_IMAGE -> BlockKind.image
    InboxItem.TYPE_AUDIO -> BlockKind.audio
    InboxItem.TYPE_VIDEO -> BlockKind.video
    else -> BlockKind.text
}
