package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ApplyAiResultCommand
import com.zzh.goodshare.core.action.CollectCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.action.ReprocessCommand
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** 队列消费者契约单测（test/queue_consumer_test.dart 12 例镜像，T2.5）：
 *  占位管线端到端、Registry 路由、失败路径、删除竞态兜底。 */
class QueueConsumerTest {

    private fun newPair(): Pair<Repository, Connection> {
        val path = Files.createTempFile("queue_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    /** 测试用假实现：可控可用性 / 固定产出 / 可抛错。 */
    private class FakeReconstructor(
        val available: Boolean = true,
        val result: ReconstructResult? = null,
        val throwError: Boolean = false,
        val handlesItemTypes: Set<String>? = null,
    ) : AiReconstructor {
        override val isAvailable: Boolean get() = available
        override fun handles(input: ReconstructInput): Boolean =
            handlesItemTypes == null || input.itemType in handlesItemTypes

        override fun reconstruct(input: ReconstructInput): ReconstructResult {
            if (throwError) throw IllegalStateException("模拟推理失败")
            return result!!
        }
    }

    private fun fake(
        available: Boolean = true,
        result: ReconstructResult? = null,
        throwError: Boolean = false,
    ) = FakeReconstructor(
        available = available,
        result = result ?: ReconstructResult(humanMd = "占位产出", tags = listOf("测试")),
        throwError = throwError,
    )

    @Test
    fun `占位端到端 入队 消费 human_md 等于 raw is_processed 1 任务完成`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "原始脏数据", createdAt = 1),
        )
        repo.enqueueTask(it.id!!, null)
        val consumer = QueueConsumer(repo, ReconstructorRegistry.defaultRegistry(), handler)

        val n = consumer.pollOnce()
        assertEquals(1, n)
        val after = repo.byId(it.id)!!
        assertEquals("原始脏数据", after.humanMd, "占位管线原样复制 raw→human_md")
        assertEquals(1L, after.isProcessed.toLong())
        assertNull(after.machineJson, "占位实现 machine_json 留空")
        assertTrue(repo.pendingTasks().isEmpty())
    }

    @Test
    fun `Registry 路由 首个可用实现优先 产出全字段落库`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_IMAGE, sourceType = InboxItem.TYPE_IMAGE,
                rawContent = null, rawFilePath = "/tmp/a.jpg", createdAt = 1,
            ),
        )
        repo.enqueueTask(it.id!!, TaskActionCodec.TASK_OCR_AND_EXTRACT)
        val registry = ReconstructorRegistry(
            listOf(
                fake(available = false),
                fake(
                    result = ReconstructResult(
                        humanMd = "重分类产出",
                        machineJson = mapOf("schema" to "invoice.v1", "amount" to 1L, "date" to "d", "merchant" to "m"),
                        tags = listOf("发票"),
                        itemType = InboxItem.TYPE_DOCUMENT,
                        facets = mapOf("主题" to listOf("报销")),
                    ),
                ),
                com.zzh.goodshare.core.ai.PlaceholderReconstructor(),
            ),
        )
        QueueConsumer(repo, registry, handler).pollOnce()

        val after = repo.byId(it.id)!!
        assertEquals("重分类产出", after.humanMd)
        assertNotNull(after.machineJson)
        assertEquals(listOf("发票"), after.tags)
        assertEquals(InboxItem.TYPE_DOCUMENT, after.itemType, "AI 重分类走管线特权路径")
        assertEquals(listOf("报销"), after.facets!!["主题"])
    }

    @Test
    fun `失败路径 实现抛错 任务 failed is_processed -1`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 1),
        )
        repo.enqueueTask(it.id!!, null)
        QueueConsumer(repo, ReconstructorRegistry(listOf(fake(throwError = true))), handler).pollOnce()

        assertEquals(-1L, repo.byId(it.id)!!.isProcessed.toLong())
        assertTrue(repo.pendingTasks().isEmpty())
        // 错误原因必须落库（2026-09-28 决策：错误要被用户/AI 感知，不能只剩日志）
        val task = repo.lastTaskOf(it.id)
        assertEquals("failed", task!!["status"])
        assertTrue((task["last_note"] as String).isNotEmpty())
    }

    @Test
    fun `完成但无产出 result note 落库 状态仍 completed 非静默成功`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 1),
        )
        repo.enqueueTask(it.id!!, null)
        // 模拟转写重构器：返回空产出但带原因说明（而非静默成功）
        QueueConsumer(
            repo,
            ReconstructorRegistry(listOf(fake(result = ReconstructResult(humanMd = "", note = "未识别出语音内容")))),
            handler,
        ).pollOnce()
        val task = repo.lastTaskOf(it.id)
        assertEquals("completed", task!!["status"])
        assertTrue((task["last_note"] as String).contains("未识别出"))
    }

    @Test
    fun `reprocess 链路 Handler 重置处理态并入队 消费者再处理`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "再处理一次", createdAt = 1),
        )
        repo.update(it.id!!, mapOf("is_processed" to 1L, "human_md" to "旧产出"))
        handler.execute(ReprocessCommand(it.id!!))
        QueueConsumer(repo, ReconstructorRegistry.defaultRegistry(), handler).pollOnce()

        val after = repo.byId(it.id)!!
        assertEquals("再处理一次", after.humanMd, "占位重跑覆盖旧产出")
        assertEquals(1L, after.isProcessed.toLong())
    }

    @Test
    fun `OcrReconstructor 非图片走占位复制 图片 OCR 不可用时优雅降级不置死信`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        // 非图片：占位复制
        val note = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "普通文本", createdAt = 1),
        )
        repo.enqueueTask(note.id!!, null)
        QueueConsumer(
            repo,
            ReconstructorRegistry(listOf(OcrReconstructor(), PlaceholderReconstructor())),
            handler,
        ).pollOnce()
        assertEquals("普通文本", repo.byId(note.id)!!.humanMd)

        // 图片：VM 测试无 ML Kit 平台通道 → 实现内捕获并降级为占位行为（is_processed=1，非死信）
        val img = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_IMAGE, sourceType = InboxItem.TYPE_IMAGE,
                rawFilePath = "/tmp/nonexistent.jpg", createdAt = 2,
            ),
        )
        repo.enqueueTask(img.id!!, TaskActionCodec.TASK_OCR_AND_EXTRACT)
        QueueConsumer(
            repo,
            ReconstructorRegistry(listOf(OcrReconstructor(), PlaceholderReconstructor())),
            handler,
        ).pollOnce()
        val after = repo.byId(img.id)!!
        assertEquals(1L, after.isProcessed.toLong(), "OCR 失败降级不置 -1")
        assertTrue(repo.pendingTasks().isEmpty())
    }

    @Test
    fun `OCR 开关门控 关闭后图片走占位复制 2026-09-27 决策`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val img = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_IMAGE, sourceType = InboxItem.TYPE_IMAGE,
                rawContent = "图片附带的文字", rawFilePath = "/tmp/whatever.jpg", createdAt = 3,
            ),
        )
        repo.enqueueTask(img.id!!, TaskActionCodec.TASK_OCR_AND_EXTRACT)
        QueueConsumer(
            repo,
            ReconstructorRegistry(
                listOf(
                    OcrReconstructor(isOcrEnabled = { false }),
                    PlaceholderReconstructor(),
                ),
            ),
            handler,
        ).pollOnce()
        val after = repo.byId(img.id)!!
        assertEquals("图片附带的文字", after.humanMd, "开关关闭 → 占位行为，不触发 OCR")
        assertEquals(1L, after.isProcessed.toLong())
    }

    @Test
    fun `已删条目竞态兜底 任务置 cancelled 条目不被写入`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "待删", createdAt = 1),
        )
        repo.enqueueTask(it.id!!, null)
        repo.softDelete(it.id!!)
        QueueConsumer(repo, ReconstructorRegistry.defaultRegistry(), handler).pollOnce()

        assertTrue(repo.pendingTasks().isEmpty())
        val deleted = repo.byId(it.id!!, includeDeleted = true)
        assertNull(deleted!!.humanMd, "已删条目不被管线写入")
    }

    @Test
    fun `管线 machine_json 校验 非法 Schema 任务 failed is_processed -1 堵脏数据`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_IMAGE, sourceType = InboxItem.TYPE_IMAGE,
                rawFilePath = "/tmp/a.jpg", createdAt = 1,
            ),
        )
        repo.enqueueTask(it.id!!, TaskActionCodec.TASK_OCR_AND_EXTRACT)
        val registry = ReconstructorRegistry(
            listOf(
                fake(
                    result = ReconstructResult(
                        humanMd = "产出",
                        machineJson = mapOf("schema" to "未知", "foo" to 1L), // 非法 schema
                    ),
                ),
            ),
        )
        QueueConsumer(repo, registry, handler).pollOnce()

        assertEquals(-1L, repo.byId(it.id)!!.isProcessed.toLong(), "非法 machine_json 被拒写，任务失败")
        assertTrue(repo.pendingTasks().isEmpty())
    }

    @Test
    fun `第 3 档门控 canProcess false 时不认领任务 队列停留 pending 等待时机`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "待处理脏数据", createdAt = 1),
        )
        repo.enqueueTask(it.id!!, null)
        val consumer = QueueConsumer(repo, ReconstructorRegistry.defaultRegistry(), handler)
        consumer.canProcess = { false } // 低电量 / 内存压力：不允许推理

        val n = consumer.pollOnce()

        assertEquals(0, n)
        assertEquals(1L, repo.pendingCount(), "门控关闭：任务不被认领，仍为 pending（留待时机续跑）")
        assertNull(repo.byId(it.id)!!.humanMd, "门控关闭时管线未执行，条目保持未处理")
        assertTrue(repo.byId(it.id)!!.isProcessed != -1, "非失败：未置死信")
    }

    @Test
    fun `管线回写不再要允许 AI 处理授权 ai_process false 也直接跑`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "未授权内容", createdAt = 1),
        ) // 默认 ai_process=false
        repo.enqueueTask(it.id!!, null)
        QueueConsumer(repo, ReconstructorRegistry.defaultRegistry(), handler).pollOnce()

        val after = repo.byId(it.id)!!
        assertTrue(after.isProcessed != -1, "照常处理，不标失败")
        val task = repo.lastTaskOf(it.id)
        assertTrue(task!!["status"] != "skipped", "门禁已移除，任务不再被 skip")
    }

    @Test
    fun `R1 串联收敛 URL 摄入不再入独立摘要任务`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        // taskActionFor(url) 已回归 null（2026-10-09 二次收敛：串联式单任务）——
        // 摄入不再自动入队 summarize_url，抓取+摘要在同一任务内顺序执行。
        handler.execute(
            CollectCommand(itemType = InboxItem.TYPE_URL, rawContent = "https://example.com/a"),
        )
        assertTrue(
            repo.pendingTasks().none { it["task_action"] == TaskActionCodec.TASK_SUMMARIZE_URL },
            "串联收敛后 URL 摄入无独立摘要任务（无跨任务链）",
        )
    }
}
