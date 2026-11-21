package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.doc.NormalizedDoc
import com.zzh.goodshare.core.doc.htmlToMarkdown
import com.zzh.goodshare.core.model.DartJson
import java.io.File

/** 端侧 OCR 引擎端口（MLKit TextRecognizer 的 :core 对位；T2.7 设备面注入真实现）。
 *  返回 null = 识别失败 / 无文字（调用方按降级口径处理）。 */
fun interface OcrEngine {
    fun recognize(path: String): String?
}

/** R1 URL 串联摘要步产出（Dart record `({String summary, List<String> tags})?` 对位）。 */
data class HeadSummary(val summary: String, val tags: List<String>)

/** v1 消费者实现（2026-09-27 分期调整：OCR 从 V2 提前；lib/ai/ocr_reconstructor.dart 逐字移植）：
 *  - 图片条目：ML Kit 端侧文字识别（中文脚本），OCR 文本写入人类态；
 *  - 其余类型：占位行为（raw_content 原样入 human_md）。
 *  受设置页「图片 OCR」开关门控（AiCapabilities），关闭或无能力时走占位。
 *  音频转写不做（2026-09-27 用户拍板去掉边录边转），录音仅存音频文件。
 *  引擎经 [OcrEngine] 端口注入：缺省 null = 无平台通道（VM/未接），走「不可用降级」路径，
 *  与 Dart VM 测试语义一致（ML Kit 平台通道异常被捕获 → null）。 */
class OcrReconstructor(
    /** 是否允许 OCR（设置开关门控）；null = 恒允许。 */
    private val isOcrEnabled: (() -> Boolean)? = null,
    /** 是否允许链接离线抓取网页正文（设置开关门控）；null = 恒允许。 */
    private val isUrlFetchEnabled: (() -> Boolean)? = null,
    /** R1 URL 摘要（2026-10-09 二次收敛：**串联式单任务**）——抓取正文后原地调端侧 LLM 产 TL;DR+标签，
     *  同一任务一次落库：不拆两个 Task、无跨任务链。回调 null / 返回 null = 模型不在位或未产出，
     *  正文照常落库（静默跳过摘要，不占 note——「模型没下」不是本任务的失败）。 */
    private val summarizeHead: ((String) -> HeadSummary?)? = null,
    /** 端侧 OCR 引擎；null = 平台通道未接（降级口径）。 */
    private val ocrEngine: OcrEngine? = null,
) : AiReconstructor {

    override val isAvailable: Boolean get() = true

    /** 处理图片（OCR）与链接（离线抓取）；音频/文本由其他实现或占位兜底。 */
    override fun handles(input: ReconstructInput): Boolean {
        // 块任务认领（§2.5）：仅 block_ocr——note 条目不挡块通道，块合法性由动作层校验。
        val block = TaskActionCodec.parseBlockAction(input.taskAction)
        if (block != null) return block.head == "block_ocr"
        // 链接离线抓取保持自动（用户未要求手动化）。
        if (input.itemType == "url") return true
        if (input.itemType != "image") return false
        // 图片 OCR **仅手动触发**（2026-09-28 用户拍板）：仅 task_action=ocr_and_extract 走 OCR；
        // 摄入后的通用重构落占位实现，不跑模型。
        return input.taskAction == TaskActionCodec.TASK_OCR_AND_EXTRACT
    }

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        val ocrOn = isOcrEnabled?.invoke() ?: true
        // 块分支（§2.5）：源为块图片文件（queue_consumer 解析的 blockFilePath），产出落 block_artifacts。
        val blockKey = input.blockKey
        if (blockKey != null) {
            val path = input.blockFilePath
            if (!ocrOn) {
                return ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    blockKey = blockKey,
                    blockArtifacts = emptyList(),
                    note = "OCR 已关闭（设置 → AI 模式），未执行识别",
                )
            }
            if (path.isNullOrEmpty() || !File(path).exists()) {
                return ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    blockKey = blockKey,
                    blockArtifacts = emptyList(),
                    note = "块图片文件缺失，无法识别（媒体行可能已被移除）",
                )
            }
            val text = ocr(path)
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                blockKey = blockKey,
                // OCR 无产出（识别失败 / 图片无文字）也须明说，否则用户以为图片被正常解析
                blockArtifacts = if (text == null) emptyList() else listOf(
                    BlockArtifactInput(BlockArtifactKind.OCR_TEXT, text = text),
                ),
                note = if (text == null) "图片块 OCR 未产出文字（识别失败或无文字内容）" else null,
            )
        }
        if (ocrOn && input.itemType == "image" && (!input.rawFilePath.isNullOrEmpty())) {
            val text = ocr(input.rawFilePath!!)
            // OCR 无产出（识别失败 / 图片无文字）也须明说，否则用户以为图片被正常解析
            return ReconstructResult(
                humanMd = text ?: input.rawContent ?: "",
                note = if (text == null) "图片 OCR 未产出文字（识别失败或无文字内容），已保留图片" else null,
            )
        }
        // 链接离线成内容（2026-09-27 决策）：抓取网页正文写入人类态；失败回退占位。
        // 无论「关闭」还是「抓取失败」都要带原因，否则原始链接被默默保留、用户无感（R1）。
        val fetchOn = isUrlFetchEnabled?.invoke() ?: true
        if (input.itemType == "url") {
            if (!fetchOn) {
                return ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    note = "链接抓取已关闭（设置 → AI 模式），已保留原始链接",
                )
            }
            val url = firstUrl(input.rawContent ?: "")
            if (url != null) {
                // 保结构路径（2026-09-30）：取原始 HTML 走 htmlToMarkdown；抓取失败再回退纯文本路径。
                val html = fetchHtml(url)
                if (html != null) {
                    val doc: NormalizedDoc = htmlToMarkdown(html)
                    if (!doc.isEmpty) {
                        // OG 元数据富化（rich-text-component.md §6.1 V2）：复用同一份 HTML 顺带解析 og:*。
                        val step = summarize(doc.markdown)
                        return ReconstructResult(
                            humanMd = doc.markdown,
                            docMetaJson = DartJson.encode(doc.meta.toJson()),
                            machineJson = ogMachineJson(html),
                            summaryMd = step?.summary,
                            tags = step?.tags ?: emptyList(),
                        )
                    }
                }
                val content = fetchReadable(url)
                if (content != null) {
                    val step = summarize(content)
                    return ReconstructResult(
                        humanMd = content,
                        summaryMd = step?.summary,
                        tags = step?.tags ?: emptyList(),
                    )
                }
            }
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = "链接正文抓取未产出（网络不可达或页面无正文），已保留原始链接",
            )
        }
        return ReconstructResult(humanMd = input.rawContent ?: "")
    }

    /** R1 串联摘要步：回调不在位（模型未接/未下）即返回 null 静默跳过；回调内部异常也按「无摘要」降级。 */
    private fun summarize(body: String): HeadSummary? {
        val step = summarizeHead ?: return null
        return try {
            step(body)
        } catch (e: Exception) {
            // DEGRADE: 摘要步失败不拖垮抓取产物，正文照常落库
            println("[DEGRADE] [OcrR1] summarize step failed: $e")
            null
        }
    }

    private fun ocr(path: String): String? {
        if (!File(path).exists()) {
            println("[OcrReconstructor] file missing: $path")
            return null
        }
        val engine = ocrEngine ?: run {
            // 无平台通道（VM/未接引擎）：与 Dart 侧 ML Kit 通道异常同一降级出口
            println("[OcrReconstructor] OCR failed, fallback to placeholder: engine unavailable")
            return null
        }
        return try {
            // 超时兜底由 QueueConsumer 统一承载（引擎实现侧不自行计时）
            engine.recognize(path)?.trim()?.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            println("[OcrReconstructor] OCR failed, fallback to placeholder: $e")
            null
        }
    }
}
