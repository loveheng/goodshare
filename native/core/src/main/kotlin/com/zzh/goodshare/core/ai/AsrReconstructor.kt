package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.model.DartJson
import java.io.File

/** 字幕文件落盘（SubtitileStore.save/saveBlock 的 :core 半件：目录由调用方注入 documents 基路径，
 *  文件名契约与 Dart 逐字——{itemId}.srt/.vtt、块级 {itemId}.{blockStem}、译文 {itemId}.{lang}.*）。 */
object SubtitleStorePort {
    fun save(
        baseDir: String,
        itemId: String,
        cues: List<AsrCue>,
        mode: SubtitleMode = SubtitleMode.sourceOnly,
        targetLang: String? = null,
    ): String {
        val dir = File(baseDir, "subtitles").apply { mkdirs() }
        val srt = File(dir, "$itemId.srt")
        val vtt = File(dir, "$itemId.vtt")
        val mainMode = if (mode == SubtitleMode.separate) SubtitleMode.sourceOnly else mode
        srt.writeText(serializeSrt(cues, mode = mainMode))
        vtt.writeText(serializeVtt(cues, mode = mainMode))
        val lang = targetLang?.trim() ?: ""
        if (mode == SubtitleMode.separate && lang.isNotEmpty()) {
            File(dir, "$itemId.$lang.srt").writeText(serializeSrt(cues, mode = SubtitleMode.separate))
            File(dir, "$itemId.$lang.vtt").writeText(serializeVtt(cues, mode = SubtitleMode.separate))
        }
        println("[Subtitle] saved ${cues.size} cues -> ${srt.path} (mode=${mode.name})")
        return srt.path
    }

    /** 块级字幕落盘：文件名 `{itemId}.{blockStem}.srt|.vtt`（blockStem 由 block_key 转写）。 */
    fun saveBlock(
        baseDir: String,
        itemId: String,
        blockKey: String,
        cues: List<AsrCue>,
        mode: SubtitleMode = SubtitleMode.sourceOnly,
        targetLang: String? = null,
    ): String = save(baseDir, "$itemId.${subtitleBlockFileStem(blockKey)}", cues, mode, targetLang)
}

/** 音频/视频离线转写重构器（2026-09-28，与 OcrReconstructor 同构；lib/ai/asr_reconstructor.dart 逐字移植）：
 *  转写产出 cue 后，字幕模式非「仅原文」时交翻译层逐条补译文（失败保留原文）。
 *  - 音频/视频条目：按设置选中 Sherpa 模型转写（视频经同一 wav16k 抽音轨），文本写入人类态；
 *    字幕（SRT/VTT 双份）落 documents/subtitles/；
 *  - 字幕与文本同一 VAD 管线产出，字幕失败**不影响** human_md（「占位不卡死」字幕侧延伸）；
 *  - 门控：开关关闭 / 模型未下载 / 转写失败 → 占位行为（不置死信，与 OCR 降级一致）；
 *  - 无模型下载能力（如 JVM 测试）时 [models] 传 null，恒走占位。
 *  块转写「重跑即重算」清空范围：仅本次任务的两个产物 kind（2026-10-08 拍板）。 */
class AsrReconstructor(
    /** 是否允许音频转写（设置开关门控）；null = 恒允许。 */
    private val isAsrEnabled: (() -> Boolean)? = null,
    /** 模型管理器；null = 环境无模型（恒占位）。 */
    private val models: AsrModelManager? = null,
    /** ASR 管线（sherpa 端口编排）；null = 无引擎（恒占位）。 */
    private val pipeline: AsrPipeline? = null,
    /** VAD 模型文件路径供给（assets 解出面，:app 装配注入）；null/解出失败 = 字幕通道降级。 */
    private val vadModelPath: (() -> String?)? = null,
    /** 字幕翻译服务；null = 不做字幕翻译（产物恒为原文）。 */
    private val translation: TranslationService? = null,
    /** 当前字幕译文模式；null = sourceOnly。 */
    private val subtitleMode: (() -> SubtitleMode)? = null,
    /** 查块已有 audio_file 产物路径（§2.5 输入源优先级：转写优先消费音轨省一次解码）；
     *  null = 不查（回落块本体）。装配注入（读 block_artifacts，重建器不直依赖 store）。 */
    private val blockAudioFileOf: ((String, String) -> String?)? = null,
    /** documents 基路径（字幕落盘）；null = 无字幕目录（落盘失败按各分支降级口径）。 */
    private val docsDir: String? = null,
) : AiReconstructor {

    override val isAvailable: Boolean get() = true

    /** 音频与视频（离线转写 + 字幕）；图片/链接由 OcrReconstructor 处理。 */
    override fun handles(input: ReconstructInput): Boolean {
        // 块任务认领（§2.5）：仅 block_transcribe——note 条目不挡块通道。
        val block = TaskActionCodec.parseBlockAction(input.taskAction)
        if (block != null) return block.head == "block_transcribe"
        val isMedia = input.itemType == "audio" || input.itemType == "video"
        if (!isMedia) return false
        // 音频 / 视频转写**仅手动触发**（2026-09-28 用户拍板）：仅 transcribe 类任务动作走 ASR
        //（含 transcribe_audio:<mode>:<lang> 覆盖变体）；摄入后的通用重构落占位实现。
        return TaskActionCodec.isTranscribeAction(input.taskAction)
    }

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        val blockKey = input.blockKey
        val isBlock = blockKey != null
        // 块任务不受条目类型约束（合法性已由动作层校验；note 条目内音视频块照常转写）。
        if (!isBlock && input.itemType != "audio" && input.itemType != "video") {
            return ReconstructResult(humanMd = input.rawContent ?: "")
        }
        if (!(isAsrEnabled?.invoke() ?: true)) {
            return ReconstructResult(humanMd = input.rawContent ?: "", note = "转写开关已关闭（设置 → AI 模式）")
        }
        val mgr = models
        if (mgr == null) {
            return ReconstructResult(humanMd = input.rawContent ?: "", note = "当前环境没有模型管理器，未执行转写")
        }
        val pipe = pipeline
        if (pipe == null) {
            return ReconstructResult(humanMd = input.rawContent ?: "", note = "当前环境没有转写引擎，未执行转写")
        }
        val model = mgr.selectedModel
        if (!mgr.isDownloaded(model)) {
            println("[AsrReconstructor] model not downloaded (${model.id}), placeholder")
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = "模型「${model.name}」未下载，未执行转写（设置 → 语音转写模型 下载后再试）",
            )
        }
        // 输入源分叉（§2.5）：块任务用块媒体路径，条目任务用 rawFilePath。块任务优先消费
        // 已有 audio_file 产物（§3.6：视频块先提取音轨后转写时省一次解码）。
        var path = if (isBlock) input.blockFilePath else input.rawFilePath
        if (isBlock) {
            val audio = blockAudioFileOf?.invoke(input.itemId, blockKey)
            if (!audio.isNullOrEmpty()) path = audio
        }
        if (path.isNullOrEmpty()) {
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = if (isBlock) "块媒体文件缺失，无法转写（媒体行可能已被移除）" else "条目没有音频文件，无法转写",
                blockKey = blockKey,
                blockArtifacts = emptyList(),
                blockResetKinds = if (isBlock) TRANSCRIBE_KINDS else null,
            )
        }
        val modelDir = mgr.dirFor(model).absolutePath
        // 统一走 cue 通道（VAD 分段）：human_md 文本由 cue 拼接，字幕双份落盘。
        // 任一环节失败 → 占位不置死信；错误原因透传进 note（R1）。
        val asr = pipe.transcribeToCues(path, model, modelDir, vadModelPath?.invoke())
        val raw = asr.cues
        if (raw == null) {
            println("[AsrReconstructor] transcribe failed, placeholder: $path")
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = "转写失败：${asr.error}",
                blockKey = blockKey,
                blockArtifacts = emptyList(),
                blockResetKinds = if (isBlock) TRANSCRIBE_KINDS else null,
            )
        }
        var cues = raw
        // 「跑完但一个字都没有」必须落成明说的原因（中文模型跑英文音频正是典型）。
        if (usableCues(cues).isEmpty()) {
            val diag = if (asr.diag == null) "" else "（音频体检：${asr.diag}）"
            val first = if (cues.isEmpty()) "" else "；模型首条原始输出「${cues.first().text.trim()}」"
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = "未识别出任何语音内容：音频可能无语音、音量过低，" +
                    "或语言与所选模型不匹配（如用中文模型转写英文——请切换「全能 · 多语种」档）$diag$first",
                blockKey = blockKey,
                blockArtifacts = emptyList(),
                blockResetKinds = if (isBlock) TRANSCRIBE_KINDS else null,
            )
        }
        // 字幕译文：仅「非仅原文」模式才跑翻译；任务动作串可携带模式/目标语言覆盖。
        var subNote: String? = null
        val modeOverride = TaskActionCodec.transcribeSubtitleModeOf(input.taskAction)
            ?: TaskActionCodec.blockTranscribeModeOf(input.taskAction)
        val langOverride = TaskActionCodec.transcribeTargetLangOf(input.taskAction)
            ?: TaskActionCodec.blockTranscribeLangOf(input.taskAction)
        val mode = modeOverride?.let { m -> SubtitleMode.entries.firstOrNull { it.name == m } }
            ?: (subtitleMode?.invoke() ?: SubtitleMode.sourceOnly)
        val tr = translation
        if (mode != SubtitleMode.sourceOnly && tr != null) {
            try {
                cues = tr.translateCues(cues, target = langOverride)
            } catch (e: Exception) {
                println("[AsrReconstructor] subtitle translation failed (ignored): $e")
                subNote = "字幕译文未生成（翻译引擎不可用），字幕保留原文"
            }
        }
        // 块级（§2.5 一步双产物，拍板 2026-10-05）：单事务全有或全无——字幕落盘失败整任务
        // 按失败处理（空产物载荷 + 原因明说），重跑即重算。
        if (isBlock) {
            val subtitlePath: String
            try {
                subtitlePath = SubtitleStorePort.saveBlock(
                    docsDir ?: throw IllegalStateException("documents 目录未注入，字幕无法落盘"),
                    input.itemId, blockKey, cues,
                    mode = mode, targetLang = langOverride,
                )
            } catch (e: Exception) {
                println("[AsrReconstructor] block subtitle save failed: $e")
                return ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    blockKey = blockKey,
                    blockArtifacts = emptyList(),
                    blockResetKinds = TRANSCRIBE_KINDS,
                    note = "字幕文件保存失败，转写产物未落库（整任务重跑即重算，零算力回退除外）",
                )
            }
            // usableCues 口径（丢纯标点 cue）：transcript 全文与字幕文件同一份 cue 序列。
            val text = usableCues(cues).joinToString("\n") { c -> c.text.trim() }
            val arts = listOf(
                BlockArtifactInput(
                    BlockArtifactKind.TRANSCRIPT,
                    text = text,
                    metaJson = DartJson.encode(mapOf("cues" to cues.size)),
                ),
                BlockArtifactInput(
                    BlockArtifactKind.SUBTITLE,
                    text = text,
                    filePath = subtitlePath,
                    metaJson = DartJson.encode(mapOf("cues" to cues.size, "mode" to mode.name)),
                ),
            )
            return ReconstructResult(
                // 块任务不触碰条目字段：humanMd=rawContent 走 rawEcho 保护保留现正文
                humanMd = input.rawContent ?: "",
                blockKey = blockKey,
                blockArtifacts = arts,
                note = subNote,
            )
        }
        // 条目级（现行）：字幕落盘失败只记日志，不影响 human_md；原因进 note。
        val dir = docsDir
        if (dir != null) {
            try {
                SubtitleStorePort.save(dir, input.itemId, cues, mode = mode, targetLang = langOverride)
            } catch (e: Exception) {
                println("[AsrReconstructor] subtitle save failed (ignored): $e")
                subNote = if (subNote == null) "字幕文件保存失败，仅人类态文本已生成"
                else "$subNote；字幕文件保存失败，仅人类态文本已生成"
            }
        }
        return ReconstructResult(
            humanMd = usableCues(cues).joinToString("\n") { c -> c.text.trim() },
            note = subNote,
        )
    }

    companion object {
        /** 块转写「重跑即重算」清空范围：仅本次任务的两个产物 kind（audio_file 不连坐）。 */
        val TRANSCRIBE_KINDS = listOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE)
    }
}
