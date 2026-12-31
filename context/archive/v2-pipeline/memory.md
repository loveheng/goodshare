---
dev-loop: memory
format: v1
epic: v2-pipeline
total-merged: 1
last-merge: 2026-12-31
state: maintenance
---

# v2-pipeline · V2 离线双态 AI 管线（R1–R5）

- [挂载] docs/product/v2-requirements.md

## 结论块（收尾，2026-12-31）
- 范围收敛拍板：R1 串联摘要 + R2 打码落地，R3/R4/R5 砍除；D1 打码挂通用出口、D2 自动打标直接进 tags、D3 超长头部 1500 截断、D4 URL 自动摘要独立开关。
- P0/P1 收编：summaryMd 打码、get_item summary 契约、_prepareHead 头部清洗、summary_anchor schema v22、R8 proguard keep 修「模型未下载」误报；全量 780 绿。
- 后续演变：本地 litertlm 引擎 2026-10-14 由 ai-app-split M2 摘除，LLM 摘要走宿主远程任务；本 epic 无后续开发，维护态收尾。

## 断点
- [断点] 已完结：V2 管线 R1 串联摘要+R2 打码已落地并排障收编；本地 LLM 引擎已由 ai-app-split M2 摘除改宿主远程任务，本 epic 退役收尾
