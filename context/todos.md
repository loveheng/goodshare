---
memo: todos
format: v3
---

# 待办列表

<!-- 格式约定 v3 · SSOT = 全局 skill memo-collector（~/.agents/skills/memo-collector/SKILL.md §0）
- 每条：`- [ ] [YYYY-MM-DD] (类型)[(状态)?](层:Ln)?(重:轻/中/重)? 标题 (src: ...)`
- 状态枚举：降级 / 暂缓 / 候（机器可解析，勿用 emoji）
- 层 L0 引擎 · L1 平台 · L2 数据 · L3 加工 · L4 UI；重 轻/中/重
- 版本绑定项(V3/V4)可省日期，保留 [ ]
- 长期行为：每会话结束按 @todo-groom 仪式归并去重；每周一自动化巡检防回潮
-->

## misc
- [ ] [2026-12-31] (优化) (暂缓) (层:L1) (重:中) T2.1 真机性能基线补采（perf-tuning epic 转维护态）：debug bridge 降级口径——冷启动耗时/滚动帧（app-debug-bridge 8768 随包可用，不装包不清数据）；SSOT=docs/design/perf-tuning.md 基线表 (src: ai, perf-tuning 收尾)
- [ ] [2026-12-31] (优化) (候) (层:L3) (重:中) previewOf rich_text 逐条 JNA 解析热点定谳（MCP list_items 36ms 中占 ≈30ms；列表卡片路径同源嫌疑）——待真机帧数据窗口 (src: ai, perf-tuning JVM 基线)
- [ ] [2026-12-31] (优化) (暂缓) (层:L1) (重:中) T3-1 Baseline Profile 落地——生成依赖 macrobenchmark connected 面（UTP pm clear 事故，个人主装机禁跑），待专用测试设备 (src: ai, perf-tuning 收尾)
- [ ] [2026-12-31] (风险) (层:L1) (重:中) 真机验收窗口作业前清单：任何 gradle connected/instrumented 面（UTP 会对 target 包 pm clear + 测后卸载双包）严禁在个人主装机执行——性能采集走 debug bridge（不装包不清数据）；connected 面仅限专用测试设备 (src: ai, perf-tuning T1.3 事故 lessons device-connected-utp)
- [ ] [2026-12-31] (优化) (暂缓) (层:L0) (重:轻) ASR 模型源迁移 R2 + 换新版（低优先/暂缓；2026-12-31 落点描述改写对齐原生）：模型改为 csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09（model.int8.onnx 237,115,547 / tokens.txt 315,894）+ csukuangfj/sherpa-onnx-paraformer-zh-int8-2025-10-07（238,429,929 / 75,756，川渝方言版）；分发方式改为 Cloudflare R2 自托管 tar.gz 包（域名 https://r2.oklhj.eu.org，包的完整 URL 待用户提供），原生落点=core/ai AsrModelManager 改「单包 + entries」结构 + 下载→解压→逐文件校验→删包。未决：是否保留 whisper-small 多语种档、方言版是否契合场景（否则换 paraformer-zh-2024-03-09，227,330,205 / 75,354）。现状可用（hf-mirror 三档已能下载），无需紧急处理 (src: ai, 2026-12-31 groom 改写（原 2026-10-15 遗留）)
- [ ] [2026-11-08] (功能) (候) (层:L2) (重:中) 宿主不可达状态出口族（云端+端侧，改判 2026-11-21 原生版落点）：①云端任务链路「宿主长期不在线」无终态——DB pending 无限悬挂（等待徽标 10s 后永久停留），无过期/用户取消出口（对比端侧已有 24h 本地过期清账）；②端侧路径「宿主离线」失败即丢——complete() 环境态失败无本地登记、宿主上线不自动补发（重试=页面内人工按钮），未安装/未启动/未绑定 UI 全收敛「宿主未连入」同一文案；方向=失败登记（复用 OnDeviceTaskRecord 扩状态）+宿主可达性探测（queries 包可见性+bind 态）+可辨识文案与出口（未安装→引导安装；未启动→一键唤起复用 host_launch）｜并入自「云端终态」「端侧补发」两条 (src: ai, 2026-11-08 双向状态统计)
- [ ] [2026-09-28] (风险) (层:L3) (重:中) 长视频/长音源转写待验族（落地时一并实测）：①长视频 16k 单声道 WAV 临时文件约 115MB/小时落 systemTemp，既有 10 分钟超时策略未覆盖视频场景→评估分段/清理与超时上限；②VAD bufferSizeInSeconds=100 长音源溢出（>100s 触发 circular buffer overflow 告警，sherpa 报「数据未丢失」，桌面复现确认）｜并入自「VAD 溢出」条 (src: ai, design-docs-review+字幕管线深度评估)
- [ ] [2026-10-02] (功能) (候) (层:L4) (重:重) 视频轻剪辑页（区间选择器）+ 多段剪辑批次模型：交互=超门槛拦截一键进独立路由页+预留 AI 区间操作路径；唯一动作「切」（scrubber 拖动粗定位+按住慢放精调：静止 200-250ms 触发、回退 1-1.5s 含反应补偿、0.5x 起步、拖动停顿 500ms 触发且不回退，抬手定点正速续播；包含式补偿 in 前移 0.3-0.5s/out 后延 0.3-0.5s；北极星一次剪对率 ≥85%；不做字幕/变速/拼接/逐帧按钮；产物=原件时间轴裁剪原样副本，重新过门槛校验后进收集链路）；批次模型=一次进入一个工作批次（区间逐个「收进本次」入暂存架、scrubber 色带防重叠、>10 段软提示、完成逐区间过门槛、默认产出 N 独立条目可选合并）；音频不建剪辑页不挂入口仅架构预留（TrimAction 泛化 mediaType+媒体无关壳）；SSOT=docs/design/video-trim.md §1/§5.1，轻剪辑页动工时一并实现勿单独排期｜并入自「轻剪辑独立页面」 (src: ai, 交互评估对话)
- [ ] [2026-11-23] (风险)(暂缓) T4.17b 人工面走查清单（2026-11-23 用户拍板跳过人工面，随 E5 发布窗口/日常使用回录；T4.17 走查批的真机人工部分汇总，adb 不可达面）：①T4.9=分享 PDF 路[需音视频条目]/MachineViewPage[machine_mode 开]/AiSessionBar[需 AI 写回 pending 场景数据] ②T4.11=杀进程草稿恢复复验/凹槽校平/浮层手感/IME 组合态选档 ③T4.12=block_key 逐字口径/块五工具队列闭环/工作流轨手感 ④T4.14=手势手感/loupe 跟手帧率/触觉两档/返回兜底三态/TalkBack 全量走查/横竖屏旋转/杀进程恢复复验 ⑤T4.16=Diff 呈现/接管 Toast→历史面板/还原·恢复闭环（pending 场景数据与 T4.9 同批）⑥T4.4=创建命令链触摸确认（adb input 不达 Dialog TextField）⑦T4.15b=FLAG_SECURE 真实手势截屏验证（人工拍板 SurfaceView avenue 取舍）⑧触感映射全量走查（ui-design §6.0：进入 light/成功 medium/危险 heavy 三档核对）｜验收: 人工面逐项过+问题回录 (src: T4.9/T4.11/T4.12/T4.14/T4.15/T4.16 各轮挂账汇总 T4.17 轮)
- [ ] [2026-12-31] (优化) (候) (层:L1) (重:轻) 旧版端侧 LLM 用户模型文件残留清理（不阻塞）：老 Flutter 版下载的 ~1.5GB 模型文件无代码消费——随更新页清缓存入口或用户自行清理（仓库样例 llm-manifest.json 已于 2026-12-31 清理） (src: ai, 2026-10-15 LLM 迁出遗留物清理余项)
- [ ] [2026-10-02] (功能)(暂缓)(层:L4)(重:轻) 图片标注吸附数值微显（image-markup.md §5 标「可选」）：拖锚点时锚点旁浮出小数值（45°、宽 320px 等）、松手即隐——纯精度增强非必做项，用户已拍板**暂缓**（2026-10-02），真机验收反馈有需要再排期 (src: ai, 用户拍板暂缓)
- [ ] [2026-10-02] (功能)(降级)(层:L4)(重:重) 工具箱收敛+预置链实施：详情页单一「工具」胶囊→工具箱 BottomSheet（预置链置顶+状态行，底栏 5 项恒定）；预置链「提取并翻译」（image=ocr→translate、audio/video=transcribe→translate，产品固定）；工程大头=TranslateCommand 产物化（译文写回 translated_md）+ 队列链式触发。**2026-10-02 降级**：加工主体拍板 MCP 优先，人类端只留按需轻量入口，排序殿后；预置内容建议补「转写并摘要」「OCR 并打标」 (src: ui-design §4.3/§4.4, 2026-09-30 拍板)
- [ ] [2026-10-03] (功能)(候)(层:L3)(重:重) 冷门音视频格式云端处理体系：ffmpeg 替换为平台原生（MediaCodec/AVFoundation）后解不了的边缘格式（ac3/wma 等），**后续走云端体系处理**；现阶段一律降级提示「格式不支持」，不做静默失败。依附：ffmpeg→原生替换立项（P2 端侧转码管线落地时按此口径实现降级文案），勿单独排期 (src: 用户拍板)
- [ ] [2026-10-05] (功能)(层:L1)(重:轻) Clip 无 MCP 工具（待拍板）：本仓 Clip=视频切片（startMs/endMs+extract/transcribe/summary），非网页剪藏——外部 Agent 知识输入已有 collect/add_item 承载；如做须按「AI 提议视频区间→人类确认」独立设计（标记≠处理拍板）。Human-AI 对称其余三项已闭环（2026-10-05：Reprocess/Reclassify 转正回 ⋯ 面板、RemoveFromWorkspace 转正批处理条、supportedOps 摘 set_ai_*） (src: ai, 全页面闭环盘点)
- [ ] [2026-09-30] (功能)(层:L3)(重:中) 行内媒体块 V2 插入链路：图片相册选取+压缩+OSS 上传（产出 https url 写 ImageBlock，「📷」按钮）；音频/视频本地行内插入（依赖多端资产同步机制）；视频封面提取（顶级+行内，引入 video_thumbnail 类依赖走 Job 化） (src: rich-text-media §5)
- [ ] [2026-09-30] (功能)(层:L2)(重:中) 【Epic】超长文本管线（Phase 2→4）：①归一化分块——按标题层级 + 500-token 滑动窗口切分 `human_md`，`item_embeddings.chunk_index` 已预留，先补生产侧切块；②解析 Isolate 异步化——`MarkdownSubsetParser` 移出主线程，30k/60k 字符桌面实测 18/19ms，真机 AOT 以实测为准定阈值并覆盖编辑器保存 serialize；③向量引擎落地 + RAG/Map-Reduce 摘要——嵌入生产者写 `item_embeddings` 分块向量，超长摘要先分块再归并，解 Context 溢出。分步推进 (src: content-pipeline long-text, rich-text-media §8)
- [ ] [2026-09-28] (优化)(层:L0)(重:轻) 源语识别替换启发式：当前 `detectSourceLanguage` 为字符分布启发式（已标 DEGRADE），接入语言识别能力后替换，接口不变 (src: ai, translation-skeleton)
- [ ] [2026-09-28] (功能)(层:L0)(重:中) 真离线翻译引擎（OPUS-MT / 自托管小模型）：翻译层骨架已就位，实现 `TranslationEngine` 并注册进 `TranslationRouter` 即可接棒——国内 ML Kit 语言包不可达时才有译文产出 (src: ai, translation-skeleton)

- [ ] [2026-10-02] (功能)(层:L4)(重:轻) 回收站（最近删除）页接入长按批量选择模式：动作集「恢复/彻底删除」，彻底删除需强二次确认；长按批量选择模式 epic 样板验收后另排 (src: 用户拍板)
- [ ] [2026-12-31] (功能) (候) (层:L3) (重:中) 列表语法增强批次（需先在原生 rich_text 解析器复核现状）：①裸待办并入前序列表（- item 紧跟 [ ] task 不拆两块）②多行列表项续行缩进；两条同批，改序列化产出须同步重写快照基线并回归 scanTodoTexts/inlineSpans/凹槽勾选态 (src: ai, 阶段0 决策默认 2026-12-31 重述)
- [ ] [2026-12-31] (功能) (层:L3) (重:中) AI 写入归一层：原生 ItemActionHandler 对格式全集外语法做语义映射而非剥壳（映射即降级须 R1 note 告知，仅罕见结构走映射）；MCP 文本写入工具描述同步声明支持全集 (src: ai, 阶段0 决策默认 2026-12-31 重述)
- [ ] [2026-12-31] (功能) (候) (层:L3) (重:中) 视频主体条目复核与收口：原生已有 video item_type；核对入口分叉（添加附件 vs 视频条目）/宽门槛（拟 ≤10min / ≤500MB）/封面与转写 Job 化/播放懒加载/大文件三态兜底 (src: ai, 阶段0 决策默认 2026-12-31 重述)
- [ ] [2026-12-31] (功能) (层:L1) (重:重) 鸿蒙 OHOS 原生适配评估（分享接收/后台保活/构建链） (src: ai, 阶段0 决策默认 2026-12-31 重述)
- [ ] [2026-12-31] (功能) (层:L1) (重:重) iOS 端原生适配评估（需 macOS 构建；分享接收/前台保活/MCP 可用性验证） (src: ai, 阶段0 决策默认 2026-12-31 重述)
- [ ] [2026-12-31] (优化) (候) (层:L2) (重:重) 详情页读侧 repo 直调收口·统一查询层专项（后续决策候选：Repository 只读口轻封装，收口读侧直调） (src: ai, 阶段0 决策默认 2026-12-31)
- [ ] [2026-12-31] (风险) (层:L1) (重:中) targetSdk 35+ 升档评估（2026-12-31 拍板暂缓升 35）：先评估 Android 15 dataSync 6h/24h 豁免申请路径与现状三件套兜底（onTimeout 自停+可观测降级+每小时恢复闹钟）窗口期，再决定是否排期升档 (src: ai, 阶段0 决策默认 2026-12-31)
- [ ] [2026-12-31] (优化) (候) (层:L3) (重:中) 失败任务自动重试/死信机制设计（推翻 V2 划期须独立设计；先走详情页重处理+队列分页手动恢复链路） (src: ai, 阶段0 决策默认 2026-12-31)
- [ ] [2026-12-31] (修复) (层:L4) (重:轻) 队列页 listTasks(limit=50) 截断早期失败项不可见：加分页或失败筛选入口 (src: ai, 阶段0 决策默认 2026-12-31)
- [ ] [2026-12-31] (修复) (层:L4) (重:轻) 详情页「重新处理」类型扩展：REPROCESS_TYPES 现仅 {image,url,chatlog} → 补 document/audio/video/note 失败后重处理入口（Dart 对位规则同步核对） (src: ai, 阶段0 决策默认 2026-12-31)
- [ ] [2026-12-31] (功能) (层:L4) (重:轻) is_processed=-1 失败态 UI 消费：条目卡轻量「处理失败」徽标 + 详情页状态行（人 AI 对称；按 goodshare-ui 规约落地） (src: ai, 阶段0 决策默认 2026-12-31)
- [ ] [2026-12-31] (环境) (层:L2) (重:轻) PdfToMdGoldenTest 2 例因 libpdfium.so 不可得被 assumeTrue 跳过（非失败；环境依赖缺失，需保证 CI/开发机 pdfium 原生库可得） (src: ai, 2026-12-31 复核 test-results) (src: ai)
- [ ] [2026-12-31] (风险) (层:L4) (重:轻) 空 todo 行双回车偶发面板自关闭（单次实测，待观察复现） (src: ai, debug-bridge-e2e 收尾转出) (src: ai)
- [ ] [2026-10-10] (优化)(候)(层:L1)(重:轻) 候选：llm_tags 改接 ML Kit 实体提取（analyze_text 同族）保留 goodshare 本地打标——语义变更（LLM 关键词→ML Kit 实体），需单独设计拍板｜改判 2026-11-21：原生版落点 (src: ai)
- [ ] [2026-12-16] (优化) (层:L4) (重:轻) QuickNoteBar 展开态 no-op detectTapGestures 评估结论=保留现状：穿透修复已模拟器实证（2026-12-15），根修法（容器 clickable(indication=null) 或 awaitEachGesture 只消费 down）在手势竞技场上对子件长按/双击的干扰语义未经真机回归，切换反而可能回归已修 bug；待真机走查展开态内子件长按/滑动后一并评估 (src: ai, 2026-12-16 设计评审评估结论)
- [ ] [2026-12-16] (风险) (层:L2) (重:中) 跨仓契约 version_conflict 范围收窄（2026-12-16 核实）：仅远程 apply_ai_result 带 expected_version 时撞 conflict→failed（SeamTools intArg 透传）；本地管线回写 expectedVersion 默认 null 不校验 CAS（UpdateItemCommand 等全部默认 null）——原条目「本地管线回写与 apply_ai_result 抢 version」表述范围过宽已收窄。生产侧待办不变：远程任务 version_conflict 需宿主重读 version 重试或入队冻结版本语义 (src: ai, 2026-12-16 设计评审范围收窄核实)


- [ ] (功能)(层:L3)(重:重) app 内 agent/自动化引擎（**已划 V4**，2026-10-02 拍板）：app 兼作 MCP host（第四 `CommandActor.agent` 槽位）+ 对外连其他本地 MCP 服务（日历等）；起步=固定工作流引擎（确定性管道+局部 LLM 判断点，离线可靠），通用 LLM agent 后置（端侧 1.5B 多步调用可靠性不足/云 API 破坏离线承诺）；价值=住进手机生命周期（充电/后台/定时，复用 AiQueueService 基建），补桌面 host 不在线空档。硬纪律：独立成层、业务层零耦合，其他 app 只出现在工作流配置数据里。前置：V2 素材加工（event.v1 等）+ V3 分域授权。SSOT：PRD §9 V4 行
- [ ] (功能)(层:L1)(重:重) MCP 客户端分域授权（**已划 V3**，2026-10-02 拍板「V2 先把加工链路走通」）：客户端注册表（按客户端发 token）+ 三维权限域——工具域（tools/list 按 scope 过滤）、数据域（类型/工作区白名单，沿用 Vault 排除）、内容形态（raw/processed 二档，processed 与 V2 打码层协同）；默认新客户端=只读+processed+Vault 排除，预设 2-3 档避免细粒度矩阵；设置页「接入客户端」管理区（生成/吊销/选档）。方案评估见 2026-10-02 会话，SSOT：PRD §9 V3 行
- [ ] (功能)(层:L1)(重:中) ACTION_PROCESS_TEXT：任意 app 选中文本一键收集（需自定义平台通道）
- [ ] (功能)(层:L4)(重:中) 标签管理（编辑/筛选）；数据量大后评估 FTS 全文索引替换 LIKE（2026-12-31 perf-tuning 评估改判：CJK 分词两难——unicode61 丢中缀命中/trigram 两字词用不上索引，非干净 swap；列表排序热点已由复合索引修复，FTS 降级为万级数据量+语义取舍拍板后再评估）
- [ ] (风险)(层:L1)(重:中) 国产 ROM 省电策略可能杀前台服务：真机验证华为/小米等存活情况，必要时引导加白名单
- [ ] (功能)(层:L4)(重:轻) 启动页 splash 自定义（自「图标与启动页」拆出，待办）
- [ ] [2026-10-03] (功能)(候)(层:L3)(重:轻) 录音弹框语言选择：参考稿的「中文 ▼」暂未做——转写语言现状=ASR 模型档位 SSOT（asr.dart language:'auto'），「语言随条目走」管线未建，不做假下拉；待 item 级语言标注→transcribe 任务透传落地后补 (src: 用户参考稿, ai 权衡)
- [ ] [2026-11-06] (功能)(候)(层:L1)(重:轻) 公共包 app_debug_bridge 端口顺延协商 + goodhub 补 stateProvider/resetHandler/screenshotProvider 与手动 trigger action；现状靠宿主装配期互异端口 + 按包名发现 + 冷启动 catch-up 覆盖，接第三个 App 前再评估 (src: ai-e2e-pilot 跨仓移交件)
