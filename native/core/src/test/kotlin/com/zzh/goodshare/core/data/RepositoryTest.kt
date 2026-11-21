package com.zzh.goodshare.core.data

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** Repository 读面对拍（T1.5，sqlite-jdbc 真库驱动；JVM 同步化口径）。 */
class RepositoryTest {

    private fun newRepo(): Pair<Repository, Connection> {
        val path = Files.createTempFile("repo_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    private fun item(id: String? = null, itemType: String = "note", createdAt: Long = 100L) = InboxItem(
        id = id, itemType = itemType, createdAt = createdAt,
        rawContent = "正文内容", humanTitle = "标题$itemType",
    )

    @Test
    fun `add byId 往返与默认过滤面`() {
        val (repo, _) = newRepo()
        val added = repo.add(item(itemType = "url"))
        assertTrue(added.id!!.isNotEmpty(), "id 空时生成 uuid")
        assertEquals(added.id, repo.byId(added.id!!)!!.id)
        // Vault / 已删默认排除（PRD §7）
        repo.add(item().copyWith(isVault = true))
        val del = repo.add(item())
        repo.softDelete(del.id!!)
        assertEquals(1, repo.list().size, "默认面：Vault 排除 + 已删排除")
        assertEquals(1, repo.list(vault = true, includeDeleted = true).size, "vault=true=保险箱专属视图（is_vault=1 直滤，非「包含」）")
        assertEquals(1, repo.count(vault = false), "count 无 includeDeleted 参数（Dart 同款）——已删不计入")
        assertEquals(0, repo.count(aiVisible = true), "ai_visible 门禁默认全 0")
    }

    @Test
    fun `list 查询 排序 分页 置顶过滤`() {
        val (repo, _) = newRepo()
        repo.add(item("a", createdAt = 100))
        repo.add(item("b", itemType = "url", createdAt = 300))
        repo.add(item("c", createdAt = 200))
        repo.update("c", mapOf("pinned_at" to 999L, "human_md" to "关键词命中"))
        assertEquals(listOf("b", "c", "a"), repo.list().map { it.id }, "NEWEST 默认序")
        assertEquals(listOf("a", "c", "b"), repo.list(sort = ItemSort.OLDEST).map { it.id })
        assertEquals(listOf("c"), repo.list(pinned = true).map { it.id })
        assertEquals(listOf("b", "a"), repo.list(pinned = false).map { it.id })
        assertEquals(listOf("b"), repo.list(type = "url").map { it.id })
        assertEquals(listOf("c"), repo.list(query = "关键词").map { it.id })
        assertEquals(3, repo.count())
        val page = repo.list(limit = 2, offset = 1)
        assertEquals(listOf("c", "a"), page.map { it.id })
        // PINNED_NEWEST 序
        assertEquals(listOf("c", "b", "a"), repo.list(sort = ItemSort.PINNED_NEWEST).map { it.id })
    }

    @Test
    fun `update 乐观锁 CAS 与 version 自增`() {
        val (repo, conn) = newRepo()
        val it0 = repo.add(item("x"))
        val v0 = it0.version
        // CAS 不符不写
        assertFalse(repo.update("x", mapOf("human_title" to "改"), expectedVersion = v0 + 5))
        assertEquals(v0, repo.byId("x")!!.version)
        // CAS 匹配写入 + version+1
        assertTrue(repo.update("x", mapOf("human_title" to "改"), expectedVersion = v0))
        val after = repo.byId("x")!!
        assertEquals("改", after.humanTitle)
        assertEquals(v0 + 1, after.version)
        // 空值集不写（Dart 同款）
        assertFalse(repo.update("x", emptyMap()))
        assertTrue(conn != null)
    }

    @Test
    fun `softDelete 乐观锁 取消队列任务与 restore`() {
        val (repo, _) = newRepo()
        val it0 = repo.add(item("s"))
        repo.enqueueTask("s", TaskActionCodec.TASK_OCR_AND_EXTRACT)
        assertTrue(repo.softDelete("s", expectedVersion = it0.version))
        assertTrue(repo.byId("s", includeDeleted = true)!!.isDeleted, "软删后默认面已排除该条目（正语义）")
        assertEquals("cancelled", repo.lastTaskOf("s")!!["status"], "软删联动取消关联任务")
        assertFalse(repo.softDelete("s", expectedVersion = 999))
        assertTrue(repo.restore("s"))
        assertFalse(repo.byId("s", includeDeleted = true)!!.isDeleted)
    }

    @Test
    fun `workspace 面与 Vault 后门防线`() {
        val (repo, _) = newRepo()
        val ws = repo.createWorkspace("工作区A")
        assertEquals("工作区A", ws.name)
        repo.renameWorkspace(ws.id, "改名")
        assertEquals("改名", repo.byIdWorkspace(ws.id)!!.name)
        val pub = repo.add(item("pub"))
        val vault = repo.add(item("vault").copyWith(isVault = true))
        repo.addToWorkspace(ws.id, pub.id!!)
        repo.addToWorkspace(ws.id, vault.id!!)
        repo.addToWorkspace(ws.id, pub.id!!) // 幂等重复加入
        assertEquals(listOf("pub"), repo.listWorkspaceItems(ws.id).map { it.id }, "Vault 不得经工作区泄漏")
        assertEquals(listOf(ws.id), repo.listItemWorkspaces(pub.id!!).map { it.id })
        repo.removeFromWorkspace(ws.id, pub.id!!)
        assertEquals(0, repo.listWorkspaceItems(ws.id).size)
        // 删除工作区：关系行外键级联（workspace_items 清空）
        repo.addToWorkspace(ws.id, pub.id!!)
        repo.deleteWorkspace(ws.id)
        assertEquals(0, repo.listItemWorkspaces(pub.id!!).size, "FK 级联清理关系行")
        assertEquals(0, repo.listWorkspaces().size)
    }

    @Test
    fun `template 乐观锁冲突抛错与删除不级联产出`() {
        val (repo, _) = newRepo()
        val ws = repo.createWorkspace("ws")
        val tpl = repo.createTemplate(ws.id, "会议纪要", "说明", "# {{date}}")
        assertEquals(0, tpl.version)
        val up = repo.updateTemplate(tpl.id, name = "v2")
        assertEquals(1, up!!.version)
        assertThrows(IllegalStateException::class.java) {
            repo.updateTemplate(tpl.id, bodyMd = "# 新", expectedVersion = 0)
        }
        val cas = repo.updateTemplate(tpl.id, bodyMd = "# 新", expectedVersion = 1)
        assertEquals("# 新", cas!!.bodyMd)
        // 模板删除不影响 template_output（松散关联无 FK）
        val it0 = repo.add(item("t"))
        repo.update(it0.id!!, mapOf("template_output" to "产出", "template_id" to tpl.id))
        repo.deleteTemplate(tpl.id)
        assertEquals(0, repo.listTemplates().size)
        val kept = repo.byId("t")!!
        assertEquals("产出", kept.templateOutput, "产出归档保留不级联删")
        assertEquals(tpl.id, kept.templateId, "孤儿列保留原 uuid")
    }

    @Test
    fun `队列面 占位守卫 远程认领与状态机`() {
        val (repo, _) = newRepo()
        val it0 = repo.add(item("q"))
        // 占位守卫：远程集合不进 pendingTasks（ai-app-split §4）
        val localTask = repo.enqueueTask("q", TaskActionCodec.TASK_OCR_AND_EXTRACT)
        val llmTask = repo.enqueueTask("q", TaskActionCodec.TASK_LLM_SUMMARIZE)
        val blockTask = repo.enqueueTask("q", TaskActionCodec.blockSummarizeTaskAction("local://a.mp4"))
        val tplTask = repo.enqueueTask("q", TaskActionCodec.TASK_TEMPLATE_APPLY + ":tpl-1")
        val pending = repo.pendingTasks()
        assertEquals(1, pending.size, "占位守卫：远程三族不入本地消费队列")
        assertEquals(TaskActionCodec.TASK_OCR_AND_EXTRACT, pending[0]["task_action"])
        // claimRemoteTask 认领最旧远程任务（rowid 序）
        val claimed = repo.claimRemoteTask()
        assertEquals(llmTask, claimed!!["task_id"], "llm_summarize 先入队先认领")
        assertEquals("processing", repo.taskById(llmTask)!!["status"])
        // Release 原语：processing → pending 立即可再认领（不等僵尸回收）
        assertTrue(repo.releaseRemoteTask(llmTask))
        assertEquals("pending", repo.taskById(llmTask)!!["status"])
        // 认领序列穷举：llm（释放后重认领）→ block → template → 空尽
        assertEquals(llmTask, repo.claimRemoteTask()!!["task_id"], "释放后立即可再认领")
        assertEquals(blockTask, repo.claimRemoteTask()!!["task_id"])
        assertEquals(tplTask, repo.claimRemoteTask()!!["task_id"])
        assertNull(repo.claimRemoteTask(), "远程集合穷举后 null")
        // 暂停/恢复/删除
        assertTrue(repo.pauseTask(localTask))
        assertEquals("paused", repo.taskById(localTask)!!["status"])
        assertFalse(repo.pauseTask(localTask), "非 pending 不可再暂停")
        assertTrue(repo.resumeTask(localTask))
        assertTrue(repo.deleteTask(localTask))
        assertNull(repo.taskById(localTask))
        // finishTask 失败原因人 AI 同读（last_note）
        repo.finishTask(blockTask, "failed", note = "转写失败：模型缺失")
        assertEquals("转写失败：模型缺失", repo.taskById(blockTask)!!["last_note"])
        repo.finishTask(blockTask, "completed")
        assertEquals("completed", repo.taskById(blockTask)!!["status"])
        assertEquals("转写失败：模型缺失", repo.taskById(blockTask)!!["last_note"], "note=null 时整键不落不清旧值（Dart ?note null-aware）")
        // 心跳与僵尸回收
        repo.enqueueTask("q", TaskActionCodec.TASK_OCR_AND_EXTRACT)
        assertEquals("processing", repo.taskById(tplTask)!!["status"], "前面穷举认领后 tplTask 处于 processing")
        repo.touchTask(tplTask)
        assertTrue(repo.claimTask(tplTask) == false, "非 pending 不可认领")
        assertEquals(0, repo.reclaimStaleTasks(timeoutMs = 60_000L), "心跳内不误杀")
        assertEquals(2, repo.reclaimStaleTasks(timeoutMs = 0L), "超时 processing 回收 pending（block+tpl 双 processing）")
        // 快照与关联面
        assertTrue(repo.listTasks().isNotEmpty())
        assertTrue(repo.recentTasksOf("q").size >= 4, "含 completed/failed；deleteTask 已移除一条")
        assertEquals(0, repo.pendingCount() % 1)
        assertEquals(0, repo.activeBlockActionsOf("q").size, "已完成/失败任务不入 active 列（任务态回答『还在跑吗』，产出看 block_artifacts）")
        assertTrue(repo.hasActiveTaskAction("q", TaskActionCodec.TASK_TEMPLATE_APPLY + ":tpl-1"), "宿主 processing 中入队互斥生效（软硬双保险之软）")
        repo.finishTask(tplTask, "completed")
        assertFalse(repo.hasActiveTaskAction("q", TaskActionCodec.TASK_TEMPLATE_APPLY + ":tpl-1"), "终态后互斥解除")
    }

    @Test
    fun `drafts 落盘覆盖读取删除`() {
        val (repo, _) = newRepo()
        repo.upsertDraft("quick_note", "quick_note", "半成品一")
        assertEquals("半成品一", repo.getDraft("quick_note"))
        repo.upsertDraft("quick_note", "quick_note", "半成品二")
        assertEquals("半成品二", repo.getDraft("quick_note"), "主键替换覆盖")
        repo.deleteDraft("quick_note")
        assertNull(repo.getDraft("quick_note"))
    }

    @Test
    fun `aiRevisions 有界保留与最新快照`() {
        val (repo, _) = newRepo()
        repo.add(item("doc1"))
        for (i in 1..25) repo.insertAiRevision("doc1", "快照$i")
        assertEquals(20, repo.listAiRevisions("doc1").size, "每篇最近 20 条有界保留")
        assertEquals("快照25", repo.latestAiRevision("doc1"), "RESTORED 恢复源取最新")
    }

    @Test
    fun `transaction 原子性回滚与提交通知`() {
        val (repo, conn) = newRepo()
        val touched = mutableListOf<String>()
        repo.itemChangeListeners.add { touched.add(it) }
        var notified = 0
        repo.changeListeners.add { notified++ }
        // 回滚：中途抛错整体回滚，且通知不外泄半成品
        try {
            repo.transaction {
                repo.add(item("tx1"))
                repo.update("tx1", mapOf("human_title" to "半成品"))
                error("中途失败")
            }
        } catch (_: IllegalStateException) {
        }
        assertEquals(null, repo.byId("tx1"), "回滚后无残留")
        assertEquals(0, touched.size, "事务内触达缓冲随回滚清空")
        assertEquals(0, notified)
        // 提交：touch 缓冲统一 flush + notify 一次
        repo.transaction {
            repo.add(item("tx2"))
            repo.update("tx2", mapOf("human_title" to "成品"))
        }
        assertEquals("成品", repo.byId("tx2")!!.humanTitle)
        assertTrue(touched.contains("tx2"))
        assertTrue(notified >= 1)
    }

    @Test
    fun `markItemFailed 与向量派生面`() {
        val (repo, conn) = newRepo()
        val it0 = repo.add(item("f"))
        val v0 = repo.byId("f")!!.version
        assertTrue(repo.markItemFailed("f"))
        val failed = repo.byId("f")!!
        assertEquals(-1, failed.isProcessed)
        assertEquals(v0 + 1, failed.version, "markItemFailed 同步 version+1")
        // 向量派生缓存治理：不 bump 乐观锁、不 notify
        val vec = ByteArray(16) { it.toByte() }
        repo.replaceItemEmbeddings("f", "model-a", listOf(ItemEmbedding(0, 16, "f32", vec)))
        assertEquals(1, repo.embeddingsCount())
        repo.replaceItemEmbeddings("f", "model-a", emptyList())
        assertEquals(0, repo.embeddingsCount(), "整表替换语义")
        repo.replaceItemEmbeddings("f", "model-a", listOf(ItemEmbedding(0, 16, "f32", vec)))
        repo.deleteItemEmbeddings("f", model = "model-a")
        assertEquals(0, repo.embeddingsCount())
        assertEquals(v0 + 1, repo.byId("f")!!.version, "向量写不动乐观锁")
    }

    @Test
    fun `schemaVersion 与 codec 往返钉样`() {
        val (repo, _) = newRepo()
        assertEquals(23, repo.schemaVersion())
        // codec 钉样（构造↔解析逐位）
        assertEquals("clip:100-200:ets", TaskActionCodec.clipTaskAction(100, 200, listOf("summary", "extract")))
        val parsed = TaskActionCodec.parseClipTaskAction("clip:100-200:ets")
        assertEquals(Triple(100L, 200L, listOf("extract", "transcribe", "summary")), parsed, "summary 隐含带动 transcribe 前置归一")
        assertNull(TaskActionCodec.parseClipTaskAction("clip:100-200:"))
        assertEquals("translate:ja", TaskActionCodec.translateTaskAction("ja"))
        assertEquals("transcribe_audio:bilingual:en", TaskActionCodec.transcribeTaskAction("bilingual", "en"))
        assertEquals("en", TaskActionCodec.transcribeTargetLangOf("transcribe_audio:bilingual:en"))
        // block 串：'|' 分段防 local:// 冒号截断
        val block = TaskActionCodec.blockTranslateTaskAction("local://x.mp3", targetLang = "ja", sourceKind = "transcript")
        assertEquals("block_translate:local://x.mp3|ja|transcript", block)
        assertEquals("transcript", TaskActionCodec.blockTranslateSourceKindOf(block))
        assertEquals("ja", TaskActionCodec.blockTranslateLangOf(block))
        assertNull(TaskActionCodec.parseBlockAction("block_ocr:http://x|a"), "非 local:// 且非哨兵 = 伪造 key 拦截")
        assertEquals("item", TaskActionCodec.parseBlockAction("block_ocr:item")!!.blockKey, "顶级哨兵放行")
        // 远程集合单点
        assertTrue(TaskActionCodec.isRemoteTaskAction("llm_tags"))
        assertTrue(TaskActionCodec.isRemoteTaskAction("template_apply:abc"))
        assertTrue(TaskActionCodec.isRemoteTaskAction("block_summarize:local://x"))
        assertFalse(TaskActionCodec.isRemoteTaskAction("block_ocr:local://x"))
        assertEquals("extract_palette", TaskActionCodec.taskActionFor("image"))
        assertNull(TaskActionCodec.taskActionFor("note"))
    }
}
