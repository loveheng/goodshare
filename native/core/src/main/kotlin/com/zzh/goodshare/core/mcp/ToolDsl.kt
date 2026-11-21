package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.action.ActionErrorCode
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.CommandResult
import com.zzh.goodshare.core.model.InboxItem

/** MCP 工具层共用小件（lib/mcp/tools.dart 顶层 helper 对位）。 */

/** get_item 图片内联单文件上限（Binder 1MB 事务对策，face §3.1）。 */
const val K_INLINE_MAX_BYTES = 512 * 1024

/** get_item 字幕内容内联上限（超出只报 size；1 小时转写约 50KB，256KB 帽余量充足）。 */
const val K_SUBTITLE_INLINE_MAX_BYTES = 256 * 1024

/** 动作层拒绝（校验不过/不可见/越权）→ MCP 参数错误 -32602 + data{code,hint}：
 *  大模型不只是「看到报错」，还能读懂原因并自我纠正（如 edit_locked → 先 unlock_edit 再重试）。 */
fun <T> guarded(run: () -> T): T = try {
    run()
} catch (e: ActionException) {
    throw McpRpcError(ERR_INVALID_PARAMS, e.message, linkedMapOf<String, Any?>("code" to e.code).apply {
        if (e.hint != null) put("hint", e.hint)
    })
}

/** 参数宽容：limit/offset 接受数字字符串（clamp）；布尔 on 严格校验在工具侧（face §7-6）。 */
fun clampInt(v: Any?, def: Int, min: Int, max: Int): Int = when (v) {
    is Int -> v.coerceIn(min, max)
    is Long -> v.toInt().coerceIn(min, max)
    is Double -> v.toInt().coerceIn(min, max)
    is String -> v.toIntOrNull()?.coerceIn(min, max) ?: def
    else -> def
}

/** 附件/blob MIME 推断（与 resources/read blobMimeOf 同表）。 */
fun mimeOf(path: String): String = blobMimeOf(path)

fun strArg(v: Any?): String? = v as? String

fun intArg(v: Any?): Long? = when (v) {
    is Long -> v
    is Int -> v.toLong()
    is Double -> v.toLong()
    is String -> v.toLongOrNull()
    else -> null
}

fun boolArg(v: Any?): Boolean? = v as? Boolean

/** 纯链接检测：add_item 自动识别（^https?://\S+$ → url，否则 note）。 */
fun detectType(content: String): String =
    if (Regex("^https?://\\S+$").matches(content)) InboxItem.TYPE_URL else InboxItem.TYPE_NOTE

/** preview 降级实现（UNCERTAIN: 2026-11-21 未对拍——Dart preview getter = rich_text
 *  titleToPlain/markdownToPlain（E4 缓办面，InboxItem.kt 缓办注记）；此处降级取
 *  humanTldr ?? rawContent 首行。list_items/get_timeline_context 的 preview 字段与
 *  resources/list name 回退同口径，T3.7 对照法复核、E4 移植后替换。） */
fun previewOf(item: InboxItem): String =
    item.humanTldr ?: item.rawContent?.lineSequence()?.firstOrNull() ?: ""

/** 块能力工具统一返回契约（block-artifact-workflow.md §7）：调用即返
 *  queued + task_id + message，产出落点一致——与 transcribe_item 的 job_id 模式同构，
 *  让模型「看到任务在跑」而自我抑制重复发起；与动作层入队互斥（硬拒绝）互补：
 *  软引导治「以为没成功」，硬拒绝治「连发刷队」。门禁与块类型校验一律由动作层发出，本层不复制。 */
fun blockQueued(r: CommandResult, what: String): List<Map<String, Any?>> = listOf(
    textJson(
        linkedMapOf<String, Any?>().apply {
            put("status", "queued")
            if (r.jobId != null) put("task_id", r.jobId)
            put(
                "message",
                "${what}已入队，稍后用 get_item 读 block_artifacts 字段取产出" +
                    "（task_id 可查 get_job_status）；同块同任务重复调用会被拒绝，不必重试",
            )
            putAll(r.toJson())
        }
    )
)
