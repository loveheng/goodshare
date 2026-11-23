package com.zzh.goodshare.ui.pages

import org.junit.Assert.assertEquals
import org.junit.Test

/** 任务动作标签映射镜像测（对拍锚 = lib/pages/item_detail_page.dart aiTaskActionLabel 消费面；
 *  ai-template.md §5 规约 4：不把 template_apply:<uuid> 裸串丢给用户；未知原样不造词）。 */
class TaskActionLabelTest {

    @Test
    fun `空与未知动作`() {
        assertEquals("处理", aiTaskActionLabel(null))
        assertEquals("处理", aiTaskActionLabel(""))
        // 未知动作原样返回（不造词）
        assertEquals("future_action", aiTaskActionLabel("future_action"))
    }

    @Test
    fun `前缀族`() {
        assertEquals("模板处理", aiTaskActionLabel("template_apply:9f0e2c3a-1111"))
        assertEquals("转写", aiTaskActionLabel("transcribe_audio"))
        assertEquals("转写", aiTaskActionLabel("transcribe_audio:bilingual"))
        assertEquals("视频切片", aiTaskActionLabel("clip:1000-2000:ets"))
        assertEquals("块能力", aiTaskActionLabel("block_summarize:bk-1"))
    }

    @Test
    fun `枚举族与 translate 前缀`() {
        assertEquals("识别文字", aiTaskActionLabel("ocr_and_extract"))
        assertEquals("识别分类", aiTaskActionLabel("classify_image"))
        assertEquals("识别条码", aiTaskActionLabel("scan_barcode"))
        assertEquals("分析文本", aiTaskActionLabel("analyze_text"))
        assertEquals("翻译", aiTaskActionLabel("translate"))
        assertEquals("翻译", aiTaskActionLabel("translate:en"))
        assertEquals("摘要", aiTaskActionLabel("llm_summarize"))
        assertEquals("提取关键词", aiTaskActionLabel("llm_tags"))
        assertEquals("主色提取", aiTaskActionLabel("extract_palette"))
        assertEquals("文档归一化", aiTaskActionLabel("normalize_document"))
    }
}
