---
dev-loop: memory
format: v1
epic: mcp-permission-ownership
total-merged: 0
last-merge: 2026-12-31
state: maintenance
---

# mcp-permission-ownership

- [挂载] docs/design/mcp-permission-ownership.md

## 结论块（收尾，2026-12-31）
- 方案 A 落地：权限定义权归 goodhub 宿主单源、插件仓纯 uses-permission 引用；五仓改造完成，机检定义声明全生态仅宿主一处命中；部署顺序硬约束（宿主先装）。
- 真机 3B161700Y0600000 全链路实证：四包齐装、定义主=goodhub、三插件 auto-mount、零 SecurityException/FATAL。
- 遗留（已落跨项目台账 ~/.agents/context/todos.md）：shiguang 非 prod flavor 仍 debug 签名/可能残留定义声明需其仓收口构建链；待用户日常使用复验。

## 断点
- [断点] 已完结：权限定义权归宿主单源治理闭环：五仓改造机检通过 + 真机四包全链路实证绿；遗留 shiguang 构建链已落跨项目台账
