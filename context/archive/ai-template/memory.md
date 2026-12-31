---
dev-loop: memory
format: v1
epic: ai-template
total-merged: 0
last-merge: 2026-12-31
state: maintenance
---

# ai-template · 内容生产模板（AI 托管 + 人类/AI 双视图）

- [挂载] docs/design/ai-template.md

## 结论块（收尾，2026-12-31）
- P1/P2 完成：模板数据模型 v23（templates 表 + inbox_items 三列）+ MCP CRUD/skill resource/只读预览页；template_apply 只追加结构保证、授权主体门禁、入队互斥、详情页呈现规约四条；验证 analyze 0 + 816 全过。
- 关键裁决（SSOT docs/design/ai-template.md）：模板管理权归 AI/人类只读有意不对称；模板 CRUD 不经命令协议；template_output 与 summary_md 语义分离、只追加不改原文。
- 遗留 P3（宿主侧真机验收归 goodhub 账本）已转全局待办；Flutter 面 2026-11-23 退役，维护态收尾。

## 断点
- [断点] 已完结：P1/P2 完成（模板数据模型+双视图+MCP CRUD+template_apply 只追加链路）；P3 宿主侧验收转全局待办；Flutter 面退役
