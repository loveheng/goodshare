package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.byIdTemplate
import com.zzh.goodshare.core.data.createTemplate
import com.zzh.goodshare.core.data.createWorkspace
import com.zzh.goodshare.core.data.deleteTemplate
import com.zzh.goodshare.core.data.listTemplates
import com.zzh.goodshare.core.data.updateTemplate
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** 内容生产模板契约单测（test/template_test.dart 17 例镜像，T1.8；ai-template P1/P2）：
 *  Repository CRUD + 乐观锁 + 删除不级联产出 + handler 命令出口（R2）+ itemToJson 暴露 +
 *  template_apply 远程链路 + 只追加硬约束 + 打码/版本锚 + 授权与互斥。 */
class TemplateTest {

    private fun newPair(): Pair<Repository, Connection> {
        val path = Files.createTempFile("tpl_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    private fun seedWorkspace(repo: Repository): String = repo.createWorkspace("测试工作区").id

    private fun item(repo: Repository, raw: String = "正文", humanMd: String? = null, createdAt: Long = 1) =
        repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = raw, humanMd = humanMd, createdAt = createdAt))

    @Test
    fun `Repository Template CRUD create list byId update delete`() {
        val (repo, _) = newPair()
        val wsId = seedWorkspace(repo)
        val t = repo.createTemplate(workspaceId = wsId, name = "会议纪要", bodyMd = "# {{date}}\n参会：{{who}}", description = "会议模板")
        assertEquals("会议纪要", t.name)
        assertEquals(0L, t.version)
        assertEquals("ai", t.origin)

        assertEquals(1, repo.listTemplates().size)
        assertTrue(repo.byIdTemplate(t.id)!!.bodyMd.contains("{{date}}"))

        val updated = repo.updateTemplate(t.id, name = "会议纪要 v2", bodyMd = "# 新")
        assertEquals("会议纪要 v2", updated!!.name)
        assertEquals(1L, updated.version)

        repo.deleteTemplate(t.id)
        assertNull(repo.byIdTemplate(t.id))
    }

    @Test
    fun `updateTemplate 乐观锁 expectedVersion 不符抛错 符合则 version 自增`() {
        val (repo, _) = newPair()
        val wsId = seedWorkspace(repo)
        val t = repo.createTemplate(workspaceId = wsId, name = "T", description = null, bodyMd = "x")
        assertThrows(IllegalStateException::class.java) {
            repo.updateTemplate(t.id, name = "X", expectedVersion = 5L)
        }
        val ok = repo.updateTemplate(t.id, name = "X", expectedVersion = 0L)
        assertEquals(1L, ok!!.version)
    }

    @Test
    fun `deleteTemplate 不级联 template_output 松散关联产出归档保留`() {
        val (repo, _) = newPair()
        val wsId = seedWorkspace(repo)
        val t = repo.createTemplate(workspaceId = wsId, name = "T", description = null, bodyMd = "x")
        val it = item(repo, raw = "正文")
        // 直接写库造 template_output（P2 才经 apply_ 落库；此处验证数据层契约）
        repo.update(it.id!!, linkedMapOf("template_output" to "结构化产出", "template_id" to t.id))
        repo.deleteTemplate(t.id)
        assertNull(repo.byIdTemplate(t.id))
        val after = repo.byId(it.id)!!
        assertEquals("结构化产出", after.templateOutput)
        assertEquals(t.id, after.templateId)
    }

    @Test
    fun `handler execute 模板命令 create update CAS delete 走 R2 出口`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val wsId = seedWorkspace(repo)
        val r1 = handler.execute(CreateTemplateCommand(wsId, "纪要", bodyMd = "# x"), actor = CommandActor.ai)
        assertEquals("create_template", r1.op)
        val tid = r1.targetId!!

        handler.execute(UpdateTemplateCommand(tid, name = "纪要2", expectedVersion = 0L), actor = CommandActor.ai)
        assertEquals(1L, repo.byIdTemplate(tid)!!.version)

        // 版本冲突 → version_conflict（ActionException），不静默覆盖
        assertThrows(ActionException::class.java) {
            handler.execute(UpdateTemplateCommand(tid, name = "X", expectedVersion = 0L), actor = CommandActor.ai)
        }

        val r3 = handler.execute(DeleteTemplateCommand(tid), actor = CommandActor.ai)
        assertEquals("delete_template", r3.op)
        assertNull(repo.byIdTemplate(tid))
    }

    @Test
    fun `itemToJson 暴露 template_output 与 summary 对称语义分离`() {
        val (repo, _) = newPair()
        val wsId = seedWorkspace(repo)
        val t = repo.createTemplate(workspaceId = wsId, name = "T", description = null, bodyMd = "x")
        val it = item(repo, raw = "正文")
        repo.update(it.id!!, linkedMapOf("template_output" to "产出内容", "template_id" to t.id))
        val fresh = repo.byId(it.id)!!
        val json = itemToJson(fresh)
        assertEquals("产出内容", json["template_output"])
        assertEquals(t.id, json["template_id"])
        assertTrue(json["template_output_stale"] is Boolean)
        // 语义分离：无摘要时不应出现 summary 字段，template_output 独立落点
        assertFalse(json.containsKey("summary"))
    }

    @Test
    fun `template_apply 进入远程集合 isRemoteTaskAction 识别 claim 认领 pending 排除`() {
        val (repo, _) = newPair()
        assertTrue(TaskActionCodec.isRemoteTaskAction("${TaskActionCodec.TASK_TEMPLATE_APPLY}:abc"))
        assertTrue(TaskActionCodec.isRemoteTaskAction("llm_summarize"))
        assertFalse(TaskActionCodec.isRemoteTaskAction("ocr_and_extract"))

        val it = item(repo, raw = "正文")
        repo.enqueueTask(it.id!!, "${TaskActionCodec.TASK_TEMPLATE_APPLY}:tpl-9")
        // 本地消费者不吃远程任务（占位守卫排除），避免双消费
        val local = repo.pendingTasks()
        assertFalse(local.any { (it["task_action"] as? String ?: "").startsWith("${TaskActionCodec.TASK_TEMPLATE_APPLY}:") })
        // 宿主可认领远程任务
        val claimed = repo.claimRemoteTask()
        assertNotNull(claimed)
        assertTrue((claimed!!["task_action"] as String).startsWith("${TaskActionCodec.TASK_TEMPLATE_APPLY}:"))
    }

    @Test
    fun `TemplateApplyCommand 校验模板正文后入队 template_apply 远程任务`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val wsId = seedWorkspace(repo)
        val tpl = repo.createTemplate(workspaceId = wsId, name = "周报", description = null, bodyMd = "# 周报")
        val it = item(repo, raw = "本周做了X")

        val r = handler.execute(TemplateApplyCommand(it.id!!, tpl.id), actor = CommandActor.ui)
        assertEquals("apply_template", r.op)
        assertNotNull(r.jobId)
        val claimed = repo.claimRemoteTask()
        assertNotNull(claimed)
        assertEquals("${TaskActionCodec.TASK_TEMPLATE_APPLY}:${tpl.id}", claimed!!["task_action"])

        // 模板不存在 → 拒绝
        assertThrows(ActionException::class.java) {
            handler.execute(TemplateApplyCommand(it.id!!, "no-such"), actor = CommandActor.ui)
        }
        // 无正文条目 → 拒绝（与摘要同构，确保 AI 有可处理文本）
        val empty = item(repo, raw = "", createdAt = 2)
        assertThrows(ActionException::class.java) {
            handler.execute(TemplateApplyCommand(empty.id!!, tpl.id), actor = CommandActor.ui)
        }
    }

    @Test
    fun `apply_ai_result 回写 template_output 落三列加锚`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = item(repo, raw = "原始正文", humanMd = "原始正文")
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = it.humanMd ?: "", templateOutput = "结构化产出内容", templateId = "tpl-1"),
            ),
            actor = CommandActor.pipeline,
        )
        val after = repo.byId(it.id)!!
        assertEquals("结构化产出内容", after.templateOutput)
        assertEquals("tpl-1", after.templateId)
        assertTrue(after.templateOutputAnchor?.isNotEmpty() == true)
    }

    @Test
    fun `只追加钉子 模板任务回写后 human_md raw_content 逐字相等 含 AI 夹带改写`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = item(repo, raw = "原始正文", humanMd = "用户改过的正文")
        repo.update(it.id!!, mapOf("is_processed" to 0L))
        // 宿主载荷里夹带一份「AI 改写的正文」——模板分支必须忽略它（只写模板三列）
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = "AI 擅自改写的内容", templateOutput = "模板产出", templateId = "tpl-1"),
                taskAction = "${TaskActionCodec.TASK_TEMPLATE_APPLY}:tpl-1",
            ),
            actor = CommandActor.pipeline,
        )
        val after = repo.byId(it.id)!!
        assertEquals("用户改过的正文", after.humanMd, "只追加：human_md 零触碰")
        assertEquals("原始正文", after.rawContent)
        assertEquals(0L, after.isProcessed.toLong(), "模板任务不翻条目处理态")
        assertEquals("模板产出", after.templateOutput)
    }

    @Test
    fun `只追加钉子 human_md 为空的条目也不会被填入 rawContent`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = item(repo, raw = "只有原文")
        assertTrue(it.humanMd.isNullOrEmpty())
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(
                    humanMd = "", // 通用路径本会把它当 rawEcho 失配 → 填入 rawContent
                    templateOutput = "产出",
                    templateId = "tpl-1",
                ),
                taskAction = "${TaskActionCodec.TASK_TEMPLATE_APPLY}:tpl-1",
            ),
            actor = CommandActor.pipeline,
        )
        val after = repo.byId(it.id)!!
        assertTrue(after.humanMd.isNullOrEmpty(), "空 human_md 保持空——不被原文回填（=改了用户文本）")
        assertEquals("只有原文", after.rawContent)
        assertEquals("产出", after.templateOutput)
    }

    @Test
    fun `模板任务无产出 note 收尾 不写任何列旧产出保留`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = item(repo, raw = "正文", humanMd = "正文")
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = "正文", templateOutput = "上一轮产出", templateId = "tpl-1"),
                taskAction = "${TaskActionCodec.TASK_TEMPLATE_APPLY}:tpl-1",
            ),
            actor = CommandActor.pipeline,
        )
        // 第二轮宿主失败：只带 note，无 template_output
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = "正文", note = "宿主引擎不可用"),
                taskAction = "${TaskActionCodec.TASK_TEMPLATE_APPLY}:tpl-1",
            ),
            actor = CommandActor.pipeline,
        )
        val after = repo.byId(it.id)!!
        assertEquals("上一轮产出", after.templateOutput, "失败重跑不清空旧产出")
        assertEquals("正文", after.humanMd)
    }

    @Test
    fun `模板产出过打码层 身份证 GB11643 校验位样本`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val id = "11010519491231002X"
        val it = item(repo, raw = "正文", humanMd = "正文")
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = "正文", templateOutput = "参会人身份证 $id 已登记", templateId = "tpl-1"),
                taskAction = "${TaskActionCodec.TASK_TEMPLATE_APPLY}:tpl-1",
            ),
            actor = CommandActor.pipeline,
        )
        val after = repo.byId(it.id)!!
        assertFalse(after.templateOutput!!.contains(id), "明文身份证不得落库")
        assertTrue(after.templateOutput!!.contains("1101**********002X"))
        assertEquals("正文", after.rawContent, "raw_content 保留明文（打码只作用于 AI 产出）")
        assertEquals("正文", after.humanMd)
    }

    @Test
    fun `模板产出版本锚 正文修改后 isTemplateOutputStale 为真`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = item(repo, raw = "正文", humanMd = "正文")
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = "正文", templateOutput = "产出", templateId = "tpl-1"),
                taskAction = "${TaskActionCodec.TASK_TEMPLATE_APPLY}:tpl-1",
            ),
            actor = CommandActor.pipeline,
        )
        assertFalse(repo.byId(it.id)!!.isTemplateOutputStale)
        handler.execute(UpdateItemCommand(id = it.id!!, humanMd = "改过的正文"), actor = CommandActor.ui)
        assertTrue(repo.byId(it.id)!!.isTemplateOutputStale)
    }

    @Test
    fun `ai_visible 门禁 MCP 发起 LLM 模板任务对人类笔记拒写 UI 显式触发放行`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = item(repo, raw = "正文", humanMd = "正文")
        assertFalse(it.aiVisible, "人类笔记默认对 AI 不可见（v20）")

        // MCP（actor=ai）发起 → forbidden + hint
        for (cmd in listOf<ItemCommand>(SummarizeCommand(it.id!!), ExtractTagsCommand(it.id!!))) {
            val e = assertThrows(ActionException::class.java) { handler.execute(cmd, actor = CommandActor.ai) }
            assertEquals(ActionErrorCode.FORBIDDEN, e.code)
        }
        // 队列干净：被拒的任务不得入队
        assertTrue(repo.pendingTasks().isEmpty())

        // UI（人类显式触发）= 一次性授权 → 放行入队
        val r = handler.execute(SummarizeCommand(it.id!!), actor = CommandActor.ui)
        assertNotNull(r.jobId)
    }

    @Test
    fun `ai_visible1 的条目 MCP 发起也放行 门禁只挡不可见条目`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "正文", humanMd = "正文", aiVisible = true, createdAt = 1),
        )
        val r = handler.execute(ExtractTagsCommand(it.id!!), actor = CommandActor.ai)
        assertNotNull(r.jobId)
    }

    @Test
    fun `Vault 条目不可按模板处理 隐私隔离 UI 触发即被 require 拒`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val wsId = seedWorkspace(repo)
        val tpl = repo.createTemplate(workspaceId = wsId, name = "T", description = null, bodyMd = "x")
        val secret = repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "私密", isVault = true, createdAt = 1))
        assertThrows(ActionException::class.java) {
            handler.execute(TemplateApplyCommand(secret.id!!, tpl.id), actor = CommandActor.ui)
        }
    }

    @Test
    fun `入队互斥 同条目同模板 active 任务在队即拒 换模板可入`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val wsId = seedWorkspace(repo)
        val tplA = repo.createTemplate(workspaceId = wsId, name = "A", description = null, bodyMd = "x")
        val tplB = repo.createTemplate(workspaceId = wsId, name = "B", description = null, bodyMd = "x")
        val it = item(repo, raw = "正文", humanMd = "正文")
        handler.execute(TemplateApplyCommand(it.id!!, tplA.id), actor = CommandActor.ui)
        assertThrows(ActionException::class.java) {
            handler.execute(TemplateApplyCommand(it.id!!, tplA.id), actor = CommandActor.ui)
        }
        // 换模板允许（用户可能想用另一个模板处理同一条）
        handler.execute(TemplateApplyCommand(it.id!!, tplB.id), actor = CommandActor.ui)
        assertEquals(0, repo.pendingTasks().size, "远程任务不进本地 pending 视图")
    }
}
