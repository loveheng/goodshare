package com.zzh.goodshare.core.doc

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

/** PDF 文本提取对拍（T2.6，方案 B 同源通道）：golden = Dart 侧 PdfNormalizer（pdfrx→pdfium 真提取）
 *  对同一夹具的实测输出（tool/pdf_golden.dart 生成，expected.json 逐字段机械落盘）。
 *  Kotlin 侧走同一 libpdfium.so（pdfrx native-assets 缓存，同引擎同版本）——双端提取语义零漂移。 */
class PdfToMdGoldenTest {

    private fun resource(name: String): String {
        val url = javaClass.getResource("/pdf_golden/$name")
            ?: error("golden 资源缺失：/pdf_golden/$name（先跑 flutter test --no-pub tool/pdf_golden.dart 生成）")
        return url.toURI().path
    }

    @Test
    fun `PDF 提取与 Dart 侧 golden 逐字段一致`() {
        assumeTrue(PdfiumNative.isAvailable(), "libpdfium.so 不可得，跳过真提取 golden 对拍")
        val n = PdfNormalizer()
        val result = n.normalizePath(resource("sample.pdf"))
        val golden = java.io.File(resource("expected.json")).readText()
        val root = com.google.gson.JsonParser.parseString(golden).asJsonObject

        assertEquals(root.get("markdown").asString, result.markdown, "提取文本（含启发式结构）逐字符一致")
        val meta = root.getAsJsonObject("meta")
        assertEquals(meta.get("chars").asInt, result.meta.chars)
        assertEquals(meta.get("degraded_blocks").asInt, result.meta.degradedBlocks)
        assertEquals(meta.get("truncated").asBoolean, result.meta.truncated)
    }

    @Test
    fun `启发式标题判定三分支钉样`() {
        // 序号标题 / 中文序号标题（golden 实测双命中）/ 普通句子不命中
        assertTrue(PdfNormalizer.isHeading("1. Quarterly Report Draft"))
        assertTrue(PdfNormalizer.isHeading("二、验收结论与后续工作"))
        assertFalse(PdfNormalizer.isHeading("This paragraph contains regular sentence text for the body block."))
        assertFalse(PdfNormalizer.isHeading("超长行超过四十字符上限的行不应被判为标题——这一行是刻意构造的冗长正文内容用于验证长度上限守卫是否生效"))
    }

    @Test
    fun `无文本层 PDF 与不存在文件走 note 降级`() {
        assumeTrue(PdfiumNative.isAvailable(), "libpdfium.so 不可得，跳过 PDF 打开路径降级测试")
        val n = PdfNormalizer()
        // 不存在的路径：loadDocument 返回 null → 无文本层 note（Dart openFile 抛错路径不同源——
        // 端口 fail-closed 收敛为同一 note 语义，正常面由 golden 钉住）
        val r = n.normalizePath("/nonexistent/no-such.pdf")
        assertEquals("", r.markdown)
        assertTrue(r.meta.note?.contains("PDF 无文本层") == true)
    }
}
