package com.zzh.goodshare.core.media

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 16k 单声道 PCM→WAV 重采样（media-native P2；lib/media/pcm_resample.dart 逐字移植，纯函数零平台依赖）。
 *
 *  windowed-sinc 多相重采样：黑曼窗 + 逐相归一（Σh=1 保证 DC 增益精确），相位量化到 1024 bank
 *  （残差 ≤ 1/2048 输入样本，对 ASR 无感）。64 taps @ 16k。JVM 侧为同步 API（调用方放后台线程，
 *  对位 Dart Isolate.run）。 */

const val WAV16K_SAMPLE_RATE = 16000
private const val TAPS = 64
private const val HALF = TAPS / 2
private const val PHASES = 1024

/** raw s16le 单声道 PCM 文件 → 16kHz 单声道 WAV 文件；失败返回 false。 */
fun resamplePcmFileToWav16k(rawPath: String, wavPath: String, srcRate: Int): Boolean {
    val raw = File(rawPath)
    if (srcRate <= 0 || !raw.exists()) return false
    val inLen = raw.length()
    if (inLen < 2 || inLen % 2 != 0L) return false

    val out = RandomAccessFile(wavPath, "rw")
    try {
        out.setLength(0)
        writeWavHeaderPlaceholder(out)
        var outFrames = 0
        if (srcRate == WAV16K_SAMPLE_RATE) {
            // 同率直通：免重采样，仅补 WAV 头
            var copied = 0
            raw.inputStream().use { ins ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    copied += n
                }
            }
            outFrames = (copied / 2).toInt()
        } else {
            val rs = StreamingResampler(srcRate, WAV16K_SAMPLE_RATE)
            val pending = mutableListOf<Int>()
            var leftover = -1 // 奇数块尾字节（半个样本）
            fun drainTo(finalFlush: Boolean) {
                val produced = if (finalFlush) rs.flush(pending) else rs.push(pending)
                pending.clear() // 输入已入 buf；produced 是输出样本，回文件不回灌
                appendPcm(out, produced)
                outFrames += produced.size
            }
            raw.inputStream().use { ins ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    var off = 0
                    if (leftover >= 0) {
                        pending.add(((buf[0].toInt() and 0xFF) shl 8) or (leftover and 0xFF))
                        off = 1
                        leftover = -1
                    }
                    val usable = (n - off) and 1.inv() // 留半个样本给下一块
                    val bb = ByteBuffer.wrap(buf, off, usable).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until usable / 2) pending.add(bb.short.toInt())
                    if ((n - off) % 2 != 0) leftover = buf[off + usable].toInt() and 0xFF
                    drainTo(finalFlush = false)
                }
            }
            // 收尾：把留存的半个样本并入（leftover 是样本低字节，高字节补 0——与
            // Dart `getInt16(0, Endian.little)` 对偶：低字节在前、高字节缺失补 0）
            if (leftover >= 0) pending.add(leftover and 0xFF)
            drainTo(finalFlush = true)
        }
        patchWavHeader(out, outFrames * 2)
        return outFrames > 0
    } finally {
        out.close()
    }
}

private fun appendPcm(out: RandomAccessFile, samples: List<Int>) {
    if (samples.isEmpty()) return
    val b = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    for (s in samples) b.putShort(s.toShort())
    out.write(b.array())
}

/** 流式多相重采样器。 */
class StreamingResampler(private val srcRate: Int, private val dstRate: Int) {
    private val banks: List<DoubleArray> = buildBanks(srcRate, dstRate)
    private val buf = mutableListOf<Int>() // 待消费输入（s16 数值域）
    private var consumed = 0 // buf[0] 的绝对输入索引
    private var nextOut = 0L // 下一个输出样本索引

    /** 追加输入，返回「支撑窗口已齐」的输出样本。 */
    fun push(samples: List<Int>): List<Int> {
        buf.addAll(samples)
        return drainInternal(finalFlush = false)
    }

    /** 输入结束，返回剩余输出（右补零至支撑窗完全滑出数据域），此后不得再 push。 */
    fun flush(samples: List<Int> = emptyList()): List<Int> {
        buf.addAll(samples)
        return drainInternal(finalFlush = true)
    }

    private fun drainInternal(finalFlush: Boolean): List<Int> {
        val out = mutableListOf<Int>()
        while (true) {
            val pos = nextOut * srcRate.toDouble() / dstRate
            val c = floor(pos).toInt()
            val lastAvail = consumed + buf.size - 1
            val supportComplete = c + HALF <= lastAvail
            if (!supportComplete) {
                // flush 时右侧零补：支撑窗与数据域不再相交才停，否则等待更多输入
                if (!finalFlush || c - HALF > lastAvail) break
            }
            val frac = pos - c
            val bank = banks[(((frac * PHASES).roundToInt() % PHASES) + PHASES) % PHASES]
            var acc = 0.0
            for (k in 0 until TAPS) {
                val idx = c - HALF + k
                if (idx >= consumed && idx <= lastAvail) {
                    acc += bank[k] * buf[idx - consumed]
                } // 窗外（开头/结尾）按零填充
            }
            out.add(acc.roundToInt().coerceIn(-32768, 32767))
            nextOut++
        }
        // 回收头部：下一个输出所需的最小输入索引之前的数据可丢弃
        val minNeeded = (nextOut * srcRate / dstRate).toInt() - HALF - 1
        val drop = (minNeeded - consumed).coerceIn(0, buf.size)
        if (drop > 0) {
            repeat(drop) { buf.removeAt(0) }
            consumed += drop
        }
        return out
    }
}

/** 黑曼窗 sinc 多相滤波器组，逐相归一 Σh=1（DC 增益精确为 1）。 */
private fun buildBanks(srcRate: Int, dstRate: Int): List<DoubleArray> {
    // 截止频率（输入样本率归一）：抗混叠下采样时压到目标奈奎斯特的 0.9；上/同采样时只做平滑插值
    val fc = 0.9 * 0.5 * min(1.0, dstRate.toDouble() / srcRate)
    return List(PHASES) { m ->
        val frac = m.toDouble() / PHASES
        val h = DoubleArray(TAPS)
        for (k in 0 until TAPS) {
            val t = (k - HALF) - frac
            val x = Math.PI * fc * t
            val sinc = if (x == 0.0) 1.0 else sin(x) / x
            val wN = (t + HALF).toDouble() / TAPS
            val w = 0.42 - 0.5 * cos(2 * Math.PI * wN) + 0.08 * cos(4 * Math.PI * wN)
            h[k] = fc * sinc * w
        }
        val sum = h.fold(0.0) { a, b -> a + b }
        if (sum != 0.0) {
            for (k in 0 until TAPS) h[k] /= sum
        }
        h
    }
}

// ---------------------------------------------------------------------------
// WAV 容器（44 字节标准头，PCM s16le mono）
// ---------------------------------------------------------------------------

private fun writeWavHeaderPlaceholder(out: RandomAccessFile) {
    out.write(ByteArray(44))
}

private fun patchWavHeader(out: RandomAccessFile, dataBytes: Int) {
    val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    fun ascii(s: String) {
        for (ch in s) h.put(ch.code.toByte())
    }
    ascii("RIFF")
    h.putInt(36 + dataBytes)
    ascii("WAVE")
    ascii("fmt ")
    h.putInt(16)
    h.putShort(1) // PCM
    h.putShort(1) // mono
    h.putInt(WAV16K_SAMPLE_RATE)
    h.putInt(WAV16K_SAMPLE_RATE * 2) // byte rate
    h.putShort(2) // block align
    h.putShort(16) // bits
    ascii("data")
    h.putInt(dataBytes)
    out.seek(0)
    out.write(h.array())
}

/** 解析 WAV 头（单测辅助）：返回 Triple(sampleRate, channels, bits) 与 dataBytes。 */
fun parseWavHeader(bytes: ByteArray): Map<String, Int> {
    val b = ByteBuffer.wrap(bytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
    b.position(24)
    val sampleRate = b.int
    b.position(22)
    val channels = b.short.toInt()
    b.position(34)
    val bits = b.short.toInt()
    b.position(40)
    val dataBytes = b.int
    return mapOf("sampleRate" to sampleRate, "channels" to channels, "bits" to bits, "dataBytes" to dataBytes)
}

/** 音频体检指标（2026-10-08，诊断「跑完却零文本」）：峰值/RMS 区分静音与无语音。 */
data class WaveStats(val durationSec: Double, val peak: Double, val rms: Double) {
    override fun toString(): String =
        "时长 ${"%.1f".format(durationSec)}s、峰值 ${"%.3f".format(peak)}、RMS ${"%.3f".format(rms)}"
}

fun waveStats(sampleRate: Int, samples: FloatArray): WaveStats {
    var peak = 0.0
    var sum = 0.0
    for (s in samples) {
        val a = abs(s.toDouble())
        if (a > peak) peak = a
        sum += s.toDouble() * s
    }
    val n = samples.size
    return WaveStats(n.toDouble() / sampleRate, peak, if (n == 0) 0.0 else sqrt(sum / n))
}
