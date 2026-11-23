---
status: active
updated: 2026-11-22
---

# E4 主干批 · MCP 网关页行为清单（T4.7 抽取，2026-11-22）

> 对应冻结契约：**无新增**（展示面——引擎/工具契约面已由 E3 golden 76 向量钉死，e3-mcp-face.md §7-12 双通道口径 SSOT）；视觉对账 = 像素基线 `mcp_S1`（数值面归 T4.3b3）。
> 生成通道（T4.7 Kotlin）只读本文 + e3-mcp-face.md §7-12（双通道口径）+ e4-theme-components.md。源参照 = `lib/pages/mcp_page.dart`（211 行）+ :app `McpController.kt`（已落，实然照录）——Flutter 侧禁读。

## 1. 拆解修正注记

- **入口 = 设置页长按「关于」调试 BottomSheet**（2026-10-15 拍板，非常规设置树——ui-design §5「MCP 网关组在设置树首」文档滞后，e4-settings §1 已修正）。本节点 = McpPage 落装 + 调试 sheet「MCP 调试服务」项从 Toast 锚改路由跳转（Routes.MCP 已留）。
- **双通道口径**（T3.9 指南已对数）：页内指南文案「唯一接入途径，仅内部调试用」照录；Binder 主机制不进页内展示面；页内「可用工具」列 3 样例工具（list_items/get_item/add_item）照录——44 工具全量数不在页内。
- Flutter `ValueKey` 调试桥锚 3 件（mcp-service-switch/mcp-token-reveal/mcp-token-value，ai-e2e-pilot 自动化消费）→ 原生无等价桥面，**丢（丢失点注记）**，Compose testTag 不落。
- **[SSOT 修正] 桌面 USB 接入通道方向：reverse ➔ forward（2026-11-22 实证）**——T3.9 对数文档与页内文案原为 `adb forward tcp:8765 tcp:8765`，实证两缺陷：①方向错误（reverse = 设备侧 adbd 监听并转发至宿主，桌面→设备应为 forward）；②互斥（adbd 占设备 8765 → app 服务 bind EADDRINUSE 启动失败）。实证链：服务运行后 `adb forward` 双探针过（带 token HTTP 200 initialize 帧/无 token 401），reverse 报 cannot bind listener。mcp-integration.md 与页内文案三处同步改写（线上包 Dart server 绑 *:8765 同互斥，缺陷随双包并存期冻结不修）。

## 2. 页面结构与状态

- **路由页①**：× 显式关闭（tooltip「关闭」）+ 系统返回；AppBar title「MCP 服务」；ListView padding 12；节间 Divider(height 24)。
- **开关行**：title「启用 MCP 服务」；subtitle = running ? 「运行中 · 端口 8765」 : 「未运行（前台服务保活，可切后台）」；value = running；busy（在途）禁再点。onChanged → busy 置位 → **IO 线程** enable()/disable()（:app McpController 同步阻塞——ForegroundCoordinator.acquire 通知「拾贝 · MCP 服务运行中」+ McpHttpServer(8765) start + `mcp_enabled` 持久化）→ busy 复位；enable 返回 error → Toast ERROR「MCP 服务启动失败：{err}」。
- **lastError 非空** → error 色红字（horizontal 16 vertical 4）。
- **调试端点 tile**：usb icon；title「调试端点（仅 loopback，不对外暴露）」；subtitle 双行「{endpoint}\n手机连电脑后执行：adb forward tcp:8765 tcp:8765」（endpoint = `http://127.0.0.1:8765/mcp`）；trailing copy → 剪贴板 `adb forward tcp:8765 tcp:8765` + Toast SUCCESS「adb 命令 已复制」。
- **访问令牌 tile**：key icon；title「访问令牌（X-Api-Key）」；subtitle = showToken ? token 明文 : 「••••••••••••（点击右侧显示）」；trailing 三钮：①visibility/visibility_off 切换（页内 state，不持久化）②copy token + Toast SUCCESS「令牌 已复制」③refresh → `ConfirmDialogs.ask(title「重新生成令牌？」, content「已配置的桌面客户端需要更新 token 才能继续访问。」, confirmText「重新生成」)` → regenerateToken()（`mcp_token` 24hex 持久化，旧令牌立即失效）。
- **指南 ExpansionTile**（默认展开；help icon **橘红 primary**（基线帧权威）+ title「桌面 AI 客户端接入指南」+ 展开 chevron）三节（title w600 + body monospace 12.5sp height1.4）：
  1. 「1. USB 方式（唯一接入途径，仅内部调试用）」正文四行（loopback/局域网不可达/adb forward/桌面访问地址）——无 copy。
  2. 「2. stdio 型客户端（Claude Desktop / ZCode 等）」正文 = stdio-bridge.mjs 配置 JSON（GOODSHARE_URL/GOODSHARE_TOKEN 占位）——**带 copy 钮**（复制 JSON 全文）。
  3. 「可用工具」三行样例（list_items/get_item/add_item 各一句话）——无 copy。

## 3. 对拍锚点

- 像素基线 `mcp_S1`（图形区：×/开关/图标行 ≤0.5%+抗锯齿掩膜；指南 monospace 文字区结构断言）；数值对拍归 T4.3b3。
- 行为断言：开关起停真机（前台服务通知 + HTTP 8765 起停）+ **冷启自动恢复（restoreIfNeeded）真机走查 = 验收硬项**（开→杀进程→冷启→服务自动拉起）/token 重生成确认弹窗/reveal 掩码切换/copy 三件 Toast。
- 源测试：无 page widget 测试（照录）；MCP 引擎面 E3 golden 钉。

## 4. 丢失点注记（shiguang 九项对号）

- ValueKey 调试桥锚 3 件（§1，丢）。
- 剪贴板无 EXTRA_IS_SENSITIVE（token 复制）——T4.15 剪贴板硬化统一处理，本页照实然平移。
- 进程杀恢复：`mcp_enabled`/`mcp_token` SharedPreferences 持久化（restoreIfNeeded 冷启拉起）；showToken/busy 页内态不持久化。
- IME：无输入框。
- 无障碍：trailing 钮 contentDescription（显示令牌/复制令牌/重新生成令牌/复制 adb 命令/复制配置）。

## 5. 动效意图（逐字）

| 项 | 参数 |
|---|---|
| ExpansionTile 展开/收起 | Flutter 默认动画（300ms ease）——Compose 对位 AnimatedVisibility 默认/expandVertically，不定制 |
| 转场 | MaterialPageRoute 默认 → navigation-compose 默认同源 |
| 其它 | 无自定义曲线（实然照录） |

## 6. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/pages/mcp_page.dart`（全量）、:app `McpController.kt`（原生已落实然）、`native/baseline/frames/mcp_S1.png`。
