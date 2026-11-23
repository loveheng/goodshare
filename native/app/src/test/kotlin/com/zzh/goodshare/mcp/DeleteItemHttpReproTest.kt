package com.zzh.goodshare.mcp

import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.mcp.McpEngine
import com.zzh.goodshare.core.mcp.ResourceSubscriptionHub
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.nio.file.Files
import java.sql.DriverManager

/**
 * T4.9 观察项复现（临时，归因后移除）：真实 McpHttpServer + 真实 McpEngine（sqlite 文件库），
 * 客户端走 delete_item，观察响应帧与库内状态。
 */
class DeleteItemHttpReproTest {

    private fun startServer(): Quadruple {
        val dbFile = Files.createTempFile("del_repro_", ".db").toFile()
        val docsDir = Files.createTempDirectory("del_repro_docs_").toFile()
        val conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        GoodshareSchema.open(conn)
        val repo = Repository(conn)
        val handler = ItemActionHandler(repo)
        val engine = McpEngine(repo, handler = handler, docsDir = docsDir.absolutePath)
        val server = McpHttpServer(
            engineProvider = { engine },
            tokenProvider = { null },
            subscriptions = ResourceSubscriptionHub(),
            port = 0,
        )
        server.start()
        return Quadruple(server, repo, conn, engine)
    }

    private class Quadruple(
        val server: McpHttpServer,
        val repo: Repository,
        val conn: java.sql.Connection,
        val engine: McpEngine,
    )

    private fun post(server: McpHttpServer, body: String): String {
        val s = Socket("127.0.0.1", server.boundPort)
        s.soTimeout = 12000 // 诊断：客户端 12s 读超时，抓半截响应
        s.use {
            it.getOutputStream().apply {
                write(body.toByteArray(Charsets.UTF_8))
                flush()
            }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var n: Int
            try {
                while (it.getInputStream().read(buf).also { n = it } >= 0) out.write(buf, 0, n)
            } catch (e: Exception) {
                out("!!! 客户端读异常: $e（已收 ${out.size()} bytes）")
            }
            return out.toString("UTF-8")
        }
    }

    private fun rpc(id: Int, method: String, params: String): String {
        val body = """{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}"""
        return "POST /mcp HTTP/1.1\r\n" +
            "Host: 127.0.0.1:8765\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${body.toByteArray(Charsets.UTF_8).size}\r\n" +
            "Connection: close\r\n\r\n" + body
    }

    companion object {
        @JvmStatic
        private val log = java.io.File("/tmp/del_repro.log")

        @JvmStatic
        fun out(s: String) = log.appendText(s + "\n")
    }

    private fun isDeleted(conn: java.sql.Connection, uuid: String): Int? =
        conn.createStatement().use { st ->
            st.executeQuery("SELECT is_deleted FROM inbox_items WHERE id = '$uuid'").use { rs ->
                if (rs.next()) rs.getInt(1) else null
            }
        }

    private fun addItem(server: McpHttpServer, id: Int, content: String): String {
        val resp = post(
            server,
            rpc(
                id, "tools/call",
                """{"name":"add_item","arguments":{"content":"$content"}}""",
            ),
        )
        out("=== add #$id 响应 ===\n$resp")
        return Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").find(resp)!!.value
    }

    @Test
    fun deleteItemViaRawSocket() {
        val ctx = startServer()
        try {
            // 诊断：直调引擎走真实 add 写路径（content 参数），看是否阻塞
            val t0 = System.currentTimeMillis()
            val direct = ctx.engine.handleJsonRpc(
                """{"jsonrpc":"2.0","id":90,"method":"tools/call","params":{"name":"add_item","arguments":{"content":"直调条目"}}}""",
            )
            out("=== 引擎直调 add（content）耗时 ${System.currentTimeMillis() - t0}ms ===\n${direct.take(400)}")

            // 探针 1：错误路径（应秒回 404）
            out("=== 探针1 POST /wrong ===\n" + post(ctx.server, "POST /wrong HTTP/1.1\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"))
            // 探针 2：坏 JSON（应秒回 400）
            out("=== 探针2 坏 JSON ===\n" + post(ctx.server, "POST /mcp HTTP/1.1\r\nContent-Length: 3\r\nConnection: close\r\n\r\n{\"x"))
            // 探针 3：极简合法请求
            out("=== 探针3 initialize ===\n" + post(ctx.server, rpc(99, "initialize", "{}")))

            // 探针 4：中文 body（验证 Content-Length 字节 vs 字符读满挂死假设）
            out("=== 探针4 中文 add ===\n" + post(ctx.server, rpc(88, "tools/call", """{"name":"add_item","arguments":{"content":"中文内容"}}""")))
            // 探针 5：ASCII body add（应正常）
            out("=== 探针5 ASCII add ===\n" + post(ctx.server, rpc(89, "tools/call", """{"name":"add_item","arguments":{"content":"ascii-content"}}""")))

            val itemId = addItem(ctx.server, 1, "待删条目")
            assertTrue("种子条目 is_deleted=0", isDeleted(ctx.conn, itemId) == 0)

            // 观察项：两次 delete_item 请求
            val del1 = post(ctx.server, rpc(2, "tools/call", """{"name":"delete_item","arguments":{"id":"$itemId"}}"""))
            out("=== delete #1 响应 ===\n$del1")
            val del2 = post(ctx.server, rpc(3, "tools/call", """{"name":"delete_item","arguments":{"id":"$itemId"}}"""))
            out("=== delete #2 响应 ===\n$del2")

            val state = isDeleted(ctx.conn, itemId)
            out("=== 库内 is_deleted = $state ===")
            assertTrue("delete_item 应落库 is_deleted=1", state == 1)
        } finally {
            ctx.server.stop()
        }
    }

    /** HttpURLConnection 客户端复现（T3.6 已知坑：无长度响应缓冲不吐帧）。 */
    @Test
    fun deleteItemViaHttpUrlConnection() {
        val ctx = startServer()
        try {
            val itemId = addItem(ctx.server, 1, "待删条目B")

            val url = URL("http://127.0.0.1:${ctx.server.boundPort}/mcp")
            fun hc(id: Int, method: String, params: String): String {
                val c = url.openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 5000
                c.readTimeout = 15000
                val body = """{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}"""
                val bytes = body.toByteArray(Charsets.UTF_8)
                c.setFixedLengthStreamingMode(bytes.size)
                c.getOutputStream().apply { write(bytes); flush() }
                return c.inputStream.readBytes().toString(Charsets.UTF_8)
            }

            val del = hc(3, "tools/call", """{"name":"delete_item","arguments":{"id":"$itemId"}}""")
            out("=== HUC delete 响应 ===\n$del")
            val state = isDeleted(ctx.conn, itemId)
            out("=== 库内 is_deleted = $state ===")
            assertTrue("HUC 通道 delete_item 也应落库", state == 1)
        } finally {
            ctx.server.stop()
        }
    }
}
