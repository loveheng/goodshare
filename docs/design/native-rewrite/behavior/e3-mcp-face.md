---
status: active
updated: 2026-11-21
---

# E3 MCP/goodhub · 工具面行为清单（T3.1 抽取，2026-11-21）

> 对应冻结契约：**C1 MCP 工具面**（工具清单 / Tool Schema / 拒绝码与 -32000/-32603 语义）+ **C2 goodhub 互操作**（thirdconnect.md TC1~TC14，Binder 传输面锚点，本文只留指针不复制）。
> 抽取源 = Flutter 实现 + 既有测试（抽取通道白名单见文末）；生成通道（T3.3~T3.6 Kotlin）**只读本文**。
> 口径：实然照录，不做「合理化」；「文档语义 ≠ 实现」处在 §7 逐条登记，待人工过目裁决。

## 1. 职责与契约面

内嵌 MCP server（JSON-RPC 2.0 / MCP 规范 2025-06-18，兼容 2025-03-26 / 2024-11-05），双承载同引擎：

- **HTTP 承载**（调试通道）：Streamable HTTP，`POST /mcp`（单 JSON 响应）+ `GET /mcp`（SSE 下行长连接）。仅绑定 loopback `127.0.0.1:8765`（字面量，禁 `getLoopbackAddress()`——部分设备解析 `::1` 仅绑 IPv6，见 lessons【android-http】）；桌面接入 = USB + `adb reverse tcp:8765`。无 DELETE。
- **Binder 承载**（主机制，goodhub 随调随起）：`handleJsonRpc(requestJson) → 响应字符串`，零 HTTP、**无** Origin 校验 / **无** X-Api-Key 鉴权（同签名 `signature` 权限替代，thirdconnect.md §1.2.6）；反向请求响应经 `answerReverse` 回注，事件帧经 onEvent 外发。Manifest 契约（exported Service / action / meta-data SERVER_ID=goodshare, SERVER_TITLE / `<queries>` / permission）= goodhub-local-plugin.md #1 + thirdconnect.md，T3.5 落地。
- 所有写/改动作经 `ItemActionHandler`（UI 与 MCP 同一套校验），actor=`CommandActor.ai`（`apply_ai_result` = `pipeline` 特权主体）；本层零业务判断，防呆全在动作层。
- 隐私硬约束：全线 `aiVisible: true` 查询——Vault 与已删条目**物理不可见**；MCP 仅可 `set_vault(on=true)` 移入，无法移出/读取（移出拒绝在动作层）。

## 2. 协议方法面（_dispatch 全量）

| 方法 | 语义要点 |
|---|---|
| `initialize` | 版本协商：请求版本 ∈ {2025-06-18, 2025-03-26, 2024-11-05} 原样回显，否则回最新 `2025-06-18`。capabilities：`tools{listChanged:false}` / `prompts{}` / `resources{subscribe:true}` / `sampling{}`。serverInfo：`{name:"goodshare", version:"1.0.0"}`（常量）。instructions：RemoteConfig `mcpInstructions` 非空覆盖内置文案（配置热更入口） |
| `ping` | 回 `{}` |
| `tools/list` | `{tools:[schema…]}`，每 schema 附加 `annotations.readOnlyHint`（见 §3） |
| `tools/call` | 单 JSON 响应；带 `_meta.progressToken`（string 或 number，空串不算）→ 升级 SSE 帧流（§5） |
| `prompts/list` | 3 官方模板 + `_meta{template_version:"1.0.0", min_hub_version:"0.1.0"}` |
| `prompts/get` | **arguments 字段整体缺省 = CoW 原文通道**（返回未渲染 template，占位符保留）；显式传（含空 map）= 渲染态：`{arg}` 字面替换、单次遍历不递归；required 缺失或未知模板 → -32602；可选参数缺失替换为空串 |
| `resources/list` | 最近 200 条条目（`goodshare://items/{uuid}`，name=标题回退 preview 截断，text/plain）+ 全部模板（`goodshare://templates/{id}`，text/markdown）；无 cursor 分页 |
| `resources/read` | 三种 URI 分派（§6）；非法/不可见 → -32602 |
| `resources/subscribe` / `unsubscribe` | URI 合法形 = `goodshare://items`（集合级）或 `goodshare://items/{uuid}`（单条）；其余 -32602 |
| 未知方法 | -32601 |

HTTP 层前置校验（顺序）：① Origin 头存在且 host ∉ {localhost, 127.0.0.1, [::1], ::1}（任意端口）→ HTTP 403 + -32600（DNS-rebinding 防护；桌面客户端不带 Origin 不受影响）；② token 非空且 `x-api-key` 头不匹配 → HTTP 401 + **-32001**「X-Api-Key 校验失败」；③ 路径非 `/mcp` → HTTP 404；④ 非 POST/GET → HTTP 405；⑤ body JSON 解析失败 → HTTP 400 + -32700；⑥ **batch 已移除**（2025-06-18）：数组 body 一律 HTTP 400 + -32600「仅支持单条 JSON-RPC 消息」。
通知（`id==null`）：HTTP 回 202 Accepted 无 body；Binder 回空 ack `{id:null, result:{}}`。
反向请求响应回程（`method==null` 且 id 在途）：唤醒 completer；HTTP 回 202，Binder 回 `{id:null, result:{}}`。
方法执行抛错：McpRpcError → HTTP 200 + JSON-RPC error 帧（**非 5xx**）；未知异常 → -32603「工具执行失败: …」。

## 3. 工具清单（实然 44 个）

> ⚠ guide 工具一览记 42（2026-10-15 对数）已滞后：`release_ai_task`（ai-app-split §3.12，W4-A）、`ai_summarize_now`（instant-ai-sampling §4.1）为后增。**本清单以实现为准：44。**

每工具返回 `[{"type":"text","text":<JSON 字符串>}]` 单文本块包裹（get_item 例外，可多块）；annotations.readOnlyHint=true 仅 10 个纯查询工具：`list_items` `get_item` `query_machine_data` `get_timeline_context` `get_job_status` `list_jobs` `list_workspaces` `list_template` `ai_suggest_tags` `ai_summarize_now`，其余一律 false（新增只读工具须登记，未收录默认 false）。

### 3.1 读写族（同步，返回 CommandResult 最新快照 = `r.toJson()`）

| 工具 | 参数 | 返回/要点 |
|---|---|---|
| `list_items` | `query? type?(item_type enum) limit?(默认20, clamp 1..100) offset?(clamp 0..2^30)` | `{total, count, offset, items:[{id,type,title,preview,tags,source,createdAt, attachments:1(仅 hasAttachment)}]}`，时间倒序 |
| `get_item` | `id`（空串拒） | 条目快照（与命令结果同一序列化口径）+ 增益字段：`last_task{action,status,note?}`（最近一次任务原因，人 AI 共读）；`subtitles:[{ext,lang?,size,content?(≤256KB 内联，超帽只报 size)}]`（字幕目录不可得→DEGRADE 跳字段）；`block_artifacts:[{block_key,kind,text_size?,file_path?,meta?}]`；`block_tasks`（**只报 active**：`{job_id,action,block_key,status,enqueued_at,note?}`）；原文块：图片 ≤512KB → `{type:image,data:base64,mimeType}`，否则/非图 → `{type:resource_link, uri:"mcp-blob://com.zzh.goodshare/<Uri.encodeComponent(path)>"}`（严禁 `$ref://`）。条目不存在 → -32602 |
| `add_item` | `content`(非空) `title? tags?[]` | URL 检测 `^https?://\S+$` → typeUrl 否则 note；`sourceApp:"MCP (AI 写入)"`、`author=AI`；**不参与合并模式**（永远独立成条） |
| `update_item` | `id patch{title? tldr? tags? human_md? machine_json?}` `expected_version?` | machine_json 对象/字符串皆收（对象 jsonEncode）；Schema 校验/合并锁在动作层；返回快照 |
| `delete_item` | `id` | 软删 + 关联 AI 任务取消；彻底删除 MCP 无权限 |
| `set_vault` | `id on:true` | 移入后对 MCP 物理不可见；on=false 拒绝下沉动作层 |
| `set_pin` | `id on:bool` | 显示层置顶，返回快照（is_pinned） |
| `reprocess_item` | `id` | 重置处理态重新入队 |
| `unlock_edit` | `id` | 解合并编辑锁 |
| `append_segment` | `id text(非空) source_app? expected_version?` | 仅合并链条目 + 末段 5 分钟窗内；edit_locked=1 仍可追加（链生长非改写） |
| `batch_items` | `commands[]`（1..20，形如 `{"op":"…",…}`） | **原子**：`executeAll` 全成功才提交，任一失败整批回滚；返回 `{ok:true,count,results:[快照…]}`。**实然 op 集 = `ItemCommand.fromJson` 全量 32 个**；但 delete_forever 对 MCP 不可达——动作层门禁仅 ui（单条 execute 拒 `forbidden`，多条混入 executeAll 拒 `invalid_request`「批量事务不支持 delete_forever」），即 MCP 无永删权限（T3.4 实证）（update/delete/set_vault/set_pin/reprocess/transcribe/summarize/clip/clip_process/extract_tags/ocr/translate/unlock_edit/restore/delete_forever/collect/append_segment/apply_ai_result/classify/scan_barcode/analyze_text/extract_audio/create_workspace/rename_workspace/delete_workspace/add_to_workspace/remove_from_workspace/migrate_attach/create_template/update_template/delete_template/apply_template）。⚠ §7-3：schema description 文本仍写「8 op + 不支持 delete_forever」，与实然矛盾，待裁决 |

### 3.2 异步入队族（同步入队即返回）

| 工具 | 参数 | 返回/要点 |
|---|---|---|
| `translate_item` | `id target_lang?(BCP-47 白名单枚举) expected_version?` | 端侧离线翻译；无正文拒绝 |
| `classify_item` | `id expected_version?` | MLKit 分类 → facets['分类']；仅图片 |
| `scan_barcode_item` | `id expected_version?` | `[类型:值]` → facets['条码']；仅图片 |
| `analyze_text_item` | `id expected_version?` | MLKit 语言+实体 → facets['语言']/['实体']（`[类型:值]`）；仅笔记 |
| `transcribe_item` | `id subtitle_mode?(sourceOnly/bilingual/separate) target_lang? expected_version?` | Sherpa 转写；文本并入 human_md + SRT/VTT 落盘；模型未下载 → 任务 note 明示；参数为单次覆盖 |
| `ocr_item` | `id expected_version?` | MLKit OCR → 并入 human_md；仅图片 |
| `summarize_item` | `id expected_version?` | **远程任务**（llm_summarize，宿主 claim）；摘要并列存储不覆盖原文；无正文拒绝 |
| `extract_tags` | `id expected_version?` | **远程任务**（llm_tags）；标签并入既有（不覆盖）；无正文拒绝 |
| `get_job_status` | `job_id? id?`（至少一个） | job_id 查到但 owner 不可见 → 视为不存在；`{found:false,hint}` / `{found:true,job_id,item_id,action,status,updated_at,note?}`；Vault/已删任务不可见 |
| `list_jobs` | `limit?(默认20, clamp 1..50)` | `{count, jobs:[{job_id,item_id,item_title,action,status,updated_at,note?}]}` 最新在前 |

### 3.3 块能力族（block-artifact-workflow §7，与三级页五步骤一一对应）

统一返回 `_blockQueued`：`{"status":"queued","task_id":…,"message":"…已入队，稍后用 get_item 读 block_artifacts 字段取产出（task_id 可查 get_job_status）；同块同任务重复调用会被拒绝，不必重试", …r.toJson()}`。`block_key` = 正文媒体行 `local://` 路径**逐字相等**；一步双产物落块级表、**不冲刷 human_md**；同块同任务重复入队 → `invalid_request`（硬拒绝，与 queued 软引导互补）。

| 工具 | 特有参数 | 块类型门禁 |
|---|---|---|
| `block_transcribe_item` | `subtitle_mode? target_lang?` | 音/视频块 |
| `block_ocr_item` | — | 仅图片块 |
| `block_translate_item` | `source_kind`(必填: transcript/ocr_text/subtitle) `target_lang?` | 源产物不存在/空 → 拒 |
| `block_summarize_item` | — | **远程任务**（block_summarize）；源=transcript/ocr_text |
| `block_extract_audio_item` | — | 仅视频块 |

### 3.4 工作区族

`list_workspaces`（`{count,workspaces:[{id,name,createdAt}]}`，Vault 不影响列表）／`create_workspace` `rename_workspace`（name 非空）／`delete_workspace`（**非空工作区拒绝——须人类 UI 确认，AI 不可代删**；关系级联清、条目不受影响）／`add_to_workspace`（重复加入幂等；Vault 条目拒）／`remove_from_workspace`。

### 3.5 模板族（ai-template，AI 托管）

`list_template`（`workspace_id?` 过滤；返回 id/workspace_id/name/description?/origin/version/updated_at；body_md 经资源读）／`create_template`（`workspace_id name body_md` 必填，`description? origin?('ai'/'official'/'user'，默认 'ai'，user 预留)`）／`update_template`（白名单补丁 + expected_version CAS）／`delete_template`（不影响已产出 template_output，松散关联）。

### 3.6 远程任务接缝族（ai-app-split §3，AI 宿主 App 专用）

| 工具 | 语义 |
|---|---|
| `claim_ai_task` | 原子认领最旧 pending 远程任务（仅 llm_summarize/llm_tags/block_summarize/template_apply 四族；OCR 等本机任务不在此）。无任务 → `{"status":"idle"}`；认领 → `{status:"claimed", task_id, item_id, task_action, text, human_tags?(仅 llm_tags), template_id?(template_apply: 前缀), block_key?, version}`。**信任已入队任务不复检 aiVisible**（入队时已过主体门禁）；条目不可见 → `{status:"not_found", …, note:"…请用 apply_ai_result 回写 failed 收尾"}`（保持 processing 防孤儿白等）。载荷：条目级 = `humanMd ?? rawContent`；块级 = 块产物文本（transcript → ocr_text 逐个取首个非空，均空 = ''） |
| `touch_ai_task` | 心跳（宿主每 5s；30s 无心跳僵尸回收重置 pending）；回 `{exists:bool}` |
| `release_ai_task` | processing → pending 主动让出（算力暂不可用，与 apply failed 毒丸语义正交）；回 `{released:bool}` |
| `apply_ai_result` | `task_id id` 必填 + 产出四选一至少一（`summary_md`/`tags`(合并后完整列表)/`template_output`/`note`——无产出必带 note）；actor=**pipeline** 特权主体；块分支（task_action 含 block）summary 落块产物、humanMd 回填 raw（rawEcho 保护）；落库成功 → `finishTask(completed, note=result.note)` + 返回 `{task_status:"completed", …快照}`；被拒（乐观锁/Schema/编辑锁）→ `finishTask(failed, note:"回写被拒：<msg>（<code>）")` 后错误原样上抛（宿主重试 = 重新入队，与 UI 重试同构） |

### 3.7 即时消费族（sampling 反向，纯只读零写路径）

| 工具 | 语义 |
|---|---|
| `ai_suggest_tags` | 读条目 → sampling 反向请求宿主 LLM（prompt：3~5 个中文短语标签、严格 JSON 数组、maxTokens 256）→ 宽松提取首个 `[…]` 数组（伪 JSON 回退 = 原文整体单元素）。结构化 status 不 isError：`no_content`（无正文）/`sampling_unavailable`（无流式承载）/`ok{tags}`/`sampling_quota_exceeded`（code -32000）/`sampling_failed`。Binder 路径在 `_async` 集 |
| `ai_summarize_now` | 经 AiSamplingProxy（single-flight 按 md5(system+user+pool+maxTokens) 去重；4000 字符硬截断带注记；**30s TTFT abort**——底层孤儿化不取消，宿主白扣 1 配额属已知取舍；pool:"instant"，maxTokens 1024）→ `ok{summary_md, version}` 或结构化 status。prompt SSOT = instant_prompts.dart 双消费者共用 |

## 4. SSE 帧流（tools/call 带 progressToken 时；opt-in，无 token 维持单 JSON 零破坏）

帧序：① 起始 `notifications/progress` 帧 `{progressToken, progress:0, total:1, message:"开始执行 <name>"}` → ② 5s 周期 keep-alive comment 帧 `": keep-alive\n\n"`（移动网络 TCP 老化保活；不重置宿主卡死判定）→ ③ 终帧（`id + result{content,isError:false}` 或 `id + error`）。响应头 `text/event-stream` + `Cache-Control:no-cache` + `X-Accel-Buffering:no`，**bufferOutput 必须关**（攒缓冲=中途帧全失效）。错误分层：SSE 起始**前**参数校验失败走常规 HTTP 错误；起始**后**工具抛错走终帧。
sampling 反向请求帧夹带在本响应流内：前置一帧真实 progress（message:"请求宿主推理中"）→ 请求帧 `{id:"srv_<n>", method, params}` → 宿主按 id 新 POST 回程唤醒（90s 超时 → -32003）。端侧算力 = 标准原语 `ai/complete`（goodhub-mcp-sdk api.md §8/§8.7 契约 0.5.0；私有 `host/onDeviceComplete` 已退役，allow_deferred 收进 params）。

## 5. Binder 承载特有语义（#4/#5）

- **`_async` 长任务**：`onEventEmitter` 已接 + 工具 ∈ `{ai_suggest_tags, ai_summarize_now}` → 立即回 `{"_async":true}`（同 id），真实结果后台算出经 onEvent 推**同 id 终帧**（`{id, result|error}` 无 method——goodhub 按「是否含 method」路由，§1.2.2）。规避 Binder 调用预算 <5s ANR。新增超预算工具须登记。
- **反向请求**：`sampling/createMessage` / `ai/complete` / `host/onDeviceTaskStatus` 帧经 onEvent 推宿主，宿主 `answerReverse` 回注唤醒 completer（与 HTTP SSE 版同源仅通道不同）。
- **快速失败**：onEventEmitter 为 null（Binder 未接）时端侧算力直接抛 -32000「宿主未连入」（不等 90s）。
- **task_queued 通知帧（唯一定义处 = kTaskQueuedFrame）**：`{jsonrpc:"2.0", method:"notifications/x-goodshare/task_queued", params:{}}`——**必须无 id**（带 id 被判反向请求响应）+ params 恒空（禁据帧数推断任务数）。Notify-then-Pull：宿主收到自主 claim。双承载（Binder onEvent + HTTP SSE 下行）由组合根统一 fan-out；皆缺席静默丢弃（best-effort，宿主 catch-up 兜底）。
- 引擎↔原生壳接缝（原生重写后 MethodChannel 消失，语义保留）：`call(json)→响应` / `answerReverse(json)` / `pushEvent(payload)→IMcpCallback.onEvent`。

## 6. prompts / resources / 订阅面

- **prompts**：3 官方模板 `item_digest`（args: id）/`weekly_review`（args: days）/`suggest_tags`（args: id）——只编排意图不新增工具；CoW 原文通道见 §2。
- **resources/read 三分派**：① `goodshare://items/{uuid}`（uuid 含 `/`、`?` 或空 → -32602）→ text = `bodyText`（human_md ?? raw_content，与 claim 同基线），>512KB UTF-8 安全截断 + 尾注「…(已截断，全文请用 get_item 读取)」；② `goodshare://templates/{id}` → 派生 skill 文件（frontmatter name/description/template_version/origin/workspace + 标题 + 「按以下结构骨架…{{占位符}}…」+ bodyMd；AI 只读视图，与人类预览页双视图同源零漂移）；③ `mcp-blob://com.zzh.goodshare/<encodedPath>` → 解码读文件字节 → `{blob: base64}`，MIME 按扩展名（png/jpg/jpeg/webp/gif/mp4/mp3/其余 octet-stream）；不存在 → -32602。
- **订阅（§3.10）**：server 级全局注册（**无会话 id**，单宿主等价、多宿主过度通知为已知取舍）；断连后订阅保留（宿主重连重放，幂等）。条目变更 → 命中（集合级或单条）即广播 `notifications/resources/updated {uri:"goodshare://items/<uuid>"}`——params 恒**具体条目 URI**（集合级订阅也收具体 uri）。通知与 task_queued 共用同一下行长连接；5s keep-alive 同口径；server.stop() 关全部连接。

## 7. 边界与怪点（quirk 实然照录 + 文档≠实现登记）

1. **工具数 44 ≠ guide 42**：guide 工具一览滞后 2 个（release_ai_task / ai_summarize_now），T3.9 重写指南时同步。
2. **batch_items schema description 文本 vs 实然**（§3.1 ⚠）：description 写「可用 op 8 个 + 不支持 delete_forever（不可逆）」，实然 fromJson 收全量 32 op **含 delete_forever**。Tool Schema description 是 C1 对拍面的一部分——冻结文本口径待人工裁决（§8 待决 1）。
3. `query_machine_data` 分页怪点：先按 limit 取页**再**过滤 machine_json 非空 → `total` = 本页内命中数而非全局总数（offset 语义按未过滤页计算）。照录冻结。
4. `get_timeline_context`：`health:null`、`events:[]` 恒空占位（V3 健康接入前），date 必须 `^\d{4}-\d{2}-\d{2}$`。
5. `serverInfo.version` 恒 `"1.0.0"` 常量（非 App 版本）。
6. 参数宽容：limit/offset 接受数字字符串（clamp）；expected_version 接受字符串数字；id 非字符串转 `${id}`。布尔 `on` 严格校验（非 bool → -32602）。
7. MCP 报错 HTTP 状态：RPC 错误一律 HTTP 200（JSON-RPC error 帧）；仅协议前置失败（鉴权/Origin/解析/路径）用 4xx。-32001 只用于鉴权失败（非 JSON-RPC 标准码，goodshare 自定义）。
8. sampling 双超时并存：server 层 90s（srv_ 请求超时 -32003）vs 代理层 30s TTFT（ai_summarize_now，孤儿化不取消）。语义不同层，禁统一。
9. `claim_ai_task` 的 `block_key` 字段用 null-if-absent 展开（Dart `?:` 语法）——JSON 中块任务必有、条目任务键缺省；Kotlin 镜像注意字段存在性而非 null 值。
10. 保活（HTTP 回退通道专属）：前台服务单实例双持有者协调器（mcp=DEFAULT 通道「拾贝 MCP 服务运行中」/ ai=LOW 通道），`dataSync` 类型 + wakeLock + wifiLock（Doze 下无锁即假死）；最后 release 才停。**Binder 主机制无需前台服务**（随调随起）——mcpFgTag acquire 仅 HTTP enable 路径。
11. 端侧算力消费端（W6-a，改判件 ai_proxy/on_device_service → E3）：`ai/complete{instruction,input,allow_deferred}` 回程 content.text 判联合态——**须含 `execution_mode:"deferred"` 键的 JSON 对象**才判 deferred（禁 JSON 嗅探误判同步产出）；deferred 缺 task_id = 契约违约抛错（禁静默）。Deferred 登记（SharedPreferences `on_device.deferred.v1`，bodyMd5 时效指纹，缺省保质期 24h）+ Pull 轮询：回前台拉一次 + 前台 30s 周期（**No Active Polling**：退后台停），`host/onDeviceTaskStatus` 投影状态机 pendingDelivery/delivered（Pull 即交付）→ queued/running（保持）/expired/failedExhausted/not_found（收敛 failed）/未知（DEGRADE 留痕）；脏数据清表重建。**T2.9 拍板原生端侧无 LLM 消费面——本节语义仅在「宿主远程任务面」口径下保留接缝，:app 不接推理栈**。
12. token 生命周期：24 hex（Random.secure）持久化 `mcp_token`；`mcp_enabled` 开关持久化 + 冷启动自动恢复（失败不阻断启动，落 lastError）；regenerate 入口在 MCP 页。

## 8. 转正裁决记录（2026-11-21 人工过目「同意默认」）

| # | 事项 | 裁决 |
|---|---|---|
| 1 | §7-2 batch_items schema description 冻结口径 | **修 description 对齐实然 32 op（含 delete_forever）**——C1 镜像以行为为准，描述文本属可修正实现；T3.3/T3.4 落 Kotlin schema 时照此。**T3.4 实现期修正（2026-11-21 向量首跑实证）**：delete_forever 行为面实然 = 动作层门禁仅 ui——MCP 经 batch 不可达（单条 execute 拒 forbidden / 多条混入 executeAll 拒 invalid_request），「照实然镜像」按真实然钉**拒绝语义**（boundary.batch.delete_forever.gate），description 修对齐保持（fromJson 构造面事实），见 devlog [SSOT 修正] |
| 2 | 工具清单对数 | **确认 44**（guide 42 滞后）；T3.9 重写 guide 时同步对数 |

## 8.1 T3.7 对照法对账记录（2026-11-21）

- **dump 通道**：Dart 侧 `flutter test --no-pub test/mcp_schema_dump_test.dart` → build/mcp_schema_dump_dart.json（30417B，冻结开口=门禁判定必需件；pub resolve 断链走 --no-pub 缓存 lock）；Kotlin 侧 McpSchemaDumpTest → core/build/mcp_schema_dump_kt.json（DartJson codec 同口径编码）。
- **diff 脚本**：native/scripts/mcp_schema_diff.py（清单对数 44=44 → 逐工具 description/inputSchema 深比对/annotations.readOnlyHint → 漂移分类=预期裁决项 vs 意外）。
- **结果**：漂移总数 2 → 意外漂移 1（create_template.workspace_id description，T3.1 抽取与 list_template 文案混写——对照法首战即中，修对齐 Dart 实然）→ 重跑 **意外漂移=0**；唯一留存差异 = batch_items.description（T3.1 裁决①「修对齐实然 32 op」）。
- **结论**：C1 工具面 Kotlin↔Dart 逐字段零漂移（裁决项除外）；diff 脚本留仓复跑（T3.12/T3.9 回归钉）。
- **增补（2026-11-21 T3.11 真机实测）**：tools/list 每工具新增 `_meta.goodhub.visibility="shared"`——goodhub 海关 F1.9（thirdconnect.md §9）PC 投影只收 `_meta` 显式 shared 的工具，缺发即 44 工具零投影（本轮实测恒 0）；**原生增量**（Dart face 无此字段、Flutter 侧冻结不回补），对照法 diff 以预期漂移豁免（mcp_schema_diff.py `EXPECTED_FIELDS`），钉子 = GoldenRunnerTest「_meta goodhub visibility 每工具显式 shared」。

## 9. 对拍锚点

- 源测试：`test/mcp_server_test.dart`（task_queued 帧形状/SSE 帧流/版本协商/鉴权钉死）、`test/ai_app_split_*`（claim/touch/apply 接缝）、`test/block_artifacts_test`（§7 契约）
- golden 向量组：T3.2 落 :core test resources（请求-响应对，边界向量人工确认后固化）
- C2：`docs/design/thirdconnect.md` TC1~TC14 + 同签名指纹（#9 真机 bind 探针）
- 对照法：goodhub #10 逐字段 diff（T3.7 脚本化）

## 10. 丢失点注记（shiguang 九项对号）

- 进程杀恢复：HTTP 开关冷启动自动恢复（restoreIfNeeded）；Binder 通道宿主随调随起天然恢复；deferred 登记表持久化可续拉。
- 权限态：token 查看/重置仅 app MCP 页；Binder 同签名 permission 安装即生效，无弹窗。
- IME / 预测性返回 / 动效：N/A（无 UI 面；MCP 页 UI 归 E4）。
- 多宿主并发：server 级订阅广播过度通知 = 已知取舍（§6）；executeAll 事务 + 乐观锁 version 为并发正解，禁加新锁。

## 11. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/mcp/`（mcp_server / tools / prompts_resources / subscriptions / ai_proxy / jsonrpc / instant_prompts）、`lib/service/`（mcp_controller / on_device_service / foreground_task_init / mcp_bridge_channel）、`lib/action/commands.dart`（op 集清点）、`test/mcp_server_test.dart`。
