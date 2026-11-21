---
dev-loop: devlog
format: v1
epic: native-rewrite
---

# native-rewrite · devlog

## 2026-11-20 · 迁移评估与路线拍板

- 用户拍板：全量原生 Android、一步到位、不走 hybrid；借 AI 执行能力压平编码工时。
- 评估落盘：docs/design/native-rewrite-eval.md（README 同轮登记）；epic native-rewrite 建立（memory/todos/devlog 三件套）。
- 关键实证：49k Dart（54% UI）/173 文件、6 个自定义 MethodChannel、测试 15.7k；goodhub SDK 反射派发器在原生宿主开箱即用（Flutter 下曾因 Dart 宿主失效，#6 关键偏差随迁移消失）。
- 风险第一公民 = 验证对账；硬缺口 = PDF 渲染/生成 + 数学公式排版（§5 选型待办）。
- [2026-11-21] [变更]: ::bind 切换（ai-app-split→native-rewrite）+ 三仓迁移教训前置吸收（lessons §native-rewrite 前置 15 条，goodhub/goodTools/shiguang 过滤件）+ 评估稿 SSOT 修正（schema v16→v23、Room→SQLDelight 优先不引入 Room、E0 形态=同仓分支+仓内 native/ 零 Flutter 工程、新增 §9 AI 施工规程、基线前移/R8 预审计并入 E0、ai-app-split M2 表述改四项候级延后件）+ todos E0/E1 与 memory 显式决策/断点同步
- [2026-11-21] [验证]: docs-lint → OK 全部通过（提示 2 项存量墓碑提示级，不阻断）
- [2026-11-21] [变更]: 评估稿新增 §10 契约冻结清单（C1 MCP 工具面/C2 goodhub 互操作/C3 数据契约 v23/C4 命令面 human-ai-parity/C5 标识与存量兼容/C6 富文本数据形状，各带对拍判据锚点；MethodChannel 归实现、视觉令牌 SSOT=ui-design.md），E0 行同步引用
- [2026-11-21] [验证]: docs-lint → OK 全部通过
