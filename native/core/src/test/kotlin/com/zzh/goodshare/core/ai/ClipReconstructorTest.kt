package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.model.ClipSegment
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.K_CLIP_STATUS_DONE
import com.zzh.goodshare.core.model.K_CLIP_STATUS_FAILED
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** 切片处理重建器对拍（T2.8b；test/video_clips_test.dart 动作层组的 clip 通道续 + 三段串行语义）。
 *  trimmer/pipeline 用假实现钉编排语义（真机面由 MediaClipEnginesTest 实跑）。 */
class ClipReconstructorTest {

    private class FakePipeline(private val cues: List<AsrCue>?) : AsrPipeline(object : SherpaNative {
        override fun readWave(path: String): SherpaWave = object : SherpaWave {
            override val sampleRate = 16000
            override val samples = FloatArray(0)
        }
        override fun createRecognizer(modelId: String, dir: String): SherpaOfflineRecognizer =
            throw UnsupportedOperationException()
        override fun createVad(modelPath: String, sampleRate: Int, params: VadParams): SherpaVad =
            throw UnsupportedOperationException()
    }) {
        init {
            // clip 步骤②在 transcribe 前先做区间解码——桩写一个 raw 占位并回报采样率
            monoPcmDecoder = MonoPcmDecoder { _, out, _, _ ->
                File(out).writeBytes(byteArrayOf(0, 0, 0, 0)); 16000
            }
        }
        override fun transcribeToCues(audioPath: String, model: AsrModel, modelDir: String, vadPath: String?): AsrCueResult {
            return AsrCueResult(cues = cues, diag = "时长 1.5s、峰值 0.600、RMS 0.100")
        }
    }

    private fun manager(dir: String): AsrModelManager {
        // 目录预置**稀疏**模型文件（isDownloaded 按目录表字节数校验——16 字节桩过不了门禁）
        val m = ASR_MODELS.first()
        val d = File(dir, "asr_models/${m.id}").apply { mkdirs() }
        for (e in m.files) {
            java.io.RandomAccessFile(File(d, e.key), "rw").use { it.setLength(e.value.size) }
        }
        return AsrModelManager(FakePrefs(), docsDir = dir)
    }

    private class FakePrefs : PreferencesPort {
        val map = linkedMapOf<String, Any?>()
        override fun getBool(key: String): Boolean? = map[key] as? Boolean
        override fun setBool(key: String, value: Boolean) {
            map[key] = value
        }
        override fun getString(key: String): String? = map[key] as? String
        override fun setString(key: String, value: String) {
            map[key] = value
        }
    }

    private fun input(action: String): ReconstructInput {
        // 源文件必须真实在位（早退分支「视频源文件缺失」由独立用例专门钉）
        File("/tmp/gs_clip_fixture.mp4").writeBytes(byteArrayOf(1, 2, 3, 4))
        return ReconstructInput(
            itemId = "i1", itemType = "video", rawContent = "原始正文", humanMd = "既有正文",
            rawFilePath = "/tmp/gs_clip_fixture.mp4", taskAction = action,
        )
    }

    @Test
    fun `非法动作拒 绑定 note`() {
        val docs = File("/tmp/clip_t1").apply { deleteRecursively(); mkdirs() }
        val r = ClipReconstructor(
            docsDir = docs.absolutePath, trimmer = { _, _, _, _ -> null },
            models = manager(docs.absolutePath), pipeline = FakePipeline(emptyList()), cacheDir = "/tmp",
        ).reconstruct(input("clip:非法"))
        assertEquals("既有正文", r.humanMd, "失败路径回传条目既有文本")
        assertTrue(r.note!!.contains("切片任务动作非法"))
    }

    @Test
    fun `全步骤成功 clip 段 done 且文本产出`() {
        val docs = File("/tmp/clip_t2").apply { deleteRecursively(); mkdirs() }
        // 步骤①trimmer 假实现写出文件；步骤②fake pipeline 产出 cue
        val r = ClipReconstructor(
            docsDir = docs.absolutePath,
            trimmer = { _, out, _, _ -> File(out).writeBytes(byteArrayOf(1)); out },
            models = manager(docs.absolutePath),
            pipeline = FakePipeline(listOf(AsrCue(start = 0.0, duration = 1.5, text = "区间语音文本"))),
            cacheDir = "/tmp",
        ).reconstruct(input("clip:1000-2500:et"))
        val seg = r.clip!!
        assertEquals(K_CLIP_STATUS_DONE, seg.status)
        assertEquals("clip_segments/i1.1000-2500.mp4", seg.clipPath)
        assertEquals("区间语音文本", seg.text)
        assertNull(seg.note)
        assertEquals("既有正文", r.humanMd, "切片不触碰 human_md（rawEcho 保护）")
        assertTrue(File(docs, "clip_segments/i1.1000-2500.mp4").exists())
    }

    @Test
    fun `摘要步宿主占位 note 与部分失败 failed`() {
        val docs = File("/tmp/clip_t3").apply { deleteRecursively(); mkdirs() }
        // 仅 summary 步（无 extract/transcribe 产物）→ failed + 宿主占位文案
        val r = ClipReconstructor(
            docsDir = docs.absolutePath, trimmer = { _, _, _, _ -> null },
            models = manager(docs.absolutePath), pipeline = FakePipeline(emptyList()), cacheDir = "/tmp",
        ).reconstruct(input("clip:0-5000:s"))
        val seg = r.clip!!
        assertEquals(K_CLIP_STATUS_FAILED, seg.status)
        assertTrue(seg.note!!.contains("摘要需端侧大模型（已拆至 AI 宿主 App）"))
    }

    @Test
    fun `模型吐标点 cue 未识别出语音内容 体检数据进 note R1`() {
        // cues 非空但全标点（usableCues 丢纯标点后为空）→ 走 R1 专属文案分支
        val docs = File("/tmp/clip_t4").apply { deleteRecursively(); mkdirs() }
        val r = ClipReconstructor(
            docsDir = docs.absolutePath,
            trimmer = { _, out, _, _ -> File(out).writeBytes(byteArrayOf(1)); out },
            models = manager(docs.absolutePath),
            pipeline = FakePipeline(listOf(AsrCue(start = 0.0, duration = 1.0, text = "。"))),
            cacheDir = "/tmp",
        ).reconstruct(input("clip:1000-2500:t"))
        val seg = r.clip!!
        assertEquals(K_CLIP_STATUS_FAILED, seg.status)
        assertTrue(seg.note!!.contains("区间未识别出语音内容"))
        assertTrue(seg.note!!.contains("音频体检"), "diag 必须可感知（R1）")
        // 注：clip 通道的 Dart 实然 note 无「模型首条原始输出」尾串（那是 asr_reconstructor 口径）
    }

    @Test
    fun `源缺失 clip 段 failed 不清 human_md`() {
        val docs = File("/tmp/clip_t5").apply { deleteRecursively(); mkdirs() }
        val input = ReconstructInput(
            itemId = "i1", itemType = "video", rawContent = "原始正文", humanMd = "既有正文",
            rawFilePath = "/tmp/no_such_video.mp4", taskAction = "clip:0-5000:e",
        )
        val r = ClipReconstructor(
            docsDir = docs.absolutePath, trimmer = { _, _, _, _ -> null },
            models = manager(docs.absolutePath), pipeline = FakePipeline(emptyList()), cacheDir = "/tmp",
        ).reconstruct(input)
        val seg = r.clip!!
        assertEquals(K_CLIP_STATUS_FAILED, seg.status)
        assertTrue(seg.note!!.contains("视频源文件缺失"))
        assertEquals("既有正文", r.humanMd)
    }
}

private fun FakePrefs() = object : PreferencesPort {
    val map = linkedMapOf<String, Any?>()
    override fun getBool(key: String): Boolean? = map[key] as? Boolean
    override fun setBool(key: String, value: Boolean) {
        map[key] = value
    }
    override fun getString(key: String): String? = map[key] as? String
    override fun setString(key: String, value: String) {
        map[key] = value
    }
}
