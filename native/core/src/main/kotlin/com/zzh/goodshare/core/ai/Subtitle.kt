package com.zzh.goodshare.core.ai

/** 字幕 codec（lib/ai/subtitle.dart 同步化移植；序列化/解析与文件名契约 + 模型半件同文件承载）。
 *  缓办注记：SubtitleStore 文件存取（documents/subtitles 目录面）为 path_provider 平台面，平台层落位；
 *  纯函数半件（含 blockFileStem 文件名契约）随本件全量移植。 */

/** 字幕译文模式。 */
enum class SubtitleMode {
    sourceOnly,
    bilingual,
    separate,
}

/** 转写 cue（段级）：ASR 产出与字幕渲染/翻译共用的最小单元。 */
data class AsrCue(
    /** 段起始时间（秒）。 */
    val start: Double,
    /** 段时长（秒）。 */
    val duration: Double,
    /** 该段转写文本。 */
    val text: String,
    /** 该段译文（翻译层产出；null = 未翻译 / 失败保留原文）。 */
    val translation: String? = null,
) {
    /** 指定模式下该条实际显示的文本行（bilingual 时为「原文\n译文」）。 */
    fun line(mode: SubtitleMode): String {
        val src = text.trim()
        val tr = translation?.trim()
        if (mode == SubtitleMode.bilingual && !tr.isNullOrEmpty()) return "$src\n$tr"
        if (mode == SubtitleMode.separate && !tr.isNullOrEmpty()) return tr
        return src
    }

    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>(
            "start" to start,
            "duration" to duration,
            "text" to text,
        )
        if (translation != null) m["translation"] = translation
        return m
    }

    companion object {
        fun fromJson(j: Map<*, *>): AsrCue = AsrCue(
            start = (j["start"] as Number).toDouble(),
            duration = (j["duration"] as Number).toDouble(),
            text = j["text"] as String,
            translation = j["translation"] as String?,
        )
    }
}

/** 秒 → `HH:MM:SS,mmm`（SRT，毫秒分隔逗号）或 `HH:MM:SS.mmm`（VTT，用点）。
 *  [decimal] 传 ',' 生成 SRT 时间戳、'.' 生成 VTT 时间戳。 */
fun formatTimestamp(seconds: Double, decimal: String): String {
    val totalMs = (if (seconds < 0) 0.0 else seconds) * 1000
    val ms = Math.round(totalMs)
    val h = ms / 3600000
    val m = (ms % 3600000) / 60000
    val s = (ms % 60000) / 1000
    val mmm = ms % 1000
    fun two(v: Long) = v.toString().padStart(2, '0')
    return "${two(h)}:${two(m)}:${two(s)}$decimal${mmm.toString().padStart(3, '0')}"
}

/** 文本是否含实义字符（字母/数字，Unicode 属性类）。ASR 对无语音段可能只吐一个标点——
 *  这类「纯符号 cue」无信息量，按官方脚本口径丢弃（2026-10-08 修复：此前只按 trim 非空过滤）。 */
private val SUBSTANTIVE_RE = Regex("[\\p{L}\\p{N}]")

fun hasSubstantiveText(s: String): Boolean = SUBSTANTIVE_RE.containsMatchIn(s)

/** 过滤无信息 cue 后的有序列表（空 / 纯标点 cue 均丢弃）。 */
fun usableCues(cues: List<AsrCue>): List<AsrCue> =
    cues.filter { c -> hasSubstantiveText(c.text.trim()) }

/** cue 列表 → SRT 全文（序号从 1 起，条目间空行）。
 *  [mode] 决定是否带译文：bilingual 时每 cue 两行，separate 时取译文（缺则原文）。 */
fun serializeSrt(cues: List<AsrCue>, mode: SubtitleMode = SubtitleMode.sourceOnly): String {
    val b = StringBuilder()
    var i = 1L
    for (c in usableCues(cues)) {
        b.append(i++).append('\n')
        b.append(formatTimestamp(c.start, ",")).append(" --> ").append(formatTimestamp(c.start + c.duration, ",")).append('\n')
        b.append(c.line(mode)).append('\n').append('\n')
    }
    return b.toString()
}

/** cue 列表 → VTT 全文（首行 WEBVTT，时间戳用点，无序号）。 */
fun serializeVtt(cues: List<AsrCue>, mode: SubtitleMode = SubtitleMode.sourceOnly): String {
    val b = StringBuilder("WEBVTT\n")
    for (c in usableCues(cues)) {
        b.append('\n')
        b.append(formatTimestamp(c.start, ".")).append(" --> ").append(formatTimestamp(c.start + c.duration, ".")).append('\n')
        b.append(c.line(mode)).append('\n')
    }
    return b.toString()
}

/** SRT/VTT 时间戳 → 秒（`HH:MM:SS,mmm` 或 `HH:MM:SS.mmm`，兼容两种分隔符）。 */
private fun parseTimestamp(s: String): Double? {
    val m = Regex("^(\\d+):(\\d+):(\\d+)[,.](\\d+)$").find(s.trim()) ?: return null
    return m.groupValues[1].toInt() * 3600.0 +
        m.groupValues[2].toInt() * 60.0 +
        m.groupValues[3].toInt() +
        m.groupValues[4].toInt() / 1000.0
}

private val CUE_TIME_RE = Regex("(\\d+:\\d+:\\d+[,.]\\d+)\\s*-->\\s*(\\d+:\\d+:\\d+[,.]\\d+)")

/** SRT/VTT 全文 → cue 列表（播放器字幕轨装载用，2026-10-05 块附件通道）。
 *  口径与序列化对偶：空文本 cue 丢弃（usableCues 同规则）、序号行跳过、cue 间以空行分隔。
 *  VTT cue 标识行（非时间戳的单行）同样跳过。解析失败不抛（字幕轨是增强不是必需）：坏时间戳的段整体跳过。 */
fun parseSrtVtt(content: String): List<AsrCue> {
    val cues = mutableListOf<AsrCue>()
    val blocks = content.replace("\r\n", "\n").split("\n\n")
    for (block in blocks) {
        val lines = block.split("\n").filter { l -> l.trim().isNotEmpty() }
        if (lines.isEmpty()) continue
        val idx = if (CUE_TIME_RE.containsMatchIn(lines.first())) 0 else 1
        if (idx >= lines.size) continue
        val m = CUE_TIME_RE.find(lines[idx]) ?: continue // 坏段跳过（增强非必需，不抛）
        val start = parseTimestamp(m.groupValues[1]) ?: continue
        val end = parseTimestamp(m.groupValues[2])
        val text = lines.drop(idx + 1).joinToString("\n").trim()
        if (!hasSubstantiveText(text)) continue
        cues.add(
            AsrCue(
                start = start,
                duration = end?.let { e -> (e - start).coerceAtLeast(0.0) } ?: 0.0,
                text = text,
            ),
        )
    }
    return cues.sortedBy { c -> c.start }
}

/** 一条字幕产物文件：[lang] 为 null 表示主文件（仅原文 / 双语），否则为目标语言码。 */
data class SubtitleFile(val path: String, val ext: String, val lang: String? = null) {
    /** 按钮文案后缀：`SRT` / `SRT·中译`。 */
    val label: String
        get() = ext.uppercase() + (if (lang == null) "" else "·${languageLabel(lang!!)}译")
}

/** 文件名 → 译文语言码：`{itemId}.{lang}.srt|.vtt` 命中则返回 lang，否则 null。
 *  纯函数（不碰文件系统），便于单测文件名契约——译文文件全靠这个名字规则被列出来。 */
fun translationLangOf(itemId: String, fileName: String): String? =
    Regex("^${Regex.escape(itemId)}\\.([a-zA-Z-]+)\\.(srt|vtt)$").find(fileName)?.groupValues?.get(1)

/** 块级字幕的文件名 stem（block-artifact-workflow.md §2.5）：`{itemId}.{blockStem}`——
 *  blockStem 由 block_key 相对路径转写（`/`→`_`，去掉 `local://` 前缀），可读且文件名安全；
 *  与条目级 `{itemId}` 不冲突。 */
fun subtitleBlockFileStem(blockKey: String): String {
    val rel = if (blockKey.startsWith("local://")) blockKey.substring("local://".length) else blockKey
    return rel.replace(Regex("[/\\\\]"), "_")
}
