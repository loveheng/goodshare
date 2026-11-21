package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 命令面契约对拍（T1.6）：fromJson/toJson 往返 + op 覆盖 + 拒绝码 + itemToJson 快照契约。 */
class CommandsTest {

    private fun dispatch(json: Map<String, Any?>): ItemCommand = ItemCommandJson.fromJson(json)

    @Test
    fun `supportedOps 覆盖面与未知命令拒绝`() {
        assertEquals(32, ItemCommandJson.supportedOps.size)
        assertFalse(ItemCommandJson.supportedOps.contains("set_ai_visible"), "UI 专属命令不向 AI 宣告（修谎报口径）")
        val e = assertThrows(ActionException::class.java) {
            dispatch(mapOf("op" to "不存在的命令", "id" to "x"))
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
        assertTrue(e.hint!!.contains("可选 op"))
        val noOp = assertThrows(ActionException::class.java) { dispatch(mapOf("id" to "x")) }
        assertEquals("命令缺少 op 字段", noOp.message)
    }

    @Test
    fun `update 命令往返与缺 id 拒绝`() {
        val json = linkedMapOf<String, Any?>(
            "op" to "update", "id" to "it-1", "title" to "标题", "tags" to listOf("a", "b"),
            "human_md" to "正文", "expected_version" to 5,
        )
        val cmd = dispatch(json) as UpdateItemCommand
        assertEquals("it-1", cmd.id)
        assertEquals("标题", cmd.title)
        assertEquals(listOf("a", "b"), cmd.tags)
        assertEquals(5L, cmd.expectedVersion)
        assertFalse(cmd.isEmpty)
        // toJson→fromJson 往返
        val round = dispatch(cmd.toJson()) as UpdateItemCommand
        assertEquals(cmd.id, round.id)
        assertEquals(cmd.title, round.title)
        assertEquals(cmd.expectedVersion, round.expectedVersion)
        // UI 专属字段 todoState 不经 fromJson（AI 不许翻勾选本）
        assertTrue(cmd.todoState == null)
        // 缺 id
        val e = assertThrows(ActionException::class.java) { dispatch(mapOf("op" to "update")) }
        assertEquals("命令 update 缺少 id 字段", e.message)
    }

    @Test
    fun `布尔宽容读取与 set_vault_set_pin 必填布尔`() {
        val on = dispatch(mapOf("op" to "set_vault", "id" to "x", "on" to "true")) as SetVaultCommand
        assertTrue(on.on)
        assertTrue((dispatch(mapOf("op" to "set_pin", "id" to "x", "on" to true)) as PinCommand).on)
        val off = dispatch(mapOf("op" to "set_vault", "id" to "x", "on" to false)) as SetVaultCommand
        assertFalse(off.on)
        val bad = assertThrows(ActionException::class.java) {
            dispatch(mapOf("op" to "set_vault", "id" to "x", "on" to "是"))
        }
        assertEquals("set_vault 需要布尔字段 on", bad.message)
    }

    @Test
    fun `machine_json 三形态与 schema_invalid`() {
        val obj = dispatch(mapOf("op" to "update", "id" to "x", "machine_json" to mapOf("k" to "v"))) as UpdateItemCommand
        assertEquals("{\"k\":\"v\"}", obj.machineJson, "对象→编码原文字符串（Dart jsonEncode 对齐）")
        val str = dispatch(mapOf("op" to "update", "id" to "x", "machine_json" to "{\"k\":1}")) as UpdateItemCommand
        assertEquals("{\"k\":1}", str.machineJson, "字符串原样")
        val e = assertThrows(ActionException::class.java) {
            dispatch(mapOf("op" to "update", "id" to "x", "machine_json" to 42))
        }
        assertEquals(ActionErrorCode.SCHEMA_INVALID, e.code)
    }

    @Test
    fun `collect 缺省链与作者身份`() {
        val cmd = dispatch(
            mapOf("op" to "collect", "id" to "collect-req", "content" to "正文", "file" to "/tmp/a.jpg", "author" to "ai"),
        // Dart 分派序：collect 亦过 _reqId（带 id 才入，逐字口径）
        ) as CollectCommand
        assertEquals(InboxItem.TYPE_NOTE, cmd.itemType)
        assertEquals("unknown", cmd.sourceApp)
        assertEquals("ai", cmd.author)
        assertEquals("正文", cmd.rawContent)
        assertEquals("/tmp/a.jpg", cmd.rawFilePath)
        assertEquals(InboxItem.MODE_SCATTER, cmd.collectMode)
        assertEquals(InboxItem.ATTACH_OWNED, cmd.attachState)
        // 工作区类：非条目命令先于强制 id 校验
        val ws = dispatch(mapOf("op" to "create_workspace", "name" to "工作区")) as CreateWorkspaceCommand
        assertEquals("工作区", ws.name)
        val e = assertThrows(ActionException::class.java) {
            dispatch(mapOf("op" to "rename_workspace", "name" to "x"))
        }
        assertEquals("命令 rename_workspace 缺少 workspace_id 字段", e.message)
    }

    @Test
    fun `apply_ai_result 与 clip 段非法拒绝`() {
        val cmd = dispatch(
            mapOf(
                "op" to "apply_ai_result", "id" to "it-1",
                "human_md" to "重构文", "tags" to listOf("t1"), "task_action" to "template_apply:x",
                "clip" to mapOf("start_ms" to 100, "end_ms" to 200),
            ),
        ) as ApplyAiResultCommand
        assertEquals("重构文", cmd.result.humanMd)
        assertEquals("template_apply:x", cmd.taskAction)
        assertEquals(100L, cmd.result.clip!!.startMs)
        val bad = assertThrows(ActionException::class.java) {
            dispatch(mapOf("op" to "apply_ai_result", "id" to "it", "human_md" to "x", "clip" to "not-map"))
        }
        assertEquals("clip 字段非法（需对象）", bad.message)
        val range = assertThrows(ActionException::class.java) {
            dispatch(
                mapOf(
                    "op" to "apply_ai_result", "id" to "it", "human_md" to "x",
                    "clip" to mapOf("start_ms" to 200, "end_ms" to 100),
                ),
            )
        }
        assertTrue(range.message.contains("切片区间非法"))
    }

    @Test
    fun `extract_audio 强制 blockKey 与 translate 双键回退`() {
        val e = assertThrows(ActionException::class.java) {
            dispatch(mapOf("op" to "extract_audio", "id" to "x"))
        }
        assertTrue(e.message.contains("extract_audio 需要 block_key"))
        val cmd = dispatch(mapOf("op" to "translate", "id" to "x", "lang" to "ja")) as TranslateCommand
        assertEquals("ja", cmd.targetLang, "lang 回退键对齐（target_lang 缺省时）")
    }

    @Test
    fun `itemToJson 快照契约 条件面与 version 字段`() {
        val json = itemToJson(
            InboxItem(
                id = "it-1", itemType = "url", humanTitle = "标题", humanTldr = "TLDR",
                rawContent = "原文", humanMd = "正文", machineJson = "{\"k\":\"v\"}",
                translatedMd = "译文", translateLang = "en",
                summaryMd = "  摘要  ", summaryAnchor = "x",
                templateOutput = "产出", templateId = "tpl",
                sourceApp = "wechat", sourceType = "link",
                createdAt = 1_760_000_000_000L, version = 3,
                pinnedAt = null, tags = listOf("t"),
            ),
        )
        assertEquals("url", json["type"])
        assertEquals("正文", json["text"], "bodyText=humanMd 优先")
        assertEquals(mapOf("k" to "v"), json["machine_json"], "tryDecode 结构化 Map 回传（MCP 层 jsonEncode 时再序列化）")
        assertEquals("摘要", json["summary"], "trim 落面")
        assertEquals(true, json["summary_stale"], "锚失配=stale 标记（消费方据此提示重跑）")
        assertEquals("产出", json["template_output"])
        assertEquals("tpl", json["template_id"])
        assertEquals(mapOf("lang" to "en", "text" to "译文"), json["translation"])
        assertEquals(mapOf("app" to "wechat", "type" to "link"), json["source"])
        assertEquals("it-1", json["id"])
        assertEquals(3L, json["version"])
        assertTrue((json["created_at"] as String).startsWith("2025-10-"), "ISO8601 本地时区形（1.76e12=2025-10-09）")
        // 无摘要/产出/译文：键不落（条件面）
        val minimal = itemToJson(
            InboxItem(id = "m", itemType = "note", aspectRatio = null, mediaDurationMs = null, pinnedAt = null, deletedAt = null, createdAt = 1),
        )
        assertFalse(minimal.containsKey("summary"))
        assertFalse(minimal.containsKey("template_output"))
        assertFalse(minimal.containsKey("translation"))
        assertEquals("note", minimal["type"])
    }

    @Test
    fun `actionException 与 commandResult 序列化面`() {
        val e = ActionException("锁着", code = ActionErrorCode.EDIT_LOCKED, hint = "先 unlock_edit")
        assertEquals(
            mapOf("code" to "edit_locked", "message" to "锁着", "hint" to "先 unlock_edit"),
            e.toJson(),
        )
        val r = CommandResult(op = "update", targetId = "x", note = "ok", jobId = "job-1")
        val rj = r.toJson()
        assertEquals(true, rj["ok"])
        assertEquals("update", rj["op"])
        assertEquals("x", rj["id"])
        assertEquals("job-1", rj["job_id"])
        assertFalse(rj.containsKey("item"))
    }
}
