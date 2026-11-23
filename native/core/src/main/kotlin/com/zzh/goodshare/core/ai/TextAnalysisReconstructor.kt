package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.TaskActionCodec

/** 文本分析重构器（T4.2b2 补挂：lib/ai/text_analysis_capability.dart 移植，2026-09-29）：
 *  仅手动触发（`task_action=analyze_text`，与 OCR/分类/条码同口径：摄入不自动跑模型），
 *  作用于笔记条目。设计意图=一次手动动作产出「语言 + 实体」两件信息写入 facets。
 *
 *  **降级形态（与 Flutter 实然的功能差，拍板留痕）**：Flutter 侧语言识别=ML Kit Language ID、
 *  实体提取=ML Kit Entity Extraction——两者均为 **Play 动态下发型**（非 bundled），国内环境
 *  不可达；asr-subtitle §8 已拍板不引入 Language ID（同款依赖同款裁决）→ 本实现：
 *  ① 语言识别走 [detectSourceLanguage] 字符分布启发式（判源语粗粒度 zh/en/ja/ko/ru，判错
 *  只影响 facets 标注不产生死信——与翻译层同源同风险）；② **实体提取缺位**，note 明说原因
 *  （R3 可观测：用户/AI 分得清「没跑」与「跑完零产出」）。接 ML Kit Entity Extraction
 *  （GMS 环境可评估）后补齐实体面。 */
class TextAnalysisReconstructor : AiReconstructor {
    override val isAvailable: Boolean get() = true

    override fun handles(input: ReconstructInput): Boolean =
        input.itemType == "note" && input.taskAction == TaskActionCodec.TASK_ANALYZE_TEXT

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        val humanMd = input.rawContent ?: ""
        val text = (input.humanMd ?: input.rawContent ?: "").trim()
        if (text.isEmpty()) {
            return ReconstructResult(humanMd = humanMd, note = "笔记为空，无文本可分析")
        }
        // 语言识别：启发式降级（见类注释拍板留痕）
        val code = detectSourceLanguage(text)
        val langName = languageLabel(code)
        val facets = mapOf("语言" to listOf(langName))
        return ReconstructResult(
            humanMd = humanMd,
            facets = facets,
            note = "已识别语言：$langName（实体提取需 ML Kit Entity Extraction，Play 动态下发当前环境不可用，拍板不引入——有结构化实体需求时在 GMS 环境评估补齐）",
        )
    }
}
