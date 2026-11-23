package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.data.TaskActionCodec
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** T4.2b2 镜像：translate/analyze_text 重构器行为对账（lib/ai/translate_reconstructor.dart +
 *  text_analysis_capability.dart 行为契约；块分支 §2.5）。 */
class TranslationReconstructorTest {

    private fun fakeEngine(out: (text: String, to: String) -> String?): TranslationEngine =
        object : TranslationEngine {
            override val name = "fake"
            override val isAvailable = true
            override val unavailableReason: String? = null
            override fun supportedTargets(): Set<String> = setOf("zh", "en", "ja")
            override fun translate(text: String, from: String, to: String): String? = out(text, to)
        }

    private fun service(engine: TranslationEngine, target: String = "zh"): TranslationService =
        TranslationService(TranslationRouter(listOf(engine)), targetLang = { target })

    private fun input(
        taskAction: String? = null,
        humanMd: String? = "hello world",
        rawContent: String? = null,
        blockKey: String? = null,
        blockSourceText: String? = null,
    ) = com.zzh.goodshare.core.ai.ReconstructInput(
        itemId = "i1", itemType = "note", sourceType = "quicknote",
        rawContent = rawContent, humanMd = humanMd, taskAction = taskAction,
        blockKey = blockKey, blockSourceText = blockSourceText,
    )

    // ---- handles 路由 ----

    @Test
    fun `handles 只认手动 translate 任务`() {
        val r = TranslationReconstructor(service(fakeEngine { _, _ -> null }))
        assertTrue(r.handles(input(taskAction = TaskActionCodec.TASK_TRANSLATE)))
        assertTrue(r.handles(input(taskAction = "translate:ja")))
        assertTrue(r.handles(input(taskAction = TaskActionCodec.blockTranslateTaskAction("local://a.png", "zh", "ocr"), blockKey = "local://a.png")))
        assertTrue(!r.handles(input(taskAction = TaskActionCodec.TASK_OCR_AND_EXTRACT)))
        assertTrue(!r.handles(input(taskAction = TaskActionCodec.blockOcrTaskAction("local://a.png"), blockKey = "local://a.png")))
    }

    // ---- 条目分支 ----

    @Test
    fun `翻译成功落 translatedMd 不改 humanMd`() {
        val r = TranslationReconstructor(service(fakeEngine { _, _ -> "你好世界" }))
            .reconstruct(input(taskAction = TaskActionCodec.TASK_TRANSLATE, humanMd = "hello world"))
        assertEquals("hello world", r.humanMd)
        assertEquals("你好世界", r.translatedMd)
        assertEquals("zh", r.translateLang)
    }

    @Test
    fun `任务串携带单次目标语言覆盖设置`() {
        val seen = mutableListOf<String>()
        val r = TranslationReconstructor(service(fakeEngine { _, to -> seen.add(to); "bonjour" }))
            .reconstruct(input(taskAction = "translate:fr", humanMd = "hello"))
        assertEquals("fr", r.translateLang)
        assertEquals(listOf("fr"), seen)
    }

    @Test
    fun `空正文给明确说法`() {
        val r = TranslationReconstructor(service(fakeEngine { _, _ -> null }))
            .reconstruct(input(taskAction = TaskActionCodec.TASK_TRANSLATE, humanMd = "  "))
        assertEquals("条目没有可翻译的正文", r.note)
        assertNull(r.translatedMd)
    }

    @Test
    fun `源语等于目标语给换语言指引`() {
        val r = TranslationReconstructor(service(fakeEngine { _, _ -> null }, target = "en"))
            .reconstruct(input(taskAction = TaskActionCodec.TASK_TRANSLATE, humanMd = "hello world"))
        assertTrue(r.note!!.contains("已是英语"))
    }

    @Test
    fun `无可用引擎给下载指引`() {
        val r = TranslationReconstructor(service(NoopTranslationEngine()))
            .reconstruct(input(taskAction = TaskActionCodec.TASK_TRANSLATE, humanMd = "hello world"))
        assertTrue(r.note!!.contains("无可用翻译引擎"))
    }

    // ---- 块分支（§2.5）----

    @Test
    fun `块翻译成功落 block_artifacts`() {
        val action = TaskActionCodec.blockTranslateTaskAction("local://a.png", "zh", "ocr")
        val r = TranslationReconstructor(service(fakeEngine { _, _ -> "译文" }))
            .reconstruct(input(taskAction = action, blockKey = "local://a.png", blockSourceText = "source text"))
        val art = r.blockArtifacts!!.single()
        assertEquals("translation", art.kind)
        assertEquals("译文", art.text)
        assertTrue(art.metaJson!!.contains("\"lang\":\"zh\""))
        assertTrue(art.metaJson!!.contains("\"source_kind\":\"ocr\""))
        assertNull(r.translatedMd)
    }

    @Test
    fun `块分支空源产物给重跑指引`() {
        val action = TaskActionCodec.blockTranslateTaskAction("local://a.png", "zh", "ocr")
        val r = TranslationReconstructor(service(fakeEngine { _, _ -> null }))
            .reconstruct(input(taskAction = action, blockKey = "local://a.png", blockSourceText = ""))
        assertTrue(r.note!!.contains("源产物不存在或为空"))
    }

    // ---- TextAnalysis（降级形态 B）----

    @Test
    fun `analyze_text 只认 note 条目手动任务`() {
        val r = TextAnalysisReconstructor()
        assertTrue(r.handles(input(taskAction = TaskActionCodec.TASK_ANALYZE_TEXT, humanMd = "正文")))
        assertTrue(
            !r.handles(
                com.zzh.goodshare.core.ai.ReconstructInput(
                    itemId = "i1", itemType = "image", sourceType = null,
                    rawContent = "x", humanMd = null, taskAction = TaskActionCodec.TASK_ANALYZE_TEXT,
                ),
            ),
        )
    }

    @Test
    fun `空笔记给明确说法`() {
        val r = TextAnalysisReconstructor().reconstruct(input(taskAction = TaskActionCodec.TASK_ANALYZE_TEXT, humanMd = " "))
        assertEquals("笔记为空，无文本可分析", r.note)
    }

    @Test
    fun `语言识别落 facets 中文标注`() {
        val r = TextAnalysisReconstructor().reconstruct(input(taskAction = TaskActionCodec.TASK_ANALYZE_TEXT, humanMd = "这是一段中文笔记"))
        assertEquals(listOf("中文"), r.facets!!["语言"])
        assertTrue(r.note!!.contains("实体提取"))
    }
}
