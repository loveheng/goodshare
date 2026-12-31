---
status: active
updated: 2026-12-31
---

# E4 导航外围与安全域 · 行为清单（T4.15 抽取，2026-11-22）

> 源：ui-design §3/§4.4/§4.7（安全域与侧边栏设计口径）；behavior/e3-mcp-face §7-11（W6-a 消费端语义 SSOT）；Flutter 实然照录（白名单见 §11）。
> 抽屉/保险箱视面骨架已随 T4.3 落装（[e4-home.md](e4-home.md) §2/§3 active），本清单只登记 T4.15 增量面。
> 对应冻结契约：**无新增**（实现件为主）；W6-a 接缝 = ai-app-split.md §3.11.2 / goodhub `on-device-residency.md` §7（引擎侧 `ai/complete` 反向通道 E3 T3.6 已落，本件落 UI 消费端）。

## 1. 职责与契约面

- **侧边栏两路由落装**：最近删除 / AI 任务队列（抽屉三入口 T4.3 已接线，路由为空装配锚）。
- **保险箱门禁与安全域硬化**：门禁语义锚点、FLAG_SECURE 接线（Flutter 死代码 → 原生落装）、多任务卡品牌全遮、剪贴板敏感标记。
- **W6-a Pull 消费端**（E3 T3.12 清点归 E4 UI 面）：deferred 登记表持久化 + Pull 轮询 + `host/onDeviceTaskStatus` 投影状态机 + 生产者接线。
- **组合根装配增量**：启动清理（30 天）、OnDevice 消费 init。

## 2. 最近删除页（recent_deleted_page.dart 实然冻结）

- **职责**：保留期内恢复或手动彻底删除；**30 天启动自动物理清理**（见 §6 组合根）。
- **AppBar**：无返回箭头拍板完整形态——`automaticallyImplyLeading:false` + leading `×`（tooltip 关闭）pop + title「最近删除」。
- **数据面**：`handler.listDeleted()`（写动作全走命令层）；`RepoAutoReload` 对位 = 原生 `RepoReloadEffect`。
- **三态**：LoadingView / 空态 `EmptyStateView('没有可恢复的条目')` 居中 / 列表。
- **条目 tile**：leading `delete_outline`；title = preview（空 → 「（无文本内容）」，maxLines 1 ellipsis）；subtitle = `删除于 M-d HH:mm`（`deletedAt` null → 「已删除」，日两位补零）；trailing = `TextButton 恢复`（**无确认直接执行**）+ `IconButton delete_forever`（tooltip 彻底删除，二次确认）。
- **写动作薄出口（R1 失败必须被感知）**：成功 → success toast（已恢复 / 已彻底删除 / 已清空）；`ActionException` → error toast 弹原因；之后 reload。
- **彻底删除确认**：`confirmDialog('彻底删除这条？', '立即物理删除（含附件），不可恢复。', confirmText:'删除', danger)` → `DeleteForeverCommand`。
- **清空全部**（2026-10-05 拍板）：右下 `FAB.extended` 悬浮胶囊（danger `error` 底 / `onError` 前 / `clear_all` 图标 / 「清空全部（N）」）；**空表禁用**（opacity 0 + IgnorePointer）；确认弹窗 `('清空最近删除？', '将立即彻底删除全部 N 条，不可恢复。', '清空', danger)` → `purgeAllDeleted()`。
- **清空胶囊滚动隐显**：滚动方向天然驱动（`UserScrollNotification.direction != reverse` → 可见）——下滑（继续浏览）隐藏、上滑（回看）与静止显示；**无手写阈值防抖**；透明度动画 150ms（§10）。
- **对拍锚点**：无源测试（widget 面）→ 真机走查 + 结构断言；`RestoreCommand/DeleteForeverCommand/purgeAllDeleted` 镜像 = E1 既有向量。

## 3. AI 任务队列页（task_queue_page.dart 实然冻结）

- **职责**：端侧 AI 任务（OCR/转写/链接抓取/模板）状态可见 + 管理（启动/暂停/删除，删除**不删条目**）。
- **AppBar**：同款 `×` 关闭 + title「AI 任务队列」。
- **刷新面**：页面可见期间 **3s `Timer.periodic` 轮询**（任务状态变化不经过条目广播——`Repository` 只在条目变更时通知，故页面自轮询）+ `RefreshIndicator` 手动刷新（`AlwaysScrollableScrollPhysics`，空态也能拉起）；dispose 取消 timer。原生对位：`LaunchedEffect` while 页面在组合内 + `PullToRefreshBox`（VaultView 同款）。
- **空态**：`SizedBox(height:200)` 顶垫 + `EmptyStateView('暂无任务')`。
- **任务 tile**：title = `human_title`（空 → 「（无标题条目）」）；subtitle 三行 = ①`itemType · 任务名 · M-d HH:mm`（updated_at，月-日 时:分，日补零）②`原因：last_note`（非空时）③`条目 ${itemId 前 8 位}`；failed 且 note 非空 → bodySmall error 色。
- **状态语义色**（语义槽位，禁调色板字面量）：pending→等待/`outline`、processing→处理中/`primary`、paused→已暂停/`onSurfaceVariant`、completed→完成/`secondary`、failed→失败/`error`、cancelled→已取消/`outline`、未知→原样/`outline`。leading 图标：completed `check_circle_outline` / failed `error_outline` / processing `sync` / paused `pause_circle_outline` / 其余 `schedule_outlined`。
- **状态徽标**：圆角 md8 容器底色 = 语义色 alpha 0.12，字 `labelSmall` 同色。
- **操作菜单**（`PopupMenuButton` tooltip「任务操作」）：`pending` → 暂停；`paused/failed/cancelled` → 启动；**恒显** → 删除。
- **动作语义**：暂停仅对等待生效（processing 不打断）——失败 toast「只有「等待」中的任务能暂停」；启动把暂停/失败/已取消放回队列——失败「该任务当前状态无法启动」；删除二次确认 `('删除这个任务？', '仅从队列移除，不会删除对应条目。', '删除', danger)` →「已删除任务」。
- **任务名映射 `aiTaskActionLabel`**（队列页/待办条共用；ai-template.md §5 规约 4：不把 `template_apply:<uuid>` 裸串丢给用户；未知动作原样返回不造词）：null/空→`处理`；`template_apply:` 前缀→`模板处理`；transcribe 族→`转写`；`clip:` 前缀→`视频切片`；`ocr_and_extract`→`识别文字`；`classify_image`→`识别分类`；`scan_barcode`→`识别条码`；`analyze_text`→`分析文本`；`translate`（含 `translate:` 前缀）→`翻译`；`llm_summarize`→`摘要`；`llm_tags`→`提取关键词`；`extract_palette`→`主色提取`；`normalize_document`→`文档归一化`；`block_` 前缀→`块能力`。原生现状：**无此函数，随本件落装**（常量名以 :core Repository 实然为准）。
- **数据 API**：`repo.listTasks/pauseTask/resumeTask/deleteTask`（:core Repository 588-660 已有，镜像随 E1）。
- **对拍锚点**：无源测试（widget 面）→ 真机走查 + 结构断言；映射函数落 :app 镜像测试（原样返回钉 + 前缀族）。

## 4. 保险箱门禁与安全域（ui-design §4.4 + §3 接线口径）

- **门禁语义**：鉴权发生在**点侧边栏入口**处（不是进入后再验、不是勾选筛选框时验）。**V3 实然 = 无 biometric 直进**（`local_auth` 未引入，内容明文存本地——文档与 UI 如实表述不可让用户误以为已加密）；安全承诺文案 = 抽屉副题「不进备份、MCP 不可见」（已落 T4.3）。
- **裁决①（draft 待人工过目）**：ui-design §4.4「进入保险箱视图即默认打码（复用 PrivacyBlurOverlay）」**文档 ≠ 实现**——Flutter 实然 `PrivacyBlurOverlay` 仅挂 `MaterialApp.builder` 做**全局退后台遮罩**（含保险箱），保险箱视图内容**无**进入即打码（grep 全 lib 零 vault 打码调用）。**建议按实然冻结**（parity 基线；与 home_shell 2026-10-02 拍板「安全等级与普通页面一致」同源）；多任务卡防护已由全局遮罩 + 本件 FLAG_SECURE 硬化承担。
- **FLAG_SECURE 接线（修实现对齐）**：Flutter 实然 = `secure_window.dart` 类存在**零调用方**（ui-design §3 如实登记「尚无调用方」）；ui-design §3 设计口径 = 按「当前是否处于保险箱视图 + vaultContext 详情层数」判定，**禁绑 tab 索引**（tab 索引判据为 5-tab 时代遗产，现 vault 是「全部」tab 子态）。原生落装（todo 明示）：
  - **判定口径**：`vault 视面可见（vaultOnly 布尔）|| vault 条目详情在栈上（层数计数）`——任一为真即开启，全部归零才关闭；重复下发去重（状态未翻转不跨层调用）。
  - **详情层数计数**：原生无 vaultContext 路由参数，等价判定 = **详情页 `item.isVault`** 进出计数（`DetailPage.run()` 已有 `vctx = vaultContext || item.isVault` 同款判定，T4.9 落装）——比路由参数更准（从普通视图进入保险箱条目详情同样处于安全域）。
  - **实现**：Activity window `FLAG_SECURE` 增清（`WindowManager.LayoutParams.flags`）；通道口 = 原生直接函数调用（非 Flutter MethodChannel）。
  - **历史注记**：home_shell.dart:69 「保险箱不再屏蔽截图（2026-10-02 拍板）」为 5-tab VaultPage 时代遗产注释，现以 ui-design §3/§4.4 + T4.15 todo 口径为准；Flutter 死代码随双包冻结不修。
- **多任务卡鹦鹉螺全遮（非模糊）**：vault 可见（视面或 vault 详情）时滑入 Recents，App 缩略图**全屏替换为鹦鹉螺品牌图**（`NautilusGlyph`/`KnotIllustration`，T4.1 资产已迁移）——**非高斯模糊**（模糊仍有轮廓泄露；品牌全遮 =「保险箱关上了」仪式感）。实现与 FLAG_SECURE 同接线点：退后台（ON_STOP）且 vault 可见 → 全屏品牌罩层被系统快照 → RESUME 移除。边界注记（T4.1 直测）：ROM pause 瞬间快照 = 两包共同边界，硬化即本件。
- **剪贴板敏感标记**：保险箱语境（vault 视面/vault 条目详情）复制文本须打 `ClipDescription.EXTRA_IS_SENSITIVE`（Android 13+/API 33+，**低版本 no-op 照录**）——防输入法/剪贴板历史嗅探。复制面 = 详情页复制路径（RichBlockRender 代码块复制等 `LocalClipboardManager` 调用点收敛到统一 helper，按 vault 语境传敏感标记）。自洽说明照录：本 App 自身剪贴板收集链路读不到该标记文本 = **正确**（保险箱内容本就不该进明文库，隐私承诺补完非缺陷）。
- **对拍锚点**：无源测试 → 真机走查（进 vault → Recents 缩略图全遮/退出恢复可截；vault 详情同验；剪贴板标记 API 33+ 真机）。

### 4.1 真机 ROM 实证与裁决（2026-12-31，T4.15b/c 收口）

- **ColorOS 真机（PLQ110 / API 37）**：`VaultSecureGate` 执行 `window.addFlags(FLAG_SECURE)` 被 ROM WMS 过滤——应用日志 `before=81810100 after=81810100`（FLAG_SECURE 位未落）；`setRecentsScreenshotEnabled(false)` 同样无效。以 `input keycombination KEYCODE_POWER KEYCODE_VOLUME_DOWN` 触发系统级截图（非 adb screencap 通道）：截图 UI 正常落盘且内容为保险箱视图正文（非黑屏）；adb screencap 同样可采内容。
- **SurfaceView+setSecure avenue 试验与裁决**：保险箱态即时添置全屏透明 `SurfaceView.setSecure(true)`（`setZOrderOnTop`/`TRANSLUCENT`）——SurfaceFlinger 层表可见 `SurfaceView[...]`，但系统截图/Recents 仍透出下层 app window（透明 secure 层仅自身不入捕获，不遮 underlying window）；若改不透明 secure 层则物理屏遮挡保险箱 UI 不可用。**裁决：不做 SurfaceView 兜底（代码撤除）**；ColorOS 无应用级主动防截屏手段，边界记为 ROM 限制（标准 Android/模拟器 FLAG_SECURE 正常：screencap 主体全黑仅余手势条）。
- **Recents**：保险箱态直接 APP_SWITCH 可能命中 ColorOS pause 瞬间缓存帧（缩略图仍显示保险箱视图内容——既有「响应式罩层赢不了竞态」边界实证）；先 HOME 退后台待 `PrivacyBlurOverlay` 品牌罩层生效后再进 Recents，缩略图已为全遮（无内容泄露）。保留 FLAG_SECURE @ 标准 ROM + 品牌罩层兜底组合，ROM 级残余边界留档。
- **T4.15c 剪贴板**（模拟器 API 37，`clipboard_inspect` 调试探针）：保险箱条目代码块复制 → `hasClip=true sensitive=true extraKeys=[android.content.extra.IS_SENSITIVE] textLength=15`；普通视图「复制全文」对照 → `sensitive=false extraKeys=[]`（API 33+ 门控与统一出口 `VaultSecureGate.copyText` 实证）。

## 5. W6-a Pull 消费端（e3-mcp-face §7-11 + on_device_service.dart 逐字冻结）

> SSOT：ai-app-split.md §3.11.2 / goodhub `on-device-residency.md` §7；引擎侧反向通道 E3 已落（`McpEngine.reverseRequest`，快速失败：`onEventEmitter==null` → `McpRpcError(ERR_HOST_REJECTED,'宿主未连入…')`）。信封解包口径 = `{content:{text}}`（ToolRegistry.kt:80 同款）。

### 5.1 联合态回执解析（OnDeviceOutcome）

- 宿主 `ai/complete` 回程 `content.text` 判联合态：**须为含 `execution_mode:"deferred"` 键的 JSON 对象**才判 deferred——同步产出本身可能是 JSON（模型输出），**禁 JSON 嗅探误判**（decode 失败 → Immediate；非 Map 或键值非 "deferred" → Immediate）。
- deferred 回执缺 `task_id`（空/非 String）= **宿主契约违约，抛错显式暴露（禁静默降级）**。
- 字段宽容：`status` 非 String → `'queued'`；`expiry_ms` 非 num → `-1`（**不可作过期判据，以 status 为准**）。

### 5.2 Deferred 登记表（持久化）

- 存储：SharedPreferences 键 `on_device.deferred.v1` **逐字**（Flutter shared_preferences 自动加 `flutter.` 前缀 → 实际落盘 `flutter.on_device.deferred.v1`；原生 PrefsPort `PREFIX="flutter."` 同前缀——双包可同文件读，无需迁移）。值为 JSON 数组。
- 记录字段：`taskId/itemId/bodyMd5/instruction/createdAtMs/expiryAtMs`（`instruction` null → `''`）；**不存 input 全文**（宿主已持有请求载荷，本地只留可观测摘要）。
- 定位：宿主侧 WAL 是唯一任务事实，本表 = **消费端占位上下文**（App 重启续拉 + 结果归属 itemId + 时效 bodyMd5）。
- 脏数据兜底：load 解析失败 → `[DEGRADE] on_device_load_failed` **清表重建**（丢表不伤正确性，仅丢占位）。
- `registerDeferred(taskId,itemId,bodyMd5,instruction,expiryMs)`：宿主带 `expiry_ms>0` → `now+expiryMs`，否则 `now+24h`（本地兜底保质期与宿主缺省同源）；save + ensureTimer。
- `dropTask`：removeWhere，变化才 save + ensureTimer（用户忽略/手动取消——宿主 queued 撤销接口未开放，本地摘除后结果到达无人认领，宿主到期清账兜底）。
- `clearForDebug`：空表 no-op；**生产路径零调用**（Flutter 侧 debug 桥 task_clear 消费——原生无 debug 桥，API 保留，丢失点见 §9）。
- 查询面：`tasksForItem(itemId)`（页面占位恢复）、`tasksSnapshot()/eventsSnapshot()`（调试快照，环形事件日志 cap 10——broadcast 流无回放，迟接入观察者读不到历史）。

### 5.3 Pull 轮询纪律（No Active Polling）

- **触发面**：回前台拉一次 + 前台 **30s 周期**（`Timer.periodic` 对位 = 协程循环 + delay）；**退后台即停**（不占后台资源，无独立后台线程）。
- 生命周期挂接：`onResumed` {foreground=true; ensureTimer; pollOnce} / `onBackgrounded` {foreground=false; timer cancel}；init 幂等（`_inited` 门卫）。
- `init` 序：load → **pruneExpired 先于事件订阅就位**（重启后已过期任务直接收敛 failed 事件，防占位悬挂）→ 挂生命周期。
- `ensureTimer` 纪律：`foreground && tasks.isNotEmpty && timer==null` → 启动；`!foreground || tasks.isEmpty` → 取消。
- `pollOnce`：先 pruneExpired（`expiryAtMs<=now` → conclude failed「任务已过期」+ 摘登记）；targets = 未 inflight 任务；空表 return；**并发逐任务**（各任务独立，宿主侧 M5 身份过滤互不可见；单任务失败不影响其余）。

### 5.4 `host/onDeviceTaskStatus` 投影状态机（镜像测试核心）

逐任务 `{task_id}` 反向请求 → `content.text` JSON 投影 → status 分支：

| status | 语义 | 动作 |
|---|---|---|
| `pendingDelivery` / `delivered` | Pull 即交付（宿主 pendingDelivery 查询已置 delivered 并回结果） | `result` 非 String 或空 → 本轮跳过（产物未落账，理论不可达）；否则 **deliver**（§5.5） |
| `queued` / `running` | 在途 | **保持占位**（不摘登记） |
| `expired` | 宿主超保质期清账 | conclude failed「任务已过期（宿主超过保质期清账）」 |
| `failedExhausted` | 端侧推理失败重试超限 | conclude failed，`failReason` 非空 →「端侧推理失败（重试超限）：$failReason」否则「端侧推理失败（重试超限）」（毒丸可见不可恢复） |
| `not_found` | 宿主侧已清账 | conclude failed「任务不存在（宿主侧已清账）」 |
| 未知 | 契约外新状态 | **DEGRADE 留痕** `[DEGRADE] on_device_status_unknown status=… task=…`，保持占位 |

失败路径：桥返回 null（宿主未连入）→ **本轮跳过不摘登记，下轮重试**；投影解不出（text 缺/decode 败）→ 跳过；桥抛宿主错误帧（身份不可辨/桥超时）→ `[DEGRADE] on_device_poll_failed task=… code=… msg=…` 显式留痕不吞，下轮重试。inflight 集合防同任务并发轮询（add → finally remove）。

### 5.5 交付时效收敛（bodyMd5 比对）

- deliver：`readBodyMd5` 端口注入（组合根传 `repo.byId → bodyMd5(humanMd)`；服务**不读 Repository**——分层边界 + 测试可注入 fake）。
- `current == null` → 条目已删：**静默清账**（conclude 无事件——页面不存在事件无人消费）；`current != bodyMd5` → conclude **stale** 事件「条目正文已变化，分析结果已过期」；相等 → conclude **result** 事件。
- conclude = 摘登记 + save + ensureTimer + emit（event 非 null 时）。
- 事件面：result / failed / stale 三类（`OnDeviceTaskEvent`，含 taskId/itemId/result/reason）；UI 消费 = 详情灵感区结果卡/失败卡收敛。

### 5.6 生产者接线（详情灵感区 on-device 分支；item_detail_page.dart 实然）

- **门控**：灵感区即时摘要入口 `caps.onDeviceAsyncEnabled == true` → on-device 路径（`complete(instruction=kInstantSummarySystem, input=instantSummaryUserPrompt(条目,正文), allowDeferred=true)`）；false → 既有云端管线（`SummarizeCommand` + InstantTools.summarizeNowForUi 路径，T4.9 已落，**零变化**）。
- **Immediate（温热态）**：空文本 → 失败注记「宿主未产出内容」；与旧摘要相同 → 无变化态；异 → 预览态 + snack「已生成摘要，可一键采用或忽略」。
- **Deferred（冷态入池）**：`registerDeferred(bodyMd5(humanMd), instruction='即时摘要', expiryMs=回执 expiryMs)` + 占位态（deferred 徽标 + taskId 持 cancel 用）+ snack「已排队后台分析，结果自动回填」；取消 = `dropTask(taskId)`。
- **错误语义**：`OnDeviceHostUnavailable`（环境态：桥未就绪/宿主未连入——引擎侧快速失败 McpRpcError 映射）→ 失败注记，**与宿主侧失败（PlatformException error 帧）区分**，后者 → toast + 失败注记（降级显式可知，不静默吞）。
- **占位恢复**：页面打开时 `tasksForItem(itemId)` 恢复在途占位 + `events` 订阅收敛（onDeviceAsyncEnabled 且有在途任务时）。
- 原生落装位：`DetailInspiration`/`DetailPage` 即时摘要路径加分支出品（**caps 开关读 AiCapabilities.onDeviceAsyncEnabled，T4.6 设置页已有**）。

### 5.7 真机联调实证（2026-12-31，T4.15d 收口）

- **宿主侧补齐（goodhub 跨仓）**：`ai/complete` 回程信封原生迁移误写扁平 `content_type/text` → 修正为契约 `content:{type:"text",text}`（goodshare `extractText` 依赖 `content.text`）；`host/onDeviceTaskStatus` Binder 反向路由在 native 版悬空（SDK api.md §7.2 注记已明示后续包）→ 按 Flutter `forwardSupplyTaskStatus` 口径接线（M5 callerKey 过滤、not_found/queued/running/delivered/expired/failedExhausted 投影经 content.text 回程）；goodhub debug 源集补 `simulate_deferred_result` 动作供无模型环境走查交付分支。
- **goodshare 侧联调（emulator-5554，goodshare↔goodhub Binder 挂载）**：⚡即时摘要 → `ai/complete{allow_deferred:true}` 冷态回执 deferred → 占位「端侧后台分析中，结果自动回填」+ `flutter.on_device.deferred.v1` 持久化；前台 30s 周期实拉 `host/onDeviceTaskStatus`（queued，无 DEGRADE）；退后台 4s 零轮询（No Active Polling 实证）；回前台拉一次交付 → 摘要预览卡（忽略/采用）+ 登记表清零。
- **分支走查**：进程杀重启后详情占位恢复（登记表持久化）；交付前改条目正文 → Pull 收敛「条目正文已变化，分析结果已过期」（stale）；宿主进程重启（任务池清空）→ Pull 回 not_found 并清理本地登记。注：模拟器无端侧模型资产，结果写入走 goodhub 调试动作 `simulate_deferred_result`（引擎真实推理链见 T3.6 引擎侧验收）；宿主退后台被系统 CachedAppOptimizer 冻结时反向请求会悬挂（联调用 `unfreeze` 解冻，属已登记环境事实）。

## 6. 组合根装配增量（AppGraph.init 对位 main.dart 序）

- **启动清理**：main.dart:71 `await repo.purgeDeleted()`（预热数据库顺带物理清理超 30 天已删条目，`retentionMs` 缺省 30 天）——原生现缺，随本件补挂（Repository 同步函数，init 内直调）。
- **W6-a init**：消费服务 `init(readBodyMd5 = repo.byId → bodyMd5(humanMd))` + AppLifecycleHub 挂接（服务自挂 hub 单例流）。
- **桥端口适配**：`:core` 服务定义桥接口（`call(method, params): Map? `），:app 装配 `McpEngine.reverseRequest` 适配器（`McpRpcError ERR_HOST_REJECTED` → `OnDeviceHostUnavailable` 映射在适配层）。
- **FLAG_SECURE/全遮挂接**：`HomeShell vaultOnly` 翻转回调 + `DetailPage` isVault 进出 → VaultSecureGate（§4）；门卫单例挂 AppGraph 或独立单例（与 McpForeground 同级）。

## 7. 边界与怪点（quirk 实然照录）

1. **expiry_ms -1 不可作过期判据**（宿主未携带 = 无剩余保质期信息，以 status 为准）；本地兜底 24h 仅在登记时缺省。
2. **pendingDelivery 查询副作用**：宿主对 pendingDelivery 的 status 查询**已置 delivered 并回结果**——查询即交付（幂等语义，重复 poll 不双发事件：首次即摘登记）。
3. **result 空串跳过 ≠ 摘登记**：产物未落账理论不可达，防御分支保持占位下轮重试。
4. **条目已删静默清账无事件**（与 stale/failed 显式事件不同——事件流无消费方）。
5. **inflight 不阻断 pruneExpired**：过期清账在 pollOnce 头部跑，inflight 任务过期同样收敛（conclude 后 finally remove 的 inflight 键无害）。
6. **事件环形日志 cap 10**：超出丢最旧；仅供调试快照/e2e 断言，非 UI 数据源。
7. **FLAG_SECURE 与全局遮罩分工**：PrivacyBlurOverlay 只护主窗口（Sheet/Dialog 独立窗口视觉防护由 FLAG_SECURE 承担，PrivacyBlurOverlay.kt 注记）——两机制叠加非互替。
8. **3s 轮询仅页面可见期**（任务队列页本地 timer）；W6-a 30s 轮询仅前台期——两轮询生命周期不同源禁合并。

## 8. 对拍锚点

- **投影状态机镜像**：`test/on_device_service_test.dart`（283 行 15 用例，group×2）→ 逐用例 Kotlin 镜像（fake 桥 + fake prefs + fake clock；机械核对 expect 逐字段）——**验收硬项①**。
- 映射函数镜像：`aiTaskActionLabel` 未知原样钉 + 前缀族。
- 页面 widget 面：无源测试 → 结构断言（:app）+ 真机走查。
- **前后台切换真机走查 = 验收硬项②**：回前台拉一次（logcat 事件/登记变化）+ 前台 30s 周期 + 退后台停（No Active Polling：退后台后 logcat 无轮询痕迹）+ vault Recents 全遮/恢复 + FLAG_SECURE 防截屏两态。
- W6-a 接缝契约：ai-app-split.md §3.11.2 / on-device-residency.md §7（引擎侧 T3.6 已验，UI 侧本轮真机联调）。

## 9. 丢失点注记（shiguang 九项对号）

- **进程杀恢复**：登记表持久化可续拉（load + pruneExpired）；`vaultOnly` 视面态**不持久**（进程杀回普通列表，与 Flutter IndexedStack 态同构）；轮询 timer 不跨进程（回前台重建）。
- **权限态**：FLAG_SECURE 为窗口 flag 非运行时权限；EXTRA_IS_SENSITIVE API 33+（低版本 no-op 照录不报错）。
- **调试桥**：Flutter `debug_wiring.dart`（onDeviceTasks/onDeviceEvents 快照 + task_clear 清表）原生无 debug 桥 → 服务查询 API 保留，e2e 消费面挂 (候)。
- **IME/预测性返回**：N/A（两页无输入面；清空胶囊滚动隐显为方向驱动无阈值）。
- **多宿主并发**：inflight 防同任务并发；宿主侧身份过滤互不可见（引擎侧已落）。

## 10. 动效意图（逐字，禁现推）

- 清空胶囊透明度：`AnimatedOpacity 150ms`（隐显切换）。
- 列表刷新：M3 `RefreshIndicator` → 原生 `PullToRefreshBox`（VaultView 同款已落）。
- 状态徽标/弹窗/菜单：词汇表容器既有动效，无自绘新增。
- 多任务卡全遮为状态切换（无过渡动画——系统快照瞬间即得）。

## 11. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/pages/recent_deleted_page.dart`、`lib/pages/task_queue_page.dart`、`lib/pages/home_shell.dart`（抽屉/保险箱视图注释态）、`lib/pages/item_detail_page.dart`（仅 §5.6 生产者段 + aiTaskActionLabel + vaultContext 口径）、`lib/service/on_device_service.dart`、`lib/service/secure_window.dart`、`lib/service/foreground_task_init.dart`（通道分档注记）、`lib/ui/privacy_blur_overlay.dart`、`test/on_device_service_test.dart`。

## 12. 裁决与决策待过目项（draft → active 转正点）

| # | 事项 | AI 建议 |
|---|---|---|
| 1 | ui-design §4.4「进入保险箱视图即默认打码」文档 ≠ 实现 | **按实然冻结**（无 vault 内容打码；全局退后台遮罩已覆盖；安全等级与普通页面一致的 10-02 拍板同源） |
| 2 | FLAG_SECURE 接线（Flutter 零调用方） | **修实现对齐落装**（ui-design §3 设计口径 + todo 明示；判据 = vault 视面 + isVault 详情层数，禁绑 tab 索引） |
| 3 | W6-a 生产者接线范围 | **随本件落灵感区 on-device 分支**（无生产者则验收硬项②前后台切换走查无从触发；门控读既有 caps 开关） |
| 4 | EXTRA_IS_SENSITIVE 低版本行为 | API 33+ 生效，低版本 no-op 照录 |
| 5 | vaultContext 详情层数判定 | 原生 = `item.isVault` 进出计数（无路由参数；语义等价且覆盖「普通视图进保险箱条目」面） |
