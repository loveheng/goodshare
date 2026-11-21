package com.zzh.goodshare.ml

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.k2fsa.sherpa.onnx.WaveReader
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.zzh.goodshare.core.ai.AsrModel
import com.zzh.goodshare.core.ai.asrModelById
import com.zzh.goodshare.core.ai.SherpaOfflineRecognizer
import com.zzh.goodshare.core.ai.SherpaStream
import com.zzh.goodshare.core.ai.SherpaSpeechSegment
import com.zzh.goodshare.core.ai.SherpaVad
import com.zzh.goodshare.core.ai.SherpaWave
import com.zzh.goodshare.core.ai.SherpaNative
import com.zzh.goodshare.core.ai.VadParams
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Sherpa-ONNX 原生绑定（AAR 1.13.8 = Dart 插件同引擎同版本，方案 B 同源口径）。
 *  逐字对位 lib/ai/asr.dart _buildRecognizer：modelType 显式赋值（2026-10-08 修——
 *  留空时识别器建不出对应模型族 impl，表现为「模型跑完但零输出」），numThreads=2。 */
class SherpaAsrNative : SherpaNative {

    override fun readWave(path: String): SherpaWave {
        val w = WaveReader.readWave(path)
        return object : SherpaWave {
            override val sampleRate: Int = w.sampleRate
            override val samples: FloatArray = w.samples
        }
    }

    override fun createRecognizer(modelId: String, dir: String): SherpaOfflineRecognizer {
        val model = asrModelById(modelId) ?: throw IllegalStateException("unknown asr model: $modelId")
        fun file(name: String) = "${dir.trimEnd('/')}/$name"

        // modelType 显式给出；取值与 sherpa 官方命名一致（'sense_voice' 带下划线）
        val modelConfig: OfflineModelConfig = when (model.modelType) {
            "whisper" -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = file("small-encoder.int8.onnx"),
                    decoder = file("small-decoder.int8.onnx"),
                    language = "auto",
                    task = "transcribe",
                ),
                tokens = file("small-tokens.txt"),
                modelType = "whisper",
                numThreads = 2,
            )
            "sensevoice" -> OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = file("model.int8.onnx"),
                    language = "auto",
                    useInverseTextNormalization = true,
                ),
                tokens = file("tokens.txt"),
                modelType = "sense_voice",
                numThreads = 2,
            )
            else -> OfflineModelConfig(
                paraformer = OfflineParaformerModelConfig(model = file("model.int8.onnx")),
                tokens = file("tokens.txt"),
                modelType = "paraformer",
                numThreads = 2,
            )
        }
        val recognizer = OfflineRecognizer(
            null,
            OfflineRecognizerConfig(
                featConfig = com.k2fsa.sherpa.onnx.FeatureConfig(),
                modelConfig = modelConfig,
            ),
        )
        return object : SherpaOfflineRecognizer {
            override fun createStream(): SherpaStream {
                val s = recognizer.createStream()
                return object : SherpaStream {
                    override fun acceptWaveform(samples: FloatArray, sampleRate: Int) = s.acceptWaveform(samples, sampleRate)
                    override fun free() = s.release()
                }
            }

            override fun decode(stream: SherpaStream) {
                @Suppress("UNCHECKED_CAST")
                recognizer.decode((stream as AarStream).raw)
            }

            override fun getResultText(stream: SherpaStream): String =
                recognizer.getResult((stream as AarStream).raw).text

            override fun free() = recognizer.release()
        }
    }

    override fun createVad(modelPath: String, sampleRate: Int, params: VadParams): SherpaVad {
        // assetManager=null → model 字段按文件路径读取（silero_vad_v5 自 assets 解出到私有目录）
        val vad = Vad(
            null,
            VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = modelPath,
                    threshold = params.threshold,
                    minSilenceDuration = params.minSilenceDuration,
                    minSpeechDuration = params.minSpeechDuration,
                    windowSize = params.windowSize,
                    maxSpeechDuration = params.maxSpeechDuration,
                ),
                sampleRate = sampleRate,
            ),
        )
        return object : SherpaVad {
            override fun acceptWaveform(samples: FloatArray) = vad.acceptWaveform(samples)
            override fun flush() = vad.flush()
            override fun isEmpty(): Boolean = vad.empty()
            override fun front(): SherpaSpeechSegment {
                val seg = vad.front()
                return object : SherpaSpeechSegment {
                    override val start: Int = seg.start
                    override val samples: FloatArray = seg.samples
                }
            }
            override fun pop() = vad.pop()
            override fun free() = vad.release()
        }
    }
}

/** AarStream 载体（解包 sherpa OfflineStream 供 decode/getResult 用）。 */
class AarStream(val raw: com.k2fsa.sherpa.onnx.OfflineStream) : SherpaStream {
    override fun acceptWaveform(samples: FloatArray, sampleRate: Int) = raw.acceptWaveform(samples, sampleRate)
    override fun free() = raw.release()
}

/** 音频/视频 → 单声道 s16le raw PCM 解码（MediaExtractor+MediaCodec；lib/media/media_toolkit.dart
 *  的原生侧对位——decodeMonoPcm 通道原语）。startMs/endMs 供切片区间（clip 任务）。
 *  返回源采样率，失败 null（无音轨 / 冷门格式 / 损坏——上层按 R1 给可行动文案）。 */
class MediaMonoPcmDecoder(private val appContext: Context) {

    fun decode(input: String, outputRawPcm: String, startMs: Long?, endMs: Long?): Int? {
        val extractor = MediaExtractor()
        val out = File(outputRawPcm)
        try {
            if (input.startsWith("content://") || input.startsWith("file://")) {
                extractor.setDataSource(appContext, android.net.Uri.parse(input), null)
            } else {
                extractor.setDataSource(input)
            }
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return null // 无音轨
            extractor.selectTrack(trackIndex)
            if (startMs != null && startMs > 0) {
                extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            val endUs = endMs?.times(1000)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            try {
                out.outputStream().use { fos ->
                    val info = MediaCodec.BufferInfo()
                    var sawInputEos = false
                    var sawOutputEos = false
                    while (!sawOutputEos) {
                        if (!sawInputEos) {
                            val inIdx = codec.dequeueInputBuffer(10_000)
                            if (inIdx >= 0) {
                                val ib = codec.getInputBuffer(inIdx)!!
                                val size = extractor.readSampleData(ib, 0)
                                if (size < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    sawInputEos = true
                                } else {
                                    val pts = extractor.sampleTime
                                    if (endUs != null && pts > endUs) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        sawInputEos = true
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, size, pts, 0)
                                        extractor.advance()
                                    }
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                        when {
                            outIdx >= 0 -> {
                                val ob = codec.getOutputBuffer(outIdx)!!
                                if (info.size > 0) {
                                    // 下混单声道（s16 交错 → 均值），与 Dart 侧原生解码同口径
                                    val shortBuf = ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val frames = info.size / 2 / channels
                                    val mono = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
                                    shortBuf.position(info.offset / 2)
                                    for (f in 0 until frames) {
                                        var acc = 0
                                        for (c in 0 until channels) acc += shortBuf.get()
                                        mono.putShort((acc.toFloat() / channels).toInt().toShort())
                                    }
                                    fos.write(mono.array())
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOutputEos = true
                            }
                            outIdx == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> {}
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {}
                            else -> if (!sawInputEos) {} // TRY_AGAIN_LATER
                        }
                    }
                }
                return if (out.length() >= 2) sampleRate else null
            } finally {
                codec.stop()
                codec.release()
            }
        } catch (e: Exception) {
            println("[MediaMonoPcm] decode failed: $e")
            return null
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }
}
