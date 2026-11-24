---
dev-loop: devlog
format: v1
epic: debug-bridge-e2e
total-merged: 0
last-merge: none
---

（开发过程日志按行追加：[变更]/[验证]/[note]/[SSOT 修正]；≥5 条自动归并进 memory.md——dev-loop §2）
- [2026-11-23] [变更]: 框架接入：scripts/e2e/ui-e2e.mjs 本体（声明式步骤+断言原语 routeEquals/uiContains/foregroundIs/pixelCompare+JSON 报告）+ agent-tools/ui-e2e.sh 壳（toolbox 池）；DebugBridgeWiring 补 debugNodeProvider(ComposeSemanticsCollector)+capabilityRegistry(goodshare 四节点能力图)+back 宿主拦截委派 NavController(库 findActivity 取不到 Activity 实证)+stateRevision/idling/runLifecycle；ui-cases 三用例落地（e4-baseline 0.5352%>0.5 边界漂移登记重采）；debug-bridge.sh discover grep 修 '[debug-bridge]' 字面量不匹配原生 tag
- [2026-11-23] [验证]: toolbox run ui-e2e --device 3B161700Y0600000 → smoke-navigation/mcp-smoke PASS，:app assembleDebug 绿，/debug/capabilities full+plan(targetNodeId)+run COMPLETED 实证
- [2026-11-23] [变更]: 三项待办清账：①back 挂起归因=CLI action 无参读 stdin 阻塞于 Node execFile 永闭管道，修 timeout 护栏 ②e4-baseline=基线重采（旧 Flutter 基线归档 archive-flutter-1121）+pixel_compare 同尺寸直拍分支 ③selection-smoke 落地=长按语义标定+锚点 text 兼容 label+wait_ui 轮询原语
- [2026-11-23] [验证]: toolbox run ui-e2e --case all → 5/5 PASS（back-repro/e4-baseline/mcp-smoke/selection-smoke/smoke-navigation）
- [2026-11-24] [变更]: 覆盖扩展至 search/editor/selection 动作组：search-smoke（路由+空态锚+search_S1 基线对拍）PASS；editor-smoke 落地（tap 卡片开 home 内编辑面板→保存锚→tap_node label 收起→回基态；detail/{itemId} 路由非卡片入口）；selection-smoke 补置顶批动作断言。全量回归逮真崩溃：InboxPage.kt:219 IndexOutOfBounds——置顶迁移条目时 LazyGrid count(旧快照)×lambda(新快照) 错位，修=items List 重载+id 稳定 key；框架补 navigate 落定校验（跨用例起始页解耦）
- [2026-11-24] [验证]: toolbox run ui-e2e --case all → 7/7 PASS（back-repro/e4-baseline/editor-smoke/mcp-smoke/search-smoke/selection-smoke/smoke-navigation）
- [2026-11-24] [变更]: 覆盖率扩展收官：①挂载 SettingsPage 真身（AppNav SETTINGS 装配锚，T4.6 欠账清）②settings-smoke（AI 模式/端侧翻译锚+settings_S1 基线对拍）PASS ③settings-subpages-smoke（swipe 滚动定位附件迁移入口→tap_text 进子页→空态断言→back）PASS。页面覆盖 10 路由深度 6 页（home/mcp/search/editor/selection/settings）+落点若干；注意 swipe/scroll_until 语义滚动在纯 Compose 无 ScrollView 容器页不可用（no_scrollable），用 pointer swipe dy 负值替代
- [2026-11-24] [验证]: toolbox run ui-e2e --case all → 9/9 PASS（含新增 settings-smoke/settings-subpages-smoke）
- [2026-11-24] [变更]: 吃进 0.5.2 桥增强改造框架：①uiContains/uiNotContains 改走原生 ui_contains 单请求断言，混合策略=AAR 未命中时客户端 treeFindAll label 兜底复检（装机 0.5.2 text 锚点无 label fallback，实证缺口）②wait_ui 改调 AAR 原生语义轮询（服务端 100ms 步进），装机版未注册该动作（unknown_action）自动回退客户端轮询 ③tap_text 维持指针口径——semantics click 与指针 tap 行为不等价（卡片文本节点：semantics→详情页/指针→编辑面板，实证），语义 click 留显式 action tap_node。scroll_until 纯 Compose 页仍 no_scrollable（语义手势通道需宿主投影实现 performScroll，compose 0.4.9 未实现），维持 pointer swipe
- [2026-11-24] [验证]: toolbox run ui-e2e --case all → 9/9 PASS（框架改造后）
- [2026-11-24] [变更]: SDK 0.5.2 补发消化完成：①源码核实 wait_ui 注册+ui_contains label 兜底均在 commit e942da2，重发 mavenLocal 后装机实证——wait_ui 进 available（17ms 命中）、ui_contains 命中 label-only 撤销节点 ②逮到 CLI 坐标口径 bug：debug-bridge.sh tap_text/tap_bounds 把语义 bounds（物理像素，AI_INTEGRATION §5 契约）再 ×3.5 dpr——Flutter 期逻辑坐标遗留，坐标打飞到底栏/输入框；修复=物理坐标直用 ③按真实行为重构用例：detail-smoke 新增（卡片 tap→detail/{itemId}，深度覆盖+1 达 7 页）、editor-smoke 改口径（速记面板入口=记点什么…输入框而非卡片）
- [2026-11-24] [验证]: toolbox run ui-e2e --case all → 10/10 PASS（含 detail-smoke 新用例）
