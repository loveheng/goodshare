package com.zzh.goodshare.core.model

/** 视频切片段（lib/ai/video_clips.dart ClipSegment 逐字移植，段结构 v2 2026-09-29）。
 *  status=marked 仅时间点未处理；processing 已入队；done/failed 链路结果（note 说明）。 */
data class ClipSegment(
    val startMs: Long,
    val endMs: Long,
    val steps: List<String> = emptyList(),
    val status: String = K_CLIP_STATUS_MARKED,
    val clipPath: String? = null,
    val text: String? = null,
    val summary: String? = null,
    val note: String? = null,
    val blockKey: String? = null,
    val createdAt: Long,
) {
    val durationMs: Long get() = endMs - startMs

    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>(
            "start_ms" to startMs,
            "end_ms" to endMs,
            "steps" to steps,
            "status" to status,
        )
        if (blockKey != null) m["block_key"] = blockKey
        if (clipPath != null) m["clip_path"] = clipPath
        if (text != null) m["text"] = text
        if (summary != null) m["summary"] = summary
        if (note != null) m["note"] = note
        m["created_at"] = createdAt
        return m
    }

    companion object {
        /** fromJson：区间非法抛 FormatException（apply_ai_result 的 clip 段转拒绝码不静默）。 */
        fun fromJson(j: Map<String, Any?>): ClipSegment {
            val s = j["start_ms"] as? Long ?: (j["start_ms"] as? Int)?.toLong()
            val e = j["end_ms"] as? Long ?: (j["end_ms"] as? Int)?.toLong()
            if (s == null || e == null || e <= s) {
                throw IllegalArgumentException("切片区间非法（start_ms/end_ms）")
            }
            return ClipSegment(
                startMs = s,
                endMs = e,
                steps = if (j["steps"] is List<*>) {
                    normalizeClipSteps((j["steps"] as List<*>).filterIsInstance<String>())
                } else emptyList(),
                status = (j["status"] as? String) ?: K_CLIP_STATUS_MARKED,
                blockKey = j["block_key"] as? String,
                clipPath = j["clip_path"] as? String,
                text = j["text"] as? String,
                summary = j["summary"] as? String,
                note = j["note"] as? String,
                createdAt = (j["created_at"] as? Number)?.toLong() ?: 0L,
            )
        }
    }
}


const val K_CLIP_STATUS_MARKED = "marked"
const val K_CLIP_STATUS_PROCESSING = "processing"
const val K_CLIP_STATUS_DONE = "done"
const val K_CLIP_STATUS_FAILED = "failed"
const val K_CLIP_STEP_EXTRACT = "extract"
const val K_CLIP_STEP_TRANSCRIBE = "transcribe"
const val K_CLIP_STEP_SUMMARY = "summary"
val K_CLIP_STEP_ORDER = listOf(K_CLIP_STEP_EXTRACT, K_CLIP_STEP_TRANSCRIBE, K_CLIP_STEP_SUMMARY)

/** 步骤归一：去重 + 摘要自动带动转写前置（E2 摘要需转写产物）+ 按 canonical 序排。 */
fun normalizeClipSteps(steps: List<String>): List<String> {
    val set = steps.toMutableSet()
    if (K_CLIP_STEP_SUMMARY in set) set.add(K_CLIP_STEP_TRANSCRIBE)
    return K_CLIP_STEP_ORDER.filter { it in set }
}
