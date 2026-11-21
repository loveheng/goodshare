package com.zzh.goodshare.core.doc

import com.zzh.goodshare.core.model.DartJson

/** 条目级文档归一化：把转换产物落成条目字段，并给出用户可见的覆盖率文案。
 *  SSOT：content-pipeline.md §4/§7；lib/doc/item_normalizer.dart 逐字移植。 */
class ItemDocNormalizer {

    /** 归一化产物 → 待写入的条目字段。
     *  富文本写 human_md（语义即「人类可读正文」，AI 重构时自然升级覆盖，**不新增列**）；
     *  覆盖率与确认状态写 doc_meta_json。 */
    fun fieldsFor(doc: NormalizedDoc): Map<String, Any?> = linkedMapOf(
        "human_md" to doc.markdown,
        "doc_meta_json" to DartJson.encode(doc.meta.toJson()),
    )

    /** 是否需要用户确认。
     *  **分级提醒**（content-pipeline §7）：转换质量高则**静默**——零阻力吞噬是核心体验；
     *  只持有损 / 不确定才提示。 */
    fun needsConfirmation(doc: NormalizedDoc): Boolean =
        doc.meta.truncated || doc.meta.degradedBlocks > 0 || (!doc.meta.note.isNullOrEmpty())

    /** 覆盖率文案：把指标翻译成人话，供确认条展示。
     *  硬要求：确认必须「**有据**」——必须暴露字数 / 降级数 / 是否截断。 */
    fun coverageText(meta: NormalizeMeta): String {
        val parts = mutableListOf("共提取 ${meta.chars} 字")
        if (meta.degradedBlocks > 0) {
            parts.add("${meta.degradedBlocks} 处结构已降级为纯文本")
        }
        if (meta.truncated) parts.add("超出上限已截断")
        if (meta.note != null) parts.add(meta.note!!)
        return parts.joinToString(" · ")
    }

    /** 标记用户已确认（写回 doc_meta_json，避免每次打开都提示）。 */
    fun confirmedMetaJson(meta: NormalizeMeta): String {
        val m = linkedMapOf<String, Any?>()
        m.putAll(meta.toJson())
        m["confirmed"] = true
        m["confirmed_at"] = System.currentTimeMillis()
        return DartJson.encode(m)
    }
}
