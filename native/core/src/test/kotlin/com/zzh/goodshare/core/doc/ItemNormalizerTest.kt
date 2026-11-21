package com.zzh.goodshare.core.doc

import com.zzh.goodshare.core.model.DartJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 条目级文档归一化对拍（test/item_normalizer_test.dart 10 例镜像，T2.3）。 */
class ItemNormalizerTest {

    private val n = ItemDocNormalizer()

    private fun doc(meta: NormalizeMeta) = NormalizedDoc(markdown = "# 标题\n\n正文", meta = meta)

    // ── 归一化落库 ──

    @Test
    fun `富文本写 human_md 元信息写 doc_meta_json`() {
        val fields = n.fieldsFor(doc(NormalizeMeta(chars = 120)))
        assertTrue(fields["human_md"]!!.toString().contains("# 标题"))
        val meta = DartJson.decodeStrict(fields["doc_meta_json"] as String).asJsonObject
        assertEquals(120L, meta.get("chars").asLong)
        assertFalse(meta.get("truncated").asBoolean)
    }

    @Test
    fun `不新增列 字段只有 human_md 与 doc_meta_json`() {
        val keys = n.fieldsFor(doc(NormalizeMeta(chars = 1))).keys
        assertEquals(setOf("human_md", "doc_meta_json"), keys.toSet())
    }

    // ── 分级确认 ──

    @Test
    fun `转换干净 静默不打扰`() {
        assertFalse(n.needsConfirmation(doc(NormalizeMeta(chars = 500))))
    }

    @Test
    fun `截断 需确认`() {
        assertTrue(n.needsConfirmation(doc(NormalizeMeta(chars = 1, truncated = true))))
    }

    @Test
    fun `有降级块 需确认`() {
        assertTrue(n.needsConfirmation(doc(NormalizeMeta(chars = 1, degradedBlocks = 3))))
    }

    @Test
    fun `带 note 需确认`() {
        assertTrue(n.needsConfirmation(doc(NormalizeMeta(chars = 1, note = "页面无正文"))))
    }

    // ── 覆盖率文案 ──

    @Test
    fun `干净时只给字数`() {
        assertEquals("共提取 8432 字", n.coverageText(NormalizeMeta(chars = 8432)))
    }

    @Test
    fun `降级与截断都说明`() {
        val text = n.coverageText(NormalizeMeta(chars = 100, degradedBlocks = 3, truncated = true))
        assertTrue(text.contains("3 处结构已降级为纯文本"))
        assertTrue(text.contains("超出上限已截断"))
    }

    @Test
    fun `note 原样带出 不自行编造兜底文案`() {
        assertTrue(n.coverageText(NormalizeMeta(chars = 1, note = "页面无正文")).contains("页面无正文"))
    }

    @Test
    fun `确认后写回 confirmed 与时间戳`() {
        val meta = n.confirmedMetaJson(NormalizeMeta(chars = 10))
        val m = DartJson.decodeStrict(meta).asJsonObject
        assertTrue(m.get("confirmed").asBoolean)
        assertTrue(m.get("confirmed_at").isJsonPrimitive, "confirmed_at 为数值时间戳")
    }
}
