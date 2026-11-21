---
memo: todos
format: v3
epic: native-rewrite
---

# native-rewrite · 域内待办

> 阶段编号对应评估 SSOT §6（E0~E5）；验收口径 = §8。

- [ ] [2026-11-21] (功能)(层:L4)(重:重) E0 决策与骨架：形态已定=同仓分支 native-rewrite + 仓内独立 native/ 零 Flutter Gradle 工程（goodTools/shiguang 先例）；Kotlin+Compose 分层骨架、CI、goodshare-workflow 原生版 skill（含评估 §9 AI 施工规程）；像素基线采集前移；R8 keep 预审计 (src: 评估 §6-1；2026-11-21 修正)
- [ ] [2026-11-21] (功能)(层:L3)(重:重) E1 数据与核心域：schema v23 现网基线逐列对齐（SQLDelight/OpenHelper 优先，不引入 Room——shiguang D4 先例）+ 新装≡升级全结构同构对账 + models + action 命令层直译（human-ai-parity 硬约束全量平移）+ 单测对账 (src: 评估 §6-2；2026-11-21 修正)
- [ ] [2026-11-20] (功能)(层:L3)(重:中) E2 AI 域原生接：MLKit/sherpa Kotlin SDK 直译 + LiteRT-LM/GenieX 原生栈集成（Dart 胶水层消失） (src: 评估 §6-3)
- [ ] [2026-11-20] (功能)(层:L3)(重:重) E2 生态缺口选型收口：pdfrx 渲染替代（pdfium wrapper vs PdfRenderer）、pdf 生成、flutter_math_fork（WebView+KaTeX 或等价）三项逐项选型落稿 (src: 评估 §5)
- [ ] [2026-11-20] (功能)(层:L2)(重:重) E3 MCP/goodhub：MCP server Kotlin 重写 + goodhub SDK 反射派发（@McpTool）接入 + 工具清单/Schema/错误码/-32000 语义逐项对照 (src: 评估 §6-4；对照法同 goodhub #10)
- [ ] [2026-11-20] (功能)(层:L1)(重:重) E4 UI 全量 Compose 重写：以 docs/project/ui-design.md（mymind 基准）为对账基准逐页迁移 (src: 评估 §6-5)
- [ ] [2026-11-20] (风险)(层:L1)(重:重) E5 验证与发布：parity checklist（以 docs/project/index.md 功能归属表为清单）+ schema 迁移真机路径 + S3 备份恢复互通 + #9 同签名门禁在原生包实跑 (src: 评估 §8)
- [ ] [2026-11-20] (注意)(层:L4)(重:轻) 在途工作改判落地：goodhub-local-plugin #7/#8/#9/#10 与 ai-app-split M2 的 Flutter 前提改判到原生版，Flutter 侧冻结——需在对应 epic todos 补改判标注 (src: 评估 §7)
