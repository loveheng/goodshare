package com.zzh.goodshare.core.markdown

import java.util.Locale

/** 媒体 url 后缀归类（lib/rich_text.dart MediaSuffix 逐字移植，白名单两档）。 */
enum class MediaSuffix {
    /** 音频，可直接内嵌播放。 */
    audioPlayable,

    /** 音频但平台兼容性存疑（如 .amr）：parse 照常归 AudioBlock（AST 不携带能力信息），呈现层降级为文件卡。 */
    audioDegrade,

    /** 视频。 */
    video,

    /** 非媒体或未识别。 */
    unknown,
}

private val AUDIO_PLAYABLE_EXT = setOf(".mp3", ".m4a", ".aac", ".wav", ".opus")
private val AUDIO_DEGRADE_EXT = setOf(".amr")
private val VIDEO_EXT = setOf(".mp4", ".mov", ".webm", ".m3u8")

/** url → 后缀归类。取 Dart `Uri.tryParse(url).path`（剥 scheme/authority、截 ?/#、点段归一）
 *  后 lowercase 与白名单比对；parse 与呈现层共用单一事实源。
 *
 *  Dart Uri 窄口径对位（2026-11-21 /tmp 实证钉样 19 形，见 MarkdownMediaTest）：
 *  - `local://shares/a.m4a` → `/a.m4a`（host=shares）；`local://v.mp4` → ``（空 path → unknown，实然怪点）；
 *  - authority 字符 Dart 宽松接受（空格/管道不判失败），本端口同样不校验；
 *  - 点段归一对层级/相对路径同样生效（`a.mp3/..` → `./`、`a/./b.m4a` → `a/b.m4a`）；
 *  - 非 ASCII/空格的百分号编码省略——编码不引入/消除 `.`，对扩展名判定中性。
 *  tryParse 失败（无 scheme 结构）回退原串截 ?/#（Dart `?? url` 同向）。 */
fun classifyMediaUrl(url: String): MediaSuffix {
    val path = dartUriPath(url)
    val dot = path.lastIndexOf('.')
    if (dot < 0 || dot == path.length - 1) return MediaSuffix.unknown
    val ext = path.substring(dot).lowercase(Locale.ROOT)
    if (ext in AUDIO_PLAYABLE_EXT) return MediaSuffix.audioPlayable
    if (ext in AUDIO_DEGRADE_EXT) return MediaSuffix.audioDegrade
    if (ext in VIDEO_EXT) return MediaSuffix.video
    return MediaSuffix.unknown
}

private val SCHEME_RE = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")

/** Dart `Uri.tryParse(url)?.path ?? url` 的窄口径对位。 */
internal fun dartUriPath(url: String): String {
    val m = SCHEME_RE.find(url)
    val path: String
    val absolute: Boolean
    if (m == null) {
        path = url.substringBeforeAny('?', '#')
        absolute = false
    } else {
        val after = url.substring(m.value.length)
        if (after.startsWith("//")) {
            val rest = after.substring(2)
            val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            path = if (end == -1) "" else rest.substring(end).substringBeforeAny('?', '#')
            absolute = true
        } else {
            path = after.substringBeforeAny('?', '#')
            absolute = false
        }
    }
    if (!path.contains('.')) return path
    return normalizeDotSegments(path, absolute)
}

private fun String.substringBeforeAny(vararg delims: Char): String {
    var cut = length
    for (d in delims) indexOf(d).takeIf { it >= 0 }?.let { if (it < cut) cut = it }
    return substring(0, cut)
}

/** 点段归一（Dart Uri.parse 实测口径）：`.` 丢弃、`..` 弹栈，相对路径越根保留 `..`，
 *  绝对路径根上 `..` 丢弃；相对结果弹空且原含点段 → `./`（`a.mp3/..` 实测）。 */
private fun normalizeDotSegments(path: String, absolute: Boolean): String {
    val segs = path.split('/')
    val out = mutableListOf<String>()
    var i = 0
    if (absolute && segs.isNotEmpty() && segs[0].isEmpty()) {
        out.add("") // 根标记
        i = 1
    }
    var leadingDotDots = 0
    var poppedToEmpty = false
    for (k in i until segs.size) {
        when (val seg = segs[k]) {
            "." -> {}
            ".." -> {
                if (out.size > (if (absolute) 1 else 0) && out.last() != ".." && out.last().isNotEmpty()) {
                    out.removeAt(out.size - 1)
                    if (out.size == (if (absolute) 1 else 0)) poppedToEmpty = true
                } else if (!absolute) {
                    if (out.isEmpty()) leadingDotDots++ else if (out.last() != "..") leadingDotDots++
                }
            }
            else -> out.add(seg)
        }
    }
    val joined = out.joinToString("/")
    val prefix = "..".repeat(leadingDotDots).let { if (it.isEmpty()) "" else "$it/" }
    val body = prefix + joined
    if (body.isEmpty() && poppedToEmpty) return "./"
    return body
}
