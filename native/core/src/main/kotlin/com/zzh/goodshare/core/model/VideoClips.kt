package com.zzh.goodshare.core.model

/** 视频切片工具族（lib/ai/video_clips.dart 逐字移植；ClipSegment 模型本体在 ClipSegment.kt）。
 *  clips_json 解析防御：非 JSON / 坏段跳过，不拖垮整条目。 */

/** 解析条目的 clips_json（防御：非 JSON / 坏段跳过）。 */
fun parseClipsJson(raw: String?): List<ClipSegment> {
    if (raw == null || raw.isEmpty()) return emptyList()
    val root = try {
        DartJson.decodeStrict(raw)
    } catch (_: Exception) {
        return emptyList()
    }
    if (!root.isJsonArray) return emptyList()
    val out = mutableListOf<ClipSegment>()
    for (e in root.asJsonArray) {
        if (!e.isJsonObject) continue
        try {
            @Suppress("UNCHECKED_CAST")
            out.add(ClipSegment.fromJson(InboxItem.jsonValueOf(e) as Map<String, Any?>))
        } catch (_: IllegalArgumentException) {
            continue
        }
    }
    return out
}

fun encodeClipsJson(clips: List<ClipSegment>): String =
    DartJson.encode(clips.map { it.toJson() })

/** 区间合法性（动作层与 UI 共用）：0 ≤ start < end，时长 [1s, 30min]。 */
fun isValidClipInterval(startMs: Long, endMs: Long): Boolean =
    startMs >= 0 && endMs > startMs && (endMs - startMs) >= 1000 && (endMs - startMs) <= 30 * 60 * 1000

/** 把队列产出合并进既有切片列表（按 blockKey + 区间精确匹配；未找到则追加自愈）。 */
fun mergeClipResult(clips: List<ClipSegment>, result: ClipSegment): List<ClipSegment> {
    val idx = clips.indexOfFirst { it.blockKey == result.blockKey && it.startMs == result.startMs && it.endMs == result.endMs }
    if (idx == -1) return clips + result
    val out = clips.toMutableList()
    out[idx] = result
    return out
}
