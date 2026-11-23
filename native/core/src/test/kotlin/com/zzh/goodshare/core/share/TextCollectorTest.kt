package com.zzh.goodshare.core.share

import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.ai.PreferencesPort
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.mcp.McpEngine
import com.zzh.goodshare.core.model.AppendixEntry
import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** 文本收集模式契约单测（test/text_collector_test.dart 镜像；T4.13）：
 *  分散/合并、同源+窗口判定、add_item 不参与合并（F6 决策）。 */
class TextCollectorTest {

    private class MapPrefs : PreferencesPort {
        val map = HashMap<String, Any?>()
        override fun getBool(key: String): Boolean? = map[key] as? Boolean
        override fun getString(key: String): String? = map[key] as? String
        override fun setString(key: String, value: String) {
            map[key] = value
        }
        override fun setBool(key: String, value: Boolean) {
            map[key] = value
        }
    }

    private lateinit var conn: Connection
    private lateinit var repo: Repository
    private lateinit var handler: ItemActionHandler
    private lateinit var collector: TextCollector

    @BeforeEach
    fun setUp() {
        val path = Files.createTempFile("text_collector_test", ".db")
        path.toFile().deleteOnExit()
        conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        repo = Repository(conn)
        handler = ItemActionHandler(repo)
        collector = TextCollector(handler, MapPrefs())
        // 清空上例残留（内存库按测试文件共享）：Vault 内外全部软删后物理清理
        for (it in repo.list(vault = true, includeDeleted = true)) repo.softDelete(it.id!!)
        for (it in repo.list(includeDeleted = true)) repo.softDelete(it.id!!)
        repo.purgeDeleted(retentionMs = 0)
        repo.pendingTasks(limit = 1000) // 触发一次库就绪
    }

    /** R5 拆分·数据侧：速记保存落库正确性由数据侧钉住（页面级 UI 不碰真库——源测试同注）。 */
    @Test
    fun `速记保存路径：纯文本经 collectText 落库为单条 note，preview 含原文`() {
        val it = collector.collectText("购物清单一条", sourceApp = "速记")
        assertNotNull(it)
        assertEquals(1L, repo.count(), "纯文本保存 = 一个 note 条目")
        val items = repo.list()
        assertEquals(InboxItem.TYPE_NOTE, items.single().itemType)
        assertTrue(items.single().preview.contains("购物清单一条"))
        assertEquals("速记", items.single().sourceApp)
    }

    @Test
    fun `分散模式（默认）：每次收集独立成条、不锁定、入库即入队`() {
        val a = collector.collectText("第一条")
        val b = collector.collectText("第二条")
        assertNotNull(a)
        assertNotNull(b)
        assertEquals(2L, repo.count())
        for (it in repo.list()) {
            assertEquals(InboxItem.MODE_SCATTER, it.collectMode)
            assertFalse(it.editLocked)
        }
        assertEquals(2, repo.pendingTasks().size)
    }

    @Test
    fun `合并模式：同源窗口内连续收集追加为一条（appendix 记段 + 默认锁定）`() {
        collector.setMode(InboxItem.MODE_MERGE)
        val a = collector.collectText("碎碎念第一段", sourceApp = "wechat")
        val b = collector.collectText("第二段紧跟着来", sourceApp = "wechat")
        assertEquals(a!!.id, b!!.id, "同源窗口内应追加进同一条目")
        val merged = repo.byId(a.id!!)
        assertEquals(InboxItem.MODE_MERGE, merged!!.collectMode)
        assertTrue(merged.editLocked)
        assertTrue(merged.rawContent!!.contains("第一段"))
        assertTrue(merged.rawContent!!.contains("第二段"))
        assertEquals(2, merged.appendix.size)
        assertEquals("wechat", merged.appendix.last().source)
        assertEquals(2, repo.pendingTasks().size, "首段与追加段各入队一次")
    }

    @Test
    fun `合并模式：换源不并；纯 URL 不进链、独立成条（分散语义）`() {
        collector.setMode(InboxItem.MODE_MERGE)
        val a = collector.collectText("来自微信", sourceApp = "wechat")
        val b = collector.collectText("来自备忘录", sourceApp = "notes")
        assertNotEquals(a!!.id, b!!.id)
        val url = collector.collectText("https://x.y/z", sourceApp = "notes")
        assertEquals(InboxItem.TYPE_URL, url!!.itemType)
        assertEquals(InboxItem.MODE_SCATTER, url.collectMode, "URL 不参与合并，保持可编辑可独立处理")
        assertFalse(url.editLocked)
        assertEquals(3L, repo.count())
    }

    @Test
    fun `合并模式：窗口过期后开启新链`() {
        collector.setMode(InboxItem.MODE_MERGE)
        val old = System.currentTimeMillis() - 30L * 60 * 1000
        val stale = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                sourceApp = "wechat",
                rawContent = "很久以前的段",
                collectMode = InboxItem.MODE_MERGE,
                editLocked = true,
                appendix = listOf(AppendixEntry(ts = old, text = "很久以前的段", source = "wechat")),
                createdAt = old,
            ),
        )
        val fresh = collector.collectText("新的一段", sourceApp = "wechat")
        assertNotEquals(stale.id, fresh!!.id, "末段超出窗口不得并入旧链")
        assertEquals(2, repo.list().size)
    }

    @Test
    fun `合并模式：MCP add_item 不参与合并，永远独立成条（F6）`() {
        collector.setMode(InboxItem.MODE_MERGE)
        collector.collectText("手机上的一段", sourceApp = "wechat")
        val engine = McpEngine(repo, handler = handler)
        val call = { content: String ->
            val req = mapOf(
                "jsonrpc" to "2.0", "id" to 1, "method" to "tools/call",
                "params" to mapOf("name" to "add_item", "arguments" to mapOf("content" to content)),
            )
            engine.handleJsonRpc(com.zzh.goodshare.core.mcp.McpJson.encode(req))
        }
        val r1 = call("PC 写回一")
        val r2 = call("PC 写回二")
        assertTrue(r1.isNotEmpty())
        assertTrue(r2.isNotEmpty())
        assertEquals(3L, repo.count(), "add_item 两条互不合并，也不并入手机链")
    }
}
