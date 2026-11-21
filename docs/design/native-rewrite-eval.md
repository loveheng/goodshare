---
status: draft
updated: 2026-11-21
---

# goodshare 全量原生 Android 迁移 · 评估（一步到位路线）

> 2026-11-20 用户拍板：不走渐进/hybrid 中间态，借 AI 执行能力全量迁移原生 Android，一步到位。
> 本文是迁移评估 SSOT；范式参照 goodhub 迁移评估（goodshare-goodhub-local-plugin-eval.md）。结论基于仓库实取数据（行号/行数为 2026-11-20 快照），非推演。

## 1. 路线拍板与成本模型变化

| 项 | 渐进路线（已否决） | 一步到位路线（本稿） |
|---|---|---|
| 形态 | Flutter 壳 + AI 域原生下沉 | **纯 Kotlin + Compose**，Flutter 代码全量退役 |
| 发布 | 双版本长期并存 | 单版本切换，无双轨 |
| 主约束 | 编码工时（6~9 人月） | **验证对账 + 生态选型缺口**（AI 执行使编码工时退为次要项） |

AI 执行改变的不是风险清单，而是风险排序：写码速度不再是瓶颈，「迁移后行为逐项等价」的证据链成为第一公民。

## 2. 现状盘点（迁移输入）

- Dart 业务代码 49,004 行 / 173 文件（lib/）；测试 15,698 行。
- 分层分布：`ui/` 18.6k + `pages/` 7.9k（UI 共 ~54%）；`ai/` 5.1k、`action/` 3.6k、`mcp/` 3.0k、`data/` 2.4k、`share/` 2.2k、`sync/` 1.4k、`models/` 1.2k、其余 <1.1k。
- 自定义平台通道仅 6 处（media_toolkit / secure_window / attach_uri / host_launch / mcp_bridge / mcp_binder_entrypoint）；其余平台能力由插件代持。
- 重原生依赖：MLKit 全家桶 ×7、sherpa_onnx（ASR/VAD）、just_audio、video_player、camera、pdfrx、pdf、flutter_math_fork、flutter_foreground_task、receive_sharing_intent。
- 本地 path 依赖：`rich_text`（自带 `native/` Kotlin SDK，可直接复用）、`app_debug_bridge`（debug-only，可弃）。

## 3. 目标形态

- 语言/UI：Kotlin + Jetpack Compose；视觉体系按 `docs/project/ui-design.md`（mymind 基准）平移。
- 数据：sqflite → **SQLDelight/OpenHelper 优先，不引入 Room**（shiguang D4 先例：存量库无 room_master_table、Android Cursor 懒执行、WAL 池化读连接漏 SQLiteOpenHelper 回调）；schema 现网基线 = **v23**（db.dart 实测，2026-11-21），新库定义须与 sqflite v23 建表逐列对齐 +「新装 ≡ 升级」全结构同构对拍（列/索引/外键）；WAL 双连接、binder isolate 读写语义重验。
- AI：MLKit/sherpa_onnx 均有 Kotlin SDK 直译；多栈推理框架（LiteRT-LM/GenieX/llama.cpp，见 ai-dev-spec §4 与 memory 拍板）原生-first，Dart 胶水层消失——本迁移最大收益区。
- MCP/goodhub：业务/传输已解耦（eval 文档实证），`_dispatch` 语义 Kotlin 重写；goodhub SDK 反射派发器（`@McpTool`）对 Kotlin 原生宿主开箱即用，headless FlutterEngine 与 MethodChannel 全量转发（#6 关键偏差）整体消失。
- 兼容基线不变：minSdk=34 / targetSdk=34；包名 `com.zzh.goodshare`、同签名门禁与 goodhub 契约（thirdconnect.md TC1~TC14）不变。

## 4. 模块迁移映射

| Dart 模块 | 原生落点 | 风险 |
|---|---|---|
| ui/ pages/（26.5k） | Compose 全量重写 | 量大但机械；转盘/双态/三态动效逐页对账 |
| data/ | SQLDelight/OpenHelper 优先（不引入 Room，shiguang D4 先例） | schema v23 基线逐列对齐 + 新装≡升级全结构同构对拍 |
| ai/ | Kotlin SDK 直译 + 原生推理栈 | 收益区；Sherpa ONNX 模型资产复用 |
| mcp/ | Kotlin MCP server + goodhub SDK | 工具清单/Schema/错误码/-32000 语义逐项对照（复用 #10 对照法） |
| action/ | 命令层直译（ItemActionHandler 语义保形） | human-ai-parity 硬约束全量平移 |
| share/ sync/ service/ | 原生 Service/Intent 接收 | receive_sharing_intent→原生 intent-filter 更直 |
| doc/ render/ media/ | **选型风险区**（见 §5） | 生态缺口集中地 |
| 测试（15.7k） | 全量重建（Compose test + instrumented） | Flutter 测试作废 |

## 5. 生态缺口（唯一硬风险区，须逐项选型）

| Dart 包 | 用途 | 原生现状 | 待办 |
|---|---|---|---|
| pdfrx | PDF 渲染/注释 | pdfium 有 JNI 封装；Android PdfRenderer 能力弱 | 选型待办（pdfium wrapper vs 自渲染） |
| pdf | PDF 生成 | Android PdfDocument（Canvas 系，能力有限） | 选型待办 |
| flutter_math_fork | 数学公式排版 | 无等价原生库 | WebView+KaTeX 或等价方案待选 |
| flutter_svg | SVG 渲染 | Coil svg/androidsvg 等价 | 低风险 |

## 6. 执行阶段（内部里程碑，单版本发布）

1. **E0 契约与骨架**：同仓分支 `native-rewrite`（已切，2026-11-21）+ 仓内独立 `native/` 零 Flutter Gradle 工程（goodTools/shiguang 先例，`:core` 禁进 Flutter android/ 根）+ 分层骨架 + CI + goodshare-workflow 原生版（含 §9 AI 施工规程 + §10 契约冻结清单）+ **像素基线采集前移**（抢在 Gradle/AGP 重构破坏 Flutter 编译环境之前）+ **R8 keep 预审计**（MLKit×7/sherpa_onnx/rich_text uniffi AAR 的 consumer rules；Flutter 插件链时代 release 从未真正缩减）。
2. **E1 数据与核心域**：schema v23 基线对齐（新装≡升级全结构同构）+ models + action 命令层（human-ai-parity 平移，handler 写列逐字段核对）+ 单测对账。
3. **E2 AI 域**：MLKit/sherpa/LiteRT-LM 全量原生接（含 §5 缺口选型收口）。
4. **E3 MCP/goodhub**：MCP server Kotlin 重写 + goodhub SDK 反射派发接入 + 工具清单对照。
5. **E4 UI 全量**：Compose 逐页重写（ui-design.md 为对账基准）。
6. **E5 验证与发布**：功能 parity checklist 逐项对账 + 真机验收 + 同签名出包。

## 7. 在途工作处置（迁移必然波及）

- goodhub-local-plugin epic 在途项 #7/#8/#9/#10 均以 Flutter 版为前提：#9（同签名门禁实跑）与 #10（真机联调）改为在**原生版**上执行；#7（PC 桥）/#8（接入指南）随原生版 MCP 面重写时一并收口，Flutter 侧不再投入。
- ai-app-split 遗留四项 `候` 级延后件（freezer FGS 加固/端侧宿主离线补发/云端无终态/宿主 pendingDelivery 清账；M1–M4 已于 2026-11-09 收官，非迁移对象）等以 Flutter 为前提的延后项：随迁移改判到原生版落点，Flutter 侧冻结。

## 8. 验收标准

- 功能 parity：以 docs/project/index.md 功能归属表为清单，逐功能双版本对照通过。
- MCP 契约：工具清单/Schema/错误码/-32000 语义逐项对照（方法同 #10）。
- 数据：schema v23 基线 + 全迁移链「新装 ≡ 升级」全结构同构在真机升级路径无损坏；备份（S3）恢复互通口径明确。
- 门禁：#9 同签名指纹 + 真机 bind 探针在原生包上通过。

## 9. AI 施工规程（承 shiguang §9.1，2026-11-21 并入）

迁移由 AI 执行，生成面与验证面隔离，防「把实现翻译成想象」：

- **生成通道禁读 Flutter 实现体**，只读人工过目后的行为清单（`behavior/` 目录范式）；校验通道只读行为清单，不读 Flutter 源码。
- **黄金向量为只读契约**：镜像既有测试时 expect 落盘前与源断言逐字段机械核对；边界向量由 AI 提候选、**人工确认语义后才固化**（破对拍自证闭环）。
- **禁止清单要点**：契约定义权 / 并发语义「现代化」/ 魔数 / Context 穿透 / 脚手架式架构 / 逐行直译 / 系统时钟直取 / 并发写数据库 / 提前删除 Dart 侧。
- **像素 diff 分区域判据**：图形区 ≤0.5% + 抗锯齿掩膜；文字区/公式渲染区改结构断言（像素比对无意义）；基线须同介质真机采图（Flutter Surface 独立合成，window 级 PixelCopy 恒黑，走 RepaintBoundary 采集）。
- **教训前置吸收**：`context/lessons.md` §native-rewrite 前置（三仓 15 条过滤件）——E0 开工前必读，到对应阶段不得重新踩。

## 10. 契约冻结清单（迁实现不迁契约，2026-11-21）

判定铁律：下列六类语义在 Kotlin 侧逐位不变，对拍判据随行；**清单外一律属实现**，允许按原生惯用形重写，但行为输出须过向量对账。

| # | 冻结契约 | 语义面 | 对拍判据锚点 |
|---|---|---|---|
| C1 | MCP 工具面 | 工具清单 / Tool Schema / 拒绝码与 -32000/-32603 语义 | goodhub #10 对照法 + golden 向量 |
| C2 | goodhub 互操作 | thirdconnect.md TC1~TC14 + 同签名门禁指纹 | #9 真机 bind 探针 |
| C3 | 数据契约 | schema v23 DDL（PRD §5.3 唯一出处）+ 存量库逐列对齐 + 乐观锁 version 语义 | 新装≡升级全结构同构快照 |
| C4 | 命令面 | ItemActionHandler 命令清单 + CommandResult 回最新快照语义 + executeAll 事务 + human-ai-parity 对称性 | action 层 golden 向量 |
| C5 | 标识与存量兼容 | 包名 `com.zzh.goodshare` / 签名 / 设置键位 / 备份（S3）格式 | E5 真机升级链 + 备份恢复互通 |
| C6 | 富文本数据形状 | ContentBody 结构化块格式 + md-template-schema V2 | 解析往返测试（parser 族） |

注：六个自定义 MethodChannel 属实现（原生直连后消失），其承载的行为语义（Vault 遮罩/FLAG_SECURE、WAL 双连接时序、前台服务保活）归 C3/C4 冻结面；视觉令牌以 ui-design.md 为 SSOT，规范与 Flutter 实现不符处按 shiguang P7/P8 先例裁决（修规范对齐实现 or 按实然冻结）。
