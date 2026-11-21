package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.model.Template
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** MCP prompts / resources 能力实现（ai-app-split.md §3.7/§3.8，M2.5 接缝扩展）。
 *  lib/mcp/prompts_resources.dart 同步化移植。
 *  prompts = CoW 模板源（官方预置，宿主拉取后本地沙盒覆写最高优先级）；
 *  resources = 只读数据面（goodshare://items/{uuid}，与 tools 动词面正交）。
 *  可见性与工具面同口径：Vault 与已删条目物理不可见（Repository 默认查询保证）。 */

/** 模板版本（CoW 告警基线，ai-app-split.md §3.7）：宿主比对 template_version
 *  大版本（major）跃迁强制告警——改模板正文语义时同步递增此版本号。 */
const val K_PROMPT_TEMPLATE_VERSION = "1.0.0"

/** 消费模板所需的宿主最低版本（CoW min_hub_version 兼容声明）——M2.5 真机联调修正：
 *  误填 1.0.0 导致宿主 0.1.0 全被 skippedIncompatible 跳过；模板引用的工具面在 0.1.0 已全可用。 */
const val K_PROMPT_MIN_HUB_VERSION = "0.1.0"

/** resources URI 前缀：只读数据面单入口，非法前缀/嵌套路径一律 -32602。 */
const val K_RESOURCE_URI_PREFIX = "goodshare://items/"

/** 内容生产模板资源前缀（ai-template）：goodshare://templates/{id} → 派生 skill 文件。 */
const val K_TEMPLATE_URI_PREFIX = "goodshare://templates/"

/** mcp-blob URI 前缀：get_item 大附件/大图经此 URI 暴露，宿主再 resources/read
 *  取字节（Binder 1MB 事务上限对策，#3；严禁 $ref://——其语义/可达性不可控）。 */
const val K_BLOB_URI_PREFIX = "mcp-blob://com.zzh.goodshare/"

/** resources/read 文本阈值帽（Binder 1MB 事务上限对策，#3）：超阈值截断并提示走 get_item。 */
const val K_RESOURCE_TEXT_MAX_BYTES = 512 * 1024

/** 官方预置模板（ai-app-split.md §3.7：prompts 只描述意图编排，不新增工具；
 *  正文引用既有工具面，宿主模型按其执行）。{arg} 占位符经 prompts/get 字面替换。 */
private data class PromptArg(val name: String, val description: String, val required: Boolean)

private data class PromptDef(
    val name: String,
    val description: String,
    val arguments: List<PromptArg>,
    val template: String,
)

private val K_PROMPTS = listOf(
    PromptDef(
        name = "item_digest",
        description = "把一条收集条目整理成结构化摘要：要点、行动项、值得追问的问题。",
        arguments = listOf(
            PromptArg("id", "条目 uuid（list_items 或 resources/list 返回）", true),
        ),
        template = "请先用 get_item 读取条目 {id} 的完整内容，然后整理一份结构化摘要：" +
            "① 3~5 条要点；② 需要跟进的行动项（没有就写「无」）；③ 值得向用户追问的问题。",
    ),
    PromptDef(
        name = "weekly_review",
        description = "对最近若干天的收集条目做一次回顾：高频主题、值得深读的条目、收集习惯观察。",
        arguments = listOf(
            PromptArg("days", "回看天数（如 7），按创建时间筛选", true),
        ),
        template = "请用 list_items 拉取最近 {days} 天的条目（可分页），做一次回顾：" +
            "① 高频主题归类；② 最值得深读的 3 条（给出条目 id 与理由）；" +
            "③ 对用户收集习惯的一句观察。",
    ),
    PromptDef(
        name = "suggest_tags",
        description = "在现有标签基础上为一条条目建议补充标签（查重，不与现有重复）。",
        arguments = listOf(
            PromptArg("id", "条目 uuid", true),
        ),
        template = "请先用 get_item 读取条目 {id}（注意其 tags 字段是现有标签），" +
            "然后建议 3~5 个补充标签：与现有标签去重、贴合内容、用中文短语；" +
            "最后列出「现有标签 → 建议新增」的对照清单。",
    ),
)

/** prompts/list（§3.7）：官方模板清单 + CoW 版本元数据。 */
fun listPrompts(): List<Map<String, Any?>> = K_PROMPTS.map { t ->
    linkedMapOf<String, Any?>(
        "name" to t.name,
        "description" to t.description,
        "arguments" to t.arguments.map {
            linkedMapOf<String, Any?>("name" to it.name, "description" to it.description, "required" to it.required)
        },
        "_meta" to linkedMapOf<String, Any?>(
            "template_version" to K_PROMPT_TEMPLATE_VERSION,
            "min_hub_version" to K_PROMPT_MIN_HUB_VERSION,
        ),
    )
}

/** prompts/get（§3.7）：占位符字面替换（单次遍历不递归——参数值含 {x} 不再展开）；
 *  **arguments 字段整体缺省（renderArgs=false）→ 返回未渲染原文**（占位符保留
 *  ——CoW 同步拉取模板原文的通道，M2.5-T6）；显式传参但 required 缺失或
 *  未知模板 → -32602。 */
fun getPrompt(name: String, args: Map<String, Any?>, renderArgs: Boolean): Map<String, Any?> {
    val t = K_PROMPTS.firstOrNull { it.name == name }
        ?: throw McpRpcError(ERR_INVALID_PARAMS, "未知模板: $name")
    var text = t.template
    if (renderArgs) {
        for (d in t.arguments) {
            val value = args[d.name]
            if (value is String && value.isNotEmpty()) {
                text = text.replace("{${d.name}}", value)
            } else if (d.required) {
                throw McpRpcError(ERR_INVALID_PARAMS, "缺少必填参数: ${d.name}")
            } else {
                text = text.replace("{${d.name}}", "")
            }
        }
    }
    return linkedMapOf(
        "description" to t.description,
        "messages" to listOf(
            linkedMapOf<String, Any?>(
                "role" to "user",
                "content" to linkedMapOf<String, Any?>("type" to "text", "text" to text),
            ),
        ),
    )
}

/** resources/list（§3.8）：最近 200 条，首版无 cursor 分页；
 *  name 取标题，空标题回退 preview 截断。 */
fun listResources(repo: Repository): List<Map<String, Any?>> {
    val items = repo.list(limit = 200, aiVisible = true)
    val templates = repo.listTemplates()
    val out = mutableListOf<Map<String, Any?>>()
    for (it in items) {
        // UNCERTAIN: 2026-11-21 preview 回退未对拍——Dart name 回退 = preview getter
        // （rich_text titleToPlain/markdownToPlain，E4 缓办面，InboxItem.kt 缓办注记）；
        // 此处降级取 humanTldr ?? rawContent 首行。T3.7 对照法对 name 字段差异复核，
        // E4 preview 移植后替换。
        val name = if (!it.humanTitle.isNullOrEmpty()) {
            it.humanTitle!!
        } else {
            (it.humanTldr ?: it.rawContent?.lineSequence()?.firstOrNull() ?: "")
        }
        out.add(
            linkedMapOf(
                "uri" to (K_RESOURCE_URI_PREFIX + it.id),
                "name" to name,
                "mimeType" to "text/plain",
            )
        )
    }
    for (t in templates) {
        out.add(
            linkedMapOf(
                "uri" to (K_TEMPLATE_URI_PREFIX + t.id),
                "name" to t.name,
                "mimeType" to "text/markdown",
            )
        )
    }
    return out
}

/** resources/read（§3.8）：text = 条目正文（human_md ?? raw_content，与
 *  claim text 同基线）；非法 URI 或条目不可见 → -32602（Vault 物理不可见）。
 *  另支持 mcp-blob:// URI（#3：get_item 大附件/大图暴露的字节入口）。 */
fun readResource(repo: Repository, uri: String): List<Map<String, Any?>> {
    if (uri.startsWith(K_BLOB_URI_PREFIX)) return readBlob(uri)
    if (uri.startsWith(K_TEMPLATE_URI_PREFIX)) return readTemplate(repo, uri)
    if (!uri.startsWith(K_RESOURCE_URI_PREFIX)) {
        throw McpRpcError(ERR_INVALID_PARAMS, "不支持的资源 URI: $uri")
    }
    val id = uri.substring(K_RESOURCE_URI_PREFIX.length)
    if (id.isEmpty() || id.contains('/') || id.contains('?')) {
        throw McpRpcError(ERR_INVALID_PARAMS, "非法资源 URI: $uri")
    }
    val it = repo.byId(id, aiVisible = true)
        ?: throw McpRpcError(ERR_INVALID_PARAMS, "资源不存在或不可见: $uri")
    val body = it.bodyText
    val bytes = body.toByteArray(Charsets.UTF_8)
    return if (bytes.size > K_RESOURCE_TEXT_MAX_BYTES) {
        // Binder 1MB 事务上限对策：超阈值截断，避免事务撑爆；全文走 get_item。
        listOf(
            linkedMapOf(
                "uri" to uri,
                "mimeType" to "text/plain",
                "text" to (truncateUtf8(body, K_RESOURCE_TEXT_MAX_BYTES) + "\n…(已截断，全文请用 get_item 读取)"),
            )
        )
    } else {
        listOf(linkedMapOf("uri" to uri, "mimeType" to "text/plain", "text" to body))
    }
}

/** mcp-blob://com.zzh.goodshare/[encodedPath] → 读文件字节，以 blob(base64) 返回。
 *  路径经 [java.net.URLEncoder] form 编码后放入 URI，此处解码还原（#3）。 */
private fun readBlob(uri: String): List<Map<String, Any?>> {
    val encoded = uri.substring(K_BLOB_URI_PREFIX.length)
    val path = java.net.URLDecoder.decode(encoded, "UTF-8")
    val file = File(path)
    if (!file.exists()) {
        throw McpRpcError(ERR_INVALID_PARAMS, "blob 不存在: $uri")
    }
    val bytes = file.readBytes()
    return listOf(
        linkedMapOf(
            "uri" to uri,
            "mimeType" to blobMimeOf(path),
            "blob" to java.util.Base64.getEncoder().encodeToString(bytes),
        )
    )
}

/** 按 UTF-8 字节安全截断（不切断多字节字符），用于 resources/read 文本阈值帽。 */
fun truncateUtf8(s: String, maxBytes: Int): String {
    var end = s.length
    while (end > 0 && s.substring(0, end).toByteArray(Charsets.UTF_8).size > maxBytes) {
        end--
    }
    return s.substring(0, end)
}

/** blob 路径 MIME 推断（与 get_item 附件 mime 同表）。 */
fun blobMimeOf(path: String): String = when (path.substringAfterLast('.').lowercase(Locale.ROOT)) {
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "mp4" -> "video/mp4"
    "mp3" -> "audio/mpeg"
    else -> "application/octet-stream"
}

/** goodshare://templates/{id} → 派生 skill 文件（ai-template）：AI 侧只读视图。
 *  非法 URI / 模板不存在 → -32602。 */
private fun readTemplate(repo: Repository, uri: String): List<Map<String, Any?>> {
    val id = uri.substring(K_TEMPLATE_URI_PREFIX.length)
    if (id.isEmpty() || id.contains('/') || id.contains('?')) {
        throw McpRpcError(ERR_INVALID_PARAMS, "非法模板资源 URI: $uri")
    }
    val t = repo.byIdTemplate(id)
        ?: throw McpRpcError(ERR_INVALID_PARAMS, "模板不存在: $uri")
    return listOf(
        linkedMapOf(
            "uri" to uri,
            "mimeType" to "text/markdown",
            "text" to templateSkillMd(t),
        )
    )
}

/** 模板 → AI skill 文件（派生只读）：单一源 [Template.bodyMd] + 元数据组装成
 *  skill 文档，AI 经 resources/read 获取；人类预览页直接渲染 body_md（另一视图）。
 *  双视图同源、零漂移——AI 改模板经 MCP 写 body_md，skill 文件随之重新派生。 */
fun templateSkillMd(t: Template): String = buildString {
    append("---\n")
    append("name: ${t.name}\n")
    if (!t.description.isNullOrEmpty() && t.description!!.trim().isNotEmpty()) {
        append("description: ${t.description}\n")
    }
    append("template_version: ${t.version}\n")
    append("origin: ${t.origin}\n")
    append("workspace: ${t.workspaceId}\n")
    append("---\n\n")
    append("# ${t.name}\n\n")
    append("按以下结构骨架帮用户整理内容；将 {{占位符}} 替换为实际值。\n\n")
    append(t.bodyMd)
    append("\n")
}

/** 资源订阅注册表 + GET SSE 下行通道的 :core 对位（ai-app-split.md §3.10）。
 *  goodshare 延续无会话 id 的无状态口径：订阅为 **server 级全局注册**，通知
 *  广播至所有在线下行连接——单宿主场景语义等价，多宿主过度通知为已知取舍。
 *  订阅在连接断开后保留（宿主重连后重放订阅，幂等）。
 *  sink = 已成型 JSON 帧的写出端（HTTP SSE 由 :app 提供；测试挂 lambda）。 */
class ResourceSubscriptionHub {
    private val uris = mutableSetOf<String>()
    private val sinks = mutableListOf<FrameSink>()

    fun subscribe(uri: String) { uris.add(uri) }
    fun unsubscribe(uri: String) { uris.remove(uri) }
    fun hasSubscription(uri: String): Boolean = uris.contains(uri)

    fun attach(sink: FrameSink) { sinks.add(sink) }

    fun detach(sink: FrameSink) { sinks.remove(sink) }

    /** 向所有在线下行连接广播**已成型帧**（订阅线与 §3.12 任务通知共用）。无连接时零开销。 */
    fun broadcast(frame: Map<String, Any?>) {
        if (sinks.isEmpty()) return
        val payload = McpJson.encode(frame)
        for (s in sinks.toList()) s.write("data: $payload\n\n")
    }

    /** 条目变更 → 命中订阅即向所有在线连接广播 notifications/resources/updated。
     *  通知 params 恒为**具体条目 URI**（集合级订阅也收具体 uri——宿主自行匹配）。 */
    fun onItemChanged(itemId: String) {
        if (uris.isEmpty() || sinks.isEmpty()) return
        val uri = "$K_RESOURCE_URI_PREFIX$itemId"
        if (!uris.contains("goodshare://items") && !uris.contains(uri)) return
        broadcast(
            linkedMapOf(
                "jsonrpc" to "2.0",
                "method" to "notifications/resources/updated",
                "params" to linkedMapOf<String, Any?>("uri" to uri),
            )
        )
    }

    /** server 关停时关闭全部下行连接（幂等）。 */
    fun dispose() { sinks.clear() }
}

/** SSE 下行帧写出端（:app HTTP 响应 / 测试 lambda 共用；写失败由实现侧掉线自理）。 */
fun interface FrameSink {
    fun write(raw: String)
}

/** 订阅 URI 口径：`goodshare://items`（集合级——任一条目变更均通知）或
 *  `goodshare://items/{uuid}`（单条）。其余形状一律非法（dispatch 层转 -32602）。 */
fun isValidSubscriptionUri(uri: String): Boolean {
    if (uri == "goodshare://items") return true
    if (!uri.startsWith(K_RESOURCE_URI_PREFIX)) return false
    val id = uri.substring(K_RESOURCE_URI_PREFIX.length)
    return id.isNotEmpty() && !id.contains('/') && !id.contains('?')
}

/** get_item 字幕字段扫描（lib/mcp/tools.dart subtitle 内联段的 :core 对位）：
 *  documents/subtitles/ 下以 `{itemId}` 开头的 .srt/.vtt 文件；译文文件名
 *  `{itemId}.{lang}.srt|.vtt`。字幕目录不可得 → 空（DEGRADE 跳字段——字幕是
 *  增强层，不得拖挂条目主读取路径，face §3.1）。 */
fun listSubtitleFiles(docsDir: String?, itemId: String): List<SubtitleFileRef> {
    if (docsDir.isNullOrEmpty()) return emptyList()
    val dir = File(docsDir, "subtitles")
    if (!dir.isDirectory) return emptyList()
    val prefix = "$itemId."
    val out = mutableListOf<SubtitleFileRef>()
    val files = dir.listFiles() ?: return emptyList()
    for (f in files.sortedBy { it.name }) {
        val name = f.name
        if (!name.startsWith(prefix)) continue
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext != "srt" && ext != "vtt") continue
        val stem = name.removeSuffix(".$ext")
        val lang = if (stem == itemId) null else stem.removePrefix(prefix).takeIf { it.isNotEmpty() }
        out.add(SubtitleFileRef(path = f.absolutePath, ext = ext, lang = lang, size = f.length()))
    }
    return out
}

data class SubtitleFileRef(val path: String, val ext: String, val lang: String?, val size: Long)

/** 时间戳 → ISO8601（Dart DateTime.fromMillisecondsSinceEpoch(ms).toIso8601String()
 *  同口径：本地时区无后缀，如 2026-11-21T08:30:00.000）。 */
fun isoOf(ms: Long): String {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = ms
    val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.ROOT)
    return sdf.format(Date(ms))
}
