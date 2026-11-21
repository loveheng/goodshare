---
dev-loop: memory
format: v1
epic: ai-app-split
total-merged: 2
last-merge: 2026-10-13
---

# ai-app-split · LLM 拆出至 AI 宿主 App

- [挂载] docs/design/ai-app-split.md

## 目标
- LLM 类任务（`llm_summarize`/`llm_tags`/`block_summarize`——同一 LiteRT 引擎的物理绑定三分支）拆至独立 AI 宿主 App；goodshare 此后不再持有 LLM
- 轻量模型（ML Kit 全族）+ ASR/Sherpa + 非模型任务全留原地
- 接缝 = 3 个新增 MCP 工具（claim/touch/apply）+ 占位守卫；宿主 App 独立新仓、产品 SSOT 自管

## 拍板（2026-10-10）
- **方向**：AI 宿主 App = **master（交互式 MCP 客户端）**，非 worker——goodshare 不派活、不知道宿主存在；认领时机/并发/引擎选择（端侧/云端）全由宿主自主
- **范围**：只拆 LLM 两任务（+块分支）；`llm_tags` 与 `llm_summarize` 物理同引擎必须同进退（「留原地」不可行）；「llm_tags 改接 ML Kit 实体提取」为独立候选（已登待办）
- **载荷**：纯文本无附件（LLM 输入 = 正文）；附件通道（FileProvider `content_uri`）延后至 ASR 远程化重开
- **安全**：同令牌（claim 对持令牌者可见，不建第二鉴权层）；`expected_version` 乐观锁照旧；Vault 物理隔离不变
- **顺序纪律**：M1 加法先行（三工具 + 宿主最小壳跑通闭环）→ M2 减法（摘 LiteRT）——不可反

## 进度
- [2026-10-10] epic 立项，M0 契约文档落盘（docs/design/ai-app-split.md）；v2-pipeline devlog 已归并。
- [2026-10-10] M1 实施完成并验证：三接缝工具（claim/touch/apply）+ 占位守卫 + apply 同出口落库，analyze 0 issue / 相关测试 86 项全过；**已提交 d34dda5**（feat(ai-split): 三接缝工具+占位守卫，23 文件 +868，含 epic context 三件与契约文档）。宿主仓命名拍板为 **goodhub**。
- [2026-10-11] M3 接缝扩展提交落盘：capabilities 增 `sampling`+`resources.subscribe`、GET /mcp SSE 下行（ResourceSubscriptionHub，server 级全局订阅 + updated 广播）、Repository.itemChanges 变更事件流、`ai_suggest_tags` 只读消费工具（工具总数 38）；sampling 反向推理（SSE 流内 `srv_` 帧 + 宿主 POST 回程）；修复 HttpResponse.bufferOutput 缓冲滞留（SSE 帧即时性）。契约文档本仓 ai-app-split.md 新增 §3.10/§3.11 + 修订 §3.6/§3.8。
- [2026-10-11] 验证口径：goodshare 本仓 795 测试全过 + analyze 0；M3 实施验证与全量测试归属 goodhub 侧 m3-ui-subs-sampling epic 账本。
- [2026-10-14] M2 减法完成并验证：拆除端侧大模型引擎（`lib/ai/llm*.dart` 五件套 + 双端 `LlmBridge.*` + `litertlm-android` 依赖 + proguard keep + 设置页模型区 + `ClipReconstructor` 本地摘要步 + R1 `summarizeHead` 装配），LLM 任务契约（常量/`SummarizeCommand`/MCP `summarize_item` 等/`summary_md`/claim-touch-apply 接缝）全保留；`flutter analyze` 0 issue + `flutter test` 790 全过（较 M3 少 5 = 删 2 个 LLM 测试文件）；`on-device-llm.md` 墓碑化指向 ai-app-split.md；备份分支 `keep/on-device-llm` 存拆除前完整态。
- [2026-10-15] **宿主闭环已通（用户确认）**：goodhub 侧接入 `claim/touch/apply_ai_task` 跑通远程 LLM 闭环——宿主证据：`lib/mcp/goodshare_task_api.dart`（三原语）+ `lib/task/task_loop_service.dart`（认领循环）+ `lib/ui/claim_loop_page.dart`（交互面）；BYOK 云端（StepFun step-3.7-flash，chat+tool_calls 双探针过）与 Binder 节点卡（T5/T6）均已在宿主仓归并。goodshare 侧接缝工作**全部完成**，LLM 工具族（summarize_item/extract_tags/block_summarize/template_apply）从「入队空转」变为「宿主消费产出」。
- [2026-10-18] M4 消费闭环（goodshare 侧）：`<queries>` 包名补齐（Android 11+ 唤醒失效）、详情页形态 B「等待 Goodhub 启动」徽标（WAITING_HOST 仅 UI 态不进 DB）、`host_launch_channel` 一键唤起、`task_queued` 通知广播；**隔离桥** `McpCallbackHub.kt`（UI 主 isolate→Binder isolate 单例转发，只传无参帧无 id）；反向盲区修复 = `RepoAutoReload` 回前台统一重读兜底跨 isolate 写回。
- [2026-11-07~08] W6-a 端侧异步消费全绿：`OnDeviceAsyncService`（OnDeviceOutcome sealed 联合态/登记持久化/Pull 状态机/No Active Polling）+ `McpBinderBridge` 反向桥（invoke 非阻塞修复）+ stale（bodyMd5 指纹）/not_found（`task_inject` 设施）收敛——**六项真机验收 ①-⑥ 全绿**；§G1-G6 联调设施六缺口补全，`--case ondevice` e2e 3/3 绿（Qwen 栈）。
- [2026-11-08] executor 空产出终态：**litertlm 0.16.0 NPU 管线内部缺陷（Gemma3-1B 特定内容族，内容敏感非确定）**，宿主侧无可修缝位；缓解层保留无害，修复候选 = 升 AAR 0.18.1（R4 待拍板）或上游报障；验收基准档 = Qwen3.5-2B。宿主侧缺陷 A（taskPool 接线）/C（驻留反向接线）/D（bind 引用计数+退避自愈重连）均在 goodhub 仓闭环。

## 断点
- [断点] **W6-a 真机验收全绿收官（2026-11-08）**：六项清单 ①-⑥ 全部 ✓——⑤ not_found / ⑥ stale 本轮补齐（`task_inject` + `edit_body` 调试设施，真机实证：not_found 注记 + 摘登记；stale 失败注记 + 结果不落库），详见 devlog 2026-11-08 收官条。消费端（goodshare）Scope 闭环；遗留 = freezer 加固（FGS）另立排期、样本条目带测试 append 痕迹。
- [断点]（2026-10-15，历史）ai-app-split 本仓 Scope 收官：M1 三工具 ✅ / M2 减法 ✅ / M2.5+3 契约扩展 ✅ / 宿主闭环 ✅。后续：ai-template P2 可开工、按宿主反馈补接缝（附件通道 FileProvider 延后件 / 长任务 progress 中途帧）、4B 端侧实测归宿主账本。
- [断点] **ai-app-split epic 收尾（2026-11-09）**：核心 Scope 全绿收官——M1/M2/M3/M4 全完成 + W6-a 真机验收六项清单 ①-⑥ 全绿 + §G1-G6 联调设施补全；本仓改动（W6-a 收官 `task_inject`/`edit_body` 调试设施 + §G1-G6 + 契约/工程文档）已提交。遗留 = 四项 `候` 级延后件转出（端侧宿主离线补发 / 云端无终态 / 宿主 pendingDelivery 清账 / freezer FGS 加固）；on-device executor 空产出 = litertlm 0.16.0 NPU 栈 SDK 缺陷（R4 升 AAR 0.18.1 待拍板，已绕 Qwen3.5-2B 验收基准档，不归本 epic 修）。
