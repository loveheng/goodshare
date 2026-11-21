package com.zzh.goodshare.mcp

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zzh.goodshare.core.mcp.McpJson
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/** T3.6 真机冒烟（HTTP loopback 调试通道）：POST 分发闭环 / 鉴权 401 / Origin 403 /
 *  通知 202 / 反向响应 202 / GET SSE 下行收帧。
 *  回归钉：端口绑定非回环 / Origin 白名单 / 鉴权序即红（face §2 顺序契约）。 */
@RunWith(AndroidJUnit4::class)
class McpHttpSmokeTest {

    private fun post(url: String, body: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 5_000
        conn.readTimeout = 15_000
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        conn.setRequestProperty("Content-Type", "application/json")
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code >= 400) conn.errorStream else conn.inputStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.readText() ?: ""
        conn.disconnect()
        return code to text
    }

    private fun get(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Long = 15_000): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 5_000
        conn.readTimeout = timeoutMs.toInt()
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        val code = conn.responseCode
        val sb = StringBuilder()
        val stream = if (code >= 400) conn.errorStream else conn.inputStream
        if (stream != null) {
            val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    sb.appendLine(line)
                }
            } catch (_: java.net.SocketTimeoutException) {
                // SSE 长连接读超时：保留已积累帧（读超时即采样窗口结束）
            }
        }
        conn.disconnect()
        return code to sb.toString()
    }

    @Test
    fun httpSmoke() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val controller = McpController(context)
        controller.load()
        controller.regenerateToken()
        val err = controller.enable()
        assertEquals(null, err)
        val base = "http://127.0.0.1:${McpController.DEFAULT_PORT}"
        val token = controller.currentToken!!
        val auth = mapOf("X-Api-Key" to token)
        try {
            // 1) initialize（鉴权放行 + 版本协商）
            val (code1, body1) = post("$base/mcp", JSONObject()
                .put("jsonrpc", "2.0").put("id", 1)
                .put("method", "initialize")
                .put("params", JSONObject().put("protocolVersion", "2025-06-18")).toString(), auth)
            assertEquals(200, code1)
            assertEquals("2025-06-18", JSONObject(body1).getJSONObject("result").getString("protocolVersion"))

            // 2) tools/list 44 全量
            val (code2, body2) = post("$base/mcp", JSONObject()
                .put("jsonrpc", "2.0").put("id", 2).put("method", "tools/list").toString(), auth)
            assertEquals(200, code2)
            assertEquals(44, JSONObject(body2).getJSONObject("result").getJSONArray("tools").length())

            // 3) tools/call 读写闭环
            val (code3, body3) = post("$base/mcp", JSONObject()
                .put("jsonrpc", "2.0").put("id", 3)
                .put("method", "tools/call")
                .put("params", JSONObject()
                    .put("name", "add_item")
                    .put("arguments", JSONObject().put("content", "https://example.com/http-smoke"))).toString(), auth)
            assertEquals(200, code3)
            assertTrue(JSONObject(body3).getJSONObject("result").getBoolean("isError").not())

            // 4) 鉴权：缺 key 401
            val (code4, body4) = post("$base/mcp", JSONObject()
                .put("jsonrpc", "2.0").put("id", 4).put("method", "ping").toString())
            assertEquals(401, code4)
            assertTrue(body4.contains("-32001"))

            // 5) Origin 校验：外站 403
            val (code5, _) = post("$base/mcp", JSONObject()
                .put("jsonrpc", "2.0").put("id", 5).put("method", "ping").toString(),
                auth + mapOf("Origin" to "http://evil.example.com"))
            assertEquals(403, code5)

            // 6) 通知 → 202 无 body
            val (code6, body6) = post("$base/mcp", JSONObject()
                .put("jsonrpc", "2.0").put("method", "notifications/initialized").toString(), auth)
            assertEquals(202, code6)
            assertTrue(body6.isEmpty())

            // 7) 通知入队 → SSE 下行收 task_queued 帧（双承载之一；裸 Socket 客户端
            //    规避 HttpURLConnection 对无长度响应的缓冲语义）
            val engine = McpEngineHost.engine(context)
            val sse = java.net.Socket("127.0.0.1", McpController.DEFAULT_PORT)
            sse.getOutputStream().apply {
                write(("GET /mcp HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Api-Key: $token\r\n\r\n").toByteArray(Charsets.UTF_8))
                flush()
            }
            val sseIn = java.io.BufferedReader(java.io.InputStreamReader(sse.getInputStream(), Charsets.UTF_8))
            var gotFrame = false
            // 读响应头到空行
            while (true) {
                val l = sseIn.readLine() ?: break
                if (l.isEmpty()) break
            }
            val t = Thread {
                try {
                    Thread.sleep(800)
                    engine.notifyTaskQueued()
                } catch (_: Exception) {
                }
            }
            t.start()
            // SSE 读窗：6s 内读 data 帧开头的行
            val deadline = System.currentTimeMillis() + 6_000
            while (System.currentTimeMillis() < deadline) {
                val l = sseIn.readLine() ?: break
                if (l.startsWith("data:")) {
                    if (l.contains("notifications/x-goodshare/task_queued")) {
                        gotFrame = true
                        break
                    }
                }
            }
            sse.close()
            assertTrue("SSE 下行应收到 task_queued 帧", gotFrame)
        } finally {
            controller.disable()
        }
    }
}
