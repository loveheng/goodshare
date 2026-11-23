package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.TaskActionCodec

/** 文本条目翻译重构器（T4.2b2 补挂：lib/ai/translate_reconstructor.dart 逐字移植，2026-09-28）：
 *  处理 `task_action=translate` 的队列任务，把条目正文译成设置项目标语言，译文**另列存储**
 *  （`translated_md`）——不改写 `human_md`：原文与译文是一对并列的产物，译文丢了可以再翻，
 *  原文被覆盖则不可逆。
 *
 *  与 OCR / 转写同构：恒 `isAvailable`（翻译失败只是没有译文，不能让任务变死信），
 *  `handles` 只认手动入队的 translate 任务（摄入不自动翻译，避免每条文本都跑一遍）；
 *  块任务认领仅 block_translate（block-artifact-workflow §2.5）。 */
class TranslationReconstructor(private val service: TranslationService) : AiReconstructor {
    override val isAvailable: Boolean get() = true

    override fun handles(input: ReconstructInput): Boolean {
        if (input.blockKey != null) {
            return TaskActionCodec.parseBlockAction(input.taskAction)?.head == "block_translate"
        }
        return TaskActionCodec.isTranslateAction(input.taskAction)
    }

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        // 块分支（§2.5）：源文本 = 源产物（queue_consumer 从 block_artifacts 读出传入），
        // 译文落 block_artifacts（translation），条目级 translated_md 零触碰。
        val blockKey = input.blockKey
        if (blockKey != null) {
            val base = input.blockSourceText?.trim() ?: ""
            if (base.isEmpty()) {
                return ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    blockKey = blockKey,
                    blockArtifacts = emptyList(),
                    note = "源产物不存在或为空，无法翻译（可能已被清除，先重跑转写/识别文字）",
                )
            }
            val block = TaskActionCodec.parseBlockAction(input.taskAction)
            val target = block?.params?.firstOrNull()?.takeIf { it.isNotEmpty() } ?: service.targetLang()
            val translated = service.translateText(base, target)
            if (translated == null) {
                // 明说为什么没有译文：源语等于目标语 / 无可用引擎，处置方式不同（R1）
                val reason = if (detectSourceLanguage(base) == target) {
                    "源文本已是${languageLabel(target)}，无须翻译（想要译文就到「设置 → 翻译」把目标语言换成别的语言）"
                } else {
                    "无可用翻译引擎（语言包未就绪时保留原文，设置 → 翻译 可下载）"
                }
                return ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    blockKey = blockKey,
                    blockArtifacts = emptyList(),
                    note = reason,
                )
            }
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                blockKey = blockKey,
                blockArtifacts = listOf(
                    BlockArtifactInput(
                        kind = BlockArtifactKind.TRANSLATION,
                        text = translated,
                        metaJson = """{"source_kind":${jsonQuote(block?.params?.lastOrNull() ?: "")},"lang":${jsonQuote(target)}}""",
                    )
                ),
            )
        }
        // 人类态优先（与详情页 bodyText 同口径），缺省回退原文
        val base = input.humanMd ?: input.rawContent ?: ""
        // 任务串可携带单次目标语言（MCP translate_item 指定），否则用设置项语言
        val target = TaskActionCodec.translateTargetOf(input.taskAction) ?: service.targetLang()
        val translated = service.translateText(base, target)
        if (translated == null) {
            // 明说为什么没有译文：引擎不可达 / 源语等于目标语 / 无正文，三者处置方式完全不同（R1）
            val reason = when {
                base.trim().isEmpty() -> "条目没有可翻译的正文"
                detectSourceLanguage(base) == target ->
                    "正文已是${languageLabel(target)}，无须翻译（想要译文就到「设置 → 翻译」把目标语言换成别的语言）"
                else -> "无可用翻译引擎（语言包未就绪时保留原文，设置 → 翻译 可下载）"
            }
            return ReconstructResult(humanMd = base, note = reason)
        }
        return ReconstructResult(humanMd = base, translatedMd = translated, translateLang = target)
    }

    private fun jsonQuote(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
