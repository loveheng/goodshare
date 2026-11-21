package com.zzh.goodshare.ml

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zzh.goodshare.core.ai.AsrPipeline
import com.zzh.goodshare.core.ai.asrModelById
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** sherpa ASR 真机冒烟（T2.8 验收：一条音频转写冒烟）。
 *  模型经同源下载链在宿主侧取得后 adb push 到 external files（运行期正式链路为
 *  ModelManager 下载；此处以 push 供料避免测试内 213MB 网络拉取）。
 *  语音源 = 设备自带 TTS（zh-CN）合成——若设备无中文语音则回落定钟正弦波，
 *  断言管线机械面（解码→VAD→识别→diag）而非转写内容。 */
@RunWith(AndroidJUnit4::class)
class AsrSmokeTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun modelDir(): File {
        val m = asrModelById("paraformer-zh")!!
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "asr_models/${m.id}")
        // 冒烟前置：模型文件在位（宿主 adb push 供料）；缺文件时用 Assume 跳过并给出指引
        assumeTrue("模型未就位：${dir.path}（宿主 curl 后 adb push 供料，见 devlog T2.8）", dir.isDirectory && dir.listFiles()!!.size >= 2)
        return dir
    }

    /** 设备 TTS 合成中文语音（可能无语音数据 → 返回 null，调用方回落）。 */
    private fun synthesizeSpeech(text: String): File? {
        val out = File(context.cacheDir, "tts_smoke.wav")
        out.delete()
        val latch = java.util.concurrent.CountDownLatch(1)
        val done = booleanArrayOf(false)
        val tts = android.speech.tts.TextToSpeech(context) { status ->
            if (status != android.speech.tts.TextToSpeech.SUCCESS) latch.countDown()
        }
        try {
            tts.language = java.util.Locale.SIMPLIFIED_CHINESE
            tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    done[0] = true
                    latch.countDown()
                }

                override fun onError(utteranceId: String?) {
                    latch.countDown()
                }
            })
            val r = tts.synthesizeToFile(text, null, out, "smoke")
            if (r != android.speech.tts.TextToSpeech.SUCCESS) return null
            latch.await(30, java.util.concurrent.TimeUnit.SECONDS)
            return if (done[0] && out.exists() && out.length() > 1000) out else null
        } catch (e: Exception) {
            return null
        } finally {
            tts.shutdown()
        }
    }

    /** 定钟正弦波 16k WAV（机械面回落夹具：1kHz 纯音 3s + 前后静音）。 */
    private fun toneWav(): File {
        val f = File(context.cacheDir, "tone_smoke.wav")
        val rate = 16000
        val frames = rate * 3
        val data = java.nio.ByteBuffer.allocate(frames * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val env = if (i in rate until frames - rate) 0.6 else 0.0 // 中段有声、首尾静音
            val v = (Math.sin(2 * Math.PI * 1000 * i / rate) * env * 32767).toInt()
            data.putShort(v.toShort())
        }
        f.outputStream().use { fos ->
            val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            fun ascii(s: String) {
                for (ch in s) header.put(ch.code.toByte())
            }
            ascii("RIFF"); header.putInt(36 + frames * 2); ascii("WAVE"); ascii("fmt ")
            header.putInt(16); header.putShort(1); header.putShort(1); header.putInt(rate)
            header.putInt(rate * 2); header.putShort(2); header.putShort(16); ascii("data"); header.putInt(frames * 2)
            fos.write(header.array())
            fos.write(data.array())
        }
        return f
    }

    @Test
    fun asrPipelineTranscribesDeviceTtsSpeech() {
        val dir = modelDir()
        val pipeline = AsrPipeline(SherpaAsrNative()).apply {
            monoPcmDecoder = AsrPipeline.MonoPcmDecoder { input, out, s, e ->
                MediaMonoPcmDecoder(context).decode(input, out, s, e)
            }
        }
        // 冒烟语音：优先设备 TTS 合成（真实语音）；无 TTS 回落定钟正弦波（仅机械面断言）
        val spoken = "拾贝原生转写冒烟测试，今天天气不错。"
        val ttsWav = synthesizeSpeech(spoken)
        val fixture = ttsWav ?: toneWav()
        val vadAsset = File(context.filesDir, "silero_vad_v5.onnx")
        if (!vadAsset.exists()) {
            context.assets.open("models/silero_vad_v5.onnx").use { ins ->
                vadAsset.outputStream().use { ins.copyTo(it) }
            }
        }
        val result = pipeline.transcribeToCues(
            fixture.absolutePath,
            asrModelById("paraformer-zh")!!,
            dir.absolutePath,
            vadAsset.absolutePath,
        )
        // 机械面（恒断言）：无 error、diag 带体检数据（时长/峰值/RMS）
        assertTrue("转写报错：${result.error}", result.error == null)
        assertTrue("diag 缺体检数据：${result.diag}", result.diag?.contains("时长") == true)
        if (ttsWav != null) {
            // 真实语音：转写应产出可用文本（TTS 中文被中文模型识别）
            val cues = result.cues
            assertNotNull("语音输入应产出 cue 列表", cues)
            val text = cues!!.joinToString("") { c -> c.text }
            assertTrue("转写文本过短：$text", text.length >= 4)
            assertTrue(
                "转写内容与 TTS 脚本不符：$text",
                listOf("拾贝", "冒烟", "测试", "天气", "不错").any { text.contains(it) },
            )
        }
        // 回落路径（无 TTS）：机械面已断言（error null + diag），内容不判（纯音无语音语义）
        pipeline.dispose()
    }
}
