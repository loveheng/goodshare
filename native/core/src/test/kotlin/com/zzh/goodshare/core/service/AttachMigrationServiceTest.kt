package com.zzh.goodshare.core.service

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

/** 引用附件迁移服务回归钉（behavior/e4-capture.md §11 文案/口径；T4.13；
 *  MigrateAttachCommand 防呆面已由 E1 ItemActionHandlerTest 钉住——本组钉服务编排层）。 */
class AttachMigrationServiceTest {

    private lateinit var docs: java.io.File
    private lateinit var conn: Connection
    private lateinit var repo: Repository
    private lateinit var service: AttachMigrationService

    @BeforeEach
    fun setUp() {
        docs = Files.createTempDirectory("migrate_docs").toFile()
        docs.deleteOnExit()
        val path = Files.createTempFile("migrate_test", ".db")
        path.toFile().deleteOnExit()
        conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        repo = Repository(conn)
        service = AttachMigrationService(ItemActionHandler(repo))
        for (it in repo.list(vault = true, includeDeleted = true)) repo.softDelete(it.id!!)
        for (it in repo.list(includeDeleted = true)) repo.softDelete(it.id!!)
        repo.purgeDeleted(retentionMs = 0)
    }

    private fun refItem(path: String?): InboxItem = repo.add(
        InboxItem(
            itemType = InboxItem.TYPE_VIDEO,
            sourceApp = "系统分享",
            rawFilePath = path,
            attachState = InboxItem.ATTACH_REF,
            createdAt = 100L,
        ),
    )

    private fun copyIntoDocs(src: String): String? {
        val f = java.io.File(src)
        if (!f.exists()) return null
        val dest = java.io.File(docs, "${System.nanoTime()}.mp4")
        Files.copy(f.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return dest.absolutePath
    }

    @Test
    fun `非引用态拒迁移`() {
        val owned = repo.add(
            InboxItem(itemType = InboxItem.TYPE_IMAGE, attachState = InboxItem.ATTACH_OWNED, createdAt = 1),
        )
        val r = service.migrateOne(owned, ::copyIntoDocs) { true }
        assertFalse(r.ok)
        assertEquals("条目非引用态，无需迁移", r.message)
    }

    @Test
    fun `缺附件引用拒迁移`() {
        val r = service.migrateOne(refItem(null), ::copyIntoDocs) { true }
        assertFalse(r.ok)
        assertEquals("条目缺少附件引用", r.message)
    }

    @Test
    fun `原件不可达如实拒（不假成功）`() {
        val item = refItem("/nonexistent/source.mp4")
        val r = service.migrateOne(item, ::copyIntoDocs) { false }
        assertFalse(r.ok)
        assertEquals("原件已不可访问（可能已删除或授权过期）", r.message)
    }

    @Test
    fun `复制失败 → 源不可读文案`() {
        val item = refItem("/nonexistent/source.mp4")
        val r = service.migrateOne(item, ::copyIntoDocs) { true }
        assertFalse(r.ok)
        assertEquals("复制失败：源文件不可读", r.message)
    }

    @Test
    fun `成功迁移：ref → owned + 副本在私有目录 + 防呆校验过`() {
        val src = Files.createTempDirectory("migrate_src").toFile().resolve("s.mp4")
        src.writeBytes(ByteArray(16))
        val item = refItem(src.absolutePath)
        val r = service.migrateOne(item, ::copyIntoDocs) { true }
        assertTrue(r.ok, r.message)
        assertEquals("已迁移为本地持有", r.message)
        val after = repo.byId(item.id!!)!!
        assertEquals(InboxItem.ATTACH_OWNED, after.attachState)
        assertTrue(after.rawFilePath!!.startsWith(docs.absolutePath))
        assertTrue(java.io.File(after.rawFilePath!!).exists())
    }

    @Test
    fun `批量：单条失败不中断 + onProgress 同口径回填失败原因（2026-10-05 修镜像）`() {
        val okSrc = Files.createTempDirectory("migrate_src2").toFile().resolve("ok.mp4")
        okSrc.writeBytes(ByteArray(16))
        val a = refItem(okSrc.absolutePath) // 可迁移
        val b = refItem("/nonexistent/gone.mp4") // 复制失败（不可达探测 true 口径下走复制段）
        val results = mutableMapOf<String, AttachMigrationService.Result>()
        val succeeded = service.migrateAll(
            listOf(a, b),
            ::copyIntoDocs,
            { true },
        ) { done, total, item, r ->
            results[item.id!!] = r
            assertEquals(done, results.size, "逐条推进计数")
            assertTrue(done <= total)
        }
        assertEquals(1, succeeded, "失败条目不中断其余")
        assertTrue(results[a.id]!!.ok)
        assertFalse(results[b.id]!!.ok)
        assertEquals("复制失败：源文件不可读", results[b.id]!!.message, "批量失败与单条失败同口径")
        assertEquals(InboxItem.ATTACH_OWNED, repo.byId(a.id!!)!!.attachState)
        assertEquals(InboxItem.ATTACH_REF, repo.byId(b.id!!)!!.attachState, "失败条目留原组带原因")
    }
}
