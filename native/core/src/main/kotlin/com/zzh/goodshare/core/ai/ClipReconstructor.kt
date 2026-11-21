package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.markdown.MediaSuffix
import com.zzh.goodshare.core.markdown.classifyMediaUrl
import com.zzh.goodshare.core.model.ClipSegment
import com.zzh.goodshare.core.model.K_CLIP_STATUS_DONE
import com.zzh.goodshare.core.model.K_CLIP_STATUS_FAILED
import com.zzh.goodshare.core.model.K_CLIP_STEP_EXTRACT
import com.zzh.goodshare.core.model.K_CLIP_STEP_SUMMARY
import com.zzh.goodshare.core.model.K_CLIP_STEP_TRANSCRIBE
import java.io.File

/** 源音频编码 → 目标扩展名（流复制时据此选容器；lib/ai/audio_extract.dart 逐字）。
 *  纯函数：未知编码回落 m4a（mp4 容器能装 aac，且系统 aac 编码器可兜底重编码）。 */
fun extensionForCodec(codec: String?): String = when ((codec ?: "").lowercase()) {
    "aac", "alac" -> "m4a"
    "mp3" -> "mp3"
    "opus", "vorbis" -> "ogg" // 两者都以 ogg 为容器
    "flac" -> "flac"
    "pcm_s16le", "pcm_s24le", "pcm_s32le", "pcm_u8" -> "wav"
    else -> "m4a"
}

/** 提取结果：成功给路径，失败给**具体原因**（供 UI 原样展示）。 */
data class AudioExtractResult(val path: String? = null, val error: String? = null) {
    val ok: Boolean get() = path != null

    companion object {
        fun ok(path: String) = AudioExtractResult(path = path)
        fun error(message: String) = AudioExtractResult(error = message)
    }
}

/** 片段视频 trim 端口（media3 Transformer 硬编导出，:app 实现）。
 *  成功返回输出路径，失败 null。 */
fun interface ClipTrimmer {
    fun trim(src: String, out: String, startMs: Long, endMs: Long): String?
}

/** 音轨导出引擎端口（流复制优先 + 重编码兜底，:app MediaMuxer 实现体）。
 *  成功返回写出字节数，失败 null。 */
fun interface AudioExportEngine {
    fun export(input: String, out: String, format: String): Long?
}

/** 音轨编码探测端口（首条音轨 codec 名；失败 null）。 */
fun interface AudioCodecProber {
    fun probe(input: String): String?
}

/** 音轨提取器：`{docs}/exports/` 下产出文件（lib/ai/audio_extract.dart 同步化移植）。
 *  失败必须带回具体原因（2026-09-28 决策：错误要被用户感知）。 */
class AudioExtractor(
    private val docsDir: String,
    private val exporter: AudioExportEngine,
    private val prober: AudioCodecProber,
) {

    fun extract(input: String, format: String = "copy", fileStem: String? = null): AudioExtractResult {
        val src = File(input)
        if (!src.exists()) {
            return AudioExtractResult.error("源文件不存在或已被清理")
        }
        val codec = prober.probe(input)
            ?: return AudioExtractResult.error("文件里没有可提取的音轨（可能是纯视频或已损坏）")
        val stem = fileStem ?: input.substringAfterLast('/').substringBeforeLast('.')
        val ext = if (format == "copy") extensionForCodec(codec) else format
        val out = File(docsDir, "exports/$stem.$ext")
        val bytes = exporter.export(input, out.absolutePath, format)
        if (bytes != null) {
            println("[AudioExtractor] -> ${out.path} ($format, $bytes bytes)")
            return AudioExtractResult.ok(out.absolutePath)
        }
        // 流复制失败（容器装不下该编码，如 amr → m4a）时兜底重编码为 aac
        if (format == "copy") {
            println("[AudioExtractor] copy failed, fallback to aac: $input")
            val fallback = File(docsDir, "exports/$stem.m4a")
            val r2 = exporter.export(input, fallback.absolutePath, "m4a")
            if (r2 != null) {
                return AudioExtractResult.ok(fallback.absolutePath)
            }
            return AudioExtractResult.error("导出失败：源编码 $codec 无法写入所选格式（已尝试回落 M4A 仍失败），可换 M4A / WAV 重试")
        }
        val hint = if (format == "flac") "该设备可能缺少 FLAC 编码器，可换 M4A / WAV" else "可换 M4A / WAV 重试"
        return AudioExtractResult.error("导出失败：源编码 $codec 无法写入所选格式（$format），$hint")
    }
}

/** 行内视频块提取音轨（2026-10-05 v21；lib/ai/block_extract_audio_reconstructor.dart 逐字移植）：
 *  认领 block_extract_audio 任务，用 AudioExtractor（流复制优先）把块视频音轨导出成
 *  audio_file 产物。产物 file_path 落 block_artifacts；条目级字段零触碰。
 *  fileStem 必带块维度（2026-10-05 碰撞修复：多视频块共享 itemId stem 会互相覆盖）。 */
class BlockExtractAudioReconstructor(
    private val docsDir: String,
    private val exporter: AudioExportEngine,
    private val prober: AudioCodecProber,
) : AiReconstructor {

    override val isAvailable: Boolean get() = true

    override fun handles(input: ReconstructInput): Boolean {
        val block = TaskActionCodec.parseBlockAction(input.taskAction)
        return block != null && block.head == "block_extract_audio"
    }

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        val blockKey = input.blockKey
        val path = input.blockFilePath
        if (blockKey == null || path.isNullOrEmpty()) {
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                blockKey = blockKey,
                blockArtifacts = emptyList(),
                note = "块视频文件缺失，无法提取音轨（媒体行可能已被移除）",
            )
        }
        val r = AudioExtractor(docsDir, exporter, prober).extract(
            path,
            fileStem = subtitleBlockFileStem(blockKey),
        )
        if (!r.ok) {
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                blockKey = blockKey,
                blockArtifacts = emptyList(),
                note = r.error ?: "音轨提取失败",
            )
        }
        println("[BlockExtractAudio] -> ${r.path} (item=${input.itemId})")
        return ReconstructResult(
            humanMd = input.rawContent ?: "",
            blockKey = blockKey,
            blockArtifacts = listOf(BlockArtifactInput(BlockArtifactKind.AUDIO_FILE, filePath = r.path)),
        )
    }
}

/** 视频切片处理重建器（2026-09-29；lib/ai/clip_reconstructor.dart 同步化移植）。
 *  三段串行：①提取片段（media3 Transformer 硬编 trim，音频源导 m4a）②端侧 ASR
 *  转写（E2：勾摘要时本步必在，区间解码省整段）③摘要（端侧大模型已拆 AI 宿主——
 *  本地跳过并明说；与 T2.9 摘除拍板同源）。失败路径一律回传条目既有文本。 */
class ClipReconstructor(
    private val docsDir: String,
    private val trimmer: ClipTrimmer,
    private val models: AsrModelManager? = null,
    private val pipeline: AsrPipeline? = null,
    private val isAsrEnabled: (() -> Boolean)? = null,
    /** VAD 模型路径供给（assets 解出面）。 */
    private val vadModelPath: (() -> String?)? = null,
    private val cacheDir: String,
) : AiReconstructor {

    override val isAvailable: Boolean get() = true

    override fun handles(input: ReconstructInput): Boolean {
        if (input.taskAction?.startsWith(TaskActionCodec.TASK_CLIP_PREFIX) == true) return true
        // 块级切片（2026-10-05）：block_clip:<blockKey>|<start>-<end>|<steps>
        val block = TaskActionCodec.parseBlockAction(input.taskAction)
        return block != null && block.head == "block_clip"
    }

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        // 失败路径一律回传条目既有文本，防止 human_md 被清空
        val base = input.humanMd ?: input.rawContent ?: ""
        val itemClip = TaskActionCodec.parseClipTaskAction(input.taskAction)
        val blockClip = TaskActionCodec.parseBlockClipAction(input.taskAction)
        if (itemClip == null && blockClip == null) {
            return ReconstructResult(humanMd = base, note = "切片任务动作非法：${input.taskAction}")
        }
        // 块级切片：'item' 哨兵归一化为条目级（与动作层口径一致）。
        val blockKey = blockClip?.blockKey?.takeIf { it != BlockArtifactKind.TOP_LEVEL_KEY }
        val startMs = itemClip?.first ?: blockClip!!.startMs
        val endMs = itemClip?.second ?: blockClip!!.endMs
        val steps = itemClip?.third ?: blockClip!!.steps
        val now = System.currentTimeMillis()
        var clipPath: String? = null
        var text: String? = null
        val failures = mutableListOf<String>()

        // 输入源分叉（块级化 2026-10-05）：块切片源为块视频文件，条目级仍为 rawFilePath。
        val srcPath = if (blockKey != null) input.blockFilePath else input.rawFilePath
        if (srcPath.isNullOrEmpty() || !File(srcPath).exists()) {
            return ReconstructResult(
                humanMd = base,
                clip = ClipSegment(
                    startMs = startMs, endMs = endMs, steps = steps, status = K_CLIP_STATUS_FAILED,
                    blockKey = blockKey,
                    createdAt = now, note = "视频源文件缺失或已清理，无法处理",
                ),
            )
        }

        try {
            // ---- 步骤①：提取片段（media3 Transformer 硬编 trim 导出；音频源导 m4a）----
            if (K_CLIP_STEP_EXTRACT in steps) {
                val outDir = File(docsDir, "clip_segments").apply { mkdirs() }
                val isAudio = classifyMediaUrl(srcPath) != MediaSuffix.video
                val stem = blockKey?.let { subtitleBlockFileStem(it) } ?: input.itemId
                val out = File(outDir, "$stem.$startMs-$endMs.${if (isAudio) "m4a" else "mp4"}")
                val trimmed = trimmer.trim(srcPath, out.absolutePath, startMs, endMs)
                if (trimmed != null) {
                    clipPath = "clip_segments/${out.name}"
                } else {
                    failures.add("片段提取失败（冷门格式暂不支持或文件损坏，可反馈需求走云端支持）")
                }
            }

            // ---- 步骤②：端侧 ASR 转写（勾摘要时本步必在；区间解码省整段）----
            if (K_CLIP_STEP_TRANSCRIBE in steps) {
                val gate = asrGate()
                if (gate != null) {
                    failures.add(gate)
                } else {
                    val mm = models!!
                    val model = mm.selectedModel
                    val modelDir = mm.dirFor(model).absolutePath
                    val wav = File(cacheDir, "clip_${startMs}_$endMs.wav")
                    try {
                        val decoded = pipeline?.monoPcmDecoder
                            ?.decode(srcPath, wav.absolutePath, startMs, endMs)
                        var raw: List<AsrCue>? = null
                        var asrError: String? = null
                        var asrDiag: String? = null
                        if (decoded != null) {
                            val r = pipeline.transcribeToCues(wav.absolutePath, model, modelDir, vadModelPath?.invoke())
                            raw = r.cues
                            asrError = r.error
                            asrDiag = r.diag
                        }
                        val cues = raw ?: emptyList()
                        // usableCues 口径（丢纯标点 cue，与 asr_reconstructor 同口径）。
                        val joined = usableCues(cues).joinToString("\n") { c -> c.text.trim() }
                        if (joined.isEmpty()) {
                            if (decoded == null) {
                                // R1：解码失败与「没有语音」必须区分——文案给可行动去向
                                failures.add("区间音轨解码失败（冷门格式暂不支持或文件损坏，可反馈需求走云端支持）")
                            } else if (asrError != null && !asrError.contains("未产出")) {
                                failures.add("区间转写失败：$asrError")
                            } else {
                                failures.add(
                                    "区间未识别出语音内容（可能无对话、音量过低或语言与模型不匹配）" +
                                        (if (asrDiag == null) "" else "（音频体检：$asrDiag）"),
                                )
                            }
                        } else {
                            text = joined
                        }
                    } finally {
                        try {
                            wav.delete()
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            // ---- 步骤③：摘要（端侧大模型已拆至 AI 宿主 App，ai-app-split M2）----
            // 本地不再持有 LiteRT 引擎（T2.9 摘除拍板同源）：摘要步跳过，转写文本照常产出。
            if (K_CLIP_STEP_SUMMARY in steps) {
                failures.add("摘要需端侧大模型（已拆至 AI 宿主 App），本次仅完成提取/转写")
            }
        } catch (e: Exception) {
            // DEGRADE: 任一环节异常按「区间置 failed + 明说原因」处理，不置死信不重入队。
            println("[ClipReconstructor] failed (item=${input.itemId}): $e")
            failures.add("切片处理异常：$e（可在队列里重启）")
        }

        return ReconstructResult(
            humanMd = base,
            clip = ClipSegment(
                startMs = startMs,
                endMs = endMs,
                steps = steps,
                status = if (failures.isEmpty()) K_CLIP_STATUS_DONE else K_CLIP_STATUS_FAILED,
                clipPath = clipPath,
                text = text,
                summary = null,
                note = if (failures.isEmpty()) null else failures.joinToString("；"),
                blockKey = blockKey,
                createdAt = now,
            ),
        )
    }

    /** ASR 前置门控文案；null = 可转写。 */
    private fun asrGate(): String? {
        if (!(isAsrEnabled?.invoke() ?: true)) return "转写开关已关闭（设置 → AI 模式）"
        val mm = models ?: return "当前环境没有模型管理器，未执行转写"
        val model = mm.selectedModel
        if (!mm.isDownloaded(model)) return "模型「${model.name}」未下载（设置 → 语音转写模型 下载后再试）"
        return null
    }
}
