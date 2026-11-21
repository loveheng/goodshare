package com.zzh.goodshare.core.ai

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files

/** ASR 模型下载链对拍（T2.8；Range 断点续传 + 大小校验改名 + 选中持久化 C5 键位）。
 *  本地 HTTP server（桌面 JVM com.sun.net.httpserver——真机不可用，android-http 教训边界内）。 */
class AsrModelManagerTest {

    private class FakePrefs : PreferencesPort {
        val map = linkedMapOf<String, Any?>()
        override fun getBool(key: String): Boolean? = map[key] as? Boolean
        override fun setBool(key: String, value: Boolean) {
            map[key] = value
        }
        override fun getString(key: String): String? = map[key] as? String
        override fun setString(key: String, value: String) {
            map[key] = value
        }
    }

    /** 起 Range 支持的本地 server（catch-all → body；URL 含 "/short/" 时服务半截体）。 */
    private fun serve(body: ByteArray): Pair<HttpServer, String> {
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            val short = ex.requestURI.path.contains("/short/")
            val payload = if (short) body.copyOfRange(0, body.size / 2) else body
            if (range != null && !short) {
                val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                val rest = payload.copyOfRange(start, payload.size)
                ex.responseHeaders.add("Content-Range", "bytes=$start-${payload.size - 1}/${payload.size}")
                ex.sendResponseHeaders(206, rest.size.toLong())
                ex.responseBody.use { it.write(rest) }
            } else {
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
        }
        server.start()
        return server to "http://127.0.0.1:${server.address.port}"
    }

    @Test
    fun `下载链 全文件就绪 大小校验 选中持久化`() {
        val body = ByteArray(64 * 1024 + 7) { (it % 251).toByte() }
        val (server, base) = serve(body)
        try {
            val docs = Files.createTempDirectory("mm_test").toFile()
            val prefs = FakePrefs()
            val mgr = AsrModelManager(prefs, docsDir = docs.absolutePath, baseUrl = base)
            mgr.load()
            assertEquals(ASR_MODELS.first().id, mgr.selected, "缺省选中第一档")
            val m = mgr.selectedModel

            // 把目录表指向本地 server（只下载 tokens 小文件验证链路——大模型走真机冒烟供料）
            val small = m.copy(files = mapOf("tokens.txt" to AsrModelFile("tokens.txt", body.size.toLong())))
            // baseUrl 注入本地 server（免真网；repo 路径原样走 catch-all）
            assertFalse(mgr.isDownloaded(small))
            mgr.download(small)
            assertTrue(mgr.stateOf(small).isReady, "下载完成后 state=ready：${mgr.stateOf(small)}")
            assertTrue(mgr.isDownloaded(small), "全部文件存在且大小匹配")
            assertEquals(body.size.toLong(), File(mgr.dirFor(small), "tokens.txt").length())
            // 内容一致（Range/写路径无损坏）
            assertTrue(File(mgr.dirFor(small), "tokens.txt").readBytes().contentEquals(body))
            // 选中持久化（C5 键位）
            mgr.selectModel(small.id)
            assertEquals(small.id, prefs.map["asr_selected_model"])
            val mgr2 = AsrModelManager(prefs, docsDir = docs.absolutePath, baseUrl = base)
            mgr2.load()
            assertEquals(small.id, mgr2.selected)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `断点续传 Range 生效`() {
        val body = ByteArray(100 * 1024) { (it % 241).toByte() }
        val (server, base) = serve(body)
        try {
            val docs = Files.createTempDirectory("mm_range").toFile()
            val mgr = AsrModelManager(FakePrefs(), docsDir = docs.absolutePath, baseUrl = base)
            val m = asrModelById("paraformer-zh")!!.copy(
                files = mapOf("model.int8.onnx" to AsrModelFile("model.int8.onnx", body.size.toLong())),
            )
            // 预置 .part 前半段（模拟中断）→ 请求应带 Range 且最终文件完整
            val part = File(mgr.dirFor(m), "model.int8.onnx.part")
            part.parentFile.mkdirs()
            part.writeBytes(body.copyOfRange(0, body.size / 2))
            mgr.download(m)
            assertTrue(mgr.isDownloaded(m), "续传后完整：${mgr.stateOf(m)}")
            assertTrue(part.parentFile.resolve("model.int8.onnx").readBytes().contentEquals(body))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `服务端截断 不误报就绪 自愈前提`() {
        val body = ByteArray(64 * 1024) { (it % 241).toByte() }
        val (server, base) = serve(body)
        try {
            val docs = Files.createTempDirectory("mm_short").toFile()
            val mgr = AsrModelManager(FakePrefs(), docsDir = docs.absolutePath, baseUrl = base)
            // repo 含 /short/ → server 回半截体；目录表期望全量大小
            val m = asrModelById("paraformer-zh")!!.copy(
                repo = "x/short",
                files = mapOf("tokens.txt" to AsrModelFile("tokens.txt", body.size.toLong())),
            )
            mgr.download(m)
            // 实然口径（Dart 同构）：截断后 part 被删、循环结束仍标 ready，但
            // isDownloaded 以大小校验判 false——下次 download 自愈重下
            assertFalse(mgr.isDownloaded(m), "大小不符即未就绪（自愈前提）")
            assertTrue(!File(mgr.dirFor(m), "tokens.txt").exists(), "截断体不得改名就位")
        } finally {
            server.stop(0)
        }
    }
}
