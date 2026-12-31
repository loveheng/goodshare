---
dev-loop: memory
format: v1
epic: goodhub-local-plugin
total-merged: 1
last-merge: 2026-12-31
state: maintenance
---

# goodhub-local-plugin · goodshare 本地 Binder 插件改造

- [挂载] docs/design/goodhub-local-plugin.md

## 结论块（收尾，2026-12-31）
- 目标落地：MCP 收敛 loopback 内部调试（设置入口=长按关于分区调试手势）；主机制改 goodhub 本地 Binder 插件；DP1 headless FlutterEngine / DP2 HTTP 回退 / DP3 PoC 核销。
- 改造清单 #1~#10 全闭环：#6 SDK 0.2.0 接入（删自拷 AIDL、Dart-bridge 接管）、#7 PC 桥/#8 接入指南/#9 同签名门禁/#10 真机联调于 2026-11-21 随 native-rewrite T3.8/T3.9/T3.11 实测通过；同签名协调见 same_sign_coord.md。
- 原生版唯一工程后 Flutter 侧冻结，无遗留待办。

## 断点
- [断点] 已完结：本地 Binder 插件改造 #1~#10 全闭环（#6 SDK 0.2.0/#7 PC 桥/#8 指南/#9 同签名门禁/#10 真机联调 2026-11-21 实测）；原生版接管
