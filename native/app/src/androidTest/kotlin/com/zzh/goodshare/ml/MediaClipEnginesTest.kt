package com.zzh.goodshare.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 片段 trim 与音轨提取真机冒烟（T2.8b：media3 Transformer 硬编 + MediaMuxer 流复制）。
 *  夹具真机自产：MediaCodec avc 编码器合成视频（2s 彩帧）、AAC 编码器合成 m4a（2s 纯音）。 */
@RunWith(AndroidJUnit4::class)
class MediaClipEnginesTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** 真机合成 video-only mp4（~2s，30fps 节奏，色变帧；Surface 输入模式 PTS 随渲染时钟）。
     *  返回 (文件, 实测毫秒时长)。 */
    private fun makeVideoFixture(): Pair<File, Long> {
        val out = File(context.cacheDir, "video_fixture.mp4")
        out.delete()
        val width = 320
        val height = 240
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 800_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = codec.createInputSurface()
        codec.start()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()
        val frames = 60
        var frame = 0
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        try {
            // Surface 输入模式：喂帧走 lockCanvas（禁 dequeueInputBuffer），EOS 走 signalEndOfInputStream；
            // PTS 随渲染时钟 → 逐帧 pacing 撑出真实时长
            while (frame < frames) {
                canvas.drawColor(if (frame % 2 == 0) Color.BLUE else Color.RED)
                val p = Paint()
                p.textSize = 40f
                p.color = Color.WHITE
                canvas.drawText("f$frame", 20f, 60f, p)
                surface.lockCanvas(null)?.let { c ->
                    c.drawBitmap(bitmap, 0f, 0f, null)
                    surface.unlockCanvasAndPost(c)
                }
                frame++
                Thread.sleep(33)
                var outIdx = codec.dequeueOutputBuffer(info, 10_000)
                while (outIdx >= 0) {
                    if (info.size > 0) {
                        if (!muxerStarted) {
                            track = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        val ob = codec.getOutputBuffer(outIdx)!!
                        muxer.writeSampleData(track, ob, info)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    outIdx = codec.dequeueOutputBuffer(info, 0)
                }
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && !muxerStarted) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
            }
            codec.signalEndOfInputStream()
            var eosOut = codec.dequeueOutputBuffer(info, 30_000)
            while (eosOut != MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (eosOut >= 0) {
                    if (!muxerStarted) {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    if (info.size > 0) {
                        val ob = codec.getOutputBuffer(eosOut)!!
                        muxer.writeSampleData(track, ob, info)
                    }
                    codec.releaseOutputBuffer(eosOut, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
                eosOut = codec.dequeueOutputBuffer(info, 10_000)
            }
            muxer.stop()
            assertTrue("视频夹具为空", out.length() > 0)
            // 实测时长（MediaExtractor）
            val ex = MediaExtractor()
            var durMs = 0L
            try {
                ex.setDataSource(out.absolutePath)
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    if (f.containsKey(MediaFormat.KEY_DURATION)) {
                        durMs = maxOf(durMs, f.getLong(MediaFormat.KEY_DURATION) / 1000)
                    }
                }
            } finally {
                ex.release()
            }
            return out to durMs
        } finally {
            bitmap.recycle()
            surface.release()
            codec.stop()
            codec.release()
            muxer.release()
        }
    }

    /** 真机合成 audio 源（2s 纯音装 WAV 容器——raw PCM 不可 demux，重编码输入需容器）。 */
    private fun makeAudioSourceFixture(): File {
        val rate = 16000
        val frames = rate * 2
        val data = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            data.putShort((Math.sin(2 * Math.PI * 440 * i / rate) * 12000).toInt().toShort())
        }
        val wav = File(context.cacheDir, "tone_fixture.wav")
        wav.outputStream().use { fos ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            fun ascii(x: String) {
                for (ch in x) header.put(ch.code.toByte())
            }
            ascii("RIFF"); header.putInt(36 + frames * 2); ascii("WAVE"); ascii("fmt ")
            header.putInt(16); header.putShort(1); header.putShort(1); header.putInt(rate)
            header.putInt(rate * 2); header.putShort(2); header.putShort(16); ascii("data"); header.putInt(frames * 2)
            fos.write(header.array())
            fos.write(data.array())
        }
        return wav
    }

    @Test
    fun clipTrimmerCutsVideoSegment() {
        val (fixture, durMs) = makeVideoFixture()
        val out = File(context.cacheDir, "clip_out.mp4")
        out.delete()
        // 区间取源中段 25%~75%（夹具 PTS 随渲染时钟，绝对区间随时长浮动）
        val start = durMs / 4
        val end = durMs * 3 / 4
        val trimmed: String? = MediaClipTrimmer(context).trim(fixture.absolutePath, out.absolutePath, start, end)
        assertNotNull("片段导出失败", trimmed)
        assertTrue("输出为空", out.length() > 0)
        val expect = (end - start).coerceAtLeast(1)
        val extractor = android.media.MediaExtractor()
        try {
            extractor.setDataSource(out.absolutePath)
            var gotMs = 0L
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.containsKey(MediaFormat.KEY_DURATION)) {
                    gotMs = maxOf(gotMs, f.getLong(MediaFormat.KEY_DURATION) / 1000)
                }
            }
            // Transformer 精确切；容差兜封装时长舍入与首帧对齐（±500ms）
            assertTrue("片段时长异常：got ${gotMs}ms expect ~${expect}ms", Math.abs(gotMs - expect) <= 500)
        } finally {
            extractor.release()
        }
    }

    @Test
    fun audioExtractorStreamCopiesAacAndRejectsVideoWithoutTrack() {
        val exporter = MediaAudioExportEngine(context)
        val prober = MediaAudioCodecProber(context)
        val docs = File(context.filesDir, "asr_test_docs").apply { mkdirs() }

        // WAV 源重编码 → m4a（reencode 路径；顺带产出 AAC 源）
        val wav = makeAudioSourceFixture()
        val reencoded = File(context.cacheDir, "audio_fixture.m4a")
        reencoded.delete()
        val bytes: Long? = exporter.export(wav.absolutePath, reencoded.absolutePath, "m4a")
        assertNotNull("m4a 重编码失败", bytes)
        assertTrue("m4a 输出为空", reencoded.length() > 0)

        // aac 源流复制 → m4a（copy 路径）
        val r = com.zzh.goodshare.core.ai.AudioExtractor(docs.absolutePath, exporter, prober).extract(
            reencoded.absolutePath, fileStem = "smoke_audio",
        )
        assertTrue("音轨提取失败：${r.error}", r.ok)
        assertTrue(r.path!!.endsWith(".m4a"))
        assertTrue(File(r.path!!).length() > 0)

        // video-only 源 → 明确失败（没有音轨），不产空文件
        val video = makeVideoFixture().first
        val r2 = com.zzh.goodshare.core.ai.AudioExtractor(docs.absolutePath, exporter, prober).extract(
            video.absolutePath, fileStem = "smoke_video",
        )
        assertTrue("纯视频不应产出音轨文件", !r2.ok)
        assertTrue(r2.error!!.contains("音轨"))
    }
}
