package com.zzh.goodshare.core.mcp

import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

/** T3.3 golden 向量验收（协议面 + 即时消费族）：runner 逐向量执行 protocol.json +
 *  instant.json（T3.4 扩展至 tools_read/tools_write/tools_queue/seam/boundary 全量）。
 *  Schema 表钉子镜像 mcp_tools_test「工具清单共 44 个且不含 execute_action」+ readOnlyHint 表。 */
class GoldenRunnerTest {

    @TestFactory
    fun protocolVectors(): List<DynamicTest> = dynamicFromFile("protocol.json")

    @TestFactory
    fun instantVectors(): List<DynamicTest> = dynamicFromFile("instant.json")

    @TestFactory
    fun toolsReadVectors(): List<DynamicTest> = dynamicFromFile("tools_read.json")

    @TestFactory
    fun toolsWriteVectors(): List<DynamicTest> = dynamicFromFile("tools_write.json")

    @TestFactory
    fun toolsQueueVectors(): List<DynamicTest> = dynamicFromFile("tools_queue.json")

    @TestFactory
    fun seamVectors(): List<DynamicTest> = dynamicFromFile("seam.json")

    @TestFactory
    fun boundaryVectors(): List<DynamicTest> = dynamicFromFile("boundary.json")

    private fun dynamicFromFile(file: String): List<DynamicTest> {
        val doc = GoldenVectors.load(file)
        val vectors = doc["vectors"] as List<*>
        return vectors.map { raw ->
            val v = uncheckedCast<Map<String, Any?>>(raw)
            DynamicTest.dynamicTest(v["vector_id"] as String) { runVector(v) }
        }
    }

    // ── Schema 表钉子（C1 对拍面；源 = mcp_tools_test L230-273） ──

    @Test
    fun `工具清单共 44 个且不含 execute_action`() {
        val names = toolNames()
        assertEquals(44, names.size)
        assertFalse(names.contains("execute_action"))
        val expected = listOf(
            "update_item", "unlock_edit", "set_vault", "set_pin", "reprocess_item",
            "query_machine_data", "get_timeline_context", "batch_items",
            "append_segment", "translate_item", "summarize_item", "extract_tags",
            "classify_item", "scan_barcode_item", "analyze_text_item",
            "transcribe_item", "ocr_item", "block_transcribe_item",
            "block_ocr_item", "block_translate_item", "block_summarize_item",
            "block_extract_audio_item",
            "list_workspaces", "create_workspace", "rename_workspace",
            "delete_workspace", "add_to_workspace", "remove_from_workspace",
            "list_template", "create_template", "update_template", "delete_template",
            "get_job_status", "list_jobs",
            "claim_ai_task", "touch_ai_task", "apply_ai_result",
            "release_ai_task",
        )
        assertTrue(names.containsAll(expected), "缺工具: ${expected.filter { it !in names }}")
    }

    @Test
    fun `readOnlyHint 每工具显式声明且只读十项 true 其余 false`() {
        val readOnlyTen = setOf(
            "list_items", "get_item", "query_machine_data",
            "list_workspaces", "list_template", "list_jobs", "get_job_status", "get_timeline_context",
            "ai_suggest_tags", "ai_summarize_now",
        )
        for (s in toolSchemas()) {
            val annotations = s["annotations"] as Map<*, *>
            val hint = annotations["readOnlyHint"]
            val expected = s["name"] in readOnlyTen
            assertTrue(hint is Boolean, "${s["name"]} readOnlyHint 须显式布尔")
            assertEquals(expected, hint, "${s["name"]} readOnlyHint 应为 $expected（只读清单之外一律 false）")
        }
    }

    @Test
    fun `_meta goodhub visibility 每工具显式 shared（F1-9 海关钉子）`() {
        for (s in toolSchemas()) {
            val meta = s["_meta"] as? Map<*, *>
            assertTrue(meta != null, "${s["name"]} 须带 _meta（缺发即 goodhub PC 投影全私有过滤）")
            val goodhub = meta!!["goodhub"] as? Map<*, *>
            assertTrue(goodhub != null, "${s["name"]} _meta.goodhub 须为对象")
            assertEquals("shared", goodhub!!["visibility"], "${s["name"]} visibility 须显式 shared")
        }
    }

    @Test
    fun `McpEngine 注册表 44 工具全量接线`() {
        val registry = ToolRegistry(
            listOf(InstantTools(), ReadTools(), WriteTools(), QueueTools(), BlockTools(), WorkspaceTools(), SeamTools())
        )
        assertEquals(44, registry.wiredNames().size, "wired=${registry.wiredNames().sorted()}")
    }
}
