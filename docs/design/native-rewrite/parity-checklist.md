---
status: active
updated: 2026-11-23
---

# parity checklist（E4 UI 面=T4.17 产出 ＋ E5 全域面=T5.1 扩展）

> 对账基准三源：①评估 §8「index.md 归属表逐功能双版本对照」②像素基线 6 组（`native/baseline/`，判据=评估 §9）③双包语义树对照（v1.3.2 线上 vs native，uiautomator 节点文本）。
> 判定图例：✅=双源通过；🔺=通过+残差注记；⏳=归后续批次（⑥⑦⑧本轮续作/人工面/E5）。
> 像素终判详见 `native/baseline/compare_report.md`；对拍脚本 `native/scripts/pixel_compare.py`。

## 浏览域（基线 6 组 + 走查）

| 功能 | 原生落点 | 验证通道 | 状态 |
|---|---|---|---|
| 主列表页（瀑布流/顶栏/空态/速记条壳） | T4.3 InboxPage+HomeShell | 像素 home_S1 **0.315% PASS** + 走查 | ✅ |
| 工作区页（大标题/网格/空态/FAB） | T4.4 WorkspacePage | 像素 workspace_S1 1.770% + 走查 | 🔺 残差=FAB/细节弥散（噪声底恒定） |
| 全屏搜索页（实时查询/四态） | T4.5 SearchPage | 像素 search_S1 1.377% + 走查（R1 实时/中文 composing） | 🔺 框位微差注记 |
| 设置页（设置树/自更新） | T4.6 SettingsPage | 像素 settings_S1 **0.000% PASS** + 走查全过 | ✅ |
| MCP 网关页（开关/token/双通道口径） | T4.7 McpPage | 像素 mcp_S1 1.470% + 走查全链过（冷启恢复 PASS 硬项） | 🔺 正文长文换行差异=文字区豁免域溢出 |
| 添加菜单（BottomSheet 三项） | T4.3 AddMenuSheet | 像素 add_sheet_S1 **0.498% PASS** + 走查 | ✅ |
| 详情页骨架/公共区/分享两路 | T4.9 DetailPage | 走查（adb 驱动全过）+ :core 补 scanTodoTexts | ✅ 分享 PDF 路[需音视频条目]⏳人工 |
| 类型模板族（七类型） | T4.10 Registry | 真机七类型走查全过 | ✅ |
| 标注画布族 | T4.14 ui/annotation | 真机全链冒烟+镜像测试 | ✅ 手感/触觉/旋转⏳⑧人工清单 |
| 安全域（抽屉/保险箱/最近删除/任务队列） | T4.15 两页+VaultSecureGate | 投影状态机 15/15+两页走查 | ✅ FLAG_SECURE ROM⏳T4.15b 人工 |
| AI 会话态与 Diff | T4.16 AiDiffViews | 镜像 25 例+冷启冒烟 | ✅ Diff 呈现/接管 Toast⏳⑧（需 pending 数据） |
| 编辑器内核（作曲器/格式引导层） | T4.11 composer | :core 137 例+DialGeometry 9 例 | ✅ 手感/IME 组合态⏳⑧人工 |
| 导航骨架/生命周期 | T4.2 AppNav | 双包绿+冷启恢复走查 | ✅ |

## 速记/编辑器域

| 功能 | 原生落点 | 验证通道 | 状态 |
|---|---|---|---|
| ComposerDoc 文本真相引擎 | T4.11 :core composer | 镜像 137 例（三层护栏①②） | ✅ |
| SpanTextEditingController 对位 | T4.11 VisualTransformation span | 镜像 | ✅ |
| 格式引导层（角标+贴键浮层） | T4.11 BlockPresentation | 镜像+走查 | ✅ 转盘三件不挂载=[T4.11] 裁决 A |
| 草稿三口 flush | T4.11/T4.13 | 走查（杀进程恢复） | ✅ 手感⏳⑧ |
| 转盘三件（组件库不挂载） | T4.11 DialGeometry | 旁值双探针 9 例 | ✅ |

## 块附件通道域

| 功能 | 原生落点 | 验证通道 | 状态 |
|---|---|---|---|
| 块渲染（MediaBlock/链式卡/WorkflowTrack） | T4.12 ui/blocks 18 文件 | 代码面 542/542+双包绿 | ✅ 走查三项⏳⑧ |
| 块工作流（BlockExecutor 四件/队列闭环） | T4.12+T4.8 serde | 真机块五工具⏳⑧ | ⏳⑧ |
| WorkflowSpec Icons/label 渲染 | T4.12 WorkflowTrack | 装配确认（:core WorkflowSpec+:app Track） | ✅ |
| 字幕 Store/导出 | T4.10 SubtitleStore/Save/Export | 装配确认+走查 | ✅ |
| 译文文件存取 | T4.10 TranslationFileStore | 装配确认（wiring/Stores.kt:158） | ✅ |
| 三级能力页/块任务产物卡 | T4.12 BlockCapabilityPage | 真机走查⏳⑧ | ⏳⑧ |
| 划词菜单能力 | —（SelectionContainer 平台缺口） | [T4.12] 裁决 A=长按统一入口 | ✅（裁决落档） |

## 双包语义对照（v1.3.2 线上 vs native，uiautomator 五页）

- **语义同构实证**：home/workspace/settings/search 四页节点文本集合语义一致（线上包合并节点 vs native 分立节点=表达差异非语义差）。
- **版本演进差注记**：settings 页线上 v1.3.2 与基线（11-09 debug≈v1.3.3 开发态）内容位置差 125px——基线=对账基准（评估 §9），线上=旧版语义参照；双包并存期版本差属已知事实。
- **驱动坐标**：双包 window inset 差（线上包 tab y2576/顶栏 y239 vs native 2632/323）——parity 直测非像素面（线上包 screencap 对 Flutter 恒黑物理不可采，语义树对照=可采面）。
- add_sheet 页线上包 ＋ 块无语义 desc，驱动 tap 落点按顶栏行高推算（待补 tap 验证⏳）。

## E5 全域 parity 对账（T5.1，拆解 2026-11-23）

> 覆盖 index.md 归属表全部领域（上方 E4 三域节延续有效，块附件通道等重叠域引用不重复）；已收官面**标证据链引用不重跑**，只补 E5 真机新增面。施工序与 T5.x 映射 = todos E5 拆解注记；T4.17b (暂缓) 九类人工项并入 T5.1b 人工批。

| 归属表领域 | 原生落点 / 证据链 | 状态 | E5 动作 |
|---|---|---|---|
| 采集 | T4.13 :core/share 六件+镜像 42 例+真机全类型分型矩阵走查 | ✅ | — |
| 存储 | E1 :core 157 例（GoodshareSchemaTest PRAGMA 快照/T1.2 升级路径 14 例含 v1/v8+fresh 三态收敛）；Repository 查询/删除镜像 | ✅ JVM 面 | 真机升级链=T5.2 ⏳ |
| 动作层 | E1 human-ai-parity 全量平移镜像；E4 写路径 C4 对拍多点实证（title patch v5→v6 无冲突/待办勾选全量重算/选择批量 executeAll 事务） | ✅ | — |
| AI 管线 | E2 :core 267/267+真机 8/8；T4.2b2 补挂（TranslationReconstructor 11 例）；T4.16 AiDiff/AiSession 25 例 | ✅ | — |
| MCP 服务 | E3 收官：mcp_golden 76 向量+Schema 钉子+对照法 #10 漂移 0+实然 44 工具 | ✅ | T5.4 终态复验过：D.1 三包指纹 c2939822 同源+D.2 bind 挂载零 SecurityException+网关 49=44 前缀+短工具中文无损+R1 WAL 并发 8/8 零锁错；网关写工具经 L2 45s 熔断=TC12 已知语义（人工批准项）|
| 更新体系 | T4.6 自更新四件移植（UpdateService/UpdateManifest/RemoteConfigStore/installApk——串包防线+sha256+FileProvider manifest 补挂）+走查异常路径 | ✅ JVM 9/9+真机全链 | T5.1b 收口：JVM 面 UpdateServiceTest 9 例（清单解析/版本/config/串包/sha256 正确·错误/进度/下载拒下；逮 versionCode 非整数字符串/浮点未按 Dart `is! int` 拒→修对齐）；真机本地源全链=check 拉取(9999>8071)+串包同包名放行+下载 95MB 回环+落盘 sha256 逐字一致+配置热更公告回填；补 parity 漏件 network_security_config.xml（对齐 Flutter 回环明文放行）。安装器拉起=installApk 标准 ACTION_INSTALL_PACKAGE（代码 R8 验证，真机点击会覆盖终态包→列人工项，不污染 T5.4 门禁基线）|
| 备份同步 | T5.3 :core/sync 三件+快照原语+:app BackupService/SettingsBackupSection（代码面 :core 632/:app 28 绿） | ✅ JVM / ⏳真机 | 真机恢复对拍四域+Flutter 备份产物互通（C5）=T5.1b 资源缺位：本机无 S3 服务端（minio/mc/moto/本地 9000 均无）、设备无 s3_* 配置，备份/恢复真机链待 S3 endpoint 就绪后补跑；引擎面 10 例 JVM 全绿不重跑 |
| 向量派生数据 | E1 schema item_embeddings（新装+幂等建表两处）；嵌入 CRUD 镜像 | ✅ | 恢复即清边界归 T5.3 恢复对拍 ⏳ |
| 视频切片 | T2.8b clip/音轨提取真机冒烟 2/2+T4.10 关键区间三态+E3 clip 队列族工具 | ✅ | — |
| 块附件通道 | 见「块附件通道域」节（T4.12+T4.10）；走查三项在 T4.17b 暂缓批 | ✅/⏳⑧ | 人工批=T5.1b 项 4 |
| 跨端媒体能力 | 原生侧直连 media3（Flutter MethodChannel 桥不迁=等价面重写）：T2.8b 提取链+T4.10 播放器实证 | ✅ | — |
| 桌面桥接 | **非迁移对象**（PC 侧 mcp-bridge 不动）；桥 1.1.0 双目标 T3.8 验收 5/5 | ✅ 引用 | — |
| 构建发布 | **非迁移对象**（Flutter android/ 随切换点退役） | ⏳T5.6 | 双包切换点落档=T5.6 用户拍板 |
| LLM 拆分 | E3 claim/touch/apply 三工具+ai_suggest_tags+QueueConsumer 远程集合过滤镜像 | ✅ | — |
| 内容生产模板 | E3 模板 CRUD 工具族+T4.9 详情模板卡走查+:core TemplateApplyCommand 镜像 | ✅ | — |
| 真机自动化验收 | 工具域（非用户功能）：DebugBridgeWiring 0.5.2 debug/release 双变体（T4.3b3） | ✅ 工具面 | — |
| AI 结果回写护栏 | ai_tags_guard 镜像补挂（T2.10）+ai_task_queue.last_note 共读 | ✅ | — |

**E5 真机新增面汇总**（=T5.1b 批次清单，一律在 T5.2 终态包定型后执行）：

1. ~~更新体系正常链~~ **✅ T5.1b 收口**：源配置(PrefsPort KV)→清单(check 9999>8071+串包放行)→下载(95MB 回环)→sha256(落盘逐字一致)→配置热更(公告回填) 全链真机过；JVM UpdateServiceTest 9 例绿；补 network_security_config.xml parity 漏件。安装器拉起列人工项（真机点击覆盖终态包，不污染 T5.4 门禁）。
2. ~~恢复对拍四域（条目/附件/草稿/队列）~~ **⏳ 资源缺位**：需 S3 endpoint，本机无服务端/设备无配置，待就绪补跑（引擎面 10 例 JVM 绿）。
3. ~~Flutter 版备份产物互通恢复实证（C5）~~ **⏳ 同 2，随 S3 endpoint 就绪补跑**。
4. T4.17b (暂缓) 九类人工项：分享 PDF 路[音视频条目]/MachineViewPage/AiSession pending 场景三件、杀进程草稿恢复复验、块走查三项（block_key 逐字/块五工具队列/工作流轨手感）、标注手势·loupe 帧率·触觉两档·TalkBack·旋转、选择模式触感、创建命令链触摸确认、FLAG_SECURE 真实手势截屏拍板、触感映射三档全量。
5. MCP 门禁终态复验=T5.4（同签名指纹+bind 探针+网关联调）。
