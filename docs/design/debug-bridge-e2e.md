---
status: draft
updated: 2026-11-23
---

# app-debug-bridge 自动化测试框架接入

> SSOT：本文件 = 设计与范围唯一事实源。底座事实见 `context/epics/debug-bridge-e2e/memory.md`。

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
