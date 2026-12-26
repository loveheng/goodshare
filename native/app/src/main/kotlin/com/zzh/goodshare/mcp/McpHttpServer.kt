package com.zzh.goodshare.mcp

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.timerTask

/** 内嵌 HTTP 服务壳（Streamable HTTP，lib/mcp/mcp_server.dart `_onRequest` 的原生对位）。
 *
 *  教训前置（lessons【android-http】E3 直接适用）：① android.jar 无 JDK
 *  com.sun.net.httpserver；② 第三方内嵌 server 三连败（NanoHTTPD 绑全接口/smart-http
 *  accept 挂起）→ **自研 mini HTTP（ServerSocket BIO 仅绑回环）先例**；③ 环回显式绑
 *  `127.0.0.1` 字面量（getLoopbackAddress() 部分设备解析 ::1 仅绑 IPv6）。
 *
 *  契约（face §1/§2，与 Dart 逐字对齐）：
 *  - 前置校验序：① Origin 头存在且 host ∉ {localhost,127.0.0.1,[::1],::1} → 403+-32600
 *    （DNS-rebinding 防护；桌面客户端不带 Origin 不受影响）② token 非空且 x-api-key
 *    不匹配 → 401+-32001 ③ 路径非 /mcp → 404 ④ 非 POST/GET → 405；
 *  - POST：body JSON → 引擎分发（200+帧）；坏 JSON → 400+-32700；数组 → 400+-32600
 *    （2025-06-18 移除 batch）；通知（id==null）→ 202 无 body；反向请求响应
 *    （method==null 且 id 在途）→ 202 无 body（answerReverse 回注）；
 *  - GET /mcp：SSE 下行长连接（订阅线 + task_queued 共用），5s keep-alive comment 帧；
 *  - POST tools/call 带 _meta.progressToken：升级 SSE 帧流（起始 progress 帧 → 5s
 *    心跳 comment → sampling 反向帧夹带 → 终帧 result/error）——opt-in，无 token 单 JSON；
 *  - DELETE 等其余方法 → 405。
 */
class McpHttpServer(
    private val engineProvider: () -> com.zzh.goodshare.core.mcp.McpEngine,
    private val tokenProvider: () -> String?,
    private val subscriptions: com.zzh.goodshare.core.mcp.ResourceSubscriptionHub,
    /** 测试注入 0 = 系统分配；生产 8765。 */
    private val port: Int = 8765,
) {
    private var serverSocket: ServerSocket? = null
    private var acceptExecutor: java.util.concurrent.ExecutorService? = null
    private var workerExecutor: java.util.concurrent.ExecutorService? = null
    /** 当前在服连接数（P2-3 并发上限围栏：cachedThreadPool 无界线程的闸门）。 */
    private val activeConnections = java.util.concurrent.atomic.AtomicInteger(0)
    private val running = AtomicBoolean(false)

    val boundPort: Int get() = serverSocket?.localPort ?: 0

    fun start() {
        if (!running.compareAndSet(false, true)) return
        // 教训③：显式 127.0.0.1 字面量（禁 getLoopbackAddress）
        val ss = ServerSocket()
        ss.bind(java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 16)
        serverSocket = ss
        acceptExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "mcp-http-accept").apply { isDaemon = true } }
        workerExecutor = Executors.newCachedThreadPool { r -> Thread(r, "mcp-http-worker").apply { isDaemon = true } }
        acceptExecutor?.submit {
            while (running.get()) {
                try {
                    val socket = ss.accept()
                    if (activeConnections.get() >= MAX_CONCURRENT_CONNECTIONS) {
                        // 并发连接上限（P2-3）：超限直接关闭，防慢速连接无界堆积（cachedThreadPool 无界线程面）
                        socket.close()
                    } else {
                        socket.tcpNoDelay = true
                        activeConnections.incrementAndGet()
                        workerExecutor?.submit {
                            try {
                                serve(socket)
                            } finally {
                                activeConnections.decrementAndGet()
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (running.get()) continue else break
                }
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        acceptExecutor?.shutdownNow()
        workerExecutor?.shutdownNow()
        serverSocket = null
    }

    /** 单连接服务（BIO：一行请求行 + 头 + Content-Length body）。 */
    private fun serve(socket: Socket) {
        try {
            socket.use { s ->
                s.soTimeout = 90_000 // sampling 90s 窗口兜底
                val ins = s.getInputStream()
                val requestLine = readLine(ins) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0]
                val path = parts[1]
                val headers = mutableMapOf<String, String>()
                var headerCount = 0
                while (true) {
                    val h = readLine(ins) ?: break
                    if (h.isEmpty()) break
                    // 头总数上限（防超多 header 无界累积；正常 MCP 客户端 <20）
                    if (++headerCount > MAX_HEADER_COUNT) return
                    val idx = h.indexOf(':')
                    if (idx > 0) headers[h.substring(0, idx).trim().lowercase()] = h.substring(idx + 1).trim()
                }
                // body 按字节读（Content-Length 单位是字节）——若按字符读，含非 ASCII 的请求体
                // 永远读不满（字节>字符），服务端阻塞到 soTimeout，响应永不写出（T4.9 delete_item
                // 真机观察项根因）；字节级读同时消除 BufferedReader 预读吞 body 的隐患。
                val len = headers["content-length"]?.toIntOrNull() ?: 0
                if (len > MAX_BODY_BYTES) {
                    // body 上限（P2-3）：防超长 Content-Length 触发 ByteArray 大分配 OOM（正常 MCP 请求 <1MB）
                    writeJson(s, 413, com.zzh.goodshare.core.mcp.McpJson.encode(
                        com.zzh.goodshare.core.mcp.McpRpcError(com.zzh.goodshare.core.mcp.ERR_INVALID_REQUEST, "请求体超过大小上限（$MAX_BODY_BYTES bytes）").let {
                            linkedMapOf<String, Any?>("jsonrpc" to "2.0", "id" to null, "error" to it.toMap())
                        }))
                    return
                }
                val body = if (len > 0) {
                    val buf = ByteArray(len)
                    var read = 0
                    while (read < len) {
                        val n = ins.read(buf, read, len - read)
                        if (n < 0) break
                        read += n
                    }
                    String(buf, 0, read, Charsets.UTF_8)
                } else ""

                // ① Origin 校验（DNS-rebinding 防护；先于鉴权——Dart 同序）
                val origin = headers["origin"]
                if (origin != null && !isAllowedOrigin(origin)) {
                    writeJson(s, 403, com.zzh.goodshare.core.mcp.McpJson.encode(
                        com.zzh.goodshare.core.mcp.McpRpcError(com.zzh.goodshare.core.mcp.ERR_INVALID_REQUEST, "Origin 不被允许: $origin").let {
                            linkedMapOf<String, Any?>("jsonrpc" to "2.0", "id" to null, "error" to it.toMap())
                        }))
                    return
                }
                // ② token 鉴权
                val token = tokenProvider()
                if (!token.isNullOrEmpty() && headers["x-api-key"] != token) {
                    writeJson(s, 401, com.zzh.goodshare.core.mcp.McpJson.encode(
                        linkedMapOf<String, Any?>(
                            "jsonrpc" to "2.0", "id" to null,
                            "error" to linkedMapOf<String, Any?>(
                                "code" to com.zzh.goodshare.core.mcp.ERR_AUTH,
                                "message" to "X-Api-Key 校验失败（app「MCP 服务」页可查看 token）"),
                        )))
                    return
                }
                // ③ 路径
                if (path != "/mcp") {
                    writeJson(s, 404, errorFrameJson(null, com.zzh.goodshare.core.mcp.ERR_INVALID_REQUEST, "未知路径，MCP 端点为 /mcp"))
                    return
                }
                when (method) {
                    "GET" -> serveSseDown(s)
                    "POST" -> servePost(s, body)
                    else -> writeJson(s, 405, errorFrameJson(null, com.zzh.goodshare.core.mcp.ERR_INVALID_REQUEST, "仅支持 POST /mcp 与 GET /mcp（SSE 订阅通道）"))
                }
            }
        } catch (_: Exception) {
            // 客户端断开/解析失败：连接自理
        }
    }

    /** POST /mcp：分发 / 帧流 / 通知 / 回程。 */
    private fun servePost(socket: Socket, body: String) {
        val decoded = com.zzh.goodshare.core.mcp.McpJson.decodeTree(body)
        if (decoded == null) {
            writeJson(socket, 400, errorFrameJson(null, com.zzh.goodshare.core.mcp.ERR_PARSE, "JSON 解析失败"))
            return
        }
        if (decoded !is Map<*, *>) {
            writeJson(socket, 400, errorFrameJson(null, com.zzh.goodshare.core.mcp.ERR_INVALID_REQUEST, "仅支持单条 JSON-RPC 消息"))
            return
        }
        val id = decoded["id"]
        val method = decoded["method"]
        // 反向请求响应回程 → 202 无 body（Dart 同款）
        if (method == null && id != null) {
            engineProvider().handleJsonRpc(body)
            writeEmpty(socket, 202)
            return
        }
        // 通知 → 202 无 body
        if (id == null) {
            engineProvider().handleJsonRpc(body)
            writeEmpty(socket, 202)
            return
        }
        // 流式升级：tools/call 带 progressToken
        if (method == "tools/call" && com.zzh.goodshare.core.mcp.McpEngine.progressTokenOf(decoded["params"]) != null) {
            serveStreamingPost(socket, id, decoded["params"])
            return
        }
        // 常规分发（坏 method / 未知异常由引擎统一成 200 错误帧——Dart 同款）
        writeJson(socket, 200, engineProvider().handleJsonRpc(body))
    }

    /** SSE 帧流响应（§4）：text/event-stream + 起始帧（引擎）+ 5s 心跳 comment + 终帧后关闭。 */
    private fun serveStreamingPost(socket: Socket, id: Any?, params: Any?) {
        val out = socket.getOutputStream()
        out.write(sseHeaders().toByteArray(Charsets.UTF_8))
        out.flush()
        val heartbeat = java.util.Timer("mcp-sse-heartbeat", true)
        heartbeat.scheduleAtFixedRate(timerTask {
            try {
                out.write(": keep-alive\n\n".toByteArray(Charsets.UTF_8))
                out.flush()
            } catch (_: Exception) {
            }
        }, 5_000, 5_000)
        try {
            engineProvider().streamingToolCall(id, params) { frame ->
                out.write("data: $frame\n\n".toByteArray(Charsets.UTF_8))
                out.flush()
            }
        } finally {
            heartbeat.cancel()
            out.flush()
        }
    }

    /** GET /mcp：SSE 下行长连接（订阅线 + task_queued 共用；5s 心跳）。 */
    private fun serveSseDown(socket: Socket) {
        val out = socket.getOutputStream()
        out.write(sseHeaders().toByteArray(Charsets.UTF_8))
        out.flush()
        val sink = com.zzh.goodshare.core.mcp.FrameSink { raw ->
            out.write(raw.toByteArray(Charsets.UTF_8))
            out.flush()
        }
        subscriptions.attach(sink)
        val heartbeat = java.util.Timer("mcp-sse-down", true)
        heartbeat.scheduleAtFixedRate(timerTask {
            try {
                out.write(": keep-alive\n\n".toByteArray(Charsets.UTF_8))
                out.flush()
            } catch (_: Exception) {
            }
        }, 5_000, 5_000)
        try {
            // 阻塞直到客户端断开（读端探测：reader 无数据可读——用半关闭/异常兜底）
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            while (true) {
                val l = reader.readLine() ?: break // 客户端断开
                if (l.isEmpty()) continue // 忽略客户端任何行（SSE 下行单向）
            }
        } catch (e: Exception) {
        } finally {
            heartbeat.cancel()
            subscriptions.detach(sink)
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    /** 字节级读一行（CRLF/LF 结尾，UTF-8 解码）——不做预读缓冲，保证后续 body 字节不被吞。
     *  行长度上限 [MAX_LINE_BYTES]：超长行（请求行/头）直接断开连接，防无界累积内存（DoS 面）。
     *  正常 MCP 请求行/头远小于此值。 */
    private fun readLine(ins: java.io.InputStream): String? {
        val buf = ArrayList<Byte>(64)
        while (true) {
            val b = ins.read()
            if (b < 0) return null
            if (b == '\n'.code) break
            if (buf.size >= MAX_LINE_BYTES) return null // 超长行：按协议错误断开
            buf.add(b.toByte())
        }
        if (buf.isNotEmpty() && buf.last() == '\r'.code.toByte()) buf.removeAt(buf.size - 1)
        return String(buf.toByteArray(), Charsets.UTF_8)
    }

    private fun sseHeaders(): String =
        "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/event-stream; charset=utf-8\r\n" +
            "Cache-Control: no-cache\r\n" +
            "X-Accel-Buffering: no\r\n" +
            "Connection: close\r\n\r\n"

    private fun writeJson(socket: Socket, status: Int, payload: String) {
        val body = payload.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status ${statusText(status)}\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.UTF_8))
            write(body)
            flush()
        }
    }

    private fun writeEmpty(socket: Socket, status: Int) {
        val head = "HTTP/1.1 $status ${statusText(status)}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.UTF_8))
            flush()
        }
    }

    private fun statusText(status: Int): String = when (status) {
        200 -> "OK"
        202 -> "Accepted"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        else -> "Status"
    }

    private fun errorFrameJson(id: Any?, code: Int, message: String): String =
        com.zzh.goodshare.core.mcp.McpJson.encode(
            linkedMapOf<String, Any?>(
                "jsonrpc" to "2.0",
                "id" to id,
                "error" to linkedMapOf<String, Any?>("code" to code, "message" to message),
            )
        )

    companion object {
        /** 请求行/头单行字节上限：正常 MCP 客户端远小于此值（请求行 <200B、头 <1KB）；
         *  超限按协议错误断开连接，防超长行无界累积内存（DoS 面，2026-12-16 评审）。 */
        private const val MAX_LINE_BYTES = 16 * 1024
        /** 单请求头总数上限（防超多 header 无界累积；正常客户端 <20）。 */
        private const val MAX_HEADER_COUNT = 100

        /** 单请求 body 字节上限（P2-3：防超长 Content-Length 触发 ByteArray 大分配 OOM；正常 MCP 请求 <1MB）。 */
        private const val MAX_BODY_BYTES = 10 * 1024 * 1024

        /** 并发连接上限（P2-3：与 accept backlog 同档；cachedThreadPool 无界线程的围栏）。 */
        private const val MAX_CONCURRENT_CONNECTIONS = 16

        /** 仅放行本机来源（任意端口）；桌面客户端不带 Origin 不受影响。 */
        fun isAllowedOrigin(origin: String): Boolean {
            val host = try {
                java.net.URI(origin).host ?: return false
            } catch (_: Exception) {
                return false
            }
            return host.lowercase() in setOf("localhost", "127.0.0.1", "[::1]", "::1")
        }
    }
}