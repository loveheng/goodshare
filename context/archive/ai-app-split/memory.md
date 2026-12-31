---
dev-loop: memory
format: v1
epic: ai-app-split
total-merged: 2
last-merge: 2026-12-31
state: maintenance
---

# ai-app-split · LLM 拆出至 AI 宿主 App

- [挂载] docs/design/ai-app-split.md

## 结论块（收尾，2026-12-31）
- 目标达成：M1 接缝三工具（claim/touch/apply）+ M2 拆 LiteRT 本地 LLM + M3 接缝扩展（sampling/SSE/ai_suggest_tags）+ M4 消费闭环 + W6-a 真机验收六项全绿（2026-11-08/09 收官）；宿主侧闭环归 goodhub。
- LLM 任务契约全保留（summarize/tags/block/template_apply 走宿主），goodshare 不再持有本地 LLM 引擎。
- 遗留四项 `候` 级延后件已转全局 todos（改判原生版落点）；on-device executor 空产出=litertlm 0.16.0 NPU 栈 SDK 缺陷，不归本 epic（R4 升 AAR 待拍板）。
- 契约/决策 SSOT：docs/design/ai-app-split.md。

## 断点
- [断点] 已完结：M1-M4 全完成 + W6-a 真机六项全绿（2026-11-08/09 收官）：LLM 任务拆至 goodhub 宿主，goodshare 不再持有本地 LLM；四项候级遗留转全局待办
