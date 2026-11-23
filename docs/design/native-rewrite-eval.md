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

| Dart 包 | 用途（实然盘点修正） | 选型结论（2026-11-21 收口，详见 §5.1） |
|---|---|---|
| pdfrx | **纯文本层提取**（pdf_to_md.dart 仅此一处消费，无阅读器/注释面） | ✅ pdfium C API + JNA 直连（bblanchon/pdfium-binaries）——复用 T1.7 方案 B 通道 |
| pdf | PDF 生成（pdf_export.dart：A4 多页纯文本流 + 内嵌 CJK 字体） | ✅ Android PdfDocument + StaticLayout（平台原生零新依赖） |
| flutter_math_fork | 数学公式排版（行内 `$…$` + 块级 `$$…$$`，离线无 WebView） | ✅ 首选 JLatexMath Android 线（noties fork），WebView+KaTeX 降级备选；**终判待 E4 真机 PoC** |
| flutter_svg | SVG 渲染（nautilus 图标 + mermaid 转码产物） | Coil svg 等价（低风险维持，E4 落地） |

### 5.1 选型依据（2026-11-21 选型收口轮）

**① PDF 文本提取：pdfium C API + JNA（bblanchon/pdfium-binaries）**
消费面实然 = `page.loadText()` 每页文本层（95 行消费端），`FPDFText_LoadPage/CountChars/GetText` 等约 6 个 C 函数即覆盖。选 pdfium JNA 的理由：与 Flutter 侧 pdfrx（底层即 pdfium）**同引擎同提取语义**，零漂移，且完全复用 T1.7 rich_text 方案 B 的通道模式（JNA + 环境变量/库名/兄弟仓三级查找）；bblanchon 产物活跃维护（linux-x64 测试面 + android arm64 真机面双端同源，BSD-3）。淘汰：PDFBox-android（换引擎——提取序/空白噪声漂移 + 桌面/真机双 artifact + CJK 字体资源额外装配）、Android PdfRenderer（无文本提取能力）、iText/MuPDF（AGPL 许可）、自建 pdfium JNI（重复造轮子）。**待实证**（E2 施工轮）：bblanchon 版本与 pdfrx 内置 pdfium 版本的提取输出对拍 golden；真机 arm64 打包与 R8 keep（FPDF_* 纯 C 函数面预计零 keep）。

**② PDF 生成：Android PdfDocument + StaticLayout**
pdf_export 实然消费面 = A4 多页 + 边距 + 标题/元信息/正文/摘要/标签/灵感/块附录的纯文本流式排版 + CJK 字体内嵌（DroidSansFallbackFull.ttf 原样复用）——StaticLayout 行断 + Canvas.drawText + 手工翻页即完全覆盖，评估稿「Canvas 系能力有限」的风险面（表格/图片/复杂布局）对本用例不成立。零新依赖。淘汰：pdfBox 写路径（仅为排版便利引双引擎不值）、iText（AGPL）。落点 E4（android.graphics 平台面，:core 不承载）。

**③ 数学公式排版：JLatexMath Android 线首选，WebView+KaTeX 备选，终判待 PoC**
与现役 flutter_math_fork 的精神同构（**离线、无 WebView**）：noties/jlatexmath-android（2023 定格、稳定无活跃维护，生态事实标准；Markwon latex 插件同底座）→ 原生渲染出位图直接进 Compose 文本流，行内嵌入顺滑、无 WebView 生命周期负担。新出 latex-renderer-android（2026-01 上架，未经验证）与 Kai 引擎（成熟度不明）暂不入列，PoC 轮复核。取舍：JLatexMath LaTeX 覆盖度 < KaTeX——覆盖不住的子集走既有 `onErrorFallback` 同款降级（等宽源码原样显示，不丢内容——降级铁律平移）；若 PoC 覆盖度/性能不达标，降级备选 = WebView + KaTeX（离线打包 katex 资产，共享 WebView 池）。**终判挂 E4 渲染轮真机 PoC**（覆盖度抽样对拍 flutter_math_fork 形态 + 渲染时延），结论回写本节。
> **PoC 终判（2026-11-22，T4.9 走查轮真机实测，MathPoCInstrumentedTest --user 0 am instrument）**：JLatexMath Android 线**维持首选、可用**——①覆盖度 7/8 达 PoC 阈值：分式/根式/积分/求和/希腊字母/上下标/括注全 OK，**矩阵 pmatrix build 抛错 = 覆盖度缺口**（用户公式含矩阵环境时落降级路径，照录缺口）；②渲染时延无虞：build 首样本 62ms（JIT 预热）后续 0-2ms、draw 恒 0ms，远低于帧预算；③**非法源码降级路径失效预期照录**：jlatexmath 0.1.0 对非法源码（`frac{`）**不抛错静默容错渲染**——MathContent 的 runCatching→等宽源码降级实际兜不到（库不抛），非法源码呈现为库容错输出而非等宽源码；内容不丢失（降级铁律守住），语义差异照录不修（等待公式面真实使用反馈再定）。WebView+KaTeX 备选不启用。

## 6. 执行阶段（内部里程碑，单版本发布）

1. **E0 契约与骨架**：同仓分支 `native-rewrite`（已切，2026-11-21）+ 仓内独立 `native/` 零 Flutter Gradle 工程（goodTools/shiguang 先例，`:core` 禁进 Flutter android/ 根）+ 分层骨架 + CI + goodshare-workflow 原生版（含 §9 AI 施工规程 + §10 契约冻结清单）+ **像素基线采集前移**（抢在 Gradle/AGP 重构破坏 Flutter 编译环境之前）+ **R8 keep 预审计**（MLKit×7/sherpa_onnx/rich_text uniffi AAR 的 consumer rules；Flutter 插件链时代 release 从未真正缩减）。
2. **E1 数据与核心域**：schema v23 基线对齐（新装≡升级全结构同构）+ models + action 命令层（human-ai-parity 平移，handler 写列逐字段核对）+ 单测对账。
3. **E2 AI 域**：MLKit/sherpa 全量原生接（含 §5 缺口选型收口）；LiteRT-LM 不接入（2026-11-21 用户拍板——端侧 LLM 语义走宿主远程任务面，原生无消费面）。
4. **E3 MCP/goodhub**：MCP server Kotlin 重写 + goodhub SDK 反射派发接入 + 工具清单对照。
5. **E4 UI 全量**：Compose 逐页重写（ui-design.md 为对账基准）。
6. **E5 验证与发布**：功能 parity checklist 逐项对账 + 真机验收 + 同签名出包。（2026-11-23 T5.6 收官：§8 四条验收逐项过——功能 parity 见 parity-checklist 全域表；MCP 契约引用 E3 收官 76 向量+本轮网关 49=44 复验；数据 T5.2 三腿 PRAGMA IDENTICAL+备份恢复互通口径明确见 behavior/e5-s3-backup.md；门禁 T5.4 D.1+D.2 通过；JVM :core 633/:app 46 零失败+双包 R8 绿。挂账清点：(候)×2 TC9/m-blob 网关 resources/read 契约面已由引擎向量覆盖、真机构造待 goodhub 网关窗口；T4.17b 九类人工项用户拍板跳过 (暂缓) 留痕；S3 真机四域/FileProvider 安装器/网关 L2 写工具三项待资源或人工窗口。双包切换点=Flutter 面退役时点=用户拍板（见决策日志））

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

## 决策日志
- [2026-11-21] [SSOT修正]: T3.2 裁决 A 前提修正（2026-11-21 T3.4 向量首跑实证）：旧「MCP 经 batch_items 可执行 delete_forever（不可逆删除可达）」➔ 新「fromJson 收该 op 但动作层门禁 delete_forever 仅 ui——单条 execute 拒 forbidden、多条混入 executeAll 拒 invalid_request；MCP 实然无永删权限，delete_item 描述『MCP 无此权限』为真」。处置：boundary.batch.delete_forever.mirror 改名 .gate 并改钉拒绝语义（-32602/data.code=forbidden）；e3-mcp-face.md §8 裁决 A 修正注记 + §3.1 batch_items 补门禁注记；ToolSchemas batch description（32 op 修对齐）保持，行为面以门禁实然为准
- [2026-11-21] [决策]: SERVER_ID 对撞长效处置拍板（用户 2026-11-21）：选 A 停用轮换——零代码改动、SERVER_ID=goodshare 冻结不动，探针/联调窗口 pm disable-user com.zzh.goodshare 切包用毕恢复；B 拆分否决留档（经网关双挂需求若随双包并存期延长出现再立项）；台账 pending-confirm 归档段留痕
- [2026-11-21] [SSOT修正]: [SSOT 修正]: 旧「goodhub 网关 PermissionGateway 从不 loadCatalog→注解目录恒空→写工具全 L1 静默放行=装配缺口+安全项移交」➔ 新「loadCatalog 已在 goodhub 62d395e（11-21 18:05 插件挂载批）落地：buildGuardedChain 内按请求 gatewayRef[0]?.loadCatalog(memoryCatalog()+pluginCatalog(snapshot))，pluginCatalog 前缀名对齐调用面，readOnlyHint=false 写操作→L2 确认卡——安全项不成立，移交件撤销」。误判成因两条：①早前读码窗口截断（sed 120,165p 漏 168 行 loadCatalog 调用）②未核已装 APK 版本线——设备在装=21bccdd（11:07 release p5，versionCode 4021）早于 62d395e，本轮全部网关写路径实测（含 5 轮挂死）均跑在陈旧包上；写链挂死须在新包（HEAD+健康批在途改动）重建后复测定性
- [2026-11-22] [SSOT修正]: 旧「筛选 chips 四维度/排序切换在全屏搜索页（T4.3 拆解修正注记/断点注记）」➔ 新「搜索页终态=纯关键词实时搜索（2026-10-03 拍板去分类、10-05 落地；排序切换从未存在、09-30 出生即固定最新拍板）」——git 58a1489→9801461 时间线+search_S1 基线帧互证，按实然冻结；ui-design §4.2/§4.1/§4.10 文档滞后照录不修（Flutter 侧冻结只读）；todos T4.5 行同步改写（T4.3/T4.5 轮实录，devlog 归并）
- [2026-11-22] [SSOT修正]: 旧「桌面端 USB 接入 = adb reverse tcp:8765 tcp:8765」（mcp-integration.md T3.9 对数版 + Flutter 页内文案）➔ 新「adb forward tcp:8765 tcp:8765」——实证 reverse 两缺陷（adbd 占设备 8765 与应用服务互斥 + 转发方向设备→宿主反向），forward 双探针 HTTP 200/401 全通；mcp-integration.md/e4-mcp.md/McpPage 三处同步改写，线上包同缺陷随双包冻结不修（T4.7 轮实录，devlog 归并）
- [2026-11-22] [决策]: [T4.8] ①mermaid ②切片熔断 ③待办删除线 按默认建议落（用户「下一步 开始」推进，报位留痕可否决回滚）：①按实然冻结=代码块渲染（Coil svg 项清退，转码 SVG 路径 10-09 已下线实然）②按实然冻结=虚拟化+8k 解析阈值后台调度（ui-design §4.6 旧规清退）③修实现对齐=待办完成态删除线+置灰（Flutter strike 死参补齐）
- [2026-11-22] [决策]: [T4.9] AI 写回会话悬浮条归属按默认建议落（2026-11-22）：随 T4.9 公共区一起落（AiSessionController/AiSessionBar/三口 flush/接管 Toast/还原·恢复·历史插入，e4-detail.md §1 已载实然面）
- [2026-11-22] [决策]: [T4.11] 转盘件挂载位裁决 A（用户「默认建议 开工」）：格式入口只落引导层；format_dial/rotary_dial/smart_floating_hub 按零业务可复用组件镜像落装（DialGeometry 纯函数+旁值双探针 9 例齐装）不挂载为入口，parity 基线不破；e4-typing.md §11–§16 续抽面随同轮过目放行
- [2026-11-22] [决策]: [T4.12] 文本块 AI 入口裁决 A（用户「默认建议 开工 ::auto」）：文本块长按直进三级文本页（与媒体块触发统一，入口语义偏离 Flutter 划词基线但功能闭环）；划词菜单能力挂 (候)（Compose SelectionContainer 无自定义 context menu API 平台缺口，待官方 API/自实现评估）
- [2026-11-22] [决策]: 像素对拍介质混用裁决（用户拍板 2026-11-22）：home_S1 四轮收敛后视觉同构 PASS 但数值 ≤0.5% 未达，根因=介质混用（基线 RepaintBoundary 内容帧 vs screencap 系统栏全帧，lessons【迁移-基线介质-screencap】）——数值对拍面统一挂 (候) T4.3b3 native 同介质采集端点（debug 桥内容面帧=Compose View 绘制无系统栏帧），端点补建后 E4 全量基线复拍；视觉同构走查面照常推进不阻塞
- [2026-11-22] [决策]: [T4.15] FLAG_SECURE ROM 异常对策裁决（用户拍板「品牌罩层兜底」）：PrivacyBlurOverlay 升双形态——vault 语境（VaultSecureGate.secured StateFlow）退后台→全屏鹦鹉螺品牌替换（非模糊，禁自绘模糊省帧）；其余语境模糊+锁现状零变化；FLAG_SECURE/setRecentsScreenshotEnabled 代码保留（生效 ROM 上系统级防护）。机制裁定依据=ColorOS Recents 缩略图/转场=pause 瞬间缓存快照面（APP_SWITCH 后 300ms 动画帧仍显内容实证），响应式罩层赢不了竞态；pre-pause 机制三选——FLAG_SECURE（本机 WMS 拒）/setRecentsScreenshotEnabled（本机拒）/SurfaceView+SurfaceControl.setSecure（SF 层强制 WMS 管不到=唯一未试 avenue），候选挂 T4.15b 待真实手势截屏人工验证后定夺
- [2026-11-23] [决策]: E4 收官两拍板（用户 2026-11-23）：①T4.17b 人工面九类走查跳过转 todos (暂缓) 挂账（随 E5 发布窗口/日常使用回录，风险留痕不删）②T4.6b S3 备份域改判 E5（B 方案拍板），随 T5.3 落装（T5.3d 真机面并入 T5.1b 批次）
- [2026-11-23] [决策]: [T5.2] 终态包定型批次裁决 A 全授权（用户 2026-11-23，预检四点抛问）：①版本口径 8071/"1.3.3"（pubspec 线上版本线 1.3.3+8071，> 设备现网 1.3.2+8070=复刻升级 1.3.3 路径）②真机覆盖装升级链（签名同源 c2939822…cfc87 apksigner 预检实证 + 生产包 DEBUGGABLE run-as 预快照先行）③系统分享 intent 种子 3 条（现网空库 inbox_items=0/drafts=1，完整性走查实体）④证据收齐后卸载 .native/.native.test（SERVER_ID 对撞随同包名消除，停用轮换 workaround 退役）
- [2026-11-23] [决策]: [T5.4] 同签名门禁终验通过（§8 门禁面）：D.1 三包指纹同源 apksigner SHA-256 c2939822…cfc87（native debug/release + goodhub debug + Flutter release 四包逐字一致）；D.2 真机 bind 探针=goodhub 冷启 `✓ 本地插件 拾贝 goodshare 自动挂载` + ServiceRecord{com.zzh.goodshare/.mcp.McpBinderService c:com.zzh.goodhub}，零 SecurityException（同包名后 SERVER_ID 对撞消除，停用轮换 workaround 退役兑现）；网关短工具复测 49=44 goodshare 前缀 + list_items/get_item 中文无损 + R1 WAL 并发 8/8 零锁错（测试探针清理还原基线）；网关写工具经 L2 45s 熔断=TC12 已知语义（无人值守非挂死），列人工批准项
- [2026-11-23] [决策]: [T5.6] 双包切换点=用户拍板 A 立即退役（B 双包观察窗/C 其它否决）：归档 tag `flutter-pre-retire` 锚定 54b1f32（含 Flutter 面 340 文件可回溯）→ 物理删除 android/ios/lib/test/integration_test/assets/tool + pubspec×2 + analysis_options + Flutter 缓存/IDE/元数据残留 → native/ 升格仓根唯一工程（mcp-bridge 保留为非迁移对象）→ 口径切单版本（README/AGENTS/mcp-integration/self-update；Dart 热更 Shorebird 节删除、发布链切 gradle assembleRelease+版本号取 build.gradle.kts+默认源空串首次手填注记）+ pre-commit-gate 去 lib/arch-guard 分支（self-test 改测 docs-lint）+ 4 Flutter skill/3 Flutter 脚本退役标注。验证：native :core 633/:app 46 零失败+双包 R8 绿+docs-lint OK+pre-commit-gate self-test/实跑通过。E5 收官完成，断点→发布
- [2026-11-23] [决策]: [T5.6] 用户拍板切换点 A 立即退役 Flutter 面（pending-confirm 归档 + 评估决策日志落档）——归档 tag flutter-pre-retire 锚定 54b1f32（Flutter 面 340 文件可完整回溯）
