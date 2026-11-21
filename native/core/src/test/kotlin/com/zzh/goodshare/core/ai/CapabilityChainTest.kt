package com.zzh.goodshare.core.ai

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 能力链状态机 + 能力分发对拍（test/capability_chain_test.dart 7 例镜像，T2.2）。 */
class CapabilityChainTest {

    @Test
    fun `链推进 完成 指针前移 产出 raw 记录`() {
        val chain = CapabilityChain(capabilitiesFor(BlockKind.image)).apply { init() }
        assertEquals("ocr", chain.currentStep!!.id)
        chain.beginStep()
        chain.completeStep("识别出的文字")
        assertEquals(StepState.done, chain.states[0])
        assertEquals(1, chain.current)
        assertEquals("translate", chain.currentStep!!.id)
        assertEquals("识别出的文字", chain.outputs[0]!!.effective)
    }

    @Test
    fun `失败停步 指针不推进 retry 后只重跑失败步 前步产出完好`() {
        val chain = CapabilityChain(capabilitiesFor(BlockKind.image)).apply { init() }
        chain.beginStep()
        chain.completeStep("OCR 文本")
        chain.beginStep()
        chain.failStep()
        assertEquals(StepState.failed, chain.states[1])
        assertEquals(1, chain.current) // 停在失败步
        chain.retry()
        assertEquals(StepState.pending, chain.states[1])
        assertEquals("OCR 文本", chain.outputs[0]!!.raw) // 前步完好
    }

    @Test
    fun `中断续跑 restore 按已落库产出反推进点`() {
        val chain = CapabilityChain(capabilitiesFor(BlockKind.image)).apply { init() }
        chain.restore(listOf("已落库的 OCR 文本", null))
        assertEquals(1, chain.current)
        assertEquals("translate", chain.currentStep!!.id)
        assertEquals("已落库的 OCR 文本", chain.outputs[0]!!.raw)
    }

    @Test
    fun `人工修订 写 edited 不动 raw effective 取修订`() {
        val chain = CapabilityChain(capabilitiesFor(BlockKind.image)).apply { init() }
        chain.beginStep()
        chain.completeStep("AI 原文")
        chain.editOutput(0, "人工改过")
        assertEquals("AI 原文", chain.outputs[0]!!.raw)
        assertEquals("人工改过", chain.outputs[0]!!.effective)
        assertTrue(chain.outputs[0]!!.isEdited)
    }

    @Test
    fun `Reset 清全部产出归零`() {
        val chain = CapabilityChain(capabilitiesFor(BlockKind.image)).apply { init() }
        chain.beginStep()
        chain.completeStep("x")
        chain.reset()
        assertEquals(0, chain.current)
        assertNull(chain.outputs[0])
        assertEquals("ocr", chain.currentStep!!.id)
    }

    @Test
    fun `图片链 全部适用能力 改版拍板 链 capabilitiesFor 全量无预编排子链`() {
        assertEquals(listOf("ocr", "translate", "summarize"), capabilitiesFor(BlockKind.image).map { c -> c.id })
        assertEquals(listOf("transcribe", "translate", "summarize"), capabilitiesFor(BlockKind.video).map { c -> c.id })
        assertEquals(listOf("translate", "summarize"), capabilitiesFor(BlockKind.text).map { c -> c.id })
        assertTrue(!capabilitiesFor(BlockKind.image).map { c -> c.id }.contains("transcribe"))
    }

    @Test
    fun `独立能力按类型分发 二级页内容能力 chips 拆入三级页`() {
        assertEquals(listOf("annotate", "classify", "scan_barcode"), standaloneFor(BlockKind.image).map { c -> c.id })
        // 2026-10-05：视频独立能力 = 切片一项——提取音轨升为「提取音频」首步骤，
        // 字幕导出由字幕产物卡「导出」承载，不再双入口。
        assertEquals(listOf("clip"), standaloneFor(BlockKind.video).map { c -> c.id })
        // 分析文本无人类 chip（2026-10-05 拍板）：facets 为机器维度（MCP/V2 聚类）——文本块无独立能力。
        assertTrue(standaloneFor(BlockKind.text).map { c -> c.id }.isEmpty())
        // 音频（2026-10-05 扩展）：切片共享——转写即出字幕产物卡（含导出）。
        assertEquals(listOf("clip"), standaloneFor(BlockKind.audio).map { c -> c.id })
    }
}
