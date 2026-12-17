package com.zzh.goodshare.core.share

import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager

/** ShareIntake 分型直存与 PDF 恒持有镜像（test/share_intake_pdf_test.dart 逐条镜像 + §1 分类钉）：
 *  mimeType / 扩展名双判定 + owned 落盘断言；非 PDF 附件仍走引用模式（T4.13）。 */
class ShareIntakeTest {

    private class FakePorts(
        private val docsDir: java.io.File,
        val persisted: MutableList<String> = mutableListOf(),
        val copies: MutableList<String> = mutableListOf(),
    ) : ShareIntakePorts {
        override fun probeImageAspect(path: String): Double? = 0.75
        override fun probeMediaDurationMs(path: String, type: String): Long? = 1234L
        override fun persistUri(uri: String): Boolean {
            persisted.add(uri)
            return true
        }
        override fun copyToAppDir(path: String): String? {
            val src = java.io.File(path)
            if (!src.exists()) return null
            val ts = System.nanoTime()
            val ext = if (path.contains('.')) path.substringAfterLast('.') else null
            val name = if (ext.isNullOrEmpty() || ext.length > 8) "$ts" else "$ts.$ext"
            val dest = java.io.File(docsDir, name)
            Files.copy(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            copies.add(path)
            return dest.absolutePath
        }
    }

    private lateinit var docs: java.io.File
    private lateinit var conn: Connection
    private lateinit var repo: Repository
    private lateinit var ports: FakePorts
    private lateinit var intake: ShareIntakeProcessor

    @BeforeEach
    fun setUp() {
        docs = Files.createTempDirectory("share_intake_docs").toFile()
        docs.deleteOnExit()
        val path = Files.createTempFile("share_intake_test", ".db")
        path.toFile().deleteOnExit()
        conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        repo = Repository(conn)
        val handler = ItemActionHandler(repo)
        ports = FakePorts(docs)
        intake = ShareIntakeProcessor(handler, TextCollector(handler, MapPrefs()), ports)
        for (it in repo.list(vault = true, includeDeleted = true)) repo.softDelete(it.id!!)
        for (it in repo.list(includeDeleted = true)) repo.softDelete(it.id!!)
        repo.purgeDeleted(retentionMs = 0)
    }

    private class MapPrefs : com.zzh.goodshare.core.ai.PreferencesPort {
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

    private fun makeSourcePdf(name: String): java.io.File {
        val f = java.io.File(Files.createTempDirectory("share_pdf").toFile(), name)
        f.writeBytes(byteArrayOf(0x25, 0x50, 0x44, 0x46)) // %PDF 头
        f.deleteOnExit()
        return f
    }

    // ── 分类钉（behavior/e4-capture.md §1 classify 语义）──

    @Test
    fun `classify：TEXT 型 path 优先 message 兜底、URL 并入 texts、附件三型进 files`() {
        val (texts, files) = ShareIntake.classify(
            listOf(
                SharedPayload(SharedKind.TEXT, "分享正文"),
                SharedPayload(SharedKind.TEXT, "", message = "  "),
                SharedPayload(SharedKind.TEXT, "path 兜底", message = "   "),
                SharedPayload(SharedKind.TEXT, "ignored", message = "message 优先"),
                SharedPayload(SharedKind.URL, "https://x.y/z"),
                SharedPayload(SharedKind.IMAGE, "/tmp/a.jpg"),
                SharedPayload(SharedKind.VIDEO, "/tmp/b.mp4"),
                SharedPayload(SharedKind.FILE, "/tmp/c.pdf"),
            ),
        )
        assertEquals(listOf("分享正文", "path 兜底", "message 优先", "https://x.y/z"), texts)
        assertEquals(3, files.size)
    }

    @Test
    fun `isPdf：mimeType 优先且缺失时扩展名兜底`() {
        assertTrue(ShareIntake.isPdf(SharedPayload(SharedKind.FILE, "/x.pdf", mimeType = "application/pdf")))
        assertFalse(ShareIntake.isPdf(SharedPayload(SharedKind.FILE, "/x.pdf", mimeType = "image/jpeg")))
        assertTrue(ShareIntake.isPdf(SharedPayload(SharedKind.FILE, "/x.PDF")))
        assertFalse(ShareIntake.isPdf(SharedPayload(SharedKind.FILE, "/x.jpg")))
    }

    @Test
    fun `baseName：超 60 截断加省略号`() {
        val long = "a".repeat(61) + ".pdf"
        val n = ShareIntake.baseName("/tmp/$long")
        assertEquals(61, n.length)
        assertTrue(n.endsWith("…"))
    }

    // ── 分型直存矩阵（test/share_intake_pdf_test.dart 三例镜像 + 视频 ref 钉）──

    @Test
    fun `PDF 恒持有（mime 判定）：引用模式下仍复制 → owned 且副本已落 shares`() {
        val src = makeSourcePdf("share_mime_${System.currentTimeMillis()}.pdf")
        intake.handle(listOf(SharedPayload(SharedKind.FILE, src.absolutePath, mimeType = "application/pdf")))
        val items = repo.list()
        assertEquals(1, items.size)
        assertEquals(InboxItem.TYPE_DOCUMENT, items.single().itemType)
        assertEquals(InboxItem.ATTACH_OWNED, items.single().attachState, "PDF 是事实来源，恒持有")
        assertTrue(items.single().rawFilePath!!.startsWith(docs.absolutePath))
        assertTrue(java.io.File(items.single().rawFilePath!!).exists())
    }

    @Test
    fun `PDF 扩展名兜底：mimeType 缺失时按 pdf 后缀判定`() {
        val src = makeSourcePdf("share_ext_${System.currentTimeMillis()}.pdf")
        intake.handle(listOf(SharedPayload(SharedKind.FILE, src.absolutePath)))
        val items = repo.list()
        assertEquals(1, items.size)
        assertEquals(InboxItem.ATTACH_OWNED, items.single().attachState)
    }

    @Test
    fun `图片分型直存（2026-10-06）：引用模式下仍复制 → owned 且副本已落 shares，宽高比前置落库`() {
        val src = java.io.File(Files.createTempDirectory("share_img").toFile(), "share_img.jpg")
        src.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())) // JPEG 头
        src.deleteOnExit()
        intake.handle(listOf(SharedPayload(SharedKind.IMAGE, src.absolutePath, mimeType = "image/jpeg")))
        val items = repo.list()
        assertEquals(1, items.size)
        assertEquals(InboxItem.TYPE_IMAGE, items.single().itemType)
        assertEquals(InboxItem.ATTACH_OWNED, items.single().attachState, "图片体积小，分型直存恒复制 owned")
        assertTrue(items.single().rawFilePath!!.startsWith(docs.absolutePath))
        assertTrue(java.io.File(items.single().rawFilePath!!).exists())
        assertEquals(0.75, items.single().aspectRatio!!, "尺寸前置探测随条目落库")
    }

    @Test
    fun `视频引用模式：不复制直接 ref + persist 探测 + 时长前置；副本未落盘`() {
        val src = java.io.File(Files.createTempDirectory("share_vid").toFile(), "share_vid.mp4")
        src.writeBytes(ByteArray(16))
        src.deleteOnExit()
        intake.handle(listOf(SharedPayload(SharedKind.VIDEO, src.absolutePath, mimeType = "video/mp4")))
        val items = repo.list()
        assertEquals(1, items.size)
        val item = items.single()
        assertEquals(InboxItem.TYPE_VIDEO, item.itemType)
        assertEquals(InboxItem.ATTACH_REF, item.attachState, "仅视频走引用（大视频复制双份代价压倒收益）")
        assertEquals(src.absolutePath, item.rawFilePath, "ref 路径=源 URI 原样")
        assertEquals(1, ports.persisted.size, "摄入时即刻尝试持久化读权限")
        assertEquals(0, ports.copies.size, "ref 路径不复制")
        assertEquals(1234L, item.mediaDurationMs!!, "时长前置探测随条目落库")
    }

    @Test
    fun `复制失败（源失效）→ 引用模式收 ref 走迁移清单兜底不静默丢弃`() {
        // 2026-12-16 评审修复：原行为「continue 丢弃」与拍板（附件引用模式 2026-10-02
        // 「失败源走迁移清单页兜底即可」）冲突——改为收 ref，收集事实不丢失。
        intake.handle(listOf(SharedPayload(SharedKind.IMAGE, "/nonexistent/gone.jpg", mimeType = "image/jpeg")))
        val items = repo.list()
        assertEquals(1, items.size, "失败源按 ref 收录，收集事实不丢失")
        assertEquals(InboxItem.ATTACH_REF, items.single().attachState)
        assertEquals("/nonexistent/gone.jpg", items.single().rawFilePath, "ref 路径=源 URI 原样")
        assertEquals(1, ports.persisted.size, "摄入时即刻尝试持久化读权限")
    }

    @Test
    fun `复制失败且引用模式关闭 → 维持丢弃（用户显式拒绝 ref 态）`() {
        val handler2 = ItemActionHandler(repo)
        val noRef = ShareIntakeProcessor(handler2, TextCollector(handler2, MapPrefs()), ports, referenceMode = false)
        noRef.handle(listOf(SharedPayload(SharedKind.IMAGE, "/nonexistent/gone.jpg", mimeType = "image/jpeg")))
        assertEquals(0, repo.list().size, "引用模式关闭时复制失败维持丢弃")
    }

    @Test
    fun `busy 门：处理中并发重入直接丢弃（事件流可能重放防重复入库）`() {
        val src = makeSourcePdf("share_busy_${System.currentTimeMillis()}.pdf")
        val latch = java.util.concurrent.CountDownLatch(1)
        val blockingPorts = object : ShareIntakePorts by ports {
            override fun copyToAppDir(path: String): String? {
                latch.await() // 卡在复制段：模拟处理中窗口
                return ports.copyToAppDir(path)
            }
        }
        val handler2 = ItemActionHandler(repo)
        val slow = ShareIntakeProcessor(handler2, TextCollector(handler2, MapPrefs()), blockingPorts)
        val t = Thread { slow.handle(listOf(SharedPayload(SharedKind.FILE, src.absolutePath))) }
        t.start()
        Thread.sleep(150) // 等首批进入 busy 窗口
        slow.handle(listOf(SharedPayload(SharedKind.FILE, src.absolutePath))) // 重入应被 busy 丢弃
        latch.countDown()
        t.join(5000)
        assertEquals(1, repo.list().size, "处理中重入不入库，仅首批落一条")
    }
}
