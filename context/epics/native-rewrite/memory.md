---
dev-loop: memory
format: v1
epic: native-rewrite
---

# native-rewrite · goodshare 全量原生 Android 迁移

- [挂载] docs/design/native-rewrite-eval.md（评估 SSOT）

## 目标
goodshare 由 Flutter 全量迁移原生 Android（Kotlin + Compose），不走 hybrid 中间态，单版本切换。AI 执行，主约束=验证对账与生态选型缺口，不是编码工时。

## 断点
- [断点] 下一步：E0 动工——决策记录首个 commit（评估稿+epic 三件套+lessons 前置节+docs/README 登记）→ 仓内独立 native/ 零 Flutter Gradle 工程初始化（PoC 先行：单文件+测试验证管线）+ 行为清单抽取通道 + 像素基线采集前移 + R8 keep 预审计；前置件=在途 epic 改判标注（goodhub-local-plugin #7~#10 / ai-app-split 候级件）
- [2026-11-20] 评估完成并拍板：用户明确「不使用中间态、使用 AI 能力一步到位」，渐进/hybrid 路线否决；评估 SSOT 落盘 docs/design/native-rewrite-eval.md（§4 模块映射 / §5 生态缺口 / §6 E0~E5 阶段 / §7 在途工作改判 / §8 验收标准）。

## 显式决策
- [2026-11-20] 路线拍板：全量原生一步到位，无双轨并存期；Flutter 代码全量退役。评估稿结论（渐进路线）被用户推翻，以本决策为准。
- [2026-11-20] 主约束重排：AI 执行下编码工时退为次要项，风险第一公民=迁移后行为逐项等价的证据链（MCP 工具对照复用 goodhub #10 对照法；parity 以 docs/project/index.md 功能归属表为清单）。
- [2026-11-20] 在途工作改判：goodhub-local-plugin #9/#10 改在原生版上执行；#7/#8 随原生 MCP 面重写收口；ai-app-split 遗留四项 `候` 级延后件（freezer FGS/离线补发/云端无终态/pendingDelivery 清账；M1–M4 已收官）等以 Flutter 为前提的延后项随迁移改判到原生版落点，Flutter 侧冻结。
- [2026-11-21] 分支形态拍板：同仓分支 native-rewrite（自 main@bd62c47 切出）承载迁移，评估稿默认「另开新仓库」作废；工程形态承 goodTools/shiguang 先例 = 仓内独立 native/ 零 Flutter Gradle 工程先行（:core 禁进 Flutter android/ 根），E5 切换点提升仓根退役 Flutter 面。
- [2026-11-21] [SSOT 修正] schema v16 ➔ v23（lib/data/db.dart 实测 version: 23）＋ 数据选型 Room ➔ SQLDelight/OpenHelper 优先、不引入 Room（shiguang D4 先例：room_master_table 纠缠/Cursor 懒执行/WAL 池化回调三坑）；迁移硬约束改述=与 sqflite v23 现网库逐列对齐 + 新装≡升级全结构同构对拍。评估稿 §3/§4/§6/§8 与 todos E1 已同步改写。
- [2026-11-21] 三仓教训前置吸收：goodhub/goodTools/shiguang 的 native-migration 教训按 goodshare 架构过滤 15 条，落 lessons.md §native-rewrite 前置（E0 开工前必读）；AI 施工规程并入评估稿 §9（生成通道禁读 Flutter 实现体/黄金向量只读契约/边界向量人工确认语义）；像素基线采集前移 + R8 keep 预审计并入 E0。
