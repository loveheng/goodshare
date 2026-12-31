---
status: draft
updated: 2026-12-31
---

# app-debug-bridge 自动化测试框架接入

> SSOT：本文件 = 设计与范围唯一事实源。底座事实见 `context/archive/debug-bridge-e2e/memory.md`。

## 1. 背景与目标

native 版已接入 app-debug-bridge 0.5.2（T4.3b3：debugImplementation + `DebugBridgeWiring`，同介质截图端点），但既有自动化只有两类专项——AI 能力验收（`ai-e2e.sh`）与像素对拍（`pixel_compare.py`），缺少可复用的通用 UI 自动化用例框架。本 epic 目标：把桥的「结构化观测 + 按锚点操作」能力固化为三层自动化体系：

1. **P1 通用用例框架**（脚本侧，零 App 改动）：声明式步骤 + 断言原语 + 报告。
2. **P2 编排端点接线**（App 侧）：`capabilityRegistry` + 落定判据，打开 `/debug/plan`、`/debug/runs`。
3. **P3 用例资产**：既有验收面（E4 像素对拍 / 选择模式 / 设置与 MCP 冒烟）固化成用例。

## 2. 现状底座（2026-11-23 盘点）

| 组件 | 状态 |
| --- | --- |
| 桥依赖 + 装配 | `debugImplementation("com.appdebugbridge:app-debug-bridge:0.5.2")`（mavenLocal），`DebugBridgeWiring`（src/debug，release 空实现编译期剔除） |
| 动作面 | 13 动作（tap_node/set_text/navigate/scroll_until/long_press/ui_contains…）+ 4 路由白名单 |
| CLI | `scripts/agent-tools/debug-bridge.sh`（state/ui-tree/tap_text/wait_log/foreground/screenshot/discover/system-ui 全链） |
| 专项自动化 | `ai-e2e.sh`（AI 能力验收）+ `pixel_compare.py` + `baseline-capture.sh`（像素对拍） |
| 编排端点 | `capabilityRegistry` 未接线，`/debug/plan`、`/debug/runs` 回 501 |

## 3. 设计

### 3.1 P1 通用用例框架（scripts/e2e/ui-e2e.mjs + 壳）

- 本体 `scripts/e2e/ui-e2e.mjs`（Node，无第三方依赖）；壳 `scripts/agent-tools/ui-e2e.sh`（toolbox 登记制，头部 format v1，透传参数）。
- 用例形态：声明式步骤序列，单文件多用例：

  ```js
  // 用例 = { name, steps: [ {op, ...args}, ... ] }
  // 步骤 op：navigate / tap_text / tap_bounds / set_text / scroll_until / back / wait_log / sleep_ms
  // 断言 op：routeEquals / uiContains / uiNotContains / foregroundIs / screenshotDiff
  ```

- 断言原语语义：
  - `routeEquals <route>`：`currentNodeProvider` 侧 `/debug/state` 的 current route 比对。
  - `uiContains <锚点>`：`/debug/ui-tree` 按 key/label/text 子串查找（复用桥锚点语义，候选按置信度）。
  - `screenshotDiff <baseline.png> [--offset N]`：复用 `pixel_compare.py` 口径（底对齐交集对拍），超阈值判 FAIL。
  - `foregroundIs <package>`：防误触其他 app 的前台守卫。
- 执行模型：顺序执行；步骤失败即用例 FAIL（附 ui-tree/截图/logcat 摘录），继续下个用例；产出 `build/e2e/ui-e2e-report.json` + 终端 PASS/FAIL 表。
- 复用 `debug-bridge.sh` 的 discover（按包名发现 {package,port,token}）与 adb forward，不复制胶水。

### 3.2 P2 编排端点接线（native/app/src/debug）

`DebugBridgeWiring` 补四件：

- `CapabilityRegistry`：三级功能图（域→节点→capability），装配期 `configure{}.freeze()`；步骤走既有 `DebugActions` 动作名。
- `stateRevisionProvider` / `idlingProvider`：落定稳态判据（导航落定 + 后台任务空闲）。
- `runLifecycleListener`：run 终态 logcat 留痕。
- 契约约束：未注入端点回 501 语义不变；能力图只登记既有路由白名单内的节点，不放大 `navigate` 面。

### 3.3 P3 用例资产

| 用例组 | 内容 | 依赖 |
| --- | --- | --- |
| smoke-navigation | home↔settings 导航 + routeEquals + uiContains 冒烟 | P1 |
| e4-baseline | E4 各页基线对拍（复用 baseline-capture 基线帧 + screenshotDiff） | P1 |
| selection | 选择模式七动作语义冒烟（进入/批量置顶/退出清集） | P1/P2 |
| settings-mcp | 设置页开关翻转 + MCP 面冒烟 | P1 |

## 4. 验证口径

- P1/P3：装机 debug 包，`toolbox run ui-e2e --device <SERIAL>` 全绿 + 报告 JSON。
- P2：`:app` compile + debug 装机 `/debug/capabilities` 非空、`/debug/plan` 出路、`/debug/runs` 执行一例。
- 门禁：不强制进 pre-commit（真机依赖），保持 manual trigger。

## 5. 约束

- release 面零影响：全部 App 侧改动限 src/debug 变体。
- 脚本入 toolbox 登记制（`toolbox check`），不散落。
- 协议契约（端点/JSON/Bearer/501）冻结，与 Flutter 版桥一致。

## 6. 覆盖扩展（2026-11-24）

- **P0 落点能力**：`DebugRouteRegistry` 白名单由 4 扩到 9 路由（增 `update` / `taskQueue` / `recentDeleted` / `attachMigration` / `machine`）。SDK `navigate` 无参契约不变：参数化 `machine/{itemId}` 以哨兵 id 落点，只断言空态与路由模式；真数据路径另走详情页 ⋯「机器态」真实点击链。能力图同步补 5 节点与 9 条出边。
- **P1 页面内操作**：新增 `search-input-smoke`（首次使用 `set_text`，逐键实时查询 + 清空）、`mcp-panel-smoke`（指南折叠展开 + 复制 adb Toast，不翻转服务开关、不触碰令牌）、`detail-tag-smoke`（TagEditorSheet 打开/取消）、`settings-machine-switch-smoke`（开关翻转 → 详情页真入口 → 机器态 → 复原）。
- **P2 状态层**：新增 `workspace-tab-smoke` / `vault-smoke` / `add-sheet-smoke` 三例（均为 HomeShell 内部状态，靠 tab / 抽屉 / ＋ 点击而非 `navigate` 落点），另加 `secondary-pages-smoke` 验证 P0 五页直落。
- **锚点纪律**：搜索输入框 `testTag=search-input`，设置开关 `testTag=settings_switch_<标题>`，MCP 服务开关 `testTag=mcp_service_switch`；三处仅加语义标识，无视觉变更。
- **待验收**：真机未连接时只做静态门禁（编译 / 单测 / 用例装载 / 原语一致性）；`workspace` / `vault` / `add_sheet` 基线帧尚待采集，采集后给对应用例补 `pixelCompare` 断言。

## 7. SDK 0.5.4 适配（2026-11-24）

- **依赖**：主桥升 `com.appdebugbridge:app-debug-bridge:0.5.4`，compose 扩展保持 `0.5.0`（无 API 变更）；`contractVersion` 仍 `"1"`。升级前须先 `publishToMavenLocal` 发布新 AAR（本机原仅缓存 0.5.2/0.4.9，宿主坐标写 0.5.3/0.5.0 会解析失败）。
- **`backDispatcherProvider`**：宿主注入 `{ ComponentActivity.onBackPressedDispatcher }`，`back` 由 Compose `BackHandler` / `ModalBottomSheet` 优先消费；替代原手写 `CountDownLatch` + `NavController.popBackStack()` 拦截（该实现不关 BottomSheet，只能靠坐标点遮罩）。`add-sheet-smoke` 随之改回 `back` 关闭。
- **`paramBuilders`**：`machine/{itemId}` 从哨兵 id 迁到带参 builder，`navigate` 的 `itemId` 去掉 `page` 后原样透传；无参页面继续留在 `builders`，同名带参优先。
- **布尔硬过滤锚点**：`checked` / `editable` 进入 `ActionContract.LOCATORS`，`tap_node` / `set_text` / `wait_ui` / `ui_contains` 可用 `{"checked":false}` / `{"editable":true}`；Compose collector 0.5.0 把 `ToggleableState` 投影为 `checked`/`toggleState`。`settings-machine-switch` 用 checked 直接断言翻转，`search-input` 用 editable 定位输入框。
- **编排落定**：`navigate` 经 `/debug/plan` / `/debug/runs` 缺省注入 `expect.expectedNode = page`（直调 `/debug/action` 无此校验）；宿主 `currentNodeProvider` 已注入，落定走强判据。

## 8. SDK 0.5.7 + compose 0.5.1 适配（2026-12-31）

- **依赖**：主桥 `com.appdebugbridge:app-debug-bridge:0.5.7` + `app-debug-bridge-compose:0.5.1`（`contractVersion` 仍 `"1"`；升级前先 `publishToMavenLocal`）。
- **跨窗口语义采集**：`ComposeSemanticsCollector` 除主窗口外采集 Dialog/Popup 独立窗口语义树，节点 bounds 叠加窗口根视图屏幕偏移后仍为屏幕物理像素——`tap_node` / `/debug/ui-tree` / `tap_text` 均可见弹窗节点；弹窗类用例的 `tap_bounds` 物理坐标绕行可按需改回语义锚点（待真机复验）。
- **祖先可点击穿透**：`tap_node` / `long_press` 命中无自身动作句柄的标签/文本子节点时回退最近可点击祖先（回执 `ancestorFallback:true`）；`set_text` 不穿透。覆盖「label 与 clickable 分居内外层节点」的语义点击不可达。
- **多段输入定位**：新增 `focused` 投影+布尔锚点、`stableId` 精确锚点；同分焦点优先、候选不再截断 8 个（`matchIndex`/`matchCount` 覆盖全部候选）——多段编辑器 `set_text {"editable":true}` 默认落焦点段，或 `{"stableId":"compose:/..."}` / `index` 精确定位具体段。

## 9. 种子自举 + 弹窗语义化回迁（2026-12-31，A 批）

- **种子自举**：`ui-e2e.mjs` 开跑前默认执行 `ensureSeed()`（`--no-seed` 跳过 / `--seed-only` 单跑）：`ensureAppReady` 冷启就绪 → `ensureMcpService` 导航 MCP 页并按 `testTag=mcp_service_switch` 开启（UI 状态树驱动的 `checked` 断言）→ 调 `seed-ui-items.mjs`。种子脚本自动经 `adb run-as` 读取 `flutter.mcp_token`（不落盘不回显），文本种子走 MCP `add_item`，图片种子改走 debug 变体动作 `e2e_seed_image`（`DebugBridgeWiring` 内幂等生成 4×4 JPEG + 生产 `CollectCommand`，绕开跨进程 `file://` 权限与人类条目 AI 不可见/不可编辑门禁）。
- **弹窗用例语义化**：`add-sheet-smoke` / `detail-tag-smoke` / `media-fullscreen-smoke` / `vault-write-smoke` / `recycle-bin-smoke` / `block-capability-smoke` / `annotation-editor-smoke` 去除 `tap_bounds`/`systemContains`/`systemUi` 弹窗绕行，改 `uiContains`/`uiNotContains`（含多窗口根 `stableId=compose:/1|2`）与 `tap_node` 语义锚点；全屏查看器无语义节点，关闭保留物理点按。
- **真机验证发现并修复缺陷**：`DetailOverflowSheet` 的 `rememberCoroutineScope` 随溢出面板 `onDismiss` 离组被取消，导致删除确认、移入保险箱、AI 可见性等挂起动作在弹窗确认后不落库（旧 `[Hypothesis]` 详情删除确认钮不生效根因）；改为宿主 `DetailPage` 作用域传入，并补 `ConfirmDialogs` 取消时回收孤儿请求；`recycle-bin-smoke` / `vault-write-smoke` 语义化后真机通过。
- **Runner 修正**：`systemTap` 去掉 legacy 桥分支统一 adb 点按；`pixelCompare` 按 `native/baseline/manifest.jsonl` 的 `device` 比对当前 `get-serialno`，非采集设备（模拟器）自动 skip 并在 steps.evidence 留痕，真机仍强制对拍。
- **验证（emulator-5554）**：清数据模拟重装 → `--seed-only` 三种子自举成功；7 个弹窗/回收站/能力页/标注编辑器用例全部 PASS（`add-sheet-smoke` 仅像素基线按设备 skip）。
