package com.zzh.goodshare.ml

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Transformer
import com.zzh.goodshare.core.ai.AudioCodecProber
import com.zzh.goodshare.core.ai.AudioExportEngine
import com.zzh.goodshare.core.ai.ClipTrimmer
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 片段 trim 引擎（media3 Transformer 硬编导出；lib/ai/clip_reconstructor.dart 步骤①
 *  的 media-native P3 对位——libx264 软编退役）。ClippingConfiguration 定区间，
 *  音频-only 源同样走 Transformer（导 m4a）。失败返回 null（上层 R1 降级明说）。 */
class MediaClipTrimmer(private val appContext: Context) : ClipTrimmer {

    override fun trim(src: String, out: String, startMs: Long, endMs: Long): String? {
        val done = CountDownLatch(1)
        var error: Throwable? = null
        val mediaItem = MediaItem.Builder()
            .setUri(android.net.Uri.fromFile(File(src)))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build(),
            )
            .build()
        File(out).delete() // Transformer 拒绝覆写已存在文件
        // media3 Transformer 强制主线程访问——start 抛主 looper，回调亦在主线程，latch 等待
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val transformer = Transformer.Builder(appContext)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: androidx.media3.transformer.ExportResult) {
                    done.countDown()
                }

                override fun onError(composition: androidx.media3.transformer.Composition, result: androidx.media3.transformer.ExportResult, exportException: androidx.media3.transformer.ExportException) {
                    error = exportException
                    done.countDown()
                }
            })
            .build()
        main.post { transformer.start(mediaItem, out) }
        if (!done.await(120, TimeUnit.SECONDS)) {
            main.post { transformer.cancel() }
            return null
        }
        return if (error == null && File(out).exists() && File(out).length() > 0) out else null
    }
}

/** 音轨导出引擎（lib/media MediaBridge.exportAudio 对位）：
 *  **流复制**（MediaMuxer 逐样本搬移：aac→m4a 无损秒出；mp3→原始流拼接），
 *  装不下的编码回落重编码 m4a（AAC-LC 系统编码器）。 */
class MediaAudioExportEngine(private val appContext: Context) : AudioExportEngine {

    override fun export(input: String, out: String, format: String): Long? {
        return when (format) {
            "copy" -> streamCopy(input, out) ?: reencodeAac(input, out)
            "m4a" -> reencodeAac(input, out)
            else -> null // flac/wav 重编码随 E5 parity 批（设备编码器表约束，R1 文案在 :core）
        }
    }

    private fun streamCopy(input: String, out: String): Long? {
        File(out).parentFile?.mkdirs() // exports/ 目录（Dart _dir() mkdirs 职责对位）
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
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
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    // 流复制仅承接 muxer 可装容器：aac → m4a
                    if (MimeTypes.AUDIO_AAC == mime || mime.endsWith("/mp4a.40.2") || mime.endsWith("/mp4a.40.")) {
                        trackIndex = i
                        format = f
                        break
                    }
                }
            }
            if (trackIndex < 0 || format == null) return null
            extractor.selectTrack(trackIndex)
            muxer = MediaMuxer(out, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dst = muxer.addTrack(format)
            muxer.start()
            val info = MediaCodec.BufferInfo()
            val buf = ByteBuffer.allocate(1 shl 20)
            while (true) {
                val size = extractor.readSampleData(buf, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(dst, buf, info)
                extractor.advance()
            }
            muxer.stop()
            return File(out).length()
        } catch (e: Exception) {
            println("[AudioExport] stream copy failed: ${e.message}")
            return null
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }

    /** 重编码兜底：解码 → 系统 AAC-LC 编码器 → mp4/m4a 容器（MediaBridge 重编码对位）。 */
    private fun reencodeAac(input: String, out: String): Long? {
        File(out).parentFile?.mkdirs()
        val decoder = MediaMonoPcmDecoder(appContext)
        val raw = File.createTempFile("aex_", ".raw")
        try {
            val srcRate = decoder.decode(input, raw.absolutePath, null, null) ?: return null
            val pcmFrames = (raw.length() / 2).toInt()
            if (pcmFrames == 0) return null
            val codec = MediaCodec.createEncoderByType(MimeTypes.AUDIO_AAC)
            val fmt = MediaFormat.createAudioFormat(MimeTypes.AUDIO_AAC, 16000, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            var muxer: MediaMuxer? = null
            var track = -1
            var muxerStarted = false
            val pcm = java.io.DataInputStream(raw.inputStream())
            try {
                val info = MediaCodec.BufferInfo()
                var sawInEos = false
                var sawOutEos = false
                var framesFed = 0L
                val inBuf = ByteArray(4096)
                while (!sawOutEos) {
                    if (!sawInEos) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val ib = codec.getInputBuffer(inIdx)!!
                            ib.clear()
                            val n = pcm.read(inBuf, 0, minOf(inBuf.size, ib.capacity()))
                            if (n < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInEos = true
                            } else {
                                ib.put(inBuf, 0, n)
                                val pts = framesFed * 1_000_000L / 16000
                                framesFed += n / 2
                                codec.queueInputBuffer(inIdx, 0, n, pts, 0)
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIdx >= 0 -> {
                            val ob = codec.getOutputBuffer(outIdx)!!
                            if (info.size > 0 && muxerStarted) {
                                muxer!!.writeSampleData(track, ob, info)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) sawOutEos = true
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            muxer = MediaMuxer(out, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                            track = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                }
                return if (muxerStarted) File(out).length() else null
            } finally {
                codec.stop()
                codec.release()
                muxer?.release()
                pcm.close()
            }
        } catch (e: Exception) {
            println("[AudioExport] reencode failed: ${e.message}")
            return null
        } finally {
            raw.delete()
        }
    }

}

/** 音轨编码探测（首条音轨 mime → codec 名；lib/media audioCodecNameFromMime 对位）。 */
class MediaAudioCodecProber(private val appContext: Context) : AudioCodecProber {
    override fun probe(input: String): String? {
        val extractor = MediaExtractor()
        try {
            if (input.startsWith("content://") || input.startsWith("file://")) {
                extractor.setDataSource(appContext, android.net.Uri.parse(input), null)
            } else {
                extractor.setDataSource(input)
            }
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("audio/")) continue
                // mime → codec 名（media_toolkit.audioCodecNameFromMime 窄口径对位）
                return when {
                    mime.contains("mp4a") -> "aac"
                    mime.contains("flac") -> "flac"
                    mime.contains("opus") -> "opus"
                    mime.contains("vorbis") -> "vorbis"
                    mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
                    mime.contains("amr") -> "amr"
                    mime.contains("g711") -> "pcm"
                    mime.contains("raw") || mime.contains("pcm") -> "pcm_s16le"
                    else -> mime.substringAfter("audio/").lowercase()
                }
            }
            return null
        } catch (e: Exception) {
            println("[AudioProbe] probe failed: ${e.message}")
            return null
        } finally {
            extractor.release()
        }
    }
}
