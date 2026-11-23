---
status: active
updated: 2026-11-23
---

# MCP 接入指南

拾贝对桌面 AI 客户端暴露 MCP 工具面，**接入主机制 = goodhub 本地 Binder 插件**（系统级自动发现、随调随起、同签名零弹窗）；HTTP loopback 仅作内部调试通道。本指南为原生单版本口径（同包名 `com.zzh.goodshare`，v1.3.3+8071）；Flutter 双包过渡口径已随 2026-11-23 切换点 A 退役（归档 tag `flutter-pre-retire`），不再保留线上包 HTTP 通道。

## 接入方式一：goodhub 本地插件（主机制，推荐）

前置：手机与桌面端均安装 goodhub（同签名构建——本机 debug keystore 同源即满足）。

1. 手机端安装拾贝（原生版 APK，`adb install native/app/build/outputs/apk/debug/app-debug.apk`）
2. 打开 goodhub —— 拾贝作为本地插件**自动发现、自动挂载**（Manifest 声明 `com.zzh.goodhub.action.MCP_SERVER` + 同签名 `signature` 权限，零弹窗零配置）
3. goodhub 节点卡展示在线状态/延迟/工具计数；工具经 goodhub 统一暴露给桌面 AI 客户端

**随调随起**：插件进程由 goodhub 按需拉起，无常驻前台服务、无端口监听（Release 零端口）。JSON-RPC 经 Binder 直连（`IMcpChannel.call`），反向请求（sampling 反向推理 / 端侧算力）经 `IMcpCallback.onEvent` 推送。

> 契约 SSOT：docs/design/thirdconnect.md（TC1~TC14）+ docs/design/goodhub-local-plugin.md。

## 接入方式二：HTTP loopback（内部调试通道）

仅绑定 `127.0.0.1:8765`，不对外暴露；桌面端唯一途径为 USB + adb forward（2026-11-22 实然修正：原 reverse 方向错误——reverse 由 adbd 占设备侧 8765，与应用服务互斥，且转发方向为设备→宿主，桌面→设备应 forward）：

```bash
adb forward tcp:8765 tcp:8765
```

之后桌面访问 `http://127.0.0.1:8765/mcp`。**此通道面向开发调试**，鉴权用访问令牌（app 内「MCP 调试服务」页查看，长按「设置→关于」标题唤出入口）；令牌泄露等同收集内容泄露，怀疑泄露立即在 app 内重置。

stdio 客户端（Claude Desktop / ZCode 等）配仓库自带 `mcp-bridge/stdio-bridge.mjs`（零依赖，Node ≥18）：

```json
{
  "mcpServers": {
    "goodshare": {
      "command": "node",
      "args": ["/home/zzh/app/goodshare/mcp-bridge/stdio-bridge.mjs"],
      "env": {
        "GOODSHARE_URL": "http://127.0.0.1:8765/mcp",
        "GOODSHARE_TOKEN": "<访问令牌>"
      }
    }
  }
}
```

直连调试：`curl -s http://127.0.0.1:8765/mcp -H 'content-type: application/json' -H 'x-api-key: <访问令牌>' -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}'`

## PC 网关路径（原生版主途径，#7 已收口）

桌面经 goodhub 网关（`:8766`）访问原生版插件工具面。前置：goodhub「设置 → PC 远程网关」开关开启（配对 Token 在同段「显示」查看）；USB 场景 `adb forward tcp:8766 tcp:8766`。stdio 桥 `mcp-bridge/stdio-bridge.mjs` ≥1.1.0 加 `--target gateway`：

```json
{
  "mcpServers": {
    "goodshare": {
      "command": "node",
      "args": ["<仓>/mcp-bridge/stdio-bridge.mjs", "--target", "gateway", "--token", "<网关配对Token>"]
    }
  }
}
```

网关窄面语义（桥内已适配）：`initialize` 由桥应答、notifications 吞掉、`tools/list` 直通（**工具名带服务前缀**，如 `goodshare__list_items`）、写操作走 goodhub L2 同意流（手机屏点卡批准/记住后同会话豁免；无人值守 45s 超时拒绝）。`resources/read`（m-blob 大附件取字节）网关窄面暂未纳入——直连 `:8765` legacy 通道可用，桥对 `resources/*`/`prompts/*` 本地兜底应答。`--target legacy`（直连 `:8765` + X-Api-Key）现为原生单版本下的调试/兜底通道，非"线上包专属"。

## 工具一览

所有写/改动作与手机 UI 走同一实现（MCP 把 JSON 反序列化成 `ItemCommand`，交给与 UI 同一个 `ItemActionHandler`），校验语义完全一致。Vault 条目对 MCP 物理不可见——仅可 `set_vault(on=true)` 移入，无法读取或移出。**工具族共 44 个**（2026-11-21 对照法对数，Dart↔Kotlin 双端 dump 零漂移，见 docs/design/native-rewrite/behavior/e3-mcp-face.md §8.1）；`llm_summarize`/`llm_tags`/`block_summarize`/`template_apply` 为远程任务，由 AI 宿主 App 经 claim/touch/release/apply 四工具消费（docs/design/ai-app-split.md）。

写工具**返回修改后的最新条目快照**（与 `get_item` 同一形状），后续推理请以返回值而非记忆中的旧值为准；被拒时 `error.data` 带 `{code, hint}`，可据此自我纠正（如 `edit_locked` → 先调 `unlock_edit`）。详见 docs/architecture/human-ai-parity.md。

| 工具 | 参数 | 说明 |
|---|---|---|
| `list_items` | `query?` `type?` `limit?(≤100)` `offset?` | 关键词命中标题/正文/标签，时间倒序分页 |
| `get_item` | `id` | 全文（含人类态/机器态）；图片 ≤512KB 返回 base64 image 内容块，更大附件返回 `mcp-blob://` URI 经 `resources/read` 取字节；已转写的音/视频条目带 `subtitles` 字段（SRT/VTT 与译文文件内容内联，单文件 >256KB 只报 `size`）；含行内媒体块的条目带 `block_artifacts`（产物数据）与 `block_tasks`（进度）两个兄弟字段——**任务态不混进产物数组** |
| `add_item` | `content` `title?` `tags?[]` | AI 侧写入文本/链接，自动识别纯 URL；不参与合并模式 |
| `query_machine_data` | `query?` `type?` `limit?` `offset?` | 机器态结构化数组（仅含已有 machine_json 的条目） |
| `get_timeline_context` | `date`（YYYY-MM-DD） | 当日多维上下文；`health`/`events` 恒为空（V3 健康接入前占位保留） |
| `update_item` | `id` `patch{title? tldr? tags? human_md? machine_json?}` `expected_version?` | 编辑；machine_json 须过领域 Schema 校验；合并锁定条目拒绝写入；`expected_version` 为乐观锁（见下） |
| `delete_item` | `id` | 软删除（30 天内用户可恢复），关联 AI 任务一并取消 |
| `set_vault` | `id` `on:true` | 移入保险箱（之后对 MCP 不可见）；移出仅限手机端操作 |
| `set_pin` | `id` `on:bool` | 置顶/取消置顶（显示层能力）；返回最新快照 |
| `reprocess_item` | `id` | 重新触发双态重构（重置处理态并重新入队） |
| `unlock_edit` | `id` | 解除合并条目编辑锁，随后 `update_item` 方可写入 |
| `batch_items` | `commands[]`（1–20 条，形如 `{"op":"update","id":"...","title":"..."}`） | **原子批量**：全部成功才提交，任一条失败整批回滚；可用 op = `ItemCommand.fromJson` 全量 32 个（update/delete/set_vault/set_pin/reprocess/transcribe/summarize/clip/clip_process/extract_tags/ocr/translate/unlock_edit/restore/delete_forever/collect/append_segment/apply_ai_result/classify/scan_barcode/analyze_text/extract_audio/create_workspace/rename_workspace/delete_workspace/add_to_workspace/remove_from_workspace/migrate_attach/create_template/update_template/delete_template/apply_template）；注：`delete_forever` 对 MCP 不可达——动作层门禁仅 UI |
| `append_segment` | `id` `text` `source_app?` `expected_version?` | 往合并链末尾追加一段；仅合并模式条目、末段在 5 分钟窗口内可追加，超窗改用 `add_item` |
| `translate_item` | `id` `target_lang?` `expected_version?` | 端侧离线翻译。**异步入队**：译文稍后落库，`get_item` 的 `translation` 字段读取；目标语言受白名单约束 |
| `summarize_item` | `id` `expected_version?` | 生成条目摘要。**远程任务**（llm_summarize，宿主认领回写）：摘要与原文并列存储；`get_item` 的 `summary`/`summary_stale` 字段读取 |
| `extract_tags` | `id` `expected_version?` | 从正文提取关键词并入既有标签。**远程任务**（llm_tags）；条目无正文会被拒绝 |
| `classify_item` | `id` `expected_version?` | 端侧 ML Kit 图片分类。**异步入队**：标签落 `facets['分类']`；仅图片可用 |
| `scan_barcode_item` | `id` `expected_version?` | 端侧 ML Kit 条码/二维码扫描。**异步入队**：`[类型:值]` 落 `facets['条码']`；仅图片可用 |
| `analyze_text_item` | `id` `expected_version?` | 端侧 ML Kit 文本分析：语言识别 + 实体提取。**异步入队**：落 `facets['语言']`/`facets['实体']`；仅笔记可用 |
| `transcribe_item` | `id` `subtitle_mode?` `target_lang?` `expected_version?` | 端侧 Sherpa 离线转写音/视频。**异步入队**：文本并入 `human_md` + SRT/VTT 落盘；模型须已在手机下载；`subtitle_mode`/`target_lang` 单次覆盖 |
| `ocr_item` | `id` `expected_version?` | 端侧 ML Kit 识别图片文字。**异步入队**：文本并入 `human_md`；仅图片可用 |
| `block_transcribe_item` | `id` `block_key` `subtitle_mode?` `target_lang?` `expected_version?` | **行内音/视频媒体块**转写（与三级能力页同入口）。`block_key` = 媒体行 `local://` 路径（逐字相等）。**异步入队**：返 queued + task_id，双产物落 `block_artifacts`、不冲刷 `human_md`；同块同任务已在队列 → `invalid_request` |
| `block_ocr_item` | `id` `block_key` `expected_version?` | **行内图片块** OCR；产 ocr_text 落 `block_artifacts`；仅图片块可用 |
| `block_translate_item` | `id` `block_key` `source_kind` `target_lang?` `expected_version?` | 翻译块已有文本产物（transcript/ocr_text/subtitle 选源）；源产物不存在被拒 |
| `block_summarize_item` | `id` `block_key` `expected_version?` | 为块文本产物生成摘要。**远程任务**（block_summarize）；无可用源产物被拒 |
| `block_extract_audio_item` | `id` `block_key` `expected_version?` | 从行内视频块提取音轨（产 audio_file）；非视频块被拒 |
| `get_job_status` | `job_id?` 或 `id?` | 查询条目最近一次 AI 后台任务状态（pending/processing/completed/failed/paused/cancelled）含失败原因 `note` |
| `list_jobs` | `limit?(≤50)` | 最近 AI 后台任务列表（最新在前） |
| `ai_suggest_tags` | `id` | **纯只读**：经 MCP sampling 反向请求宿主大模型即时建议标签，不落库不入队；宿主不可用返回结构化 status（sampling_unavailable 等）。要落库用 `extract_tags` |
| `ai_summarize_now` | `id` | **纯只读**：sampling 反向请求即时生成中文摘要预览（instant 配额池）；不落库，采用落库走 `apply_ai_result` |
| `claim_ai_task` | — | **AI 宿主 App 专用**：原子认领待远程 LLM 任务（llm_summarize/llm_tags/block_summarize/template_apply），转 processing 返回载荷 + version；无任务返回 idle |
| `touch_ai_task` | `task_id` | 认领任务存活心跳（每 5s）；30s 无心跳被僵尸回收重置 pending |
| `release_ai_task` | `task_id` | 主动放弃认领（processing→pending 立即可再认领，不等僵尸回收；与 apply failed 毒丸语义正交） |
| `apply_ai_result` | `task_id` `id` `expected_version?` `summary_md?`/`tags?`/`template_output?`/`note?`/`block_key?` | 回写认领任务的推理产出，经与手机 UI 同一 `ItemActionHandler` 出口落库（乐观锁/打码/标签并集自动生效） |
| `list_template` / `create_template` / `update_template` / `delete_template` | `workspace_id?`/`id`/`name`/`body_md`/`expected_version?` | 内容生产模板 CRUD（AI 托管：人类端只读预览）；`body_md` 为单一事实源，`goodshare://templates/{id}` resource 派生 skill 文件只读 |
| `list_workspaces` / `create_workspace` / `rename_workspace` / `delete_workspace` | — | 工作区 CRUD（删除级联清理关系记录；非空工作区删除须人类 UI 确认） |
| `add_to_workspace` / `remove_from_workspace` | `workspace_id` `id` | 条目加入/移出工作区（重复加入幂等；Vault 条目加入被拒） |

> 五个块能力工具**与三级页五步骤一一对应**（docs/design/block-artifact-workflow.md §7）；`block_key` 一律取自 `get_item` 返回正文里的媒体行 `local://` 路径，逐字相等。旧通道 `batch_items` + 同名 op 仍可用，不废弃。

**乐观锁（`expected_version`）**：`get_item` / 写工具返回值里的 `version` 即当前版本号。多步规划时把读到的 `version` 原样带回，若期间条目已被用户或他人改动，写入会被拒绝并返回 `version_conflict`（而不是静默覆盖）——此时重新 `get_item` 取最新状态再决策即可。不传则不校验。

## 安全提示

- **Binder 主机制**：同签名 `signature` 权限门禁——非同签名 app 无法 bind（系统级），无令牌概念、零弹窗
- **HTTP 调试通道**：令牌泄露即等同手机收集内容泄露，怀疑泄露立即在 app 内重置（旧令牌即时失效）；仅绑定 loopback（127.0.0.1）局域网不可达，桌面端只能经 USB + adb forward 接入（2026-11-22 实然修正，方向实录见 e4-mcp §1）（无 TLS，仅限本机调试链路）
- Vault 条目对 MCP 物理隔离：大模型只能建议「移入」，永远读不到内容，也不能自行移出
- Origin 防 DNS-rebinding：浏览器类客户端的跨站请求被 403 拒（桌面客户端不带 Origin 不受影响）

## 双包过渡口径（已退役）

2026-11-23 切换点 A：Flutter 线上包随切换点物理退役（归档 tag `flutter-pre-retire`），原「线上包 HTTP loopback 过渡通道」不再适用——现仅原生单版本，接入口径同上（Binder 主机制 + `:8766` 网关 / `:8765` 调试通道）。历史过渡说明见 `docs/design/native-rewrite-eval.md` 决策日志。
