package com.zzh.goodshare.core.data

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/**
 * S3 备份快照/恢复镜像（T5.3a，test/s3_backup_test.dart 快照三例逐字段机械核对）：
 * 快照 Vault 物理排除 + 正文不残留 / 恢复全量替换含软删行不残留 / 向量派生表不进快照+恢复归零。
 * 纯引擎路径（xerial sqlite-jdbc 真库），网络行为不在此测。
 */
class BackupSnapshotTest {

    private fun newRepo(): Repository {
        val path = Files.createTempFile("backup_snap_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        // 快照编辑连接工厂：桌面测试=xerial DriverManager（生产=框架 openDatabase 包装，AppGraph 注入）
        return Repository(conn, openSecondary = { DriverManager.getConnection("jdbc:sqlite:$it") })
    }

    private fun item(rawContent: String, isVault: Boolean = false, createdAt: Long = 100L) = InboxItem(
        itemType = InboxItem.TYPE_NOTE, rawContent = rawContent, createdAt = createdAt, isVault = isVault,
    )

    /** 快照库内行数探针（独立连接，验证快照文件内容而非主库）。 */
    private fun snapCount(path: String, sql: String): Long =
        DriverManager.getConnection("jdbc:sqlite:$path").use { c ->
            c.createStatement().use { st ->
                st.executeQuery(sql).use { rs -> rs.next(); rs.getLong(1) }
            }
        }

    private fun f32(xs: List<Double>): ByteArray =
        ByteBuffer.allocate(xs.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { b -> xs.forEach { b.putFloat(it.toFloat()) } }.array()

    @Test
    fun `快照 Vault 物理排除计数不导出 非 Vault 全量保留`() {
        val repo = newRepo()
        repo.add(item("普通条目一", createdAt = 1))
        repo.add(item("普通条目二", createdAt = 2))
        repo.add(item("vault-secret", isVault = true, createdAt = 3))

        val dest = Files.createTempFile("snap_vault", ".db").toFile()
        dest.deleteOnExit()
        val r = repo.snapshotTo(dest)

        assertEquals(2, r.itemCount, "快照含 2 条非 Vault")
        assertEquals(1, r.vaultExcluded, "1 条 Vault 被排除并计数")
        assertTrue(dest.exists() && dest.length() > 0)

        // 开快照库验证：Vault 行不存在、VACUUM 压实后正文不残留
        assertEquals(0, snapCount(dest.path, "SELECT COUNT(*) c FROM inbox_items WHERE is_vault = 1"), "快照内不得再有 Vault 行")
        assertEquals(0, snapCount(dest.path, "SELECT COUNT(*) c FROM inbox_items WHERE raw_content = 'vault-secret'"), "VACUUM 压实后 Vault 正文不得残留")
    }

    @Test
    fun `恢复 快照全量替换本地 含软删行 本地旧数据不残留`() {
        val repo = newRepo()
        repo.add(item("A-state-old", createdAt = 1))
        repo.softDelete(repo.list().first().id!!) // 一条软删行（恢复需带回）

        val snapA = Files.createTempFile("snap_a", ".db").toFile()
        snapA.deleteOnExit()
        repo.snapshotTo(snapA)

        // 本地演变到 B 状态：删 A 全部 + 新加
        for (it in repo.list(includeDeleted = true)) repo.softDelete(it.id!!)
        repo.purgeAllDeleted()
        repo.add(item("B-state-new", createdAt = 9))

        // 从快照 A 恢复 → 回到 A 状态（含那条软删行），B 的条目被替换掉
        val r = repo.restoreFrom(snapA)
        assertEquals(1, r.itemCount)
        val live = repo.list()
        assertTrue(live.isEmpty(), "A 状态唯一条目为软删行，默认列表应为空")
        val withDeleted = repo.list(includeDeleted = true)
        assertEquals(1, withDeleted.size, "A 状态共 1 条（软删行已恢复）")
        assertEquals("A-state-old", withDeleted.single().rawContent)
        assertTrue(withDeleted.single().isDeleted)
    }

    @Test
    fun `向量派生数据 CRUD 往返 快照整表不携带 恢复即清 stale`() {
        val repo = newRepo()
        repo.add(item("带向量的条目", createdAt = 1))
        val id = repo.list().first().id!!

        repo.replaceItemEmbeddings(
            id, "m1", listOf(
                ItemEmbedding(chunkIndex = 0, dim = 2, dtype = "f32", vec = f32(listOf(1.0, 2.0))),
                ItemEmbedding(chunkIndex = 1, dim = 2, dtype = "f32", vec = f32(listOf(3.0, 4.0))),
            ),
        )
        repo.replaceItemEmbeddings(
            id, "m2", listOf(
                ItemEmbedding(chunkIndex = 0, dim = 4, dtype = "int8", vec = byteArrayOf(1, 2, 3, 4)),
            ),
        )
        assertEquals(3, repo.embeddingsCount())

        // 同模型整体替换（分块重算语义）：m1 的 2 行被替换为 1 行
        repo.replaceItemEmbeddings(
            id, "m1", listOf(
                ItemEmbedding(chunkIndex = 0, dim = 2, dtype = "f32", vec = f32(listOf(9.0, 8.0))),
            ),
        )
        assertEquals(2, repo.embeddingsCount())

        // 按模型删 / 全删
        repo.deleteItemEmbeddings(id, model = "m2")
        assertEquals(1, repo.embeddingsCount())

        val dest = Files.createTempFile("snap_emb", ".db").toFile()
        dest.deleteOnExit()
        repo.snapshotTo(dest)
        assertEquals(0, snapCount(dest.path, "SELECT COUNT(*) c FROM item_embeddings"), "派生向量整表不进备份（可全量重算）")

        // 恢复替换事实源后，本地旧向量指向恢复前世界 → 一并清空待重算
        val r = repo.restoreFrom(dest)
        assertEquals(1, r.itemCount)
        assertEquals(0, repo.embeddingsCount(), "恢复语义 = 事实源全量替换 + 派生缓存归零")

        repo.deleteItemEmbeddings(id)
        assertEquals(0, repo.embeddingsCount())
    }

    @Test
    fun `恢复时保留本地 Vault 条目及其队列与草稿`() {
        val repo = newRepo()
        repo.add(item("public-before", createdAt = 1))
        val snap = Files.createTempFile("snap_vault_preserve", ".db").toFile()
        snap.deleteOnExit()
        repo.snapshotTo(snap)

        // 快照导出后本地新增 Vault 条目 + 其队列任务/草稿、普通草稿、普通新条目
        repo.add(item("vault-keep", isVault = true, createdAt = 2))
        val vaultId = repo.list(vault = true).single().id!!
        repo.enqueueTask(vaultId, "summarize")
        repo.upsertDraft("edit:$vaultId:human_md", "edit:$vaultId:human_md", "vault-draft")
        repo.upsertDraft("quick_note_bar", "quick_note_bar", "local-public-draft")
        repo.add(item("public-after", createdAt = 3))

        val r = repo.restoreFrom(snap)
        assertEquals(1, r.itemCount, "恢复条目数只计快照面（不含本地保留 Vault）")
        assertEquals(listOf("public-before"), repo.list().map { it.rawContent }, "公开条目回到快照状态")
        val vaults = repo.list(vault = true)
        assertEquals(1, vaults.size, "本地 Vault 条目在恢复后保留")
        assertEquals("vault-keep", vaults.single().rawContent)
        assertEquals("vault-draft", repo.getDraft("edit:$vaultId:human_md"), "Vault 草稿保留")
        assertEquals(null, repo.getDraft("quick_note_bar"), "公开草稿随快照全量替换清除")
        assertEquals(1, repo.pendingCount(), "Vault 队列任务保留")
        assertEquals(vaultId, repo.listTasks().single()["item_id"], "保留的队列任务归属 Vault 条目")
    }
}
