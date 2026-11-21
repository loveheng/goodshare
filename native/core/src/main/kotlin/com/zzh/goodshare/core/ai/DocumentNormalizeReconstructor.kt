package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.doc.DocumentNormalizers
import com.zzh.goodshare.core.doc.ItemDocNormalizer
import com.zzh.goodshare.core.model.InboxItem
import java.io.File

/** 文档归一化重建器（content-pipeline §9，2026-10-06；lib/ai/document_normalize_reconstructor.dart 逐字移植）：
 *  document 条目摄入即入队 normalize_document，按扩展名分派 html/plain/pdf/md 归一化器，
 *  把转换产物落成 human_md + doc_meta_json。归一化有损，按 R1「降级必须被感知」：
 *  质量高则静默写回，有损 / 截断 / 不确定才在 note 里给覆盖率文案（ItemDocNormalizer 分级提醒）。 */
class DocumentNormalizeReconstructor : AiReconstructor {
    override val isAvailable: Boolean get() = true

    override fun handles(input: ReconstructInput): Boolean =
        input.itemType == InboxItem.TYPE_DOCUMENT && input.taskAction == TaskActionCodec.TASK_NORMALIZE_DOCUMENT

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        val path = input.rawFilePath
        if (path.isNullOrEmpty() || !File(path).exists()) {
            // 文件缺失：保留现正文，占位完成并带原因（降级不卡死口径）。
            return ReconstructResult(
                humanMd = input.humanMd ?: input.rawContent ?: "",
                note = "文档归一化未执行：文档文件不可访问",
            )
        }
        val doc = DocumentNormalizers.normalizeFile(path)
        if (doc == null) {
            // 无匹配归一化器（不支持的扩展名）：明说，不静默吞。
            return ReconstructResult(
                humanMd = input.humanMd ?: input.rawContent ?: "",
                note = "无可用归一化器（不支持的文件类型）",
            )
        }
        if (doc.isEmpty) {
            return ReconstructResult(
                humanMd = input.humanMd ?: input.rawContent ?: "",
                note = doc.meta.note ?: "文档归一化无产出",
            )
        }
        val norm = ItemDocNormalizer()
        val fields = norm.fieldsFor(doc)
        // 质量高则静默；有损 / 截断 / 存疑才提示覆盖率（零阻力吞噬是核心体验）。
        val note = if (norm.needsConfirmation(doc)) norm.coverageText(doc.meta) else null
        @Suppress("UNCHECKED_CAST")
        return ReconstructResult(
            humanMd = doc.markdown,
            docMetaJson = fields["doc_meta_json"] as String,
            note = note,
        )
    }
}
