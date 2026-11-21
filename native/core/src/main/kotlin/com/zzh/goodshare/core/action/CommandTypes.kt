package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.model.DartJson
import com.zzh.goodshare.core.model.ClipSegment
import com.zzh.goodshare.core.model.InboxItem

/** 命令发起主体（lib/action/commands.dart 逐字移植，Human-AI Parity 基石）。
 *  **刻意不由命令载荷携带**——否则大模型可在 JSON 里自声明 ui 越权；主体由传输层注入。 */
enum class CommandActor { ui, ai, pipeline }

/** 机器可读拒绝码：MCP 层原样进 JSON-RPC error.data，大模型读懂后自我纠正。 */
object ActionErrorCode {
    const val INVALID_REQUEST = "invalid_request"
    const val NOT_FOUND = "not_found"
    const val FORBIDDEN = "forbidden"
    const val EDIT_LOCKED = "edit_locked"
    const val SCHEMA_INVALID = "schema_invalid"
    const val VERSION_CONFLICT = "version_conflict"
}

/** 动作被拒绝。UI catch 弹 SnackBar；AI 转错误对象（code+hint）自我纠正（如 edit_locked→先 unlock）。 */
class ActionException(
    override val message: String,
    val code: String = ActionErrorCode.INVALID_REQUEST,
    val hint: String? = null,
) : Exception(message) {
    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>("code" to code, "message" to message)
        if (hint != null) m["hint"] = hint
        return m
    }
}

/** 命令执行结果：**写路径一律回最新条目快照**——AI 没有眼睛，靠返回值对齐状态（状态可见性对称）。 */
class CommandResult(
    val op: String,
    val targetId: String? = null,
    val item: InboxItem? = null,
    val note: String? = null,
    val jobId: String? = null,
) {
    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>("ok" to true, "op" to op)
        if (targetId != null) m["id"] = targetId
        if (note != null) m["note"] = note
        if (jobId != null) m["job_id"] = jobId
        if (item != null) m["item"] = itemToJson(item)
        return m
    }
}

/** 条目快照 JSON：**MCP 与命令结果的唯一序列化口径**（get_item 同形状，防上下文双形）。 */
fun itemToJson(it: InboxItem): Map<String, Any?> {
    val m = linkedMapOf<String, Any?>(
        "id" to it.id,
        "type" to it.itemType,
        "title" to it.humanTitle,
        "tldr" to it.humanTldr,
        "text" to it.bodyText,
        "tags" to it.tags,
        "edit_locked" to it.editLocked,
        "is_processed" to it.isProcessed,
        "is_vault" to it.isVault,
        "is_pinned" to it.isPinned,
        "is_deleted" to it.isDeleted,
        "version" to it.version,
        "machine_json" to tryDecode(it.machineJson),
    )
    if (!it.summaryMd.isNullOrTrimmedEmpty()) {
        m["summary"] = it.summaryMd!!.trim()
        m["summary_stale"] = it.isSummaryStale
    }
    if (!it.templateOutput.isNullOrTrimmedEmpty()) {
        m["template_output"] = it.templateOutput!!.trim()
        m["template_output_stale"] = it.isTemplateOutputStale
        if (it.templateId != null) m["template_id"] = it.templateId
    }
    if (it.hasTranslation) {
        m["translation"] = linkedMapOf("lang" to it.translateLang, "text" to it.translatedMd)
    }
    m["source"] = linkedMapOf("app" to it.sourceApp, "type" to it.sourceType)
    m["created_at"] = iso8601(it.createdAt)
    m["file"] = it.rawFilePath
    return m
}

/** Dart DateTime.fromMillisecondsSinceEpoch(...).toIso8601String() 对位：本地时区 '2026-11-21T09:30:00.000'。
 *  Dart toIso8601String 不带 'Z' 后缀（本地时间），毫秒三位恒在。 */
internal fun iso8601(ms: Long): String {
    val cal = java.util.Calendar.getInstance(java.util.TimeZone.getDefault())
    cal.timeInMillis = ms
    fun p2(v: Int) = v.toString().padStart(2, '0')
    fun p3(v: Int) = v.toString().padStart(3, '0')
    return "${cal.get(java.util.Calendar.YEAR)}-${p2(cal.get(java.util.Calendar.MONTH) + 1)}-" +
        "${p2(cal.get(java.util.Calendar.DAY_OF_MONTH))}T${p2(cal.get(java.util.Calendar.HOUR_OF_DAY))}:" +
        "${p2(cal.get(java.util.Calendar.MINUTE))}:${p2(cal.get(java.util.Calendar.SECOND))}." +
        p3(cal.get(java.util.Calendar.MILLISECOND))
}

private fun String?.isNullOrTrimmedEmpty(): Boolean = this == null || this.trim().isEmpty()

/** Dart jsonDecode 对位（历史脏数据不阻断读取，机器态按缺失处理）。 */
internal fun tryDecode(raw: String?): Any? {
    if (raw == null || raw.isEmpty()) return null
    return try {
        InboxItem.jsonValueOf(DartJson.decodeStrict(raw))
    } catch (_: Exception) {
        null
    }
}

/** AI 写回会话态（ai-writeback-revert §4）：仅一个短串存 doc_meta_json.ai_session_state
 *  （§3.2：长文本进 Meta 会内存膨胀——正文快照一律走 human_md_baseline / ai_revisions）。 */
enum class AiSessionPhase { idle, pending, restored }

/** ReconstructResult 载荷载体（lib/ai/reconstructor.dart 对位：apply_ai_result 的 result 字段）。
 *  T1.7 补齐块通道与回写元数据字段（T1.6 子集口径续）：fromJson 不解析它们（管线内部构造），
 *  note=原因说明（R1：人 AI 同读一句），blockKey 非空=块任务（条目级字段零触碰）。 */
class ReconstructResult(
    val humanMd: String,
    val machineJson: Map<String, Any?>? = null,
    val tags: List<String> = emptyList(),
    val itemType: String? = null,
    val facets: Map<String, List<String>>? = null,
    val translatedMd: String? = null,
    val translateLang: String? = null,
    val summaryMd: String? = null,
    val templateOutput: String? = null,
    val templateId: String? = null,
    val clip: ClipSegment? = null,
    val note: String? = null,
    val docMetaJson: String? = null,
    val blockKey: String? = null,
    val blockArtifacts: List<com.zzh.goodshare.core.data.BlockArtifactInput>? = null,
    val blockResetKinds: List<String>? = null,
)
