package com.zzh.goodshare.core.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 模型往返对拍（T1.3）：toMap↔fromMap 全字段 + Dart jsonEncode 字节级对齐钉样 + 派生 getter 语义。 */
class ModelsRoundtripTest {

    private fun fullItem() = InboxItem(
        id = "it-1",
        itemType = InboxItem.TYPE_URL,
        sourceType = "clipboard",
        sourceApp = "wechat",
        rawContent = "标题\nhttps://example.com/a?x=1&y=<b>",
        rawFilePath = "/tmp/a.jpg",
        humanTitle = "示例**标题**",
        humanTldr = "三句摘要",
        humanMd = "# 示例\n正文 [ ] 待办",
        humanMdBaseline = "动笔前",
        machineJson = "{\"k\":\"v\",\"n\":3}",
        translatedMd = "译文",
        translateLang = "en",
        summaryMd = "摘要",
        summaryAnchor = InboxItem.bodyMd5("# 示例\n正文 [ ] 待办"),
        templateOutput = "产出",
        templateId = "tpl-1",
        templateOutputAnchor = InboxItem.bodyMd5("# 示例\n正文 [ ] 待办"),
        clipsJson = "[{\"start_ms\":0}]",
        inspirationMd = "灵感",
        docMetaJson = "{\"ai_session_state\":\"pending\",\"chars\":12}",
        attachState = InboxItem.ATTACH_REF,
        aspectRatio = 1.5,
        mediaDurationMs = 65_000L,
        pinnedAt = 1_760_000_000_000L,
        tags = listOf("前端", "团建"),
        facets = linkedMapOf("视角A" to listOf("标签1"), "视角B" to listOf("x", "y")),
        author = InboxItem.AUTHOR_AI,
        aiVisible = true,
        aiEditable = true,
        aiProcess = false,
        isVault = true,
        isProcessed = -1,
        collectMode = InboxItem.MODE_MERGE,
        appendix = listOf(
            AppendixEntry(ts = 1L, text = "段一", source = "wechat"),
            AppendixEntry(ts = 2L, text = "语音段", source = K_SEGMENT_VOICE, path = "/tmp/v.m4a"),
        ),
        editLocked = true,
        isDeleted = false,
        deletedAt = null,
        todoState = listOf(TodoMark(hash = "abc12345", done = true, ts = 3L)),
        createdAt = 1_760_000_000_000L,
        version = 7,
    )

    private fun minimal(vararg over: Pair<String, Any?>): InboxItem = InboxItem(
        itemType = InboxItem.TYPE_NOTE,
        aspectRatio = null,
        mediaDurationMs = null,
        pinnedAt = null,
        deletedAt = null,
        createdAt = 1L,
    )

    @Test
    fun `全字段 toMap fromMap 往返保真`() {
        val item = fullItem()
        val round = InboxItem.fromMap(item.toMap())
        assertEquals(item.id, round.id)
        assertEquals(item.itemType, round.itemType)
        assertEquals(item.sourceType, round.sourceType)
        assertEquals(item.sourceApp, round.sourceApp)
        assertEquals(item.rawContent, round.rawContent)
        assertEquals(item.rawFilePath, round.rawFilePath)
        assertEquals(item.humanTitle, round.humanTitle)
        assertEquals(item.humanMd, round.humanMd)
        assertEquals(item.humanMdBaseline, round.humanMdBaseline)
        assertEquals(item.machineJson, round.machineJson)
        assertEquals(item.translatedMd, round.translatedMd)
        assertEquals(item.summaryMd, round.summaryMd)
        assertEquals(item.summaryAnchor, round.summaryAnchor)
        assertEquals(item.templateOutput, round.templateOutput)
        assertEquals(item.templateId, round.templateId)
        assertEquals(item.clipsJson, round.clipsJson)
        assertEquals(item.inspirationMd, round.inspirationMd)
        assertEquals(item.docMetaJson, round.docMetaJson)
        assertEquals(item.attachState, round.attachState)
        assertEquals(item.aspectRatio, round.aspectRatio)
        assertEquals(item.mediaDurationMs, round.mediaDurationMs)
        assertEquals(item.pinnedAt, round.pinnedAt)
        assertEquals(item.tags, round.tags)
        assertEquals(item.facets, round.facets)
        assertEquals(item.author, round.author)
        assertEquals(item.aiVisible, round.aiVisible)
        assertEquals(item.aiEditable, round.aiEditable)
        assertEquals(item.isVault, round.isVault)
        assertEquals(item.isProcessed, round.isProcessed)
        assertEquals(item.collectMode, round.collectMode)
        assertEquals(item.appendix, round.appendix)
        assertEquals(item.editLocked, round.editLocked)
        assertEquals(item.todoState, round.todoState)
        assertEquals(item.createdAt, round.createdAt)
        assertEquals(item.version, round.version)
        // 布尔位 JSON true/false ↔ DB 行 1/0 混形禁直传的落库口径（toMap 出 1/0）
        assertEquals(1, item.toMap()["ai_visible"])
        assertEquals(0, item.toMap()["ai_process"])
    }

    @Test
    fun `toMap 条件键与空集合 null 口径`() {
        val m = minimal().toMap()
        assertFalse(m.containsKey("id"), "id 空时键不落（Dart 条件键逐字）")
        assertFalse(m.containsKey("doc_meta_json"))
        assertFalse(m.containsKey("deleted_at"))
        assertNull(m["appendix_json"])
        assertNull(m["todo_state_json"])
        assertNull(m["facets_json"])
        assertEquals("owned", m["attach_state"])
        assertEquals("note", m["item_type"])
    }

    @Test
    fun `jsonEncode 字节级对齐 中文与HTML不转义 键序保持`() {
        val item = fullItem()
        assertEquals("[\"前端\",\"团建\"]", item.toMap()["tags"])
        val html = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            aspectRatio = null,
            mediaDurationMs = null,
            pinnedAt = null,
            deletedAt = null,
            createdAt = 1L,
            tags = listOf("<b>", "a&b=c>d"),
        )
        assertEquals("[\"<b>\",\"a&b=c>d\"]", html.toMap()["tags"], "gson 默认 HTML 转义须关闭（Dart 不转义）")
        val facetsJson = fullItem().toMap()["facets_json"] as String
        assertEquals("{\"视角A\":[\"标签1\"],\"视角B\":[\"x\",\"y\"]}", facetsJson)
    }

    @Test
    fun `fromMap 缺省与坏 JSON 兜底逐字`() {
        val m = InboxItem.fromMap(mapOf("tags" to "{bad json", "todo_state_json" to "[]"))
        assertTrue(m.tags.isEmpty())
        assertTrue(m.todoState.isEmpty())
        assertEquals(InboxItem.ATTACH_OWNED, m.attachState)
        assertEquals(InboxItem.TYPE_NOTE, m.itemType)
        assertEquals(InboxItem.MODE_SCATTER, m.collectMode)
        assertFalse(m.isVault)
        assertEquals(InboxItem.AUTHOR_HUMAN, m.author)
        // 非字符串元素剔除（Dart whereType<String> 口径）
        val mixed = InboxItem.fromMap(mapOf("tags" to "[\"a\",3,\"b\"]"))
        assertEquals(listOf("a", "b"), mixed.tags)
    }

    @Test
    fun `docMeta 坏JSON null 会话态读取`() {
        val ok = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            aspectRatio = null,
            mediaDurationMs = null,
            pinnedAt = null,
            deletedAt = null,
            createdAt = 1L,
            docMetaJson = "{\"ai_session_state\":\"pending\"}",
        )
        assertEquals("pending", ok.aiSessionState)
        val bad = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            aspectRatio = null,
            mediaDurationMs = null,
            pinnedAt = null,
            deletedAt = null,
            createdAt = 1L,
            docMetaJson = "{bad",
        )
        assertNull(bad.docMeta)
        assertNull(bad.aiSessionState)
    }

    @Test
    fun `版本锚判定与正文指纹 跨语言钉样`() {
        // md5("abc") 公知值 = Dart crypto 包同算法对拍钉
        assertEquals("900150983cd24fb0d6963f7d28e17f72", InboxItem.bodyMd5("abc"))
        assertEquals(InboxItem.bodyMd5(null), InboxItem.bodyMd5(""))
        val md = "# 示例\n正文 [ ] 待办"
        val anchor = InboxItem.bodyMd5(md)
        // 四态：无摘要 false / 有摘要无锚 true / 锚失配 true / 锚一致 false
        assertFalse(minimal().isSummaryStale)
        assertTrue(minimal().copyWith(summaryMd = " s ").isSummaryStale)
        assertTrue(
            minimal()
                .copyWith(summaryMd = " s ", summaryAnchor = "deadbeef", humanMd = md)
                .isSummaryStale
        )
        assertFalse(
            minimal()
                .copyWith(summaryMd = " s ", summaryAnchor = anchor, humanMd = md)
                .isSummaryStale
        )
        // 模板产出同口径镜像
        assertFalse(
            minimal()
                .copyWith(templateOutput = " o ", templateOutputAnchor = anchor, humanMd = md)
                .isTemplateOutputStale
        )
    }

    @Test
    fun `FNV1a 待办关联键 跨语言钉样`() {
        assertEquals("4f9f2cab", TodoMark.hashOf("hello"))
        assertEquals(TodoMark.hashOf(" x "), TodoMark.hashOf("x"), "trim 归一")
    }

    @Test
    fun `newId RFC4122v4 形状钉`() {
        val id = InboxItem.newId()
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(id))
    }

    @Test
    fun `workspace 与 template 往返保真`() {
        val ws = Workspace("ws-1", "工作区", 123L)
        assertEquals(ws, Workspace.fromMap(ws.toMap()))
        val tpl = Template("t1", "ws-1", "会议纪要", "说明", "# {{date}}", "official", 2, 1, 2)
        assertEquals(tpl, Template.fromMap(tpl.toMap()))
    }

    @Test
    fun `machineJsonPretty 合法美化 坏JSON透出`() {
        assertTrue(minimal().copyWith(machineJson = "{\"k\":\"v\"}").machineJsonPretty!!.contains("\n"))
        assertEquals("{oops", minimal().copyWith(machineJson = "{oops").machineJsonPretty)
        assertNull(minimal().machineJsonPretty)
    }
}
