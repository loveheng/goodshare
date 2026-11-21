package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.data.Repository
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/** 内嵌 MCP 服务引擎（lib/mcp/mcp_server.dart 的 :core 同步化移植）。
 *
 *  分发核心传输无关：HTTP（Streamable POST /mcp + GET SSE 下行）与 Binder
 *  （handleJsonRpc 零 HTTP）双承载共用本引擎；HTTP 专属语义（Origin 校验 /
 *  X-Api-Key 鉴权 / SSE 帧流 / keep-alive）由 :app 层承载（face §1/§2）。
 *
 *  契约要点（C1，face §2/§4/§5）：
 *  - M2.5 接缝扩展：capabilities 增 prompts/resources；tools/call 带 `_meta.progressToken`
 *    时 :app 层升级 SSE 帧流——opt-in 协商，无 token 维持单 JSON，桌面桥零破坏。
 *  - M3 接缝扩展：GET /mcp 开 SSE 下行长连接（[subscriptions] 承载）；sampling
 *    反向请求——请求帧 id 前缀 `srv_`，宿主按 id 回程唤醒（[answerReverse]）。
 *  - §3.12.1 `task_queued` 通知帧正文（**唯一定义处**）：**无 id**（goodhub
 *    BinderTransport 按「是否含 method/id」路由——带 id 会被判成反向请求响应）、
 *    params 恒空（仅提示「可能有任务」，禁据帧数推断任务数）。
 *  - #4/#5 Binder `_async` 长任务：工具 ∈ [BINDER_ASYNC_TOOLS] 且事件通道已接 →
 *    立即回 `{"_async":true}`，真实结果经 onEvent 推同 id 终帧（规避 Binder 调用
 *    预算 <5s ANR）。响应帧（id+result/error，无 method）与反向请求帧（id+method）
 *    经同一通道，宿主按「是否含 method」路由。 */
class McpEngine(
    private val repo: Repository,
    private val handler: ItemActionHandler = ItemActionHandler(repo),
    /** initialize 返回的 instructions；非空时覆盖内置文案（配置热更入口）。 */
    private val instructionsProvider: (() -> String?)? = null,
    /** documents 基路径（字幕产物扫描）；null = get_item 的 subtitles 字段跳过（DEGRADE）。 */
    val docsDir: String? = null,
    /** @McpTool 工具对象集（T3.4 起 44 全量接入）。 */
    toolObjects: List<Any> = listOf(
        InstantTools(),
        ReadTools(),
        WriteTools(),
        QueueTools(),
        BlockTools(),
        WorkspaceTools(),
        SeamTools(),
    ),
) {
    /** 订阅注册表 + 下行通道（§3.10）；公有供 :app 与测试复用。 */
    val subscriptions = ResourceSubscriptionHub()

    /** Binder 插件→宿主事件发射器（#4/#5）：经原生 `pushEvent` 通道转
     *  `IMcpCallback.onEvent` 推给 goodhub（progress / 反向请求 / `_async` 终帧）。
     *  仅 Binder 后台引擎接入；null 表示非 Binder（HTTP/测试 dispatch 路），
     *  反向请求与 `_async` 终帧不可用（采样走 SSE 流、工具同步返回）。 */
    var onEventEmitter: ((String) -> Unit)? = null

    /** 等待宿主回程响应的反向请求（§3.11）：id → future。 */
    private val pendingServerRequests = LinkedHashMap<String, CompletableFuture<Any?>>()
    private val serverReqSeq = AtomicInteger(0)

    private val asyncExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mcp-async").apply { isDaemon = true }
    }

    private val registry = ToolRegistry(toolObjects)

    init {
        // 条目变更 → 订阅推送（§3.10）：Repository 唯一写入口的变更事件流，
        // UI 写与 MCP 工具写统一覆盖（Dart start() 里 itemChanges.listen 对位）。
        repo.itemChangeListeners += { id -> subscriptions.onItemChanged(id) }
    }

    fun dispose() {
        asyncExecutor.shutdownNow()
        subscriptions.dispose()
        for (f in pendingServerRequests.values) f.completeExceptionally(McpRpcError(ERR_INTERNAL, "server 正在停止"))
        pendingServerRequests.clear()
    }

    /** Binder 入口：裸 JSON-RPC 请求字符串 → 响应字符串（零 HTTP）。
     *
     *  与 HTTP 层同协议语义，但**无** Origin 校验 / `X-Api-Key` 鉴权（Binder 侧走
     *  同签名 `signature` 权限，thirdconnect.md §1.2.6）/ 端口；反向请求响应经
     *  [answerReverse] 单独通道回注，长任务终帧与反向请求帧经 [onEventEmitter]
     *  外发。覆盖：常规请求（initialize/tools/resources/prompts）、通知（id==null，
     *  回空 ack）、反向请求响应（method==null 且 id 在途，唤醒 completer）、
     *  长任务 tools/call → 立即回 `{"_async":true}`（#4/#5）。 */
    fun handleJsonRpc(requestJson: String): String {
        val decoded = McpJson.decodeTree(requestJson)
        if (decoded == null) {
            return McpJson.encode(rpcErrorFrame(null, ERR_PARSE, "JSON 解析失败"))
        }
        // 2025-06-18 已移除 batch；收到数组/标量一律按无效请求处理（Dart msg is! Map 分支）。
        if (decoded !is Map<*, *>) {
            return McpJson.encode(rpcErrorFrame(null, ERR_INVALID_REQUEST, "仅支持单条 JSON-RPC 消息"))
        }
        val method = decoded["method"]
        val id = decoded["id"]
        // 反向请求响应回程（§3.11）：宿主按 id 经 answerReverse/POST 回 result/error，唤醒在途 completer。
        if (method == null && id != null && pendingServerRequests.containsKey(id)) {
            completeReverse(id, decoded)
            return McpJson.encode(ackFrame())
        }
        if (id == null) {
            // 通知（如 notifications/initialized）：无需应答，回空 ack（Binder call 也需返回字符串）。
            return McpJson.encode(ackFrame())
        }
        if (method !is String) {
            return McpJson.encode(rpcErrorFrame(id, ERR_INVALID_REQUEST, "缺少 method"))
        }
        // #4/#5：Binder 长任务（事件通道已接 + 工具在 [BINDER_ASYNC_TOOLS]）走 `_async`
        // + onEvent 终帧——call 立即秒回，真实结果后台算出后经 onEvent 推同 id 终帧，
        // 避免同步阻塞越过 Binder 调用预算（§1.2.3 <5s）触发 ANR（sampling 最长 90s）。
        if (method == "tools/call" && onEventEmitter != null) {
            val p = decoded["params"] as? Map<*, *>
            val name = p?.get("name")
            if (name is String && BINDER_ASYNC_TOOLS.contains(name)) {
                @Suppress("UNCHECKED_CAST")
                val args = (p?.get("arguments") as? Map<String, Any?>) ?: emptyMap()
                runAsyncTool(id, name, args)
                return McpJson.encode(
                    linkedMapOf<String, Any?>(
                        "jsonrpc" to "2.0",
                        "id" to id,
                        "result" to linkedMapOf<String, Any?>("_async" to true),
                    )
                )
            }
        }
        return try {
            val result = dispatch(method, decoded["params"])
            McpJson.encode(frame(id, result))
        } catch (e: McpRpcError) {
            McpJson.encode(errorFrame(id, e))
        } catch (e: Exception) {
            McpJson.encode(rpcErrorFrame(id, ERR_INTERNAL, "工具执行失败: $e"))
        }
    }

    // ── 方法分派（Dart _dispatch 逐字） ──

    private fun dispatch(method: String, params: Any?): Any? {
        val p = params as? Map<String, Any?> ?: emptyMap()
        return when (method) {
            "initialize" -> linkedMapOf<String, Any?>(
                "protocolVersion" to McpProtocol.negotiate(p["protocolVersion"]),
                "capabilities" to linkedMapOf<String, Any?>(
                    "tools" to linkedMapOf<String, Any?>("listChanged" to false),
                    "prompts" to linkedMapOf<String, Any?>(),
                    "resources" to linkedMapOf<String, Any?>("subscribe" to true),
                    "sampling" to linkedMapOf<String, Any?>(),
                ),
                "serverInfo" to linkedMapOf<String, Any?>("name" to "goodshare", "version" to "1.0.0"),
                "instructions" to (instructionsProvider?.invoke() ?: BUILTIN_INSTRUCTIONS),
            )
            "ping" -> linkedMapOf<String, Any?>()
            "tools/list" -> linkedMapOf<String, Any?>("tools" to toolSchemas())
            "tools/call" -> {
                val name = p["name"]
                if (name !is String) throw McpRpcError(ERR_INVALID_PARAMS, "缺少 tool name")
                @Suppress("UNCHECKED_CAST")
                val args = (p["arguments"] as? Map<String, Any?>) ?: emptyMap()
                val content = callTool(name, args, sampling = null, onDeviceComplete = null)
                linkedMapOf<String, Any?>("content" to content, "isError" to false)
            }
            "prompts/list" -> linkedMapOf<String, Any?>("prompts" to listPrompts())
            "prompts/get" -> {
                val name = p["name"]
                if (name !is String || name.isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "缺少 prompt name")
                // arguments 字段缺失 = CoW 原文通道（未渲染）；显式传（含空 map）= 渲染态
                val hasArgs = p["arguments"] is Map<*, *>
                @Suppress("UNCHECKED_CAST")
                val args = if (hasArgs) p["arguments"] as Map<String, Any?> else emptyMap()
                getPrompt(name, args, renderArgs = hasArgs)
            }
            "resources/list" -> linkedMapOf<String, Any?>("resources" to listResources(repo))
            "resources/read" -> {
                val uri = p["uri"]
                if (uri !is String || uri.isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "缺少资源 uri")
                linkedMapOf<String, Any?>("contents" to readResource(repo, uri))
            }
            "resources/subscribe" -> {
                val uri = p["uri"]
                if (uri !is String || !isValidSubscriptionUri(uri)) {
                    throw McpRpcError(
                        ERR_INVALID_PARAMS,
                        "非法订阅 URI: $uri（支持 goodshare://items 与 goodshare://items/{uuid}）",
                    )
                }
                subscriptions.subscribe(uri)
                linkedMapOf<String, Any?>()
            }
            "resources/unsubscribe" -> {
                val uri = p["uri"]
                if (uri !is String) throw McpRpcError(ERR_INVALID_PARAMS, "缺少资源 uri")
                subscriptions.unsubscribe(uri)
                linkedMapOf<String, Any?>()
            }
            else -> throw McpRpcError(ERR_METHOD_NOT_FOUND, "未知方法: $method")
        }
    }

    /** SSE 帧流式 tools/call（ai-app-split.md §3.9，face §4；HTTP 传输壳由 :app 承载）：
     *  ① 起始 progress 通知帧（progress 0/total 1/message 开始执行 <name>）→ ② 工具执行
     *  （sampling/onDeviceComplete 反向请求帧经 [emit] 夹带，前置真实进度通告帧）→ ③ 终帧
     *  （id + result{content,isError:false} 或 id + error）。阻塞执行（调用方线程 =
     *  HTTP worker / 测试线程）；keep-alive 心跳（5s comment 帧）由调用方并行定时器承载。
     *  错误分层：SSE 起始前参数校验失败走常规 HTTP 错误（调用方负责）；起始后工具抛错走终帧。
     *  返回前调用方须关闭连接（终帧已写毕）。 */
    fun streamingToolCall(id: Any?, params: Any?, emit: (String) -> Unit) {
        val p = params as? Map<String, Any?> ?: emptyMap()
        val name = p["name"] as? String ?: ""
        val token = progressTokenOf(params)
            ?: throw McpRpcError(ERR_INVALID_PARAMS, "缺少 progressToken（流式调用必带 _meta.progressToken）")
        @Suppress("UNCHECKED_CAST")
        val args = (p["arguments"] as? Map<String, Any?>) ?: emptyMap()
        // ① 起始 progress 帧
        emit(
            McpJson.encode(
                linkedMapOf<String, Any?>(
                    "jsonrpc" to "2.0",
                    "method" to "notifications/progress",
                    "params" to linkedMapOf<String, Any?>(
                        "progressToken" to token,
                        "progress" to 0,
                        "total" to 1,
                        "message" to "开始执行 $name",
                    ),
                )
            )
        )
        // ② sampling 反向请求通道：前置真实进度通告帧（M3-T2 联调中途帧源）→ srv_ 请求帧
        val sampling: ((Map<String, Any?>) -> Any?) = { sParams ->
            emit(
                McpJson.encode(
                    linkedMapOf<String, Any?>(
                        "jsonrpc" to "2.0",
                        "method" to "notifications/progress",
                        "params" to linkedMapOf<String, Any?>(
                            "progressToken" to token,
                            "progress" to 0,
                            "total" to 1,
                            "message" to "请求宿主推理中",
                        ),
                    )
                )
            )
            serverRequest("sampling/createMessage", sParams, emit)
        }
        val onDevice: ((Map<String, Any?>) -> Any?) = { odParams ->
            serverRequest("ai/complete", odParams, emit)
        }
        // ③ 终帧
        try {
            val content = callTool(name, args, sampling, onDevice)
            emit(
                McpJson.encode(
                    linkedMapOf<String, Any?>(
                        "jsonrpc" to "2.0",
                        "id" to id,
                        "result" to linkedMapOf<String, Any?>("content" to content, "isError" to false),
                    )
                )
            )
        } catch (e: McpRpcError) {
            emit(McpJson.encode(errorFrame(id, e)))
        } catch (e: Exception) {
            emit(McpJson.encode(rpcErrorFrame(id, ERR_INTERNAL, "工具执行失败: $e")))
        }
    }

    /** 工具派发（T3.4 起 44 全量接入）。
     *  [sampling] 通道仅流式 tools/call / Binder 有承载；null = 不可用，
     *  消费工具返回结构化 status 而非报错。 */
    private fun callTool(
        name: String,
        args: Map<String, Any?>,
        sampling: ((Map<String, Any?>) -> Any?)?,
        onDeviceComplete: ((Map<String, Any?>) -> Any?)?,
    ): List<Map<String, Any?>> = registry.dispatch(name, args, ToolContext(repo, handler, docsDir, sampling, onDeviceComplete))

    // ── server→client 反向请求（§3.11 sampling / ai/complete） ──

    /** 请求帧夹带在当前 tools/call 的 SSE 响应流内（HTTP 版，:app 供 emit 回调）或经
     *  onEvent 推宿主（Binder 版）；id 前缀 `srv_` 防与客户端请求 id 相撞，响应经
     *  宿主新 POST/answerReverse 按 id 唤醒。超时抛错由工具侧降级为结构化 status
     *  （不 isError——宿主不可达是环境态不是工具故障，防宿主熔断误计数）。 */
    private fun serverRequest(
        method: String,
        params: Any?,
        emit: (String) -> Unit,
    ): Any? {
        val reqId = "srv_${serverReqSeq.incrementAndGet()}"
        val future = CompletableFuture<Any?>()
        pendingServerRequests[reqId] = future
        emit(
            McpJson.encode(
                linkedMapOf<String, Any?>(
                    "jsonrpc" to "2.0",
                    "id" to reqId,
                    "method" to method,
                    "params" to params,
                )
            )
        )
        try {
            return future.get(SAMPLING_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            throw McpRpcError(ERR_SAMPLING_TIMEOUT, "sampling 反向请求超时（宿主未在 90s 内响应）")
        } catch (e: ExecutionException) {
            throw (e.cause as? Exception ?: McpRpcError(ERR_INTERNAL, "反向请求失败"))
        } finally {
            pendingServerRequests.remove(reqId)
        }
    }

    /** Binder 专属：插件→宿主事件发射（#4/#5）。仅 [onEventEmitter] 非空时有效。 */
    private fun emitOnEvent(payload: String) {
        onEventEmitter?.invoke(payload)
    }

    /** Binder 反向请求通道（#5）：`sampling/createMessage` 帧经 onEvent 推宿主，
     *  宿主经 `answerReverse` 回注唤醒 completer（与 HTTP SSE 版同源，仅承载通道不同）。 */
    private fun binderSampling(params: Map<String, Any?>): Any? =
        serverRequest("sampling/createMessage", params, ::emitOnEvent)

    /** 端侧算力反向请求（ai/complete | host/onDeviceTaskStatus，契约 0.5.0）：
     *  与 sampling 共用 onEvent + answerReverse 通道（method 名通用，宿主按 method 路由，
     *  联合态装进现有 JSON 信封——ai-app-split.md §3.11.2）。
     *
     *  **快速失败**：[onEventEmitter] 为 null（Binder 未接入）时直接抛错——等 90s 超时
     *  毫无意义，环境态显式回给调用方（UI 降级「宿主离线」）。 */
    fun reverseRequest(method: String, params: Any?): Any? {
        if (onEventEmitter == null) {
            throw McpRpcError(ERR_HOST_REJECTED, "宿主未连入（端侧算力需 GoodHub Binder 连接）")
        }
        return serverRequest(method, params, ::emitOnEvent)
    }

    /** Binder `_async` 工具后台执行：真实结果/错误经 onEvent 终帧回注（#4）。 */
    private fun runAsyncTool(id: Any?, name: String, args: Map<String, Any?>) {
        asyncExecutor.submit {
            try {
                val content = callTool(name, args, sampling = ::binderSampling, onDeviceComplete = null)
                emitAsyncResult(id, result = linkedMapOf<String, Any?>("content" to content, "isError" to false))
            } catch (e: McpRpcError) {
                emitAsyncResult(id, error = e.toMap())
            } catch (e: Exception) {
                emitAsyncResult(id, error = McpRpcError(ERR_INTERNAL, "工具执行失败: $e").toMap())
            }
        }
    }

    /** 经 onEvent 推 `_async` 终帧（id 与原始 tools/call 同，GoodHub 按 id 关联完成 completer）。
     *  响应帧（id + result/error，无 method）与反向请求帧（id + method）经同一 onEvent 通道，
     *  GoodHub 按「是否含 method」路由（§1.2.2）。 */
    private fun emitAsyncResult(id: Any?, result: Any? = null, error: Any? = null) {
        val emitter = onEventEmitter ?: return
        val frame = linkedMapOf<String, Any?>("jsonrpc" to "2.0", "id" to id)
        if (error != null) frame["error"] = error else frame["result"] = result
        emitter(McpJson.encode(frame))
    }

    /** 唤醒一个反向请求 completer（[handleJsonRpc] 响应帧与 [answerReverse] 共用）。 */
    private fun completeReverse(id: Any?, msg: Map<*, *>) {
        val completer = pendingServerRequests.remove(id) ?: return
        val error = msg["error"]
        if (error is Map<*, *>) {
            val code = (error["code"] as? Number)?.toInt() ?: ERR_INTERNAL
            val message = (error["message"] as? String) ?: "宿主拒绝反向请求"
            completer.completeExceptionally(McpRpcError(code, message))
        } else {
            completer.complete(msg["result"])
        }
    }

    /** Binder 反向请求响应回注（供原生壳 'answerReverse' 调用，与 HTTP 版响应 POST 分支同义）。
     *  按 id 关联原请求并唤醒在途 completer；未知 id / 坏 JSON 静默忽略（§3.11 防御）。 */
    fun answerReverse(responseJson: String) {
        val msg = McpJson.decodeTree(responseJson)
        if (msg !is Map<*, *>) return
        val id = msg["id"] ?: return
        if (!pendingServerRequests.containsKey(id)) return
        completeReverse(id, msg)
    }

    /** §3.12 任务通知接缝：任务入队（且已提交）后向宿主广播一帧 `task_queued`，
     *  宿主收到后**自主** `claim_ai_task` 到 idle（Notify-then-Pull）。
     *  承载通道：Binder 走 onEvent，HTTP 走 SSE 下行（[subscriptions.broadcast]）；
     *  两者都缺席时静默丢弃——通知是 best-effort，任务最终是否被处理仍由宿主
     *  catch-up 兜底（§3.12.4）。 */
    fun notifyTaskQueued() {
        try {
            emitOnEvent(McpJson.encode(TASK_QUEUED_FRAME))
        } catch (e: Exception) {
            println("[DEGRADE] task_queued_binder_failed error=$e")
        }
        try {
            subscriptions.broadcast(TASK_QUEUED_FRAME)
        } catch (e: Exception) {
            println("[DEGRADE] task_queued_sse_failed error=$e")
        }
    }

    // ── 帧构造（键序 = Dart 字面量序；null 显式值经 McpJson serializeNulls 保留） ──

    private fun ackFrame(): Map<String, Any?> = linkedMapOf(
        "jsonrpc" to "2.0",
        "id" to null,
        "result" to linkedMapOf<String, Any?>(),
    )

    private fun frame(id: Any?, result: Any?): Map<String, Any?> = linkedMapOf(
        "jsonrpc" to "2.0",
        "id" to id,
        "result" to result,
    )

    private fun errorFrame(id: Any?, e: McpRpcError): Map<String, Any?> = linkedMapOf(
        "jsonrpc" to "2.0",
        "id" to id,
        "error" to e.toMap(),
    )

    private fun rpcErrorFrame(id: Any?, code: Int, message: String): Map<String, Any?> =
        errorFrame(id, McpRpcError(code, message))

    companion object {
        /** §3.12.1 task_queued 帧正文（**唯一定义处**）：无 id + params 恒空。 */
        val TASK_QUEUED_FRAME: Map<String, Any?> = linkedMapOf(
            "jsonrpc" to "2.0",
            "method" to "notifications/x-goodshare/task_queued",
            "params" to linkedMapOf<String, Any?>(),
        )

        /** Binder 长任务清单（#4）：预计超 Binder 调用预算（§1.2.3 <5s）的工具必须登记于此，
         *  走 `_async` + onEvent 终帧。新增超预算工具须登记。 */
        val BINDER_ASYNC_TOOLS = setOf("ai_suggest_tags", "ai_summarize_now")

        const val BUILTIN_INSTRUCTIONS =
            "「拾贝」是用户的日常分享收集器。用 list_items 检索/浏览收集内容（支持关键词与类型过滤），" +
                "get_item 读取全文与图片，add_item 可代用户写入文本或链接。"

        const val SAMPLING_TIMEOUT_MS = 90_000L

        /** 取 tools/call params._meta.progressToken（MCP 规范：string 或 number；空串不算）。
         *  :app SSE 帧流判定入口（opt-in，无 token 维持单 JSON）。 */
        fun progressTokenOf(params: Any?): String? {
            if (params !is Map<*, *>) return null
            val meta = params["_meta"]
            if (meta !is Map<*, *>) return null
            val t = meta["progressToken"]
            if (t is String && t.isNotEmpty()) return t
            if (t is Number) return t.toString()
            return null
        }
    }
}
