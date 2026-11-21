---
memo: todos
format: v3
epic: instant-sampling
---

# instant-sampling · 域内待办
- [~] [2026-10-17] (验收)(层:L2)(重:中) **T5** 验收收尾（进行中：goodshare 侧前置自检绿，真机联调待物理设备+goodhub 联调）：双仓 `flutter analyze` 0 issue + 全量测试绿 + 真机联调（含 Binder 路径：_async 终帧回注无 ANR；宿主退后台回程可达性 §7 第7条）+ 四态降级/只读不变/version 回传契约钉子齐绿。落点：— (src: instant-ai-sampling.md §7/§8 T5)

> 顺序纪律：T3 与 T1/T2 并行（接口约定=`pool` 字段先行对齐）；T4 随 T1/T3 同轮；T5 收尾。下一步=**T1**（memory.md 断点）。
