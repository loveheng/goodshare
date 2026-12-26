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
- [ ] [2026-12-16] (风险) [long] (层:L4) (重:中) is_processed=-1 失败态 UI 零消费面（人 AI 对称性破缺，待用户拍板徽标形态）：schema 明载 -1 失败/markItemFailed 写 -1/MCP 快照带 is_processed（AI 可读），但 native/app 全部 UI 文件零引用→条目级失败对人类用户不可见只有任务队列页见任务级 failed；「人 AI 同读一份」纪律 UI 层实际没接，加徽标=新 UI 改动须过 goodshare-ui 规约 (src: ai, 2026-12-16 设计评审（待用户拍板）)
- [ ] [2026-12-16] (修复) [long] (层:L4) (重:中) 失败任务恢复链路三处缺口（待用户拍板：自动重试推翻 V2 划期须先决断）：①QueueConsumer 无自动重试/死信（注释自认 V2 §3.5 范畴）②详情页「重新处理」只收录 {image,url,chatlog}（DetailOverflow REPROCESS_TYPES，Dart 对位规则）→document/audio/video/note 失败后详情页无重处理按钮 ③队列页 listTasks(limit=50) 截断早期失败项不可见 (src: ai, 2026-12-16 设计评审（待用户拍板）)
- [ ] [2026-12-16] (优化) (层:L4) (重:轻) QuickNoteBar 展开态 no-op detectTapGestures 评估结论=保留现状：穿透修复已模拟器实证（2026-12-15），根修法（容器 clickable(indication=null) 或 awaitEachGesture 只消费 down）在手势竞技场上对子件长按/双击的干扰语义未经真机回归，切换反而可能回归已修 bug；待真机走查展开态内子件长按/滑动后一并评估 (src: ai, 2026-12-16 设计评审评估结论)
- [ ] [2026-12-16] (风险) (层:L2) (重:中) 跨仓契约 version_conflict 范围收窄（2026-12-16 核实）：仅远程 apply_ai_result 带 expected_version 时撞 conflict→failed（SeamTools intArg 透传）；本地管线回写 expectedVersion 默认 null 不校验 CAS（UpdateItemCommand 等全部默认 null）——原条目「本地管线回写与 apply_ai_result 抢 version」表述范围过宽已收窄。生产侧待办不变：远程任务 version_conflict 需宿主重读 version 重试或入队冻结版本语义 (src: ai, 2026-12-16 设计评审范围收窄核实)
- [ ] [2026-12-16] (风险) (层:L3) (重:中) 队列心跳/reclaim 参数错位隐患：QueueConsumer 心跳 executor 创建了但需补读 :157+ 确认 scheduleAtFixedRate 是否真落地（若缺则心跳形同虚设）；即便存在 reclaim 30s 阈值与任务超时 60~600s 错位→转写任务允许跑 600s 但 reclaim 30s 就退回 pending，心跳缺失/延迟时长任务被误回收重跑（重跑再花最多 600s 循环放大）；reclaim 调用点都是单点触发非周期巡检 processing 卡死且无人切前后台时僵尸任务无限滞留 (src: ai, design-review)
- [ ] [2026-12-16] (优化) (层:L1) (重:轻) debug-bridge.sh mktemp 临时文件清理仅 happy-path：system_ui 命令 mktemp 写 XML 后 python3 解析再 rm，中间 python3 抛非 ParseError 异常或脚本被中断 rm 不执行临时文件泄漏 /tmp；set -u 但无 trap EXIT 信号兜底；另 set_text matchIndex 缺口（多段编辑器定位不可靠）挂 40+ 天未兑现 (src: ai, design-review)
- [ ] [2026-12-16] (优化) (层:L4) (重:轻) InboxPage 下拉刷新最小驻留 800ms 硬编码魔数：与 M3 指示器入场动画约 500ms 耦合但未引用常量；查询变慢 >800ms 时 delay 计算为 0 指示器立即消失用户看不到「刷新完成」反馈退化为转圈突然停；健壮做法=监听指示器动画状态回调或 refreshing=true 时独立协程计时 800ms 后再允许 false (src: ai, design-review)
- [ ] [2026-12-16] (修复) (层:L2) (重:轻) snapshotTo 失败路径泄漏 .snap.part：Repository.kt catch 块只 close snap 连接不删 temp 文件，VACUUM INTO 成功但后续编辑/rename 失败时 .snap.part 残留；rename 失败也走 catch temp 同样泄漏；BackupSnapshotTest 三例全测成功路径零失败路径覆盖（无 failure injection） (src: ai, design-review)
- [ ] [2026-12-16] (测试) (层:L4) (重:中) e2e 真机测试种子数据漂移未闭环：scripts/e2e/ui-cases/*.json 5+ 用例硬依赖设备预置种子（媒体面测试图片/T5.2 seed 等）但 ui-e2e.mjs 无 seed/setup 步骤完全依赖设备已有数据；instrumented test 装机 uninstall+install 清空 external files 种子消失→重装设备必挂；devlog 只说「已登记待办」未见闭环条目；2026-12-26 部分闭环：recycle-bin-smoke 恢复回位锚点「中文内容 复验 delete_item」断链（种子脚本无产出）已对账修为 seed A 标题，其余用例锚点未逐例复核 (src: ai, design-review)
- [ ] [2026-12-16] (风险) (层:L4) (重:轻) MathContent runCatching 降级成死代码：jlatexmath 0.1.0 对 frac{ 等非法输入静默容错不抛错→getOrNull() 恒非 null→「非法源码→等宽源码」degrade() 分支从未执行；12-07 已知情改钉测试但生产降级分支仍悬空，渲染失败真正出口不存在（库某天抛错才能兜） (src: ai, design-review)
- [ ] [2026-12-26] (功能) (层:L1) (重:轻) app-debug-bridge 语义点按能力扩展：tap_node/tap_text 仅覆盖主 window Compose 树，⋯BottomSheet/Dialog 独立 window 内节点不可见→ui-cases 被迫 tap_bounds 物理坐标（recycle-bin 删除行/确认钮、vault-write 移入行；media-fullscreen 图片 tap 在主 window 但 clickable 在外层 Box、label「图片条目」在内层图节点，语义点击是否穿透祖先 clickable 未实证）；SDK 侧补跨 window 查找或 label 祖先 clickable 穿透后可语义化，真机布局失配问题随之消除 (src: ai, 2026-12-26 e2e 种子对账轮)
- [ ] [2026-12-26] (风险) (层:L1) (重:中) targetSdk 35+ 升档与 dataSync 豁免申请评估（待用户拍板）：P1-4 已落「onTimeout 优雅自停+可观测降级+每小时自动恢复闹钟」三件套兜底，但 Android 15+ 设备 6h/24h 配额内 MCP 后台保活仍有窗口期断链（小时级重试延迟）；升 35 可用 onTimeout 主动治理+考虑 FOREGROUND_SERVICE_TYPE_SPECIAL_USE 或 mediaProcessing 等豁免路径，但连带 35+ 行为变更面（edge-to-edge 强制等）须全量评估；现状 targetSdk=34 在 Android 14 设备无超时限制 (src: ai, 2026-12-26 全项目体检 P1-4)
- [ ] [2026-12-26] (功能) (层:L2) (重:中) 详情页读侧 repo 直调收口（待设计决策）：AppGraph.repo 直调 20+ 处（DetailPage AI 会话 readItem/readLatestAi、BackupService 例外面、设置页等）——两个方向二选一：①统一查询层（Repository 只读口轻封装）②登记「读侧例外」白名单文档化。决策后施工；编辑/分享/标题等动作面收口同理 (src: ai, 2026-12-26 全项目体检 P1-2 剩余)
- [ ] [2026-12-16] (修复) (层:L1) (重:轻) McpHttpServer 头读取无长度上限：T4.9 修了 body 字节读但请求行/头仍走 readLine 无行长度/头总数上限（超长行无界累积内存 DoS 面）；soTimeout 90s 全局兜底掩盖任何「读不满」类新挂死（与刚修同形态触发面移到头部）；90s 同时是 sampling 反向窗口兜底改短会误伤参数耦合 (src: ai, design-review)

- [ ] [2026-10-15] (优化)(层:L1)(重:轻) LLM 迁出遗留物清理：仓库样例 `updates/llm-manifest.json` 已无代码消费（self-update.md 该节已标退役）；用户设备上已下载的 ~1.5GB 模型文件成孤儿（不强制清理，M2 已知残留）——自更新「清理缓存」入口或下次发版时一并处理 (src: ai, 2026-10-15 文档漂移对账)

- [ ] [2026-10-05] (功能)(层:L1)(重:重) 独立 MCP 日程 app「拾光/shiguang」（**已立项**，仓库 ~/app/shiguang，设计冻结稿 e72b737）：大脑在桌面 AI 客户端（零端侧 LLM，复刻 goodshare Human-AI 对称架构）；三表模型（plans 带 spec/open_items/importance、fixed_slots 带星期集合、blocks 带 source/pinned/label）、九工具面、三层行为层（instructions/prompts/skill）、确定性 Housekeeper 管家；SSOT=~/app/shiguang/docs/design/schedule-app.md（**已冻结**，十轮评审 392ea83：九工具面不变、模型仅 plans+5 字段 blocks+3 标志位）；下一步=flutter create + dev-init 起骨架、MCP 框架层搬运 (src: 用户发起，十轮评审后冻结)
- [ ] [2026-10-02] (测试)(层:L0)(重:中) ~~端侧 LLM 4B 档真机实测~~**迁出至宿主仓**（2026-10-15）：goodshare 已不持有端侧 LLM（ai-app-split M2），4B/NPU 选型归 goodhub 账本（宿主 BYOK 云端已通、端侧模型档选型待宿主侧排期）；本仓不再跟进 (src: ai, 4B/NPU 讨论链拍板 → 2026-10-15 归属更正)
- [ ] (功能)(层:L3)(重:重) app 内 agent/自动化引擎（**已划 V4**，2026-10-02 拍板）：app 兼作 MCP host（第四 `CommandActor.agent` 槽位）+ 对外连其他本地 MCP 服务（日历等）；起步=固定工作流引擎（确定性管道+局部 LLM 判断点，离线可靠），通用 LLM agent 后置（端侧 1.5B 多步调用可靠性不足/云 API 破坏离线承诺）；价值=住进手机生命周期（充电/后台/定时，复用 AiQueueService 基建），补桌面 host 不在线空档。硬纪律：独立成层、业务层零耦合，其他 app 只出现在工作流配置数据里。前置：V2 素材加工（event.v1 等）+ V3 分域授权。SSOT：PRD §9 V4 行
- [ ] (功能)(层:L1)(重:重) MCP 客户端分域授权（**已划 V3**，2026-10-02 拍板「V2 先把加工链路走通」）：客户端注册表（按客户端发 token）+ 三维权限域——工具域（tools/list 按 scope 过滤）、数据域（类型/工作区白名单，沿用 Vault 排除）、内容形态（raw/processed 二档，processed 与 V2 打码层协同）；默认新客户端=只读+processed+Vault 排除，预设 2-3 档避免细粒度矩阵；设置页「接入客户端」管理区（生成/吊销/选档）。方案评估见 2026-10-02 会话，SSOT：PRD §9 V3 行
- [ ] (功能)(层:L1)(重:重) iOS 端适配：需 macOS 构建；验证 receive_sharing_intent iOS 行为与前台服务限制（预期「app 前台时 MCP 可用」）
- [ ] (功能)(层:L1)(重:重) 鸿蒙 OHOS 适配：flutter_flutter fork + receive_sharing_intent/flutter_foreground_task 插件 ohos 化
- [ ] (功能)(层:L1)(重:中) ACTION_PROCESS_TEXT：任意 app 选中文本一键收集（需自定义平台通道）
- [ ] (功能)(层:L4)(重:中) 标签管理（编辑/筛选）；数据量大后评估 FTS 全文索引替换 LIKE
- [ ] (风险)(层:L1)(重:中) 国产 ROM 省电策略可能杀前台服务：真机验证华为/小米等存活情况，必要时引导加白名单
- [ ] (功能)(层:L4)(重:轻) 启动页 splash 自定义（自「图标与启动页」拆出，待办）
- [ ] (文档)(层:L1)(重:轻) release 签名配置文档化（keytool + signingConfig）
- [ ] (功能)(层:L1)(重:中) Shorebird 接入收尾：本机被两件事挡住——官方安装脚本 404（改用 GitHub release 包手动装）+ api.shorebird.dev TLS 握手失败（需代理）；用户侧网络可用时按 docs/guide/self-update.md §2 走 shorebird init/login/release
- [ ] (风险)(层:L1)(重:轻) 自更新 release 包当前用 debug 签名（模板默认），正式分发前配置 release keystore 并在 shorebird 流程中统一
- [ ] (优化)(层:L4)(重:轻) 更新页增加「强制最低版本」逻辑（清单 minVersionCode，低于即全屏提示必须升级）
- [ ] (优化)(暂缓)(层:L0)(重:轻) ASR 模型源迁移 R2 + 换新版（低优先/暂缓）：模型改为 csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09（model.int8.onnx 237,115,547 / tokens.txt 315,894）+ csukuangfj/sherpa-onnx-paraformer-zh-int8-2025-10-07（238,429,929 / 75,756，川渝方言版）；分发方式改为 Cloudflare R2 自托管 tar.gz 包（域名 https://r2.oklhj.eu.org，包的完整 URL 待用户提供），lib/ai/asr_model.dart 改「单包 + entries」结构、lib/ai/model_manager.dart 改下载→解压→逐文件校验→删包（需加 archive 依赖）。未决：是否保留 whisper-small 多语种档、方言版是否契合场景（否则换 paraformer-zh-2024-03-09，227,330,205 / 75,354）。现状可用（hf-mirror 三档已能下载），无需紧急处理
- [ ] [2026-10-03] (环境)(层:L0)(重:轻) goodshare epic memory.md 198 行 > 150 软上限（context-lint SIZE 告警，2026-10-09 归并后仍超）：V2 开工时新 epic 承接，本 epic 届时归档 (src: ai, 2026-10-09 ::done 审计)
- [ ] [2026-10-03] (文档)(层:L0)(重:轻) 收敛复盘提议待确认：lessons「Scaffold body 内避让/高度手算」三连坑多次复现且表述稳定，拟固化进 goodshare-ui skill，确认后原条目降级 Ref (src: ai, media-native ::done 收敛复盘)
- [ ] [2026-10-03] (功能)(候)(层:L3)(重:轻) 录音弹框语言选择：参考稿的「中文 ▼」暂未做——转写语言现状=ASR 模型档位 SSOT（asr.dart language:'auto'），「语言随条目走」管线未建，不做假下拉；待 item 级语言标注→transcribe 任务透传落地后补 (src: 用户参考稿, ai 权衡)
- [ ] [2026-10-08] (功能)(候)(层:L4)(重:轻) 行内加粗 B 档是否进浮层：受 pending-confirm D5 约束（格式模型＝先选后打，不做给已有文字套格式/选区交互），只能做成「先选后打」开关瓦片而非选区菜单；待用户拍板 (src: 2026-10-08 格式档位评估)
- [ ] [2026-10-08] (功能)(候)(层:L4)(重:轻) lib/ui/rotary_dial.dart（可旋转圆盘，stepped/continuous 双模式）从未接入消费方，有独立单测——与已恢复的 format_dial / smart_floating_hub 同为「零业务语义待复用件」；长期无宿主则再评估清偿 (src: 2026-10-08 死代码清偿)
- [ ] [2026-10-08] (功能)(候)(层:L4)(重:轻) lib/ui/format_dial.dart（三级径向盘）保留但**当前无消费方**：零业务语义可复用件（DialSpec 三节注入），单测 30 条守护；若长期找不到宿主会退化成新死代码——复用或再次清偿二选一。同源的 smart_floating_hub.dart **仍在**（原记「已删」有误——并行会话成果经 9801461 合入带回，同样零消费方） (src: 2026-10-08 死代码清偿；2026-10-13 groom 纠正)
- [ ] [2026-10-08] (优化)(候)(层:L4)(重:中) 标题标记透明隐藏后的 H2 辨识度：H2=titleMedium w600 与正文 bodyLarge(16sp) 仅差字重，标记隐去后非焦点行几乎看不出是标题；待真机确认，必要时拉开 H2（字重 700 / 换字号档 / 主色） (src: 2026-10-08 标题标记显隐拍板)
- [ ] [2026-10-09] (功能)(暂缓)(层:L2)(重:中) mermaid 在线渲染的**隐私口径待收紧**（随渲染件停用而暂缓，重新启用时生效）：当前把 mermaid 块源码明文发给第三方 mermaid.ink 且不区分条目（用户拍板「先试效果」）。上线前须补：保险箱/上锁条目禁发（直接退代码块）+ 设置项开关 + 端点可换自建 kroki (src: 2026-10-09 在线方案拍板)；可用性兜底同批：服务不可用/限流时全量退代码块，需评估自建 kroki（超时与重试策略），避免「图全变码」
- [ ] [2026-10-09] (功能)(候)(层:L4)(重:轻) mermaid 在线载荷真机确认：pako（zlib+base64）若为 400 会自动退回明文 base64 重试一次——真机需确认哪种载荷实际生效，锁定后删掉另一条 (src: 2026-10-09 在线方案拍板)
- [ ] [2026-10-09] (功能)(候)(层:L4)(重:轻) `lib/ui/mermaid_view.dart`（mermaid 在线渲染件）**已摘出渲染路径、零消费方**：用户拍板「加载好慢」改回代码块显示，组件保留待复用（在线方案完整）；与 rotary_dial / format_dial 同为「零业务语义待复用件」，长期无宿主则清偿 (src: 2026-10-09 mermaid 还原拍板)
- [ ] (功能)(暂缓)(层:L1)(重:轻) 图文同分享文案修复（2026-10-09 移出 V2 二次收敛）：receive_sharing_intent 的 toJsonObject 只取 uri 丢文案（小红书/微博类图文帖）；需 fork 插件或自写 intent 解析——Android 原生层插件 fork 维护成本极高，延后待真实使用反馈再评估；goodshare epic 同名重复条目已于 2026-10-13 groom 销项，以本条为准 (src: v2-requirements §1.3 配套③ 移出拍板)
- [ ] [2026-11-06] (功能)(候)(层:L1)(重:轻) 公共包 app_debug_bridge 端口顺延协商 + goodhub 补 stateProvider/resetHandler/screenshotProvider 与手动 trigger action；现状靠宿主装配期互异端口 + 按包名发现 + 冷启动 catch-up 覆盖，接第三个 App 前再评估 (src: ai-e2e-pilot 跨仓移交件)
