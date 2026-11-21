package com.zzh.goodshare.core.doc

/** PDF → 富文本（content-pipeline §4：pdfium 提取文本 + 启发式判标题；lib/doc/pdf_to_md.dart 逐字移植）。
 *  **只支持文本型 PDF**（用户拍板）：pdfium 提取文本层，不做 OCR、不渲染页面——
 *  扫描件 / 图片型 PDF 提取为空，UI 据 [NormalizeMeta.note] 明示。
 *  保真度中低（设计标注 DEGRADE）：PDF 文本层常缺失段落/层级信息，启发式仅按行特征猜标题。 */
class PdfNormalizer : DocumentNormalizer() {
    override val extensions = listOf("pdf")

    override fun normalize(content: String, maxChars: Int): NormalizedDoc =
        throw UnsupportedOperationException("PDF 为二进制格式，走 normalizePath 专用读取器")

    override fun normalizePath(path: String, maxChars: Int): NormalizedDoc {
        // pdfium 初始化幂等（JNA lazy 单例加载即初始化一次）
        PdfiumNative.initLibrary()
        val doc = PdfiumNative.loadDocument(path) ?: return NormalizedDoc(
            markdown = "",
            meta = NormalizeMeta(
                chars = 0,
                note = "PDF 无文本层（可能是扫描件/图片型，本版不支持 OCR）",
            ),
        )
        try {
            val out = StringBuilder()
            var chars = 0
            var degraded = 0
            // 每页独立文本块：页间空行分隔，保留原始分页（便于回看点）
            val pageCount = PdfiumNative.pageCount(doc)
            for (i in 0 until pageCount) {
                if (i > 0) out.append('\n')
                val page = PdfiumNative.loadPage(doc, i)
                val raw = try {
                    val textPage = PdfiumNative.textLoadPage(page)
                    try {
                        PdfiumNative.textChars(textPage)
                    } finally {
                        PdfiumNative.textClosePage(textPage)
                    }
                } finally {
                    PdfiumNative.closePage(page)
                }
                val md = structure(raw)
                degraded += countDegraded(raw, md)
                if (chars + md.length > maxChars) {
                    out.append(md.substring(0, (maxChars - chars).coerceIn(0, md.length)))
                    return NormalizedDoc(
                        markdown = out.toString(),
                        meta = NormalizeMeta(chars = maxChars, truncated = true, degradedBlocks = degraded),
                    )
                }
                out.append(md)
                chars += md.length
            }
            if (chars == 0) {
                return NormalizedDoc(
                    markdown = "",
                    meta = NormalizeMeta(
                        chars = 0,
                        note = "PDF 无文本层（可能是扫描件/图片型，本版不支持 OCR）",
                    ),
                )
            }
            return NormalizedDoc(markdown = out.toString(), meta = NormalizeMeta(chars = chars, degradedBlocks = degraded))
        } finally {
            PdfiumNative.closeDocument(doc)
        }
    }

    companion object {
        /** 启发式结构：把扁平文本按行切成 Markdown 子集；短行 / 序号 / 全大写猜作标题。 */
        fun structure(raw: String): String {
            val lines = raw.split(Regex("\r?\n"))
                .map { l -> l.trim() }
                .filter { l -> l.isNotEmpty() }
            val buf = StringBuilder()
            for (line in lines) {
                if (isHeading(line)) {
                    buf.append("## ").append(line).append('\n')
                } else {
                    buf.append(line).append('\n')
                }
                buf.append('\n')
            }
            return buf.toString()
        }

        private val CJK_NUMERAL = Regex("^[一二三四五六七八九十百千]+[、.\\s]")

        fun isHeading(t: String): Boolean {
            if (t.length > 40) return false
            if (Regex("^[0-9]+[.、。]").containsMatchIn(t)) return true
            if (CJK_NUMERAL.containsMatchIn(t)) return true
            if (t == t.uppercase() && Regex("[A-Z]").containsMatchIn(t)) return true
            return false
        }

        /** 行数多但零标题命中 → 整体平铺，记一次降级（提示结构丢失）。 */
        fun countDegraded(raw: String, md: String): Int =
            if (Regex("[。.!?]").containsMatchIn(raw) && !md.contains("## ")) 1 else 0
    }
}
