package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.data.Repository
import java.util.concurrent.CompletableFuture

/** @McpTool 注解（goodhub-local-plugin.md #6 的手搓兜底）：工具实现方法标记，
 *  [ToolRegistry] 反射扫描建 name→handler 注册表——新增工具 = 加注解方法 + Schema 表
 *  加一行，派发自动接通。goodhub-mcp-plugin-core SDK 交付后评估切换（兜底条款）。 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class McpTool(val name: String)

/** 工具执行上下文：依赖注入单入口（与 Dart callTool 显式传参同构）。
 *  [sampling] 仅流式 tools/call 有承载通道（请求帧夹带在 SSE 响应流内 / Binder onEvent）；
 *  null = 宿主未开流式/不支持，消费工具返回结构化 status 而非报错。
 *  [onDeviceComplete] = 端侧算力标准原语 `ai/complete` 通道（goodhub-mcp-sdk api.md §8 契约 0.5.0）。 */
class ToolContext(
    val repo: Repository,
    val handler: ItemActionHandler,
    val docsDir: String?,
    val sampling: ((Map<String, Any?>) -> Any?)?,
    val onDeviceComplete: ((Map<String, Any?>) -> Any?)?,
)

/** 工具注册表：反射扫描带 [McpTool] 注解的对象方法建派发表。
 *  methods 形状：`fun <name>(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>>`。
 *  Schema 表（[toolSchemas]）为声明性契约数据；注册表只校验「注解名必须已在 Schema 表登记」
 *  （fail-fast，防派发名与对外清单漂移），tools/list 输出恒以 Schema 表为准（44 全量）。 */
class ToolRegistry(private val toolObjects: List<Any>) {

    private val handlers: Map<String, Pair<Any, java.lang.reflect.Method>>

    init {
        val map = linkedMapOf<String, Pair<Any, java.lang.reflect.Method>>()
        for (tool in toolObjects) {
            for (m in tool.javaClass.declaredMethods) {
                val ann = m.getAnnotation(McpTool::class.java) ?: continue
                require(m.parameterCount == 2 &&
                    m.parameterTypes[0] == Map::class.java &&
                    m.parameterTypes[1] == ToolContext::class.java) {
                    "McpTool 方法形状不符: ${tool.javaClass.simpleName}.${m.name}"
                }
                require(ann.name !in map) { "重复 McpTool 注册: ${ann.name}" }
                require(toolNames().contains(ann.name)) {
                    "@McpTool('${ann.name}') 未在 Schema 表登记——新增工具须先加 Schema 行"
                }
                m.isAccessible = true
                map[ann.name] = tool to m
            }
        }
        handlers = map
    }

    /** 已接工具名（tools/list 恒 44 全量；dispatch 覆盖面随 T3.4 逐族接入）。 */
    fun wiredNames(): Set<String> = handlers.keys

    /** 按名派发；未接工具 → -32602（Unknown tool）。
     *  反射调用把工具抛出的 McpRpcError 包进 InvocationTargetException——
     *  必须解包还原，否则引擎兜底会把它错映射成 -32603（internal）。 */
    fun dispatch(name: String, args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val (obj, m) = handlers[name]
            ?: throw McpRpcError(ERR_INVALID_PARAMS, "Unknown tool: $name")
        return try {
            @Suppress("UNCHECKED_CAST")
            m.invoke(obj, args, ctx) as List<Map<String, Any?>>
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw (e.targetException ?: e.cause ?: e)
        }
    }
}

/** 宿主 sampling 回复 → 标签数组：宽松提取首个 JSON 数组（模型可能裹 markdown
 *  围栏或前后缀说明）；解不出则把回复原文整体作单元素回退——保真不丢回复。
 *  （lib/mcp/tools.dart `_parseSamplingTags` 逐字移植。） */
fun parseSamplingTags(reply: Any?): List<String> {
    var text = ""
    if (reply is Map<*, *>) {
        val content = reply["content"]
        if (content is Map<*, *> && content["text"] is String) text = content["text"] as String
    }
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return emptyList()
    val start = trimmed.indexOf('[')
    val end = trimmed.lastIndexOf(']')
    if (start >= 0 && end > start) {
        try {
            val decoded = McpJson.decodeTree(trimmed.substring(start, end + 1))
            if (decoded is List<*>) {
                val tags = decoded.filterIsInstance<String>()
                    .filter { it.trim().isNotEmpty() }
                    .map { it.trim() }
                if (tags.isNotEmpty()) return tags
            }
        } catch (_: Exception) {
            // 伪 JSON：走下方整体回退
        }
    }
    return listOf(trimmed)
}
