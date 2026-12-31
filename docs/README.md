---
status: active
updated: 2026-12-31
---

# docs/ 结构索引

> 工程文档纯结构索引（域 → 文档 → 一句话定位）。状态以各文档 frontmatter 为唯一事实源，此处不重复。

## project（项目接入 / 工程事实）

- [index.md](project/index.md) — 功能落点索引（数据）：领域 → 覆盖功能 → 代码/文档落点归属表、跨域隐式契约、业务别名映射；登记规约与维护协议 = 项目 skill `goodshare-index`。
- [coding-standards.md](project/coding-standards.md) — 编码规则契约（结构立法 SSOT）：分层依赖矩阵（8 层 + 允许出向 + 禁止项）、R1–R7 机械护栏映射、新功能落点决策表、新顶层域三处同步纪律、质量门禁与白名单纪律；写路径行为规则 = 项目 skill `goodshare-arch`，立法原则 = engineering/ai-dev-spec.md。
- [ui-design.md](project/ui-design.md) — UI 设计规范（视觉/交互/组件 SSOT，原 design/ui-spec.md 迁入）：M3 视觉系统（mymind 基准）、3 底 tab + 侧边栏导航、页面清单、设置树、组件库与双态呈现；落地纪律与自查清单 = 项目 skill `goodshare-ui`。

## product（产品 / 跨域需求）

- [product-requirements.md](product/product-requirements.md) — goodshare 全局 PRD：愿景、已确认架构决策、数据模型、五大模块需求、MCP 接口规范与分期路线图。
- [v2-requirements.md](product/v2-requirements.md) — V2 需求收敛版（只含未完成项）：摄入自动双态重构管线、隐私打码、截图解析、便签 AI 增强、温控节流；技术路线已对齐 LiteRT-LM 端侧 LLM。

## architecture（架构）

- [overview.md](architecture/overview.md) — 架构总览：分层、关键决策（传输/鉴权/保活/桥接）、测试与已知边界。⚠️ 该文档使用非标准 `> status:` 块引用 frontmatter，待归一为 docs-spec。
- [human-ai-parity.md](architecture/human-ai-parity.md) — Human-AI 对称性（无头架构）：命令模式统一入参、防呆下沉、写后回状态、原子批量；主体×命令权限矩阵与试金石。
- [read-side-repo-access.md](architecture/read-side-repo-access.md) — 读侧 Repository 直接访问白名单：UI/控制器对 AppGraph.repo 的只读直调准入口径与全量登记表（含任务队列管理按钮/BackupService 维护面例外、新增登记纪律、统一查询层后续专项）。

## guide（接入指南）

- [mcp-integration.md](guide/mcp-integration.md) — MCP 接入指南：手机端准备、USB（adb reverse）连接、stdio 客户端配置、工具一览与安全提示。
- [self-update.md](guide/self-update.md) — 自更新手册：更新源配置、清单/下载/校验/安装流程与 Shorebird 受阻记录。⚠️ 同上，frontmatter 待归一。
- [release-signing.md](guide/release-signing.md) — release 构建与签名配置：同签名私有生态（goodhub 插件 signature 权限前提）、`.env` 四键、keytool 生成与 apksigner 指纹核对。

## design（UI 设计规范）

- [workspace.md](design/workspace.md) — 工作区管理闭环交互设计稿（active 2026-10-05）：删除守门与清空链路（删工作区≠删内容语义红线、列表层长按单删不做多选、非空守门 B 快捷删「保留内容并删除」、ackNonEmpty 仅 ui actor 的动作层同守门、重命名复用整页创建表单）；「移出本工作区」批量转正为独立候选。
- [card-batch-selection.md](design/card-batch-selection.md) — 卡片长按批量选择模式方案蓝本（draft 未实现）：长按进选择模式 + 底部操作栏取代导航、四动作（置顶/工作区/保险箱/删除）声明式配置、置顶全链路（pinned_at + PinCommand + MCP set_pin）、四层抽象（词汇表/执行全共享，呈现分形态：列表选择栏/详情底栏/⋯面板）、整体落地切片。
- [block-format-input.md](design/block-format-input.md) — 编辑态格式输入方案蓝本（draft 未实现）：键盘工具条「格式」按钮先选后打、块级标题/正文真所见即所得、行内加粗/斜体/下划线自研样式化编辑层（无 md 标记可见，不换编辑器）、`<u>` 语法扩展。
- [quick-note-format-dial.md](design/quick-note-format-dial.md) — 速记格式转盘交互设计稿（draft 待过稿）：可收起三级径向盘（一级圆钮/二级三分类/三级联动）、松手即选、激活角标外显；仅转盘输入交互，渲染/GFM 收编拆至 rich-text-gfm.md。（**已墓碑化**：被下条引导层取代）
- [note-format-guidance-layer.md](design/note-format-guidance-layer.md) — 编辑器格式引导层（active 2026-10-08）：格式选择入口 SSOT——统一排版规约 `BlockPresentation`（正文渲染/侧轨角标/浮层打样三消费方同源，所见即所选）+ 聚焦段侧轨语义角标（只读，获焦才显、绝不挤正文）+ 贴键浮层打样面板（5 档 WYSIWYG，经 `setLineKind` 落地，含 IME 组合态守卫）；待办走 `toggleTodo` 不在浮层档位内。
- [rich-text-gfm.md](design/rich-text-gfm.md) — 富文本 GFM 渲染收编与 AI 写入原则设计稿（draft 待拍板）：AI 写入三层处理链（引导/映射/R1 告知）、格式全量镜像对照表（与 rich_text.dart 同源）、GFM 收编语法实现契约（粗斜体/删除线/高亮/表格/自动链接/行内码防回溯方案）与渲染标准；自 quick-note-format-dial.md §3-§4 拆出。
- [ai-writeback-revert.md](design/ai-writeback-revert.md) — AI 写回可逆与用户接管设计稿（active 2026-10-04）：单基线快照三件套（`human_md_baseline` 锚点 + `doc_meta_json.ai_session_state` 短枚举 + `ai_revisions` 有界日志表）、AI_PENDING/RESTORED/CLOSED 状态机、1.5s settle 接管判定（生命周期强制 flush + 显式按钮取消计时器的竞态防护）、只读 Inline Diff 与接管 Toast / 极简历史面板。与 rich-text-gfm.md 互补——那稿管「写入质量」，本稿管「写入后的可控性」。
- [note-editor-unification.md](design/note-editor-unification.md) — 编辑器统一（active 2026-10-03）：详情编辑切换到速记作曲器形态（NoteComposerEditor 唯一编辑器）、human_md→草稿行转换（noteMdToDraftRows 字面保留裁决）、媒体替换钩子与 EditSession/FormatToolbar 废弃口径。
- [note-editor-source-of-truth.md](design/note-editor-source-of-truth.md) — 速记行级结构迁移方案（draft，线级结构裁决覆盖 note-editor-unification §2.1）：把「文本 + 坐标双真相、靠手写同步」的根因收敛为「文本即 md 单一真相源」（退役 seed/adjust/split/merge/serialize 同步层、持久化零迁移）、有序重排归属（L2 推导不进 buffer §2.4）、标记显隐策略（前缀邻近判据 + 稳定态结算、buffer 单坐标系 §4.5、含回删跨行不露场景表）、L1 活跃行即时层 / L2 全局渲染层契约（显隐=纯谓词+有界 latch）、B/N 两组风险与 S0–S4 迁移阶段门禁。
- [editor-issue-audit.md](design/editor-issue-audit.md) — 编辑器问题核实清单（draft，2026-11-26 起的临时 epic 载体，2026-12-31 已收尾归档）：逐项登记现象→复现→结论（缺陷修复/设计确认/不可复现归档），含沉浸模式工具行常驻、键盘覆盖式、格式入口收进工具条与点外即收的拍板纪要，落地决策沉淀在 context/archive/editor-issue-audit/memory.md。
- [editor-stage2-backlog.md](design/editor-stage2-backlog.md) — 阶段二编辑器开发 Backlog（draft，纯规划零代码）：S0–S4 文本真相迁移已交付清单、剩余项（跨块选区 P3 暂缓）与阶段三触发线评估（定位未转型协作文档前阶段二为长期正路）。
- [editor-benchmark.md](design/editor-benchmark.md) — 编辑器体验对标行为清单（draft，2026-12-08 基准拍板）：Google Keep + iOS 备忘录管轻量域（D1–D5 光标/IME/列表/格式/撤销）、Notion 管块操作域（D6），30 条断言式清单 + 真机采样→裁决→对齐→e2e 固化路径；与 editor-issue-audit / note-editor-source-of-truth / editor-stage2-backlog 的分工见 §3。
- [quick-note-draft.md](design/quick-note-draft.md) — 速记条草稿持久化方案蓝本（draft 未实现）：QuickNoteBar 接入既有 drafts 表/DraftController 基建（防抖+退后台 flush+结构变更即写），static 内存草稿退役，进程被杀重开原样恢复（含媒体段）。
- [detail-visual-hierarchy.md](design/detail-visual-hierarchy.md) — 详情页视觉层级方案蓝本（draft 未实现）：灵感区分区头统一换 SectionLegendCard 骑框签（消两套分区语言）、区块间距调档、便签标题槽显示规则（无标题显创建时间绝对格式、用户标题优先、不回写 human_title）；水平留白丢失 bug 已修复（空 SliverPadding 死代码）。
- [detail-two-zone.md](design/detail-two-zone.md) — 详情页两区改版与区块能力平台设计：公共区/灵感区分工、区块能力分发（ContentCapability 自声明 + CapabilityChain 任务链）、单卡链式能力卡（不嵌套）、分享分流（截图 PNG / PDF 兜底）。
- [detail-page-visual-audit.md](design/detail-page-visual-audit.md) — 详情页视觉与人机交互对账蓝本（draft 未拍板）：结构盘点 + 优点保持 + P0 一致性（分区语言双轨/状态条位置/TLDR vs 摘要重叠）/ P1 层级 / P2 真机验收项，附实施顺序与验证口径。
- [asr-subtitle.md](design/asr-subtitle.md) — 音频转写与字幕生成设计：VAD 分段取时间戳的可选下载资源 `silero-vad-v5`、文本与 SRT/VTT 双产物、无 VAD 时降级为纯文本的门控；§8 为端侧翻译层（引擎接口/路由/双语字幕三模式/译文存储与命令）。
- [ocr-cn-adaptation.md](design/ocr-cn-adaptation.md) — 中文 OCR 适配设计。
- [ai-capabilities-overview.md](design/ai-capabilities-overview.md) — AI 能力总览。
- [ai-app-split.md](design/ai-app-split.md) — AI 宿主 App 拆分契约（M0 接缝 SSOT）：LLM 任务拆至独立宿主 App（master/交互式 MCP 客户端，非 worker）、3 个新增 MCP 工具（claim/touch/apply）、占位守卫、M2 剥离行为清单与验收标准。
- [ai-template.md](design/ai-template.md) — 内容生产模板（AI 托管+人类消费）SSOT：body_md 双视图派生、ADR 管理权归 AI、P2 只追加回写（模板三列早退、human_md 零触碰）、ai_visible 授权断点口径（人类显式触发=一次性授权）、详情页呈现规约四条。
- [instant-ai-sampling.md](design/instant-ai-sampling.md) — 即时 AI 摘要消费面产品化一期（active 2026-10-17）：详情页点按即取宿主 LLM 摘要预览、确认后一键落库；协议侧（sampling 反向推理）见 ai-app-split.md §3.11。
- [goodhub-local-plugin.md](design/goodhub-local-plugin.md) — goodshare 改造为 goodhub 本地 Binder 插件评估稿（active 2026-10-13）：现状 HTTP MCP server vs 目标本地插件（零端口/系统发现/同签名权限/随调随起）对照、必须实现清单（对照 thirdconnect.md §1.2）、五个决策点与 PoC 范围。
- [goodshare-goodhub-local-plugin-eval.md](design/goodshare-goodhub-local-plugin-eval.md) — PoC 阶段一评估报告（active 2026-10-13，goodhub 宿主侧视角）：对照 goodhub 契约 SSOT thirdconnect.md TC1~TC14 逐条核对 AIDL/manifest/Service/handleJsonRpc 合规性，及必须修的 bug 清单（交回 goodshare 侧）。
- [block-artifact-workflow.md](design/block-artifact-workflow.md) — 块附件通道与工作流式三级能力页：行内媒体块 AI 能力（block_artifacts 派生表 schema v21、block_* 队列动作串、手动即授权门禁豁免）、WorkflowSpec 声明式能力编排（一步双产物/锚点切换/应用导出动词）、三级页工作流轨重设计（结构保留只换芯）。
- [on-device-llm.md](design/on-device-llm.md) — 端侧 LLM 设计：LiteRT-LM（Android，SoC 感知 NPU/GPU/CPU 模型包）+ FoundationModels（iOS 系统模型零下载）双端分治、模型分发与队列/命令整合。
- [image-annotation.md](design/image-annotation.md) — 图片标注设计（元数据层架构 SSOT：overlay 不改像素、annotations JSON 随条目走、原图只读；交互层已改版为对象化标注，口径见 image-markup.md）。
- [image-markup.md](design/image-markup.md) — 图片标注交互改版（对象化标注）：操作与呈现分离（标注列表主入口 + 画布微调台）、两级选择状态机、锚点精度栈（loupe/吸附线/触觉 tick）、画布恒定、文字不合成、首发工具集（箭头/圆角矩形/文字/序号+笔迹候选）、横屏推荐策略。
- [s3-backup.md](design/s3-backup.md) — S3 备份与恢复设计：dio+crypto 手写 SigV4 薄封装 + `VACUUM INTO` DB 快照、固定包结构与 manifest 提交标记、附件增量跳过、Vault 排除与全量替换恢复语义；对象存储 Server 明确不做（桌面精修走 MCP）。
- [vector-embeddings.md](design/vector-embeddings.md) — 向量检索与派生数据策略：item_embeddings 独立派生表（schema v9，不进备份、恢复即清、可全量重算）、int8 量化约定、检索路径分档（暴力余弦 → sqlite-vec）。
- [scheduling-tasks.md](design/scheduling-tasks.md) — 任务编排与调度评估：暂缓引入自组装编排器的结论与重开触发条件、大参数处理三铁律（只传引用/快照截断/产物分级即弃）。
- [video-clips.md](design/video-clips.md) — 视频切片（关键区间）设计：clips_json 附属记录（schema v10）、clip:* 队列任务三段链（ffmpeg 提区间音轨→端侧 ASR→LLM 摘要）、区间结果独立回写通道不覆盖整片产物、视频源文件不进备份；打点 BottomSheet UI 已退役（逻辑保留，交互收编轻剪辑页）。
- [video-trim.md](design/video-trim.md) — 轻剪辑页（视频区间选择器）：全 App 唯一选区间交互面（双端 scrubber + 按住慢放定点，含反应补偿参数标定），纯交互壳无数据归属；双出口（切出原样副本收进 / 标记转写复用 video-clips 链路）；TrimVideoAction 命令层无头对称预留 AI 调用路径。
- [video-subject.md](design/video-subject.md) — 视频主体条目（宽门槛准入）：新 item_type 入口分叉、两级门槛矩阵（≤10min/≤500MB 拦截式）、100MB 通用确认对视频作废、门槛=备份准入线（收进来=系统认可=进备份）、门槛内工程防线后移。
- [note-video.md](design/note-video.md) — 便签内嵌视频（附件态）：相册选择主路径+相机直拍次路径、附件态门槛（60s/5min/50-100MB，用户只感知时长）、封面卡懒加载与内存纪律、SAF 可持久化 URI 待实测前置依赖。
- [content-pipeline.md](design/content-pipeline.md) — 内容管线设计：富文本归一化（lib/doc/ 接口+Registry，html/pdf/plain → Markdown 子集）与文件引用策略（引用原件不复制、attach_state 状态机、分享后弹提醒+快捷导入）；详情页「文档形态」改造与自建富文本渲染器（弃 flutter_markdown_plus）的 SSOT。
- [attach-ownership.md](design/attach-ownership.md) — 附件持有机制说明：导入=复制/分享=引用的语义总表、persist 授权决定可达性的 Android 链路、迁移兜底、按类型分档（纯文本释放 / PDF 一律持有作事实来源 / 媒体引用+迁移）、范围拍板（不考虑微信/QQ 源）与 iOS 缺口预留位。
- [rich-text-component.md](design/rich-text-component.md) — 富文本组件分层与结构化编辑设计：ContentBody 公共组件（sliver/inline 双面）、三层架构（规则层 RichDocument / 呈现层 / 调用层）、抹去 App 内 Markdown 用户暴露（结构化块编辑替代源码编辑，不留逃生舱）、私有块类型三出口护栏、视觉元数据前置（尺寸/OG/主色调，mymind 吸收）。
- [rich-text-media.md](design/rich-text-media.md) — 富文本行内媒体块设计：Image/Audio/Video 三块类型的三出口语法、ContentBody 呈现（AspectRatio 占位/播放条/封面播放卡）、编辑态直接操纵、插入链路分期（音频先行，图片/视频 V2）；顶级媒体与行内媒体的边界划分。
- [md-template-schema.md](design/md-template-schema.md) — Markdown 模板文件格式约定（V2 资产协议）：Front Matter Schema + `{{slot}}` 占位符、解析容忍度基线（不崩溃不乱码）、存储边界（documents/templates/ 不进条目、进备份）；渲染/执行见 agent-workflow-skill.md。
- [native-rewrite-eval.md](design/native-rewrite-eval.md) — 全量原生 Android 迁移评估（draft，2026-11-20 拍板一步到位路线）：成本模型变化（AI 执行，验证对账为主约束）、模块迁移映射、生态缺口（PDF/公式排版）、E0~E5 执行阶段与在途工作改判、验收标准。
- [debug-bridge-e2e.md](design/debug-bridge-e2e.md) — app-debug-bridge 原生 UI 自动化框架设计（draft，2026-11-23）：P1 声明式用例框架（步骤/断言原语 + JSON 报告）、P2 编排端点接线（capabilityRegistry/落定判据）、P3 用例资产（对拍/选择/设置与 MCP 冒烟），验证口径与 release 零影响约束。
- [native-rewrite/behavior/README.md](design/native-rewrite/behavior/README.md) — 行为清单抽取通道（AI 施工规程载体）：生成通道禁读 Flutter 实现体、七字段清单模板、JIT 抽取与人工过目转正规程、golden 向量配套纪律。
- [native-rewrite/behavior/e1-data-action.md](design/native-rewrite/behavior/e1-data-action.md) — E1 数据与核心域对账清单（draft，T1.8 收官）：Dart data/action 测试清单 ↔ :core 157 例镜像对照、markdown 通道方案 B 事实源与实然怪点、交付面清点与 C3/C4 对拍锚点。
- [native-rewrite/behavior/e2-ai-domain.md](design/native-rewrite/behavior/e2-ai-domain.md) — E2 AI 域对账清单（draft，T2.10 收官）：AI 域测试清单 ↔ :core 267 例 + 真机 8/8 镜像对照、四项归属改判（E3/E4/E5）、T2.9 摘除拍板、E2 交付面与衔接清点。
- [native-rewrite/behavior/e3-mcp-face.md](design/native-rewrite/behavior/e3-mcp-face.md) — E3 MCP/goodhub 工具面行为清单（draft，T3.1 抽取）：C1 契约镜像——双承载协议面、实然 44 工具分族（参数/返回/错误语义）、prompts/resources/订阅面、SSE 帧流与 Binder _async 语义、怪点与文档≠实现登记、待裁决项。
- [native-rewrite/behavior/e4-selection.md](design/native-rewrite/behavior/e4-selection.md) — E4 列表批量选择模式行为清单（active，T4.3b2 JIT 抽取，2026-11-23 用户默认建议放行）：SelectionController 状态机、HeaderRow/ActionBar 形态、BatchActionExecutor 事务收口、五动作语义表、动作集视图收敛规则、让位矩阵与三页接线、对拍锚点。
- [native-rewrite/parity-checklist.md](design/native-rewrite/parity-checklist.md) — parity checklist（E4 UI 面=T4.17 ＋ E5 全域面=T5.1 扩展）：浏览/速记编辑器/块附件三域逐功能对照（原生落点+验证通道+判定）、像素终判三 PASS 与三页残差注记、双包语义对照（v1.3.2 vs native 五页）与版本演进差注记、E5 全域归属表 18 领域证据链对照与真机新增面汇总（T5.1b 批次）。
- [native-rewrite/behavior/e4-nav-vault.md](design/native-rewrite/behavior/e4-nav-vault.md) — E4 导航外围与安全域行为清单（active，T4.15）：抽屉三入口/保险箱门禁/FLAG_SECURE 接线/最近删除与任务队列两页/W6-a Pull 消费端投影状态机。
- [native-rewrite/behavior/e4-ai-diff.md](design/native-rewrite/behavior/e4-ai-diff.md) — E4 AI 会话态与 Inline Diff 行为清单（active，T4.16，2026-11-23 用户默认建议放行）：AiSessionController 三态机/settle 1500ms/实时库态判定、computeAiDiff 两阶段 LCS 与性能防线、DiffSheet 只读硬约束、RevisionSheet MVP 口径、T4.9 偏差修正清单。
- [native-rewrite/behavior/e4-theme-components.md](design/native-rewrite/behavior/e4-theme-components.md) — E4 主题令牌与组件库行为清单（active，T4.1）：恒定暗色令牌全量 override、动词→容器词汇表组件族九件、ContentCard/FilterChip 渐隐尾项/PrivacyBlurOverlay、品牌符号资产与色板重映射纪律。
- [native-rewrite/behavior/e4-wiring.md](design/native-rewrite/behavior/e4-wiring.md) — E4 宿主装配与生命周期行为清单（active，T4.2）：单 Activity Compose 壳、Repository→UI StateFlow 数据流、DraftStore/AnnotationStore 装配、生命周期枢纽口径、AppNav 路由表与返回三落法。
- [native-rewrite/behavior/e4-home.md](design/native-rewrite/behavior/e4-home.md) — E4 主列表页行为清单（active，T4.3）：HomeShell 3 tab 保态/保险箱子态、InboxPage 双查询双列表、顶栏一体块隐显、QuickNoteBar 壳（跟手渐展/草稿三口）、拆解修正注记与像素基线锚。
- [native-rewrite/behavior/e4-workspace.md](design/native-rewrite/behavior/e4-workspace.md) — E4 工作区页行为清单（active，T4.4）：卡片网格封面拼贴、创建整页仪式（绳结/承诺门）、长按管理弹层、区内瀑布流。
- [native-rewrite/behavior/e4-search.md](design/native-rewrite/behavior/e4-search.md) — E4 全屏搜索页行为清单（active，T4.5）：纯关键词实时查询（chips 10-03 拍板移除/排序固定最新——实然修正 §1）、×双分流/空白返回三口、四态渲染、选择模式 T4.3b2 锚、search_S1 基线锚。
- [native-rewrite/behavior/e4-mcp.md](design/native-rewrite/behavior/e4-mcp.md) — E4 MCP 网关页行为清单（active，T4.7）：服务开关起停/前台保活、token 24hex 掩码·复制·确认重生成、调试 sheet 入口接线、USB 通道方向 reverse→forward 实然修正（§1）、mcp_S1 基线锚。
- [native-rewrite/behavior/e4-settings.md](design/native-rewrite/behavior/e4-settings.md) — E4 设置页+自更新行为清单（active，T4.6）：9 节设置树全量（AI 模式 5 开关/机器码/翻译组/三档模型卡/数据组）、MCP 调试手势实然修正、S3 备份装配锚 (候) T4.6b、update 域四件移植与串包防线、C5 键位逐字。
- [native-rewrite/behavior/e4-detail.md](design/native-rewrite/behavior/e4-detail.md) — E4 详情页公共区行为清单（active，T4.8 门前/T4.9 门前件）：页面骨架/标题原地编辑/底栏 3 格/⋯面板词汇表条件收录/分享两路分流/灵感区骑框签五态/待办 FNV-1a 平行挂账/编辑态门面；工具箱无入口、灵感区非流式等实然修正 §1；C4/C6 对拍锚。
- [native-rewrite/behavior/e4-typing.md](design/native-rewrite/behavior/e4-typing.md) — E4 打字面富文本节行为清单（active，T4.8 门前「播种」面）：段模型（id 身份/local:// 相对标记）、文本真相三维 runs（InlineMark 8 种/行级标题列表互斥/续行吞入）、序列化与播种 codec 面、三层护栏口径、T4.11 外壳续抽边界。
- [native-rewrite/behavior/e4-detail-types.md](design/native-rewrite/behavior/e4-detail-types.md) — E4 类型模板族行为清单（active，T4.10）：Registry 七类型文档流逐字照录、audio 页面级播放服务单例红线、视频常驻+全屏播放器、关键区间附录、字幕数据面与导出、AnnotatedImage/OG 卡/文件 tile 拆解修正。
- [native-rewrite/behavior/e4-blocks.md](design/native-rewrite/behavior/e4-blocks.md) — E4 块媒体与块工作流行为清单（active，T4.12）：行内媒体块渲染（图首帧探测定版/音字幕叠层/视频封面卡）、三级能力页两形态、工作流轨/产物卡、切片编辑器四层回退、文本块 AI 入口裁决 A。
- [native-rewrite/behavior/e4-capture.md](design/native-rewrite/behavior/e4-capture.md) — E4 采集链路行为清单（draft，T4.13）：系统分享接收（payload 形状坑/分型直存矩阵/ref-owned）、TextCollector 合并模式、AddSheet/QuickNoteSheet 分类型表单、扫描文档 GMS 流、录音弹框全量形态、自建拍摄页+视频门槛、附件迁移清单页两段式编排、已落位面与 12 条 quirk。
- [native-rewrite/behavior/e4-annotation.md](design/native-rewrite/behavior/e4-annotation.md) — E4 标注画布族行为清单（draft，T4.14 门前件）：画布手势状态机五态与排他锁/渲染纯函数三消费方墨水不接主题/loupe 复渲染取景矩阵/列表五件事显隐四纪律/宿主全屏悬浮装配/导出合成新文件、三挂点专项（返回兜底/状态恢复/全屏淡入）、数据面 E1 已落不重复抽取与遮挡入口 quirk 照录。
- [native-rewrite/behavior/e5-s3-backup.md](design/native-rewrite/behavior/e5-s3-backup.md) — E5 S3 备份域行为清单（draft，T5.3 JIT 抽取）：C5 备份包格式与 manifest schema v1 防御语义逐字、S3Client path-style/SigV4 三头/五操作族/Multipart 分片/错误六类、snapshotTo/restoreFrom 数据原语（VACUUM INTO/ATTACH 六表/派生缓存归零）、BackupService 状态机与备份恢复顺序（manifest 最后=提交标记）、白名单制收集器（Vault 排除/四派生目录/行内媒体）、设置页区块与互通判据（Flutter 版产物双向恢复）。
- [agent-workflow-skill.md](design/agent-workflow-skill.md) — V4 Agent 工作流与 Skill 体系：模板（用户视角）/Skill（AI 视角）一体、SlotSpan 双向渲染 AST 扩展、HCI 四对策（零阻力入口/先猜后问/生命周期/延迟透明化）、执行引擎归 AI 客户端、save_skill 高权限门控。

- [ai-e2e-pilot.md](design/ai-e2e-pilot.md) — 真机 AI 能力自动化验收（试点）：跨 App AI 任务闭环的分层（设备可测性 / 薄管道 CLI / 声明式用例编排）、端口与令牌发现契约、摘要与分类双态断言、重复采样与失败现场、数据 owner 侧标签回写护栏（goodhub 保持通用）。
- [mcp-permission-ownership.md](design/mcp-permission-ownership.md) — MCP_SERVER 权限定义权归属治理：定义权归 goodhub 宿主单源、插件仓纯 `<uses-permission>` 引用；五仓改动面/部署顺序硬约束/definer-client 实证结论与验收口径。
- [perf-tuning.md](design/perf-tuning.md) — 性能调优 epic SSOT（active 2026-12-31）：三项范围拍板（冷启动 Baseline Profile / 列表滚动 / LIKE→FTS）、三层基线度量体系（JVM 按需基准 / 真机 Macrobenchmark / 体积记录）、基线数据表与热点候选池。

## engineering（工程规范）

- [ai-dev-spec.md](engineering/ai-dev-spec.md) — AI 协作开发规范：人+AI 双操作者的可判定约束——架构/编码/跨平台规约、AI 操作者专章（身份权限/写路径/错误/并发）、反模式与「明确不做」清单、规范自身维护协议。
