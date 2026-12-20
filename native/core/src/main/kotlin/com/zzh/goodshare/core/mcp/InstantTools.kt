package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.model.InboxItem
import java.security.MessageDigest
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.schedule

/** 即时消费族（instant 配额池）工具实现（lib/mcp/tools.dart ai_suggest_tags /
 *  ai_summarize_now 逐字移植；sampling 反向推理产品化一期，instant-ai-sampling.md）。
 *  纯只读零写路径；宿主失败返回结构化 status 不 isError——环境态不计宿主熔断。 */

/** 即时摘要专用 prompt（SSOT：instant-ai-sampling.md §4.1a，施工照录）。
 *  两消费者共用单一出处，禁各自复制：MCP 工具 ai_summarize_now 与（Flutter 侧）
 *  详情页端侧异步路径——原生 :core 侧仅 MCP 消费。 */
object InstantPrompts {
    const val SYSTEM =
        "你是中文摘要引擎。为给定内容输出一段直接可用的摘要正文，不要输出解释、前言或代码块包裹。"

    fun userPrompt(item: InboxItem, body: String): String =
        "请为以下内容生成一段简洁准确的中文摘要（200 字左右，概括核心内容与关键结论）：\n\n" +
            "条目标题：${item.humanTitle ?: "（无）"}\n\n正文：\n$body"

    /** 按备注（灵感）改写正文 prompt：与摘要 prompt 同住单一出处，禁各自复制。 */
    val REWRITE_SYSTEM =
        "你是中文编辑引擎。严格按照用户备注的要求改写给定正文，直接输出改写后的完整正文，" +
            "不要输出解释、前言或代码块包裹。备注与正文冲突时以备注为准。"

    fun rewriteUserPrompt(remark: String, item: InboxItem, body: String): String =
        "请按照以下备注改写正文（保留正文中合法的 Markdown 结构与图片/媒体占位）：\n\n" +
            "备注：$remark\n\n条目标题：${item.humanTitle ?: "（无）"}\n\n正文：\n$body"

    /** AI 生成灵感 prompt：与摘要/改写 prompt 同住单一出处，禁各自复制。 */
    val INSPIRATION_SYSTEM =
        "你是灵感助手。根据给定条目内容生成一段用户的灵感备注：这个内容带来的启发、可以延伸的想法或使用点子，" +
            "50 字以内，口语化、可直接采用，直接输出灵感文字本身，不要输出解释、前言或代码块包裹。"

    fun inspirationPrompt(item: InboxItem, body: String): String =
        "请为以下条目生成一段灵感备注：\n\n条目标题：${item.humanTitle ?: "（无）"}\n\n正文：\n$body"
}

/** sampling 反向请求的结果三态（与 ai_suggest_tags 结构化 status 同口径）：
 *  no_content / sampling_unavailable 由工具层在发射前判定，不经代理。 */
sealed class SamplingReply {
    abstract val status: String
    abstract val text: String?
    abstract val hint: String?
    abstract val code: Int?

    class Ok(val value: String) : SamplingReply() {
        override val status = "ok"; override val text = value; override val hint = null; override val code = null
    }

    class Quota(val h: String, val c: Int) : SamplingReply() {
        override val status = "sampling_quota_exceeded"; override val text = null; override val hint = h; override val code = c
    }

    class Failed(val h: String, val c: Int = ERR_AUTH) : SamplingReply() {
        override val status = "sampling_failed"; override val text = null; override val hint = h; override val code = c
    }
}

/** 工具经本代理发射 sampling 反向请求（ai-app-split.md §3.11 / instant-ai-sampling.md §4.3）。
 *  收口：single-flight 去重 + 4000 字符硬截断 + 降级映射 + TTFT 超时。
 *
 *  TTFT 说明：goodshare 工具层在 sampling 通道上只能看到宿主最终回程帧——回程是宿主新
 *  POST/answerReverse 唤醒，心跳帧是 goodshare→宿主的保活（非入站）。故 30s 超时挂在
 *  sampling future 上：发射后 30s 内未拿到回程即 abort → sampling_failed，底层请求
 *  成孤儿（回程静默丢弃、无害，宿主白扣 1 次配额，与 instant-ai-sampling.md §4.3 一致）。
 *  现行协议下「首帧」等价于「回程」，此即 30s 首帧等价的忠实实现。 */
class AiSamplingProxy(private val ttftTimeoutMs: Long = 30_000L) {

    private val inflight = ConcurrentHashMap<String, CompletableFuture<SamplingReply>>()

    fun run(
        systemPrompt: String,
        userPrompt: String,
        pool: String,
        sampling: (Map<String, Any?>) -> Any?,
        maxTokens: Int = 1024,
    ): CompletableFuture<SamplingReply> {
        // 1) 4000 字符硬截断（instant-ai-sampling.md P1-2）：禁静默截断，注记统一加。
        var text = userPrompt
        if (text.length > 4000) {
            text = "（原文超长，以下仅为前 4000 字）\n\n${text.substring(0, 4000)}"
        }
        val params = linkedMapOf<String, Any?>(
            "messages" to listOf(
                linkedMapOf<String, Any?>(
                    "role" to "user",
                    "content" to linkedMapOf<String, Any?>("type" to "text", "text" to text),
                ),
            ),
            "systemPrompt" to systemPrompt,
            "maxTokens" to maxTokens,
            "pool" to pool,
        )
        // 2) single-flight 去重（指纹基于最终 payload；非确定成分禁入，否则去重静默失效）。
        val fingerprint = fingerprint(systemPrompt, text, pool, maxTokens)
        val existing = inflight[fingerprint]
        if (existing != null) return existing
        val future = emit(sampling, params)
        inflight[fingerprint] = future
        future.whenComplete { _, _ -> inflight.remove(fingerprint) }
        return future
    }

    private fun emit(
        sampling: (Map<String, Any?>) -> Any?,
        params: Map<String, Any?>,
    ): CompletableFuture<SamplingReply> {
        val completer = CompletableFuture<SamplingReply>()
        val timer = Timer("sampling-ttft", true)
        var settled = false
        // abort 语义：不取消底层请求，成孤儿；后续错误已由 whenComplete 接住，无 unhandled。
        timer.schedule(ttftTimeoutMs) {
            synchronized(completer) {
                if (settled) return@schedule
                settled = true
            }
            completer.complete(
                SamplingReply.Failed("宿主后台响应超时（即时摘要通道），建议前台运行或转后台管线")
            )
        }
        val reply: SamplingReply = try {
            toReply(sampling(params))
        } catch (e: Exception) {
            toReplyError(e)
        }
        synchronized(completer) {
            if (!settled) {
                settled = true
                timer.cancel()
                completer.complete(reply)
            } else {
                timer.cancel()
            }
        }
        return completer
    }

    private fun toReply(raw: Any?): SamplingReply {
        var text = ""
        if (raw is Map<*, *>) {
            val content = raw["content"]
            if (content is Map<*, *> && content["text"] is String) text = content["text"] as String
        }
        return SamplingReply.Ok(text)
    }

    private fun toReplyError(e: Exception): SamplingReply =
        if (e is McpRpcError) {
            if (e.code == ERR_HOST_REJECTED) SamplingReply.Quota(e.message, e.code)
            else SamplingReply.Failed(e.message, e.code)
        } else {
            SamplingReply.Failed(e.toString())
        }

    private fun fingerprint(system: String, user: String, pool: String, maxTokens: Int): String =
        MessageDigest.getInstance("MD5")
            .digest("$system $user $pool $maxTokens".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/** 即时消费族两个工具（@McpTool 注册；dispatch 形状见 [ToolRegistry]）。 */
class InstantTools {

    @McpTool(name = "ai_suggest_tags")
    fun aiSuggestTags(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        // M3 接缝扩展（ai-app-split.md §3.11）：sampling 反向推理的最小消费工具。
        // 只读：读条目正文 → 反向请求宿主 LLM → 同步回建议，不产生任何写路径。
        val id = strArg(args["id"])
        if (id.isNullOrEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val item = ctx.repo.byId(id, aiVisible = true)
            ?: throw McpRpcError(ERR_INVALID_PARAMS, "条目不存在或不可见: $id")
        val body = item.bodyText
        if (body.trim().isEmpty()) {
            return listOf(textJson(linkedMapOf<String, Any?>(
                "status" to "no_content",
                "hint" to "条目无正文（如未 OCR 的图片/未转写的音频），无法提取标签",
            )))
        }
        val sampling = ctx.sampling
        if (sampling == null) {
            return listOf(textJson(linkedMapOf<String, Any?>(
                "status" to "sampling_unavailable",
                "hint" to "宿主须以带 _meta.progressToken 的流式调用触发本工具，且声明支持 sampling",
            )))
        }
        val reply = try {
            sampling(
                linkedMapOf<String, Any?>(
                    "messages" to listOf(
                        linkedMapOf<String, Any?>(
                            "role" to "user",
                            "content" to linkedMapOf<String, Any?>(
                                "type" to "text",
                                "text" to "从以下条目内容提取 3~5 个贴合内容的中文短语标签，" +
                                    "只返回一个 JSON 字符串数组，不要输出其他文字。\n\n" +
                                    "条目标题：${item.humanTitle ?: "（无）"}\n\n正文：\n$body",
                            ),
                        ),
                    ),
                    "systemPrompt" to "你是标签提取器。输出严格为 JSON 字符串数组。",
                    "maxTokens" to 256,
                )
            )
        } catch (e: McpRpcError) {
            return listOf(textJson(linkedMapOf<String, Any?>(
                "status" to (if (e.code == ERR_HOST_REJECTED) "sampling_quota_exceeded" else "sampling_failed"),
                "code" to e.code,
                "reason" to e.message,
            )))
        }
        return listOf(textJson(linkedMapOf<String, Any?>(
            "status" to "ok",
            "item_id" to id,
            "tags" to parseSamplingTags(reply),
        )))
    }

    @McpTool(name = "ai_summarize_now")
    fun aiSummarizeNow(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        // instant-ai-sampling.md §4.1：即时摘要消费工具。只读：读条目正文 → 经
        // AiSamplingProxy 反向请求宿主 LLM → 同步回预览摘要，不落库/不入队/零写路径。
        val id = strArg(args["id"])
        if (id.isNullOrEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        val item = ctx.repo.byId(id, aiVisible = true)
            ?: throw McpRpcError(ERR_INVALID_PARAMS, "条目不存在或不可见: $id")
        val body = item.bodyText
        if (body.trim().isEmpty()) {
            return listOf(textJson(linkedMapOf<String, Any?>(
                "status" to "no_content",
                "hint" to "条目无正文（如未 OCR 的图片/未转写的音频），无法生成摘要",
            )))
        }
        val sampling = ctx.sampling
        if (sampling == null) {
            return listOf(textJson(linkedMapOf<String, Any?>(
                "status" to "sampling_unavailable",
                "hint" to "宿主须以带 _meta.progressToken 的流式调用触发本工具，且声明支持 sampling",
            )))
        }
        val reply = proxy.run(
            systemPrompt = InstantPrompts.SYSTEM,
            userPrompt = InstantPrompts.userPrompt(item, body),
            pool = "instant",
            sampling = sampling,
            maxTokens = 1024,
        ).join()
        if (reply.status == "ok") {
            return listOf(textJson(linkedMapOf<String, Any?>(
                "status" to "ok",
                "item_id" to id,
                "summary_md" to reply.text,
                "version" to item.version,
            )))
        }
        return listOf(textJson(linkedMapOf<String, Any?>().apply {
            put("status", reply.status)
            if (reply.code != null) put("code", reply.code)
            if (reply.hint != null) put("reason", reply.hint)
        }))
    }

    companion object {
        private val proxy = AiSamplingProxy()

        fun strArg(v: Any?): String? = v as? String

        /** 详情页 ⚡即时摘要 UI 消费端口（instant-ai-sampling.md §4.1 双消费者）：
         *  与 ai_summarize_now 同 prompt/同 proxy/同 4000 截断/同发射前判定（单一事实源，
         *  禁各自复制）。sampling 通道 = McpEngine.reverseRequest（Binder 宿主承载；
         *  未连入时通道抛 ERR_HOST_REJECTED → sampling_failed 快速失败，UI 显失败行）。
         *  同步阻塞（TTFT ≤30s）——调用方须在工作线程。 */
        fun summarizeNowForUi(item: InboxItem, sampling: ((Map<String, Any?>) -> Any?)?): InstantSummaryResult {
            val body = item.bodyText
            if (body.trim().isEmpty()) {
                return InstantSummaryResult("no_content", null, "条目无正文（如未 OCR 的图片/未转写的音频），无法生成摘要")
            }
            if (sampling == null) {
                return InstantSummaryResult("sampling_unavailable", null, "sampling 通道不可用（宿主未连入）")
            }
            return when (val r = proxy.run(
                systemPrompt = InstantPrompts.SYSTEM,
                userPrompt = InstantPrompts.userPrompt(item, body),
                pool = "instant",
                sampling = sampling,
                maxTokens = 1024,
            ).join()) {
                is SamplingReply.Ok -> InstantSummaryResult("ok", r.value, null)
                is SamplingReply.Quota -> InstantSummaryResult(r.status, null, r.hint)
                is SamplingReply.Failed -> InstantSummaryResult(r.status, null, r.hint)
            }
        }

        /** 详情页「AI 生成灵感」UI 消费端口：与 summarizeNowForUi 同 proxy/同 4000 截断/
         *  同发射前判定（单一事实源）。sampling 通道与同步阻塞语义同上；正文与标题全空才拒。 */
        fun generateInspirationForUi(item: InboxItem, sampling: ((Map<String, Any?>) -> Any?)?): InstantSummaryResult {
            val body = item.bodyText
            if (body.trim().isEmpty() && item.humanTitle.isNullOrBlank()) {
                return InstantSummaryResult("no_content", null, "条目无内容，无从生成灵感")
            }
            if (sampling == null) {
                return InstantSummaryResult("sampling_unavailable", null, "sampling 通道不可用（宿主未连入）")
            }
            return when (val r = proxy.run(
                systemPrompt = InstantPrompts.INSPIRATION_SYSTEM,
                userPrompt = InstantPrompts.inspirationPrompt(item, body),
                pool = "instant",
                sampling = sampling,
                maxTokens = 512,
            ).join()) {
                is SamplingReply.Ok -> InstantSummaryResult("ok", r.value, null)
                is SamplingReply.Quota -> InstantSummaryResult(r.status, null, r.hint)
                is SamplingReply.Failed -> InstantSummaryResult(r.status, null, r.hint)
            }
        }

        /** 详情页「按灵感（备注）改写正文」UI 消费端口：与 summarizeNowForUi 同 proxy/同 4000
         *  截断/同发射前判定（单一事实源，禁各自复制）。sampling 通道与同步阻塞语义同上。 */
        fun rewriteByRemarkForUi(remark: String, item: InboxItem, sampling: ((Map<String, Any?>) -> Any?)?): InstantSummaryResult {
            val body = item.bodyText
            if (body.trim().isEmpty()) {
                return InstantSummaryResult("no_content", null, "条目无正文（如未 OCR 的图片/未转写的音频），无法改写")
            }
            if (sampling == null) {
                return InstantSummaryResult("sampling_unavailable", null, "sampling 通道不可用（宿主未连入）")
            }
            return when (val r = proxy.run(
                systemPrompt = InstantPrompts.REWRITE_SYSTEM,
                userPrompt = InstantPrompts.rewriteUserPrompt(remark, item, body),
                pool = "instant",
                sampling = sampling,
                maxTokens = 2048,
            ).join()) {
                is SamplingReply.Ok -> InstantSummaryResult("ok", r.value, null)
                is SamplingReply.Quota -> InstantSummaryResult(r.status, null, r.hint)
                is SamplingReply.Failed -> InstantSummaryResult(r.status, null, r.hint)
            }
        }
    }
}

/** UI 即时摘要结果（详情页 ⚡ 消费）：status 口径与工具层结构化 status 同名
 *  （ok / no_content / sampling_unavailable / sampling_failed / sampling_quota_exceeded）。 */
data class InstantSummaryResult(
    val status: String,
    val summaryMd: String?,
    val hint: String?,
)

/** 工具返回块形状：单文本块包裹 JSON 字符串（`{"type":"text","text":<json>}`）。 */
fun textJson(payload: Map<String, Any?>): Map<String, Any?> =
    linkedMapOf("type" to "text", "text" to McpJson.encode(payload))
