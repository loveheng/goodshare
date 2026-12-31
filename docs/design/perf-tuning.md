---
status: active
updated: 2026-12-31
---

# 性能调优（perf-tuning）

> 性能调优 epic 的方法与基线 SSOT：范围裁决、基线度量体系、基线数据表、热点裁决与修复记录。过程日志归 `context/epics/perf-tuning/`，本文件只留现行事实。

> **数据事故留痕（2026-12-31）**：本轮曾发生真机 connected 测试触发 UTP 对本 app `pm clear` + 测后卸载（详见 lessons device-connected-utp）。若当时配置过 S3 备份，可重装 app 后经设置页备份区块恢复（全量替换恢复，配置四元组见仓库 `.env` R2_* 键）。回归规则：个人主装机严禁 connected/instrumented 面。

## 范围（拍板 2026-12-31）

预防性优化（无体感痛点），数据驱动——先建基线、数据定热点、再修复。三项主攻：

1. **冷启动**：Application → AppGraph 装配 → DB 就绪 → 首屏渲染全链路；Baseline Profile 为明牌项——项目当前无 baseline profile / profileinstaller（`native/app/build.gradle.kts` 实然），Compose 首启全 JIT 解释执行。
2. **列表滚动**：InboxPage 双列表滚动帧稳定性；已知嫌疑=「有标注」角标按文件 stat IO 判定（主线程 IO 是典型 jank 源，Flutter 面遗留挂账的原生对位待核）。
3. **LIKE→FTS**：搜索查询链路（AppDb 单连接 WAL 口径）；FTS5 虚表对照裁决是否值当落地（千条级 LIKE 无感、万条级差距显现，是否达阈值由数据裁决）。

降为顺手记录（不做专项）：内存占用、MCP 服务响应、APK 体积——基线采集时各记一次数字即可。不在本轮范围：解析移出主线程、长音源 VAD 溢出（转写域挂账保留在 `context/todos.md`）。

## 基线度量体系（三层）

| 层 | 度量对象 | 落点 | 运行口径 |
|---|---|---|---|
| JVM 基准 | DB 查询（1k/10k 种子：list_items 分页 / LIKE 搜索 / FTS5 对照）、McpHttpServer 工具调用往返 | `native/core` `native/app` test 源集，`*PerfTest.kt` | `PERF_RUN=1` 环境变量门控默认 skip，不进 pre-commit/CI 门禁；预热 N 次 + 测 M 次取 p50/p95，不引 JMH；同机同种子相对对照，绝对值不跨机比较 |
| 真机基准（最终验收位） | 冷启动 TTID/TTI、滚动帧耗时与 jank 计数、BaselineProfile 生成 | `native/benchmark` 模块（androidx Macrobenchmark） | 验收窗口真机跑；维护成本过高则降级 debug bridge（8768）+ logcat 采集 |
| 产物体积 | release APK 体积与 dex/resources/libs 分项 | `assembleRelease` 产物 | 立项采一次、修复后复测 |

JVM 计时（sqlite-jdbc）与真机 framework SQLite（AppDb 单连接 WAL）方向可比、绝对值不可比——结论只基于同机对照。

## 基线数据（同机同口径，修复前后对比用）

> 表随采集逐行回填；环境列注明设备/构建变体/日期。

| 指标 | 环境 | 数值 | 日期 | 备注 |
|---|---|---|---|---|
| JVM DB：list 分页 limit=50（n=1k） | dev JVM / sqlite-jdbc 3.46.1.0 | p50 6.9ms / p95 11.1ms | 2026-12-31 | ORDER BY created_at 无索引全表排序嫌疑 |
| JVM DB：list 分页 limit=50（n=10k） | 同上 | p50 31.2ms / p95 36.0ms | 2026-12-31 | 随行数线性放大 |
| JVM DB：list 深分页 offset≈末页（n=10k） | 同上 | p50 41.4ms / p95 43.8ms | 2026-12-31 | |
| JVM DB：LIKE 搜索「会议」（n=1k） | 同上 | p50 5.5ms / p95 6.4ms | 2026-12-31 | filters() 四列 `%q%` |
| JVM DB：LIKE 搜索「会议」（n=10k） | 同上 | p50 30.3ms / p95 32.0ms | 2026-12-31 | |
| JVM DB：LIKE 无结果词（n=10k） | 同上 | p50 12.2ms / p95 13.1ms | 2026-12-31 | 全表扫描 worst case |
| JVM DB：byId 单读（n=10k） | 同上 | p50 0.16ms / p95 0.25ms | 2026-12-31 | id UNIQUE 索引 |
| JVM DB：FTS5 MATCH+join（n=10k） | 同上 | p50 0.23ms / p95 0.29ms | 2026-12-31 | **vs LIKE 30.3ms ≈ 134×** |
| JVM DB：FTS5 无结果词（n=10k） | 同上 | p50 0.05ms / p95 0.09ms | 2026-12-31 | |
| MCP 往返：list_items limit=50（n=1k） | dev JVM 本地环回（新连接每请求） | p50 36.2ms / p95 53.4ms | 2026-12-31 | 裸查询 5.5ms + previewOf rich_text 逐条 JNA ≈30ms 为主要增量 |
| MCP 往返：get_item（n=1k） | 同上 | p50 3.1ms / p95 4.2ms | 2026-12-31 | |
| JVM DB：list 分页 limit=50（n=10k）**修复后** | 同上 | p50 1.4ms / p95 2.2ms | 2026-12-31 | T3-3 复合索引落地，≈22× |
| JVM DB：list 深分页 offset≈末页（n=10k）**修复后** | 同上 | p50 2.3ms / p95 6.6ms | 2026-12-31 | ≈18× |
| JVM DB：LIKE 搜索「会议」（n=10k）**修复后** | 同上 | p50 1.7ms / p95 2.6ms | 2026-12-31 | 复合索引序扫描+LIMIT 早停连带收益，≈18× |
| APK 体积（release / R8 / arm64 纯净，1.3.3+8071） | dev 构建 | 92.3 MB（lib 74.6 / dex 8.9 / assets 7.4 / arsc 1.0） | 2026-12-31 | 81% 为原生库：onnxruntime 21.2 + translate_jni 15.6 + ML Kit OCR 族 25.8 + sherpa 8.9 等——离线能力产品语义，非代码裁剪面 |
| 真机：冷启动 TTID / 滚动 jank / 内存 | PLQ110（debug bridge 降级口径，待验收窗口） | 待采 | — | T1.3/T2.1；connected 面禁用（UTP pm clear 事故，lessons device-connected-utp） |

## 热点候选池（是否真热点由基线裁决）

- ~~JVM list 分页 30ms @10k（created_at 无索引全表排序）~~——**已修复**（T3-3 复合索引，见修复记录）
- LIKE `'%x%'` vs FTS5（层 L2）——**评估改判（2026-12-31）**：JVM 对照 134× 属 token 语义对照；CJK 落地有两难（unicode61 分词丢中缀命中 / trigram 保子串但两字词——中文主流查询——用不上索引），**非干净 swap**，降级为「万级数据量且接受分词语义取舍后再评估」
- previewOf rich_text 逐条 JNA 解析（MCP list_items 36ms 中占 ≈30ms；列表 UI 卡片路径同源嫌疑，层 L3，待真机帧数据定谳）
- Baseline Profile 缺失（层 L1，启动路径明牌项；生成通道暂缺——见修复记录 T3-1）

## 修复记录

- **[T3-3 2026-12-31] 列表复合排序索引** `idx_inbox_list_created(is_vault, is_deleted, created_at)`（GoodshareSchema createAll + onSameVersion 幂等 ensure，native 收敛增量口径同 T1.2、Dart 侧冻结；回归钉=GoodshareSchemaTest 查询计划断言「无 TEMP B-TREE」+ ensure 收敛测试 + golden 对拍增量）：list 分页 @10k 31.2ms→1.4ms（≈22×）、深分页 41.4ms→2.3ms（≈18×）、LIKE 命中型搜索连带 30.3ms→1.7ms。单列 created_at 索引曾被等值索引 idx_inbox_vault 抢选（EXPLAIN 实测），复合索引严格占优。
- **[T3-3 附记] FTS 评估改判**：见热点候选池。
- **[T3-2 关账] 角标 stat IO**：原生 `hasAnnotations` 零调用方（Flutter 时代挂账未对位到原生），`loadAnnotationCount` 已是 Dispatchers.IO 异步且属详情页工作流轨——原生列表滚动路径无此热点。
- **[T3-1 暂缓] Baseline Profile**：生成依赖 macrobenchmark connected 面，而 UTP 会 pm clear target 包 + 测后卸载（2026-12-31 事故实录，lessons device-connected-utp）——个人主装机禁跑，待专用测试设备或降级通道评估。

## 验收口径

- 基线表回填完整（指标 × 环境 × 数值 × 日期）
- 每项修复：自动化测试先行（JVM 单测优先，尽量少 adb——真机仅最终验收位）→ 修复前后同口径对比 → `cd native && ./gradlew :core:test :app:test` 通过
- 真机面（启动 / 滚动 / BaselineProfile）最终验收在真机窗口完成
