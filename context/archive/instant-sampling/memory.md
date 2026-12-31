---
dev-loop: memory
format: v1
epic: instant-sampling
total-merged: 0
last-merge: 2026-12-31
state: maintenance
---

# instant-sampling · 即时 AI 摘要（sampling 消费产品化一期）

- [挂载] docs/design/instant-ai-sampling.md

## 结论块（收尾，2026-12-31）
- 拍板 D1 一期仅即时摘要 / D2 instant 独立配额池 60 次每 60min / D3 maxTokens 1024 硬顶 / D4 采用确认卡落库（expected_version，human-ai 对称）。
- T1 完成：AiSamplingProxy（single-flight/4000 字符截断/TTFT 30s 超时/降级映射）+ ai_summarize_now + bodyMd5 收编；契约回写 ai-app-split.md §3.11；后续 T2 UI 即时入口/T3 配额分池/T4 契约回写已回流 done。
- 消费面随原生版延续（DetailInspiration.kt / InstantSummaryController.kt）；Flutter 侧无后续开发，维护态收尾。

## 断点
- [断点] 已完结：T1-T4 全完成（代理面/UI 即时入口/配额分池/契约回写）；消费面随原生版延续（DetailInspiration/InstantSummaryController）
