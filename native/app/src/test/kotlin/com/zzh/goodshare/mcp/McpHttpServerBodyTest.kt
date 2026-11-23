package com.zzh.goodshare.mcp

import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.mcp.McpEngine
import com.zzh.goodshare.core.mcp.ResourceSubscriptionHub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.nio.file.Files
import java.sql.DriverManager

/**
 * McpHttpServer 请求体字节级读取回归（T4.9 delete_item 真机观察项根因）：
 * serve() 原按 Content-Length（字节）读「字符」——含非 ASCII 的请求体字节>字符永远读不满，
 * 服务端阻塞到 soTimeout、响应永不写出。字节级读行+读体后，中文/ASCII body 均须闭环。
 */
class McpHttpServerBodyTest {

    private class Ctx(
        val server: McpHttpServer,
        val conn: java.sql.Connection,
    )

    private fun startServer(): Ctx {
        val dbFile = Files.createTempFile("mcp_http_body_", ".db").toFile()
        val docsDir = Files.createTempDirectory("mcp_http_body_docs_").toFile()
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
        return Ctx(server, conn)
    }

    private fun post(server: McpHttpServer, body: String): String {
        val s = Socket("127.0.0.1", server.boundPort)
        s.soTimeout = 10_000
        s.use {
            it.getOutputStream().apply {
                write(body.toByteArray(Charsets.UTF_8))
                flush()
            }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var n: Int
            while (it.getInputStream().read(buf).also { n = it } >= 0) out.write(buf, 0, n)
            return out.toString("UTF-8")
        }
    }

    private fun rpc(id: Int, params: String): String {
        val body = """{"jsonrpc":"2.0","id":$id,"method":"tools/call","params":$params}"""
        return "POST /mcp HTTP/1.1\r\n" +
            "Host: 127.0.0.1:8765\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${body.toByteArray(Charsets.UTF_8).size}\r\n" +
            "Connection: close\r\n\r\n" + body
    }

    private fun isDeleted(conn: java.sql.Connection, id: String): Int? =
        conn.createStatement().use { st ->
            st.executeQuery("SELECT is_deleted FROM inbox_items WHERE id = '$id'").use { rs ->
                if (rs.next()) rs.getInt(1) else null
            }
        }

    private fun addItem(server: McpHttpServer, id: Int, content: String): String {
        val resp = post(server, rpc(id, """{"name":"add_item","arguments":{"content":"$content"}}"""))
        assertTrue("add_item 应 200 落库: ${resp.take(200)}", resp.contains("\"isError\":false"))
        return Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").find(resp)!!.value
    }

    @Test
    fun 中文请求体不挂死且落库() {
        val ctx = startServer()
        try {
            val id = addItem(ctx.server, 1, "中文内容")
            assertEquals(0, isDeleted(ctx.conn, id) ?: -1)
        } finally {
            ctx.server.stop()
        }
    }

    @Test
    fun deleteItem两次请求均落库() {
        val ctx = startServer()
        try {
            val itemId = addItem(ctx.server, 1, "待删条目")
            assertEquals(0, isDeleted(ctx.conn, itemId) ?: -1)

            val del1 = post(ctx.server, rpc(2, """{"name":"delete_item","arguments":{"id":"$itemId"}}"""))
            assertTrue("delete #1 应成功: ${del1.take(200)}", del1.contains("\"isError\":false"))
            assertEquals(1, isDeleted(ctx.conn, itemId) ?: -1)

            // 二次删除（幂等语义由动作层决定，HTTP 层必须返回帧而非悬挂）
            val del2 = post(ctx.server, rpc(3, """{"name":"delete_item","arguments":{"id":"$itemId"}}"""))
            assertTrue("delete #2 应有响应帧: ${del2.take(200)}", del2.contains("\"id\":3"))
        } finally {
            ctx.server.stop()
        }
    }
}
