package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ActionErrorCode
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.ApplyAiResultCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.action.invalidAiTags
import com.zzh.goodshare.core.action.K_MAX_AI_TAG_LENGTH
import com.zzh.goodshare.core.action.K_MAX_AI_TAGS_PER_RESULT
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** AI 回写标签领域护栏对拍（test/ai_tags_guard_test.dart 8 例镜像，T2.10；MCP 通道 2 例归 E3——
 *  jsonrpc 传输面未建，标签护栏语义经 handler 用例钉住）。 */
class AiTagsGuardTest {

    companion object {
        /** 真机复现的坏样本：整段 markdown 被通用分隔符切碎后的「标签」。 */
        val BAD_TAGS = listOf(
            "人工标签",
            "**核心架构与能力**",
            "*   **来源渠道**：微信（朋友圈",
            "拾贝 Android 应用处理结果摘要：",
            "推理结果通过 MCP (Model Context Protocol) 标准接口回写至条目",
            "智能标签化与字幕化内容。其 AI 推理引擎由宿主应用内置插件管理",
            "聊天）",
            "浏览器（网页链接）。",
            "生成摘要",
            "图片内容",
            "链接",
            "**当前处理周期**：自动化任务启动",
            "人脑与 AI 共同处理同一状态内容。",
            "MCP",
        )
    }

    // ── invalidAiTags（纯函数）──

    @Test
    fun `合规短关键词加原有标签不受约束 无问题`() {
        val problems = invalidAiTags(
            listOf("人工标签", "用户自己写的长标题也不该被 AI 校验拦下"),
            listOf("人工标签", "分享收集器", "MCP", "本地 AI"),
        )
        assertTrue(problems.isEmpty())
    }

    @Test
    fun `整段 markdown 碎片 数量超长结构标记同时被抓`() {
        val problems = invalidAiTags(listOf("人工标签"), BAD_TAGS)
        assertTrue(problems.size >= 3)
        val joined = problems.joinToString("；")
        assertTrue(joined.contains("疑似整段文本被切碎"))
        assertTrue(joined.contains("markdown/句子标记"))
        assertTrue(joined.contains("超过 $K_MAX_AI_TAG_LENGTH 字"))
    }

    @Test
    fun `单个超长空空白碎片各自被抓`() {
        assertTrue(invalidAiTags(emptyList(), listOf("这是一段远远超过二十四字符上限的长句子当作标签使用")).joinToString().contains("超过"))
        assertTrue(invalidAiTags(emptyList(), listOf("   ")).joinToString().contains("空标签"))
        assertTrue(invalidAiTags(emptyList(), listOf("微信  朋友圈  浏览器  剪藏")).joinToString().contains("句子碎片"))
    }

    @Test
    fun `数量恰好到上限不报数量问题`() {
        val tags = (0 until K_MAX_AI_TAGS_PER_RESULT).map { "标签$it" }
        assertTrue(invalidAiTags(emptyList(), tags).isEmpty())
    }

    // ── 动作层 ──

    private fun newPair(): Pair<Repository, Connection> {
        val path = Files.createTempFile("tags_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    private fun aiItem(repo: Repository, raw: String, tags: List<String> = emptyList()) = repo.add(
        InboxItem(
            itemType = InboxItem.TYPE_NOTE, rawContent = raw, tags = tags,
            aiVisible = true, aiEditable = true, createdAt = System.currentTimeMillis(),
        ),
    )

    @Test
    fun `动作层 不合规标签整批拒绝 条目零变更`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = aiItem(repo, "正文", tags = listOf("人工标签"))
        val before = repo.byId(it.id!!)!!

        val e = org.junit.jupiter.api.Assertions.assertThrows(ActionException::class.java) {
            handler.execute(
                ApplyAiResultCommand(it.id!!, ReconstructResult(humanMd = "正文", tags = BAD_TAGS)),
                actor = CommandActor.pipeline,
            )
        }
        assertEquals(ActionErrorCode.SCHEMA_INVALID, e.code)
        assertTrue(e.message.contains("标签形态不合规"))
        assertTrue(e.hint!!.contains("重跑"))

        val after = repo.byId(it.id)!!
        assertEquals(before.tags, after.tags, "碎片标签不得落库")
        assertEquals(before.version, after.version)
        assertEquals(before.humanMd, after.humanMd)
        assertEquals(before.isProcessed, after.isProcessed)
    }

    @Test
    fun `动作层 合规标签并集落库 D2 只增不删`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = aiItem(repo, "正文", tags = listOf("人工标签"))
        val before = repo.byId(it.id!!)!!

        val r = handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = "AI 整理后的正文", tags = listOf("人工标签", "分享收集器", "MCP")),
            ),
            actor = CommandActor.pipeline,
        )
        assertEquals("apply_ai_result", r.op)

        val after = repo.byId(it.id)!!
        assertTrue(after.tags.containsAll(listOf("人工标签", "分享收集器", "MCP")))
        assertTrue(after.version > before.version)
        assertEquals(1L, after.isProcessed.toLong())
    }
}
