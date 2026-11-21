---
dev-loop: memory
format: v1
epic: native-rewrite
---

# native-rewrite · goodshare 全量原生 Android 迁移

- [挂载] docs/design/native-rewrite-eval.md

## 目标
goodshare 由 Flutter 全量迁移原生 Android（Kotlin + Compose），不走 hybrid 中间态，单版本切换。AI 执行，主约束=验证对账与生态选型缺口，不是编码工时。

## 断点
- [断点] 下一步：E2 收官 ✓（T2.1~T2.10 全 [x]）——下一大节点 E3 MCP/goodhub（MCP server Kotlin 重写 + goodhub SDK 反射派发 + 工具清单对照），todos 未拆解待拆
- [2026-11-20] 评估完成并拍板：用户明确「不使用中间态、使用 AI 能力一步到位」，渐进/hybrid 路线否决；评估 SSOT 落盘 docs/design/native-rewrite-eval.md（§4 模块映射 / §5 生态缺口 / §6 E0~E5 阶段 / §7 在途工作改判 / §8 验收标准）。

## 显式决策
- [2026-11-20] 路线拍板：全量原生一步到位，无双轨并存期；Flutter 代码全量退役。评估稿结论（渐进路线）被用户推翻，以本决策为准。
- [2026-11-20] 主约束重排：AI 执行下编码工时退为次要项，风险第一公民=迁移后行为逐项等价的证据链（MCP 工具对照复用 goodhub #10 对照法；parity 以 docs/project/index.md 功能归属表为清单）。
- [2026-11-20] 在途工作改判：goodhub-local-plugin #9/#10 改在原生版上执行；#7/#8 随原生 MCP 面重写收口；ai-app-split 遗留四项 `候` 级延后件（freezer FGS/离线补发/云端无终态/pendingDelivery 清账；M1–M4 已收官）等以 Flutter 为前提的延后项随迁移改判到原生版落点，Flutter 侧冻结。
- [2026-11-21] 分支形态拍板：同仓分支 native-rewrite（自 main@bd62c47 切出）承载迁移，评估稿默认「另开新仓库」作废；工程形态承 goodTools/shiguang 先例 = 仓内独立 native/ 零 Flutter Gradle 工程先行（:core 禁进 Flutter android/ 根），E5 切换点提升仓根退役 Flutter 面。
- [2026-11-21] [SSOT 修正] schema v16 ➔ v23（lib/data/db.dart 实测 version: 23）＋ 数据选型 Room ➔ SQLDelight/OpenHelper 优先、不引入 Room（shiguang D4 先例：room_master_table 纠缠/Cursor 懒执行/WAL 池化回调三坑）；迁移硬约束改述=与 sqflite v23 现网库逐列对齐 + 新装≡升级全结构同构对拍。评估稿 §3/§4/§6/§8 与 todos E1 已同步改写。
- [2026-11-21] 三仓教训前置吸收：goodhub/goodTools/shiguang 的 native-migration 教训按 goodshare 架构过滤 15 条，落 lessons.md §native-rewrite 前置（E0 开工前必读）；AI 施工规程并入评估稿 §9（生成通道禁读 Flutter 实现体/黄金向量只读契约/边界向量人工确认语义）；像素基线采集前移 + R8 keep 预审计并入 E0。
- [2026-11-21] [SSOT 补记] markdown 媒体行通道拍板（T1.7 confirm 台账裁决，用户选 B）：:core 经 JNA 5.17.0 直连 rich_text Rust 核心（librich_text_uniffi 扁平 C-ABI rt_parse_to_json，与 Dart ffi.dart 同库同函数，解析语义单一事实源零漂移）；自持窄扫描器（方案 A）否决。查找序 RICH_TEXT_LIB→库名→兄弟仓 cargo 产物（gradle test 探测兜底）；E2/E3/E4 原生消费走同通道，勿另起解析实现。护城河/块校验两消费点的递归口径不对称（lostMediaUrls 顶层 only、findMediaRow 递归 Quote）属实然契约，禁统一。
- [2026-11-21] [SSOT 修正] T2.9 LiteRT-LM/GenieX 原生栈 ➔ 不接入（用户拍板 2026-11-21）：E2 范围摘除，评估 §6-3 同步改判；端侧 LLM 语义走宿主远程任务面（llm_summarize/llm_tags/template_apply 本就是远程集合），原生端侧无消费面。T2.8 sherpa ASR 走同源下载链（hf-mirror→运行期下载进 app 私有目录不入仓，真机冒烟为验收）。
- [2026-11-21] 双包并存对比策略（用户拍板）：线上包（v1.3.3 线上分发）继续承载既有接入链路（MCP 接入/接入指南/PC 桥口径不动）；原生版以 `.native` 后缀 +「拾贝 Native」标识并存真机，parity 双包直测对比。Flutter 构建断链（app_debug_bridge path 断链）**不修**——基线/参照用现成产物（已采 6 组基线帧来自 11-09 debug 变体：主干 UI 与线上包同源，且 debug 有桥可采帧；线上 release 无桥、本机 screencap 对 Flutter 恒黑，物理不可采）；构建链修复随 P5 切换点 Dart 桥退役统一收口（暂缓）。
