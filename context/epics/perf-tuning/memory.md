---
dev-loop: memory
format: v1
epic: perf-tuning
total-merged: 0
last-merge: none
state: maintenance
---

# perf-tuning

- [挂载] docs/design/perf-tuning.md

## 结论

- 范围拍板（2026-12-31）：冷启动 BP / 列表滚动 / LIKE→FTS 三项主攻，预防性数据驱动；SSOT=挂载文档（基线表+修复记录全在，memory 不抄内容）。
- 度量体系：JVM 基准（`PERF_RUN=1` 门控 `*PerfTest`，不进 CI/pre-commit 门禁）+ `native/benchmark` Macrobenchmark 模块（connected 面禁用，见 lessons）+ APK 体积分项。
- T3-3 落地：复合排序索引 `idx_inbox_list_created(is_vault,is_deleted,created_at)`——分页 ≈22× / 深分页 ≈18× / LIKE 命中型 ≈18×；回归钉=查询计划断言（无 TEMP B-TREE）。
- FTS 改判：CJK 分词两难（unicode61 丢中缀 / trigram 两字词无索引收益）非干净 swap，万级+语义拍板后再评。
- 事故铁律：UTP 会 pm clear + 卸载 target 包——个人主装机禁 connected/instrumented 面；性能采集一律走 debug bridge（lessons 真机自动化节）。
- 余项转全局 todos：T2.1 真机基线补采（debug bridge 窗口）/ previewOf JNA 定谳 / T3-1 BP（待专用设备）。
- 复测口径：`PERF_RUN=1 ./gradlew :core:test --tests "*DbQueryPerfTest"`（同机同种子相对对照，绝对值不跨机比较）。

## 断点

- [断点] 已完结：度量体系建成（JVM 基准/Macrobenchmark 模块/体积分项）+ T3-3 复合索引修复落地（分页 ≈22×）+ FTS 改判与 UTP 事故铁律入 lessons；余项（真机基线补采/previewOf 定谳/BP）转全局待办待设备窗口
