---
dev-loop: memory
format: v1
epic: debug-bridge-e2e
total-merged: 1
last-merge: 2026-12-31
state: maintenance
---

# debug-bridge-e2e

- [挂载] docs/design/debug-bridge-e2e.md

## 结论块（收尾，2026-12-31）
- 成果：ui-e2e 框架（scripts/e2e/ui-e2e.mjs + agent-tools/ui-e2e.sh；10 路由深度 7 页 + 5 gap 用例，真机 18/18 PASS）+ 调试桥 SDK 0.5.6 六类几何探针。
- 关键修复全部真机复验：InboxPage LazyGrid 索引错位、撤销 rebuildTick、格式面板单排横滚+右缘渐隐、文字不渲染隐藏端点修补、详情页 includeVault、首页最小驻留、键盘遮罩非 App bug 并回退 root imePadding、back 挂起 timeout 2 cat 护栏。
- SSOT 修正：格式面板点外即收/结构档选完即收；打字不收+切后台不收盘+panelOpen 随草稿持久化；详情分享直连系统分享。
- 遗留三项已转全局 todos（layout_audit 小目标裁决 / PdfToMdGoldenTest 2 例既有失败 / 空 todo 行双回车偶发）；pending-confirm 已全部核销。

## 断点
- [断点] 已完结：ui-e2e 框架+调试桥+关键修复全部收口（真机 18/18 PASS）；三项遗留转全局待办；pending-confirm 已核销
