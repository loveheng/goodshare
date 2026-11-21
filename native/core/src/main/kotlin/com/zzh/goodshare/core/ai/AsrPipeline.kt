package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.media.resamplePcmFileToWav16k
import com.zzh.goodshare.core.media.waveStats
import java.io.File

/** Sherpa 原生绑定端口（sherpa-onnx C/Kotlin API 的 :core 抽象；MLKit 同款端口化，
 *  :app 以 com.k2fsa.sherpa.onnx（AAR，与 Dart 插件同版本 1.13.8）实现）。
 *  逐字段对位 lib/ai/asr.dart worker 的 FFI 面。 */
interface SherpaWave {
    val sampleRate: Int
    val samples: FloatArray
}

interface SherpaStream {
    fun acceptWaveform(samples: FloatArray, sampleRate: Int)
    fun free()
}

interface SherpaOfflineRecognizer {
    fun createStream(): SherpaStream
    fun decode(stream: SherpaStream)
    fun getResultText(stream: SherpaStream): String
    fun free()
}

interface SherpaSpeechSegment {
    /** 段起始（采样点索引，时间轴 = start / sampleRate，与模型无关）。 */
    val start: Int
    val samples: FloatArray
}

interface SherpaVad {
    fun acceptWaveform(samples: FloatArray)
    fun flush()
    fun isEmpty(): Boolean
    fun front(): SherpaSpeechSegment
    fun pop()
    fun free()
}

/** VAD 参数（asr-subtitle.md §4 定档：阈值/静音/最短/最长/窗长，契约面）。 */
data class VadParams(
    val threshold: Float = 0.2f,
    val minSilenceDuration: Float = 0.25f,
    val minSpeechDuration: Float = 0.25f,
    val maxSpeechDuration: Float = 5f,
    val windowSize: Int = 512,
    val bufferSizeInSeconds: Int = 100,
)

interface SherpaNative {
    fun readWave(path: String): SherpaWave

    /** 按模型族构造 recognizer（paraformer/sensevoice/whisper 分支配置归实现侧，
     *  文件布局与 AsrModels 目录一致；numThreads=2 / modelType 显式赋值——2026-10-08 修）。 */
    fun createRecognizer(modelId: String, dir: String): SherpaOfflineRecognizer

    fun createVad(modelPath: String, sampleRate: Int, params: VadParams): SherpaVad
}

/** [AsrPipeline] 的返回：cue 列表 / 纯文本 / 失败原因 / 音频体检数据（lib/ai/asr.dart _AsrJobResult 逐字）。
 *  三字段正交：cues/text 非空即成功（cues 空列表=无语音段）；error 非空即失败；diag 恒带回体检。 */
class AsrCueResult(
    val cues: List<AsrCue>? = null,
    val text: String? = null,
    val error: String? = null,
    val diag: String? = null,
)

/** 16k 波形体检 + 兜底识别的离线转写管线（lib/ai/asr.dart worker 逐字移植；isolate 机制
 *  → 同步调用，调用方放后台线程——QueueConsumer 消费线程即后台）。
 *  - 双通道：`transcribe` 纯文本（无 VAD）；`transcribeToCues` 走 VAD 分段（时间轴来自
 *    SpeechSegment.start / sampleRate，sherpa 官方 generate-subtitles.py 统一路线）；
 *  - 音频体检 + 兜底识别（2026-10-08）：「VAD 通道无可用文本但波形有声」时整段直识别兜一次。 */
open class AsrPipeline(private val sherpa: SherpaNative) {

    /** recognizer 缓存：模型/目录一致则复用，否则释放重建。 */
    private var rec: SherpaOfflineRecognizer? = null
    private var recModelId: String? = null
    private var recDir: String? = null

    private fun recognizer(modelId: String, dir: String): SherpaOfflineRecognizer {
        if (rec == null || recModelId != modelId || recDir != dir) {
            rec?.free()
            rec = sherpa.createRecognizer(modelId, dir)
            recModelId = modelId
            recDir = dir
        }
        return rec!!
    }

    fun dispose() {
        rec?.free()
        rec = null
        recModelId = null
        recDir = null
    }

    /** 对 [audioPath] 执行离线转写。成功返回 trim 后非空文本，失败返回 null。 */
    fun transcribe(audioPath: String, model: AsrModel, modelDir: String): String? {
        val r = run(audioPath, model.id, modelDir) ?: return null
        if (r.error != null) return null
        return r.text
    }

    /** 转写并产出字幕 cue（VAD 分段）：音频或视频输入皆可（视频经同一 wav16k 抽音轨）。 */
    open fun transcribeToCues(audioPath: String, model: AsrModel, modelDir: String, vadPath: String?): AsrCueResult {
        if (vadPath == null) {
            println("[AsrEngine] vad model unavailable, cues channel skipped")
            return AsrCueResult(error = "VAD 模型解出失败（字幕分段通道不可用）")
        }
        val r = run(audioPath, model.id, modelDir, vadPath) ?: return AsrCueResult(error = "音频解码/重采样失败（格式不支持或文件损坏）")
        if (r.error != null) return AsrCueResult(error = "转写引擎报错：${r.error}", diag = r.diag)
        val raw = r.cues
        if (raw == null || raw.isEmpty()) {
            return AsrCueResult(error = "模型未产出结果（${r.diag ?: "无体检数据"}）", diag = r.diag)
        }
        return AsrCueResult(cues = raw, diag = r.diag)
    }

    private fun run(audioPath: String, modelId: String, modelDir: String, vadPath: String? = null): AsrCueResult? {
        // content:// 引用模式条目：跨进程 URI 由原生侧解码数据源承载——放行给解码器判断可达性。
        val isUri = audioPath.startsWith("content://") || audioPath.startsWith("file://")
        if (!isUri && !File(audioPath).exists()) {
            println("[AsrEngine] audio not found: $audioPath")
            return null
        }
        // 1) 解码为 16k 单声道 WAV（MediaCodec 解码 + 多相重采样；临时文件用后即删）
        val ts = System.nanoTime()
        val wav = File.createTempFile("asr_${modelId}_${ts}_", ".wav")
        try {
            val raw = File(wav.parentFile, wav.name + ".raw")
            try {
                val decodedRate = decodeToMonoPcm(audioPath, raw.absolutePath)
                val ok = decodedRate != null &&
                    resamplePcmFileToWav16k(rawPath = raw.absolutePath, wavPath = wav.absolutePath, srcRate = decodedRate)
                if (!ok) {
                    println("[AsrEngine] decode/resample failed: $audioPath")
                    return null
                }
            } finally {
                raw.delete()
            }
            // 2) 识别（同步 JNI；decode 段放在 :app 引擎实现的内部）
            return workerTranscribe(wav.absolutePath, modelId, modelDir, vadPath)
        } catch (e: Exception) {
            println("[AsrEngine] transcribe failed: $e")
            return null
        } finally {
            wav.delete()
        }
    }

    /** 音频 → 单声道 raw PCM 解码端口（MediaExtractor+MediaCodec 承载，:app 实现；
     *  对位 Dart 侧原生 decodeMonoPcm——content:// URI 由实现侧 ContentResolver 判断可达性）。 */
    fun interface MonoPcmDecoder {
        /** 成功返回源采样率（info.sampleRate），失败返回 null。 */
        fun decode(input: String, outputRawPcm: String, startMs: Long?, endMs: Long?): Int?
    }

    var monoPcmDecoder: MonoPcmDecoder? = null

    private fun decodeToMonoPcm(input: String, outputRawPcm: String): Int? {
        val decoder = monoPcmDecoder ?: return null
        val rate = decoder.decode(input, outputRawPcm, null, null) ?: return null
        val raw = File(outputRawPcm)
        return if (raw.exists() && raw.length() >= 2 && rate > 0) rate else null
    }

    private fun workerTranscribe(wavPath: String, modelId: String, modelDir: String, vadPath: String?): AsrCueResult? {
        var text: String? = null
        var cues: List<AsrCue>? = null
        var diag: String? = null
        try {
            val r = recognizer(modelId, modelDir)
            val wave = sherpa.readWave(wavPath)
            if (wave.sampleRate <= 0 || wave.samples.isEmpty()) {
                throw IllegalStateException("empty/corrupt wav")
            }
            val stats = waveStats(wave.sampleRate, wave.samples)
            diag = "$stats（采样率 ${wave.sampleRate}Hz）"
            if (vadPath != null) {
                // VAD 分段通道：时间轴来自 SpeechSegment.start（采样点索引），与模型无关
                val vad = sherpa.createVad(vadPath, wave.sampleRate, VadParams())
                try {
                    val list = mutableListOf<AsrCue>()
                    // 逐窗喂入（官方 generate-subtitles.py 口径）：一次性 acceptWaveform 整段
                    // 长音频会顶爆环形缓冲；尾部不足一窗的余量交给 flush 收尾。
                    val win = 512
                    val n = wave.samples.size
                    var i = 0
                    while (i + win <= n) {
                        vad.acceptWaveform(wave.samples.copyOfRange(i, i + win))
                        i += win
                    }
                    vad.flush()
                    var segments = 0
                    var withText = 0
                    while (!vad.isEmpty()) {
                        val seg = vad.front()
                        if (seg.samples.isEmpty()) break
                        segments++
                        val stream = r.createStream()
                        try {
                            stream.acceptWaveform(seg.samples, wave.sampleRate)
                            r.decode(stream)
                            val t = r.getResultText(stream).trim()
                            if (t.isNotEmpty()) {
                                withText++
                                list.add(
                                    AsrCue(
                                        start = seg.start.toDouble() / wave.sampleRate,
                                        duration = seg.samples.size.toDouble() / wave.sampleRate,
                                        text = t,
                                    ),
                                )
                            }
                        } finally {
                            stream.free()
                        }
                        // 必须弹出队首：front() 只取不移除，缺少 pop() 会对同一段反复 decode 死循环。
                        vad.pop()
                    }
                    // 兜底：VAD 通道「零分段」或「分段全吐标点」但波形确实有声（峰值 ≥0.01）→
                    // 整段直识别一次再判。上限 5 分钟：超长音频整段喂会长时间占住 worker。
                    if (noUsableCue(list) && stats.peak >= 0.01 && stats.durationSec <= 300) {
                        val stream = r.createStream()
                        try {
                            stream.acceptWaveform(wave.samples, wave.sampleRate)
                            r.decode(stream)
                            val t = r.getResultText(stream).trim()
                            if (t.isNotEmpty()) {
                                list.clear()
                                list.add(AsrCue(start = 0.0, duration = stats.durationSec, text = t))
                            }
                        } finally {
                            stream.free()
                        }
                    }
                    cues = list
                    diag = "$stats、VAD $segments 段（有文本 $withText 段）"
                } finally {
                    vad.free()
                }
            } else {
                // 纯文本通道（无 VAD，既有行为不变）
                val stream = r.createStream()
                try {
                    stream.acceptWaveform(wave.samples, wave.sampleRate)
                    r.decode(stream)
                    text = r.getResultText(stream).trim()
                } finally {
                    stream.free()
                }
            }
        } catch (e: Exception) {
            return AsrCueResult(cues = cues, error = "$e", diag = diag)
        }
        return AsrCueResult(cues = cues, text = text, error = null, diag = diag)
    }

    companion object {
        /** cue 载荷里是否**没有**任何含实义字符的条目（空 / 全标点都算没有）。 */
        fun noUsableCue(cues: List<AsrCue>): Boolean =
            cues.none { c -> hasSubstantiveText(c.text) }
    }
}
