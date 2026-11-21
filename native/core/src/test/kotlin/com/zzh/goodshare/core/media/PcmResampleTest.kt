package com.zzh.goodshare.core.media

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** 16k 重采样与 WAV 容器对拍（test/pcm_resample_test.dart 镜像精神 + T2.8 管线地基；
 *  多相滤波器逐字移植——同输入同输出字节级一致不可期（浮点），钉结构契约与包络）。 */
class PcmResampleTest {

    private fun writeRawPcm(path: String, samples: List<Int>) {
        val b = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) b.putShort(s.toShort())
        File(path).writeBytes(b.array())
    }

    private fun readWavSamples(path: String): List<Int> {
        val bytes = File(path).readBytes()
        val header = parseWavHeader(bytes)
        assertEquals(16000, header["sampleRate"])
        assertEquals(1, header["channels"])
        assertEquals(16, header["bits"])
        val data = bytes.copyOfRange(44, bytes.size)
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        return List(data.size / 2) { bb.short.toInt() }
    }

    @Test
    fun `同率直通 16k 输入仅补头不重采样`() {
        val src = List(16000) { i -> (sin(2 * PI * 440 * i / 16000) * 10000).toInt() }
        writeRawPcm("/tmp/pcmr_same.raw", src)
        assertTrue(resamplePcmFileToWav16k("/tmp/pcmr_same.raw", "/tmp/pcmr_same.wav", 16000))
        val out = readWavSamples("/tmp/pcmr_same.wav")
        assertEquals(src.size, out.size, "同率直通：帧数不变")
        assertEquals(src.first(), out.first(), "直通不改样本值")
    }

    @Test
    fun `48k 降采样 帧数按比例 信号包络保留`() {
        val srcRate = 48000
        val src = List(srcRate * 2) { i -> (sin(2 * PI * 220 * i / srcRate) * 12000).toInt() } // 2s 220Hz
        writeRawPcm("/tmp/pcmr_48.raw", src)
        assertTrue(resamplePcmFileToWav16k("/tmp/pcmr_48.raw", "/tmp/pcmr_48.wav", srcRate))
        val out = readWavSamples("/tmp/pcmr_48.wav")
        // 帧数 ≈ 输入帧数 × 16k/48k（多相滤波边缘 ±TAPS 容差）
        val expect = (src.size.toLong() * 16000 / srcRate).toInt()
        assertTrue(Math.abs(out.size - expect) <= 70, "帧数比例：got ${out.size} expect ~$expect")
        // 包络：正弦段 RMS 应显著大于 0（信号未被吞）
        val rms = kotlin.math.sqrt(out.map { it.toDouble() * it }.average())
        assertTrue(rms > 5000.0, "信号能量保留：rms=$rms")
    }

    @Test
    fun `奇数字节输入与空输入防呆`() {
        File("/tmp/pcmr_odd.raw").writeBytes(byteArrayOf(1, 2, 3)) // 3 字节 = 半个样本
        assertEquals(false, resamplePcmFileToWav16k("/tmp/pcmr_odd.raw", "/tmp/pcmr_odd.wav", 48000))
        File("/tmp/pcmr_empty.raw").writeBytes(byteArrayOf())
        assertEquals(false, resamplePcmFileToWav16k("/tmp/pcmr_empty.raw", "/tmp/pcmr_empty.wav", 48000))
        assertEquals(false, resamplePcmFileToWav16k("/tmp/pcmr_missing.raw", "/tmp/pcmr_missing.wav", 48000))
    }
}
