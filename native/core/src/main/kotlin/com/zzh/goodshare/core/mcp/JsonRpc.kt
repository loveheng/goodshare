package com.zzh.goodshare.core.mcp

/** JSON-RPC 2.0 / MCP 协议常量（lib/mcp/jsonrpc.dart 逐字移植）。
 *  参考：MCP 规范 2025-06-18（Streamable HTTP），兼容 2025-03-26。 */
object McpProtocol {
    const val LATEST_VERSION = "2025-06-18"
    val SUPPORTED_VERSIONS = listOf("2025-06-18", "2025-03-26", "2024-11-05")

    /** 客户端请求版本在支持列表内则原样回显，否则回最新版（规范要求的行为）。 */
    fun negotiate(requested: Any?): String {
        val v = requested as? String
        return if (v != null && v in SUPPORTED_VERSIONS) v else LATEST_VERSION
    }
}

/** JSON-RPC 标准错误码。 */
const val ERR_PARSE = -32700
const val ERR_INVALID_REQUEST = -32600
const val ERR_METHOD_NOT_FOUND = -32601
const val ERR_INVALID_PARAMS = -32602
const val ERR_INTERNAL = -32603

/** goodshare 自定义域码（C1 冻结面）：-32000 宿主拒绝反向请求/宿主未连入（配额超限同源）、
 *  -32001 X-Api-Key 校验失败（HTTP 面 :app 用）、-32003 sampling 反向请求 90s 超时。 */
const val ERR_HOST_REJECTED = -32000
const val ERR_AUTH = -32001
const val ERR_SAMPLING_TIMEOUT = -32003

/** JSON-RPC 可读错误（lib/mcp/jsonrpc.dart McpRpcError 对位）：动作层拒绝经
 *  工具层包装为 -32602 + data{code,hint}，大模型据 hint 自我纠正（如 edit_locked→unlock_edit）。 */
class McpRpcError(
    val code: Int,
    override val message: String,
    val data: Any? = null,
) : Exception(message) {
    fun toMap(): Map<String, Any?> = linkedMapOf<String, Any?>(
        "code" to code,
        "message" to message,
    ).apply { if (data != null) put("data", data) }

    override fun toString(): String = "McpRpcError($code): $message"
}
