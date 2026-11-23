package com.zzh.goodshare.ui.pages

import com.zzh.goodshare.core.data.TaskActionCodec

/**
 * 队列任务动作 → 人类可读名（任务队列页/待办条共用；ai-template.md §5 规约 4：
 * 不把 `template_apply:<uuid>` 裸串丢给用户）。未知动作原样返回（不造词）。
 * lib/pages/item_detail_page.dart aiTaskActionLabel 逐字移植（T4.15）。
 */
internal fun aiTaskActionLabel(action: String?): String {
    val a = action
    if (a.isNullOrEmpty()) return "处理"
    if (a.startsWith("${TaskActionCodec.TASK_TEMPLATE_APPLY}:")) return "模板处理"
    if (TaskActionCodec.isTranscribeAction(a)) return "转写"
    if (a.startsWith(TaskActionCodec.TASK_CLIP_PREFIX)) return "视频切片"
    return when {
        a == TaskActionCodec.TASK_OCR_AND_EXTRACT -> "识别文字"
        a == TaskActionCodec.TASK_CLASSIFY_IMAGE -> "识别分类"
        a == TaskActionCodec.TASK_SCAN_BARCODE -> "识别条码"
        a == TaskActionCodec.TASK_ANALYZE_TEXT -> "分析文本"
        a == TaskActionCodec.TASK_TRANSLATE -> "翻译"
        a == TaskActionCodec.TASK_LLM_SUMMARIZE -> "摘要"
        a == TaskActionCodec.TASK_LLM_TAGS -> "提取关键词"
        a == TaskActionCodec.TASK_EXTRACT_PALETTE -> "主色提取"
        a == TaskActionCodec.TASK_NORMALIZE_DOCUMENT -> "文档归一化"
        a.startsWith("${TaskActionCodec.TASK_TRANSLATE}:") -> "翻译"
        a.startsWith("block_") -> "块能力"
        else -> a
    }
}
