package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.data.createTemplate
import com.zzh.goodshare.core.data.createWorkspace
import com.zzh.goodshare.core.data.listWorkspaceItems
import com.zzh.goodshare.core.data.listWorkspaces
import com.zzh.goodshare.core.action.ApplyAiResultCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.DeleteForeverCommand
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.action.itemToJson
import com.zzh.goodshare.core.action.SetVaultCommand
import com.zzh.goodshare.core.action.TemplateApplyCommand
import com.zzh.goodshare.core.action.UpdateItemCommand
import com.zzh.goodshare.core.ai.AsrCue
import com.zzh.goodshare.core.ai.SubtitleMode
import com.zzh.goodshare.core.ai.SubtitleStorePort
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.InboxItem.Companion.MODE_SCATTER
import org.junit.jupiter.api.Assertions.assertTrue
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList

/** golden 向量集 runner（mcp_golden/README.md 为契约 SSOT）：
 *  逐向量新库隔离 → seed DSL → 步骤执行 → 匹配器断言。
 *  匹配失败消息携带 vector_id + 步骤序 + 路径，供与源断言逐字段对账。 */

/** Nothing 版 fail：JUnit Assertions.fail 是泛型返回（非 Nothing），语句位推断失败且不触发智能转换。 */
private fun fail(message: String): Nothing = throw AssertionError(message)

private class Vars {
    val map = linkedMapOf<String, Map<String, Any?>>()
    val scalars = linkedMapOf<String, Any?>()
}

private class GoldenContext(
    val conn: java.sql.Connection,
    val repo: Repository,
    val handler: ItemActionHandler,
    val engine: McpEngine,
    val docsDir: String,
    val events: CopyOnWriteArrayList<Map<String, Any?>>,
    val vars: Vars,
) {
    /** 每个调用/事件步骤执行前快照全部任务 updated_at（task_touch_bumped 判据）。 */
    var prevTaskUpdated: Map<String, Long> = emptyMap()
}

object GoldenVectors {
    fun load(name: String): Map<String, Any?> {
        val url = GoldenVectors::class.java.getResourceAsStream("/mcp_golden/$name")
            ?: fail("向量文件缺失: mcp_golden/$name")
        return McpJson.toTree(McpJson.decodeStrict(url.readBytes().toString(Charsets.UTF_8))) as Map<String, Any?>
    }
}

/** 单向量执行：任何断言失败抛 AssertionError（消息 = vector_id + 定位）。 */
fun runVector(vector: Map<String, Any?>) {
    val vectorId = vector["vector_id"] as String
    val kind = vector["kind"] as? String ?: "dispatch"
    val dbFile = Files.createTempFile("mcp_golden_", ".db").toFile()
    val docsDir = Files.createTempDirectory("mcp_golden_docs_").toFile().absolutePath
    val conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
    try {
        GoodshareSchema.open(conn)
        val repo = Repository(conn)
        val handler = ItemActionHandler(repo)
        val engine = McpEngine(repo, handler = handler, docsDir = docsDir)
        val events = CopyOnWriteArrayList<Map<String, Any?>>()
        if (kind == "binder") {
            engine.onEventEmitter = { payload ->
                val m = McpJson.decodeTree(payload)
                if (m is Map<*, *>) events.add(uncheckedCast(m))
            }
        }
        // SSE 下行通道挂入事件合并流（resources/updated 与 task_queued 的 HTTP 承载）。
        engine.subscriptions.attach(FrameSink { raw ->
            for (line in raw.lineSequence()) {
                if (line.startsWith("data:")) {
                    val m = McpJson.decodeTree(line.substring(5).trim())
                    if (m is Map<*, *>) events.add(uncheckedCast(m))
                }
            }
        })
        val ctx = GoldenContext(conn, repo, handler, engine, docsDir, events, Vars())
        try {
            for (op in (vector["seed"] as? List<*>) ?: emptyList<Any?>()) {
                seedOp(ctx, uncheckedCast(op), vectorId)
            }
            val steps = vector["steps"] as? List<*> ?: fail("$vectorId: steps 缺失")
            steps.forEachIndexed { i, rawStep ->
                runStep(ctx, uncheckedCast(rawStep), "$vectorId step#$i")
            }
        } finally {
            engine.dispose()
        }
    } finally {
        conn.close()
        dbFile.delete()
        File(docsDir).deleteRecursively()
    }
}

@Suppress("UNCHECKED_CAST")
internal fun <T> uncheckedCast(v: Any?): T = v as T

// ── seed DSL ──

private fun seedOp(ctx: GoldenContext, op: Map<String, Any?>, vectorId: String) {
    when (op["op"]) {
        "item" -> {
            val f = op["fields"] as Map<*, *>
            val itemType = f["item_type"] as? String ?: InboxItem.TYPE_NOTE
            val item = InboxItem(
                itemType = itemType,
                sourceType = (f["source_type"] as? String) ?: itemType,
                rawContent = seedValue(f["raw_content"], ctx) as? String,
                rawFilePath = seedValue(f["raw_file_path"], ctx) as? String,
                humanTitle = f["title"] as? String,
                humanMd = seedValue(f["human_md"], ctx) as? String,
                collectMode = (f["collect_mode"] as? String) ?: MODE_SCATTER,
                editLocked = f["edit_locked"] == true,
                isVault = f["is_vault"] == true,
                aiVisible = f["ai_visible"] == true,
                aiEditable = f["ai_editable"] == true,
                aiProcess = f["ai_process"] == true,
                tags = (f["tags"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                createdAt = numValue(f["created_at"], "$vectorId item seed created_at"),
            )
            val added = ctx.repo.add(item)
            val name = op["as"] as String
            ctx.vars.map[name] = linkedMapOf("id" to added.id, "version" to added.version)
        }
        "enqueue_task" -> {
            val itemId = itemIdOf(ctx, op["item"], vectorId)
            val taskId = ctx.repo.enqueueTask(itemId, op["action"] as String?)
            ctx.vars.scalars[op["as"] as String] = taskId
        }
        "finish_task" -> ctx.repo.finishTask(
            taskIdOf(ctx, op["task"], vectorId),
            op["status"] as String,
            op["note"] as? String,
        )
        "update_item_cmd" -> {
            val f = uncheckedCast<Map<String, Any?>>(op["fields"])
            ctx.handler.execute(
                UpdateItemCommand(
                    itemIdOf(ctx, op["item"], vectorId),
                    title = f["title"] as? String,
                    tags = (f["tags"] as? List<*>)?.filterIsInstance<String>(),
                    humanMd = f["human_md"] as? String,
                    machineJson = if (f["machine_json"] != null) McpJson.encode(f["machine_json"]) else null,
                ),
                actor = CommandActor.ui,
            )
        }
        "repo_update" -> ctx.repo.update(
            itemIdOf(ctx, op["item"], vectorId),
            uncheckedCast<Map<String, Any?>>(op["fields"]),
        )
        "vault_cmd" -> ctx.handler.execute(
            SetVaultCommand(itemIdOf(ctx, op["item"], vectorId), true),
            actor = CommandActor.ui,
        )
        "delete_forever_cmd" -> ctx.handler.execute(
            DeleteForeverCommand(itemIdOf(ctx, op["item"], vectorId)),
            actor = CommandActor.ui,
        )
        "block_artifact" -> ctx.repo.blockArtifacts.upsertAll(
            itemIdOf(ctx, op["item"], vectorId),
            op["block_key"] as String,
            listOf(BlockArtifactInput(kind = op["kind"] as String, text = op["text"] as String?)),
        )
        "save_subtitle" -> {
            val cues = (op["cues"] as List<*>).map { c ->
                val m = uncheckedCast<Map<String, Any?>>(c)
                AsrCue(
                    start = (m["start"] as Number).toDouble(),
                    duration = (m["duration"] as Number).toDouble(),
                    text = genValue(m["text"]) as? String ?: "",
                )
            }
            val mode = when (op["mode"] as? String) {
                "bilingual" -> SubtitleMode.bilingual
                "separate" -> SubtitleMode.separate
                else -> SubtitleMode.sourceOnly
            }
            SubtitleStorePort.save(
                ctx.docsDir,
                itemIdOf(ctx, op["item"], vectorId),
                cues,
                mode = mode,
                targetLang = op["target_lang"] as? String,
            )
        }
        "workspace" -> {
            val ws = ctx.repo.createWorkspace(op["name"] as String)
            ctx.vars.map[op["as"] as String] = linkedMapOf("id" to ws.id)
        }
        "template" -> {
            val wsId = itemIdOf(ctx, op["workspace"], vectorId)
            val tpl = ctx.repo.createTemplate(
                wsId,
                op["name"] as String,
                null,
                op["body_md"] as String,
            )
            ctx.vars.map[op["as"] as String] = linkedMapOf("id" to tpl.id)
        }
        "template_apply_ui" -> ctx.handler.execute(
            TemplateApplyCommand(
                itemIdOf(ctx, op["item"], vectorId),
                itemIdOf(ctx, op["template"], vectorId),
            ),
            actor = CommandActor.ui,
        )
        "apply_ai_result_cmd" -> {
            val r = uncheckedCast<Map<String, Any?>>(op["result"])
            ctx.handler.execute(
                ApplyAiResultCommand(
                    itemIdOf(ctx, op["item"], vectorId),
                    com.zzh.goodshare.core.action.ReconstructResult(
                        humanMd = r["human_md"] as String? ?: "",
                        summaryMd = r["summary_md"] as String?,
                        tags = (r["tags"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                    ),
                ),
                actor = CommandActor.pipeline,
            )
        }
        "tmp_file" -> {
            val bytes = (op["bytes"] as Number).toLong()
            val file = File.createTempFile("mcp_golden_attach_", ".${op["ext"]}")
            file.writeBytes(ByteArray(bytes.toInt()))
            ctx.vars.map[op["as"] as String] = linkedMapOf("path" to file.absolutePath)
        }
        else -> fail("$vectorId: 未知 seed op: $op")
    }
}

// ── 步骤执行 ──

private fun runStep(ctx: GoldenContext, step: Map<String, Any?>, at: String) {
    if (step.containsKey("call") || step.containsKey("raw") || step.containsKey("event_wait") || step.containsKey("reverse")) {
        // 仅调用类步骤前刷新基线；assert 步骤不快照（防自比对恒等，task_touch_bumped 判据）
        snapshotTaskUpdated(ctx)
    }
    when {
        step.containsKey("call") -> runCall(ctx, uncheckedCast(step["call"]), step, at)
        step.containsKey("raw") -> runCallRaw(ctx, step["raw"] as String, step, at)
        step.containsKey("event_wait") -> runEventWait(ctx, uncheckedCast(step["event_wait"]), step, at)
        step.containsKey("event_expect_silence") -> {
            val ms = (uncheckedCast<Map<String, Any?>>(step["event_expect_silence"]))["ms"] as? Long ?: 500L
            val before = ctx.events.size
            Thread.sleep(ms)
            assertTrue(ctx.events.size == before, "$at: 窗口 ${ms}ms 内出现 ${ctx.events.size - before} 帧事件（应静默）")
        }
        step.containsKey("event_expect_absent") -> {
            val pred = uncheckedCast<Map<String, Any?>>(step["event_expect_absent"])
            val ms = pred["ms"] as? Long ?: 50L
            Thread.sleep(ms)
            val hit = ctx.events.any { matchEventFrame(it, pred) }
            assertTrue(!hit, "$at: 窗口 ${ms}ms 内出现不应出现的事件帧（id=${pred["id"]}, no_method=${pred["no_method"]}）")
        }
        step.containsKey("reverse") -> {
            val r = uncheckedCast<Map<String, Any?>>(step["reverse"])
            val id = resolveValue(r["id"], ctx) ?: fail("$at: reverse 缺 id")
            val frame = linkedMapOf<String, Any?>("jsonrpc" to "2.0", "id" to id)
            if (r.containsKey("result")) frame["result"] = resolveValue(r["result"], ctx)
            if (r.containsKey("error")) frame["error"] = resolveValue(r["error"], ctx)
            ctx.engine.answerReverse(McpJson.encode(frame))
        }
        step.containsKey("reverse_raw") -> ctx.engine.answerReverse(step["reverse_raw"] as String)
        step.containsKey("notify_task_queued") -> ctx.engine.notifyTaskQueued()
        step.containsKey("seed") -> {
            for (op in step["seed"] as List<*>) seedOp(ctx, uncheckedCast(op), at)
        }
        step.containsKey("seed_item") -> {
            val f = uncheckedCast<Map<String, Any?>>(step["seed_item"])
            val itemType = f["item_type"] as? String ?: InboxItem.TYPE_NOTE
            ctx.repo.add(
                InboxItem(
                    itemType = itemType,
                    sourceType = (f["source_type"] as? String) ?: itemType,
                    rawContent = genValue(f["raw_content"]) as? String,
                    collectMode = (f["collect_mode"] as? String) ?: MODE_SCATTER,
                    aiVisible = f["ai_visible"] == true,
                    createdAt = numValue(f["created_at"], "$at seed_item created_at"),
                )
            )
        }
        step.containsKey("capture_workspace") -> {
            val c = uncheckedCast<Map<String, Any?>>(step["capture_workspace"])
            val name = c["name"] as String
            val ws = ctx.repo.listWorkspaces().firstOrNull { it.name == name }
                ?: fail("$at: 工作区不存在: $name")
            ctx.vars.map[c["as"] as String] = linkedMapOf("id" to ws.id)
        }
        step.containsKey("noop") -> Thread.sleep((uncheckedCast<Map<String, Any?>>(step["noop"]))["ms"] as? Long ?: 50L)
        step.containsKey("assert") -> runAssert(ctx, uncheckedCast(step["assert"]), at)
        else -> fail("$at: 未知步骤类型: $step")
    }
}

private fun snapshotTaskUpdated(ctx: GoldenContext) {
    val snapshot = linkedMapOf<String, Long>()
    for (t in ctx.repo.listTasks(limit = 200)) {
        val id = t["task_id"] as? String ?: continue
        snapshot[id] = (t["updated_at"] as? Number)?.toLong() ?: 0L
    }
    ctx.prevTaskUpdated = snapshot
}

private fun matchEventFrame(frame: Map<String, Any?>, pred: Map<String, Any?>): Boolean {
    if (pred["any"] == true) return true
    if (pred.containsKey("method") && frame["method"] != pred["method"]) return false
    if (pred.containsKey("id") && valuesDiffer(frame["id"], pred["id"])) return false
    if (pred["no_method"] == true && frame.containsKey("method")) return false
    return true
}

private fun runEventWait(ctx: GoldenContext, pred: Map<String, Any?>, step: Map<String, Any?>, at: String) {
    val deadline = System.currentTimeMillis() + 5000L
    var frame: Map<String, Any?>? = null
    while (System.currentTimeMillis() < deadline) {
        val hit = ctx.events.firstOrNull { matchEventFrame(it, pred) }
        if (hit != null) {
            ctx.events.remove(hit)
            frame = hit
            break
        }
        Thread.sleep(10)
    }
    if (frame == null) fail("$at: event_wait 超时（5s）未收到匹配帧: $pred；已收 ${ctx.events.size} 帧")
    val capture = step["capture"] as? Map<*, *>
    if (capture != null) {
        for (e in capture.entries) {
            val bound = resolvePath(frame, e.value as String, at)
            if (bound === Missing) fail("$at: capture ${e.key} 路径无值: ${e.value}")
            ctx.vars.scalars[e.key as String] = bound
        }
    }
    checkExpect(frame, step["expect"], at, ctx)
}

private fun runCall(ctx: GoldenContext, call: Map<String, Any?>, step: Map<String, Any?>, at: String) {
    val req = linkedMapOf<String, Any?>("jsonrpc" to "2.0")
    req["id"] = resolveValue(call["id"], ctx)
    req["method"] = call["method"]
    val params = resolveValue(call["params"], ctx)
    if (params != null || call.containsKey("params")) req["params"] = params
    runCallRaw(ctx, McpJson.encode(req), step, at)
}

private fun runCallRaw(ctx: GoldenContext, raw: String, step: Map<String, Any?>, at: String) {
    val response = ctx.engine.handleJsonRpc(raw)
    val frame = McpJson.decodeTree(response) as? Map<String, Any?>
        ?: fail("$at: 响应非 JSON 对象: $response")
    val capture = step["capture"] as? Map<*, *>
    if (capture != null) {
        for ((name, path) in capture) {
            ctx.vars.scalars[name as String] = resolvePath(frame, path as String, at)
                ?: fail("$at: capture $name 路径无值: $path")
        }
    }
    checkExpect(frame, step["expect"], at, ctx)
}

// ── 断言 ──

private fun checkExpect(frame: Map<String, Any?>, expect: Any?, at: String, ctx: GoldenContext) {
    if (expect == null) return
    val map = expect as? Map<*, *> ?: fail("$at: expect 形状必须是对象")
    for ((rawPath, matcher) in map) {
        val path = rawPath as String
        val value = resolvePath(frame, path, at)
        match(value, resolveValue(matcher, ctx), "$at $path", ctx)
    }
}

private object Missing

private fun resolvePath(frame: Map<String, Any?>, rawPath: String, at: String): Any? {
    val payload: Any? = run {
        val content = (frame["result"] as? Map<*, *>)?.get("content")
        val first = (content as? List<*>)?.firstOrNull()
        val text = (first as? Map<*, *>)?.get("text")
        if (text is String) McpJson.decodeTree(text) else null
    }
    var node: Any? = when {
        rawPath.startsWith("payload.") -> payload ?: return Missing
        rawPath.startsWith("result.") -> frame["result"] ?: return Missing
        rawPath.startsWith("error.") -> frame["error"] ?: return Missing
        else -> frame
    }
    val path = when {
        rawPath.startsWith("payload.") -> rawPath.removePrefix("payload.")
        rawPath.startsWith("result.") -> rawPath.removePrefix("result.")
        rawPath.startsWith("error.") -> rawPath.removePrefix("error.")
        else -> rawPath
    }
    if (path.isEmpty()) return node
    for (seg in path.split('.')) {
        node = when {
            seg.endsWith("]") -> {
                val key = seg.substringBefore('[')
                val idx = seg.substringAfterLast('[').removeSuffix("]").toInt()
                val container = if (key.isEmpty()) node else childOf(node, key, at)
                (container as? List<*>)?.getOrNull(idx) ?: return Missing
            }
            else -> childOf(node, seg, at)
        }
        if (node === Missing) return Missing
    }
    return node
}

private fun childOf(node: Any?, key: String, at: String): Any? = when (node) {
    is Map<*, *> -> if (node.containsKey(key)) node[key] else Missing
    else -> Missing
}

private fun match(value: Any?, matcher: Any?, at: String, ctx: GoldenContext) {
    if (matcher is Map<*, *> && matcher.keys.any { it in MATCHER_KEYS }) {
        // 多键匹配器 = 各键子断言联合（如 contains+notContains / contains+maxLen）
        for ((key, arg) in matcher) {
            if (key !in MATCHER_KEYS) fail("$at: 匹配器混入未知键: $key")
            matchSingle(value, key as String, arg, at, ctx)
        }
        return
    }
    if (value === Missing) fail("$at: 路径值缺席，期望字面量 $matcher")
    assertTrue(!valuesDiffer(value, matcher), "$at: 字面量不匹配 期望=$matcher 实值=$value")
}

private fun matchSingle(value: Any?, key: String, arg0: Any?, at: String, ctx: GoldenContext) {
    run {
        val arg = arg0
        when (key) {
            "contains" -> assertTrue(
                (value is String && value.contains(arg as String)) ||
                    (value is List<*> && value.contains(arg)),
                "$at: contains「$arg」实值=$value",
            )
            "containsAll" -> assertTrue(
                value is String && (arg0 as List<*>).all { (value as String).contains(it as String) },
                "$at: containsAll「$arg0」实值=$value",
            )
            "notContains" -> assertTrue(value is String && !(value as String).contains(arg as String), "$at: notContains「$arg」实值=$value")
            "exists" -> {
                val present = value !== Missing
                val want = arg == true
                assertTrue(present == want, "$at: exists=$want 实况=${if (present) value else "键缺席"}")
            }
            "length" -> {
                val n = when (value) {
                    is List<*> -> value.size
                    is Map<*, *> -> value.size
                    else -> fail("$at: length 匹配器要求 List/Map，实值=$value")
                }
                assertTrue(!valuesDiffer(n, arg as Number), "$at: length=$n 应为 $arg")
            }
            "notLength" -> {
                val n = (value as? List<*>)?.size ?: fail("$at: notLength 要求 List，实值=$value")
                assertTrue(n != (arg as Number).toInt(), "$at: notLength 违反 length=$n 应≠$arg")
            }
            "eqVar" -> {
                val ref = arg as String
                val bound = ctx.vars.scalars[ref] ?: ctx.vars.map[ref.substringBefore('.')]?.get(ref.substringAfter('.'))
                    ?: fail("$at: eqVar 绑定缺失: $ref")
                assertTrue(!valuesDiffer(value, bound), "$at: eqVar($ref=$bound) 实值=$value")
            }
            "containsUri" -> assertTrue(
                value is List<*> && (value as List<*>).any {
                    it == arg || (it is Map<*, *> && it["uri"] == arg)
                },
                "$at: containsUri「$arg」实值=$value",
            )
            "containsName" -> assertTrue(
                value is List<*> && (value as List<*>).any { (it as? Map<*, *>)?.get("name") == arg },
                "$at: containsName「$arg」实值=$value",
            )
            "maxLen" -> assertTrue(
                value is String && (value as String).length <= (arg as Number).toInt(),
                "$at: maxLen=$arg 超限实长=${(value as? String)?.length}",
            )
        }
    }
}

private val MATCHER_KEYS = setOf("contains", "containsAll", "notContains", "exists", "length", "notLength", "eqVar", "containsUri", "containsName", "maxLen")

/** 数值归一相等（Long/Double/Int 跨形）、List/Map 递归。 */
private fun valuesDiffer(a: Any?, b: Any?): Boolean = !valueEq(a, b)

private fun valueEq(a: Any?, b: Any?): Boolean = when {
    a is Number && b is Number -> a.toDouble() == b.toDouble()
    a is List<*> && b is List<*> -> a.size == b.size && a.indices.all { valueEq(a[it], b[it]) }
    a is Map<*, *> && b is Map<*, *> -> a.keys == b.keys && a.keys.all { valueEq(a[it], b[it]) }
    else -> a == b
}

// ── 库态 assert ──

private fun runAssert(ctx: GoldenContext, a: Map<String, Any?>, at: String) {
    when (a["kind"]) {
        "pending_task_actions" -> {
            val actions = ctx.repo.pendingTasks(limit = 100).map { it["task_action"] }
            val expect = a["expect"] as List<*>
            assertTrue(!valuesDiffer(actions, expect), "$at: pending_task_actions 期望=$expect 实值=$actions")
        }
        "task_status" -> {
            val task = ctx.repo.taskById(taskIdOf(ctx, a["task"], at)) ?: fail("$at: 任务不存在")
            assertTrue(!valuesDiffer(task["status"], a["expect"]), "$at: task_status 期望=${a["expect"]} 实值=${task["status"]}")
        }
        "task_note" -> {
            val task = ctx.repo.taskById(taskIdOf(ctx, a["task"], at)) ?: fail("$at: 任务不存在")
            match(task["last_note"], a["expect"], "$at task_note", ctx)
        }
        "task_touch_bumped" -> {
            val id = taskIdOf(ctx, a["task"], at)
            val now = (ctx.repo.taskById(id)?.get("updated_at") as? Number)?.toLong() ?: 0L
            val before = ctx.prevTaskUpdated[id] ?: fail("$at: task_touch_bumped 缺基线快照")
            assertTrue(now > before, "$at: touch 未刷新 updated_at（$before → $now）")
        }
        "item_field" -> {
            val item = ctx.repo.byId(itemIdOf(ctx, a["item"], at))
                ?: fail("$at: 条目不存在（item_field）")
            val field = a["field"] as String
            val snapshot: MutableMap<String, Any?> = itemToJson(item).toMutableMap()
            if (!snapshot.containsKey("human_md")) snapshot["human_md"] = item.humanMd
            if (!snapshot.containsKey("raw_content")) snapshot["raw_content"] = item.rawContent
            match(
                snapshot[field] ?: if (snapshot.containsKey(field)) snapshot[field] else Missing,
                resolveValue(a["expect"], ctx),
                "$at item_field.$field",
                ctx,
            )
        }
        "block_artifact_field" -> {
            val art = ctx.repo.blockArtifacts.get(
                itemIdOf(ctx, a["item"], at),
                a["block_key"] as String,
                a["art_kind"] as String,
            )
            match(art?.text, a["expect"], "$at block_artifact_field", ctx)
        }
        "workspace_item_count" -> {
            val wsId = itemIdOf(ctx, a["workspace"], at)
            val n = ctx.repo.listWorkspaceItems(wsId).size
            assertTrue(!valuesDiffer(n, a["expect"]), "$at: workspace_item_count 期望=${a["expect"]} 实值=$n")
        }
        "item_absent" -> {
            val present = ctx.repo.byId(
                itemIdOf(ctx, a["item"], at),
                includeDeleted = true,
                includeVault = true,
            ) != null
            assertTrue(!present, "$at: item_absent 违反——条目仍存在")
        }
        else -> fail("$at: 未知 assert kind: $a")
    }
}

// ── 变量与值解析 ──

private fun itemIdOf(ctx: GoldenContext, ref: Any?, at: String): String {
    if (ref is String && ctx.vars.map.containsKey(ref)) {
        return ctx.vars.map[ref]?.get("id") as? String ?: fail("$at: 绑定无 id: $ref")
    }
    return resolveValue(ref, ctx) as? String ?: fail("$at: 条目引用不可解析: $ref")
}

private fun taskIdOf(ctx: GoldenContext, ref: Any?, at: String): String {
    if (ref is String && ctx.vars.scalars.containsKey(ref)) {
        return ctx.vars.scalars[ref] as? String ?: fail("$at: 任务绑定非字符串: $ref")
    }
    return resolveValue(ref, ctx) as? String ?: fail("$at: 任务引用不可解析: $ref")
}

private val TODAY: String =
    SimpleDateFormat("yyyy-MM-dd").format(Date())

private val TODAY_MS: Long = todayStartMs()

private fun todayStartMs(): Long {
    val cal = java.util.Calendar.getInstance()
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

private fun numValue(v: Any?, at: String): Long = when (v) {
    is Number -> v.toLong()
    "$TODAY_MS" -> TODAY_MS
    is String -> resolvePlaceholder(v)?.let { (it as? Number)?.toLong() ?: fail("$at: 非数值占位: $v") }
        ?: fail("$at: created_at 非数值: $v")
    else -> fail("$at: created_at 类型不支持: $v")
}

/** 值解析：变量内插 / 生成器 / 全局占位（递归 Map/List）。 */
private fun resolveValue(v: Any?, ctx: GoldenContext? = null): Any? = when (v) {
    is Map<*, *> -> {
        if (v.containsKey("gen")) {
            val g = v as Map<*, *>
            val n = when (val unit = g.keys.firstOrNull { it != "gen" }) {
                "bytes", "chars" -> (g[unit] as Number).toInt()
                else -> fail("gen 生成器形状不符: $g")
            }
            "A".repeat(n)
        } else if (ctx != null) {
            val out = linkedMapOf<String, Any?>()
            for ((k, value) in v) out[k as String] = resolveValue(value, ctx)
            out
        } else v
    }
    is List<*> -> if (ctx != null) v.map { resolveValue(it, ctx) } else v
    is String -> {
        val direct = resolvePlaceholder(v)
        if (direct != null) return direct
        val c = ctx
        if (c != null && v.indexOf("$" + "{") >= 0) {
            var s: String = v
            val regex = Regex("\\$\\{([A-Za-z0-9_.]+)}")
            for (m in regex.findAll(v)) {
                val ref = m.groupValues[1]
                val bound = c.vars.scalars[ref]
                    ?: c.vars.map[ref.substringBefore('.')]?.get(ref.substringAfter('.'))
                    ?: fail("变量绑定缺失: $ref")
                s = s.replace(m.value, bound.toString())
            }
            return s
        }
        v
    }
    else -> v
}

/** 整串占位（含数值型）；返回 null 表示非占位。 */
private fun resolvePlaceholder(s: String): Any? = when {
    s == "\$TODAY" -> TODAY
    s == "\$TODAY_MS" -> TODAY_MS
    s == "\$NOW_MS" -> System.currentTimeMillis()
    s == "\$STALE_MS" -> System.currentTimeMillis() - 6 * 60 * 1000L
    s.startsWith("\${") && s.endsWith("}") && s.indexOf("\${", 1) < 0 -> null // 变量内插由 resolveValue 处理
    else -> null
}

/** seed 字段生成器值解析（gen 形式）。 */
private fun genValue(v: Any?): Any? = if (v is Map<*, *> && v.containsKey("gen")) resolveValue(v) else v

/** seed 字段全量值解析：变量内插（"${name.field}"）+ 生成器 + 占位。 */
private fun seedValue(v: Any?, ctx: GoldenContext): Any? {
    if (v is Map<*, *> && v.containsKey("gen")) return resolveValue(v)
    if (v is String) return resolveValue(v, ctx)
    return v
}
