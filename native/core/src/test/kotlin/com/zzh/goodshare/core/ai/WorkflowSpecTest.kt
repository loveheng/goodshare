package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.data.BlockArtifactKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** WorkflowSpec 纯函数对拍（test/block_artifacts_test.dart WorkflowSpec 组 7 例镜像，T2.1；
 *  §3.3 可用性判定 + 四类 spec 产物面）。 */
class WorkflowSpecTest {

    @Test
    fun `视频 spec 四步 提取音频升回首步骤`() {
        val s = workflowFor(BlockKind.video)
        // 提取音频恢复为显式用户步骤，排在转写之前
        assertEquals(listOf("extract_audio", "transcribe", "translate", "summarize"), s.steps.map { e -> e.id })
        // 提取音频产 audio_file；转写仍一步双产物：转写文本 + 字幕
        assertEquals(setOf(BlockArtifactKind.AUDIO_FILE), s.steps.first().produces)
        assertEquals(setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE), s.steps[1].produces)
    }

    @Test
    fun `视频转写不再顺带产音轨 audio_file 由提取音频步骤独占`() {
        val s = workflowFor(BlockKind.video)
        val transcribe = s.steps[1]
        // 转写 extraKinds 已摘除 audio_file：不再孤儿产物、锚点不误判
        assertTrue(transcribe.extraKinds.isEmpty())
        assertEquals(setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE), transcribe.produces)
        // 音频块无提取音频步骤（本即音频）
        assertFalse(workflowFor(BlockKind.audio).steps.map { e -> e.id }.contains("extract_audio"))
    }

    @Test
    fun `availabilityOf 空产物 链首 ready 翻译 locked`() {
        val s = workflowFor(BlockKind.image)
        assertEquals(WorkflowStepAvailability.ready, availabilityOf(s.steps[0], emptySet()))
        assertEquals(WorkflowStepAvailability.locked, availabilityOf(s.steps[1], emptySet())) // translate 消费 ocr_text
    }

    @Test
    fun `availabilityOf 消费源任一满足即 ready`() {
        val s = workflowFor(BlockKind.audio)
        val translate = s.steps[1]
        assertEquals(WorkflowStepAvailability.ready, availabilityOf(translate, setOf(BlockArtifactKind.SUBTITLE)))
        assertEquals(WorkflowStepAvailability.ready, availabilityOf(translate, setOf(BlockArtifactKind.TRANSCRIPT)))
        assertEquals(
            WorkflowStepAvailability.locked,
            availabilityOf(translate, setOf(BlockArtifactKind.OCR_TEXT)),
            "备选源集合外的产物不满足",
        )
    }

    @Test
    fun `availabilityOf produces 全存在 done 可重跑覆盖`() {
        val s = workflowFor(BlockKind.audio)
        val transcribe = s.steps[0]
        assertEquals(
            WorkflowStepAvailability.done,
            availabilityOf(transcribe, setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE)),
        )
        assertEquals(
            WorkflowStepAvailability.ready,
            availabilityOf(transcribe, setOf(BlockArtifactKind.TRANSCRIPT)),
            "双产物缺一 = 未完成（一步双产物原子性）",
        )
    }

    @Test
    fun `availableSources 返回备选源交已有产物`() {
        val s = workflowFor(BlockKind.audio)
        val translate = s.steps[1]
        assertEquals(listOf(BlockArtifactKind.TRANSCRIPT), availableSources(translate, setOf(BlockArtifactKind.TRANSCRIPT)))
        assertEquals(
            2,
            availableSources(translate, setOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE)).size,
        )
        assertTrue(availableSources(translate, emptySet()).isEmpty())
    }

    @Test
    fun `textSpec 条目级步骤 produces 空 恒 ready`() {
        val s = workflowFor(BlockKind.text)
        for (step in s.steps) {
            assertTrue(step.produces.isEmpty())
            assertEquals(WorkflowStepAvailability.ready, availabilityOf(step, emptySet()))
        }
    }
}
