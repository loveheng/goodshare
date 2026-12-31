package com.zzh.goodshare.mcp

import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.mcp.McpEngine
import com.zzh.goodshare.core.mcp.ResourceSubscriptionHub
import com.zzh.goodshare.core.model.InboxItem
import org.junit.Assume
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.nio.file.Files
import java.sql.DriverManager
import java.util.Locale

/**
 * JVM MCP HTTP 工具往返基准（perf-tuning T1.2，SSOT = docs/design/perf-tuning.md）。
 *
 * 门控 `PERF_RUN=1`（默认 skip，不进 pre-commit/CI 门禁）；度量 `list_items` / `get_item`
 * 的 tools/call 端到端往返。测量口径：每请求新开 TCP 连接（Connection: close，BodyTest
 * 同款读法）——含握手/断连开销，绝对值偏高但稳定，仅作同机相对对照。
 */
class McpHttpPerfTest {

    private fun assumePerf() =
        Assume.assumeTrue("仅 PERF_RUN=1 时运行（基准不进门禁）", System.getenv("PERF_RUN") == "1")

    private class Ctx(val server: McpHttpServer, val firstId: String)

    private fun startServer(n: Int): Ctx {
        val dbFile = Files.createTempFile("mcp_perf_", ".db").toFile()
        dbFile.deleteOnExit()
        val docsDir = Files.createTempDirectory("mcp_perf_docs_").toFile()
        val conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        GoodshareSchema.open(conn)
        val repo = Repository(conn)
        var firstId = ""
        repo.transaction { r ->
            for (i in 0 until n) {
                val body = "第${i}条内容：分享链接 https://example.com/$i，摘录正文若干（含关键词「会议」纪要）。"
                val added = r.add(
                    InboxItem(
                        itemType = if (i % 5 == 0) "url" else "note",
                        createdAt = 1_700_000_000_000L + i,
                        rawContent = body,
                        humanTitle = "标题$i",
                        humanMd = body,
                        aiVisible = true,
                    ),
                    inTxn = true,
                )
                if (i == 0) firstId = added.id!!
            }
        }
        val engine = McpEngine(repo, handler = ItemActionHandler(repo), docsDir = docsDir.absolutePath)
        val server = McpHttpServer(
            engineProvider = { engine },
            tokenProvider = { null },
            subscriptions = ResourceSubscriptionHub(),
            port = 0,
        )
        server.start()
        return Ctx(server, firstId)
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

    private fun rpcBody(id: Int, name: String, args: String): String {
        val body = """{"jsonrpc":"2.0","id":$id,"method":"tools/call","params":{"name":"$name","arguments":$args}}"""
        return "POST /mcp HTTP/1.1\r\n" +
            "Host: 127.0.0.1:8765\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${body.toByteArray(Charsets.UTF_8).size}\r\n" +
            "Connection: close\r\n\r\n" + body
    }

    private fun bench(label: String, warmup: Int = 5, iters: Int = 30, block: () -> String) {
        repeat(warmup) { block() }
        val samples = LongArray(iters)
        for (i in 0 until iters) {
            val t0 = System.nanoTime()
            block()
            samples[i] = System.nanoTime() - t0
        }
        samples.sort()
        val p50 = samples[iters / 2] / 1_000_000.0
        val p95 = samples[minOf(iters - 1, (iters * 95) / 100)] / 1_000_000.0
        println(String.format(Locale.ROOT, "[perf] %-36s p50=%9.3fms  p95=%9.3fms", label, p50, p95))
    }

    @Test
    fun mcpHttpRoundTripBenchmarks() {
        assumePerf()
        val ctx = startServer(1_000)
        try {
            // 正确性钉：两个被测工具均须 isError:false（基准跑的是真实成功路径；
            // list_items → previewOf 走 rich_text JNA，依赖 :app 单测面的 jna jar + 库注入）
            val listResp = post(ctx.server, rpcBody(1, "list_items", """{"limit":50}"""))
            assertTrue("list_items 应成功: ${listResp.take(200)}", listResp.contains("\"isError\":false"))
            val getResp = post(ctx.server, rpcBody(2, "get_item", """{"id":"${ctx.firstId}"}"""))
            assertTrue("get_item 应成功: ${getResp.take(200)}", getResp.contains("\"isError\":false"))

            bench("[n=1000] list_items limit=50") { post(ctx.server, rpcBody(1, "list_items", """{"limit":50}""")) }
            bench("[n=1000] get_item") { post(ctx.server, rpcBody(2, "get_item", """{"id":"${ctx.firstId}"}""")) }
        } finally {
            ctx.server.stop()
        }
    }
}
