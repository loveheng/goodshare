---
status: active
updated: 2026-11-22
---

# E4 详情批 · 块媒体与块工作流节行为清单（T4.12 门前件，2026-11-22 抽取）

> 2026-11-22 用户「默认建议 开工 ::auto」过目放行转 **active**；决策点 [T4.12] 文本块 AI 入口=**裁决 A**（文本块长按直进三级文本页，与媒体块触发统一；划词菜单能力挂 (候) 待 Compose API/自实现评估——报位留痕可否决回滚）。

> 对应冻结契约：C6（block_key 与正文媒体行逐字相等）+ 命令层 C1~C3（块命令复用 E3 引擎面）。
> 引擎面（WorkflowSpec/availabilityOf/availableSources/workflowFor/CapabilityChain/BlockArtifactStore/ClipSegment/字幕）= :core 已落（E2/E3），本清单只抽 **UI 面**，引擎语义不重复抽取（生成通道直接消费 :core）。
> 生成通道只读本文 + e4-detail-types.md（类型面/能力页调用函数/放大镜纪律）+ e4-theme-components.md（令牌）+ rich-text-media.md §2/§3。
> 抽取通道白名单：`lib/ui/media_blocks.dart`、`block_capability_{page,card,host}.dart`、`block_text_page.dart`、`block_workflow_page.dart`、`workflow_track.dart`、`clip_editor_sheet.dart`、`lib/ai/capability.dart`（词汇）、设计稿 detail-two-zone.md §5.1/§5.4 + block-artifact-workflow.md 全文。

## 1. 触发分派与页分叉（detail-two-zone.md §5.1 四版拍板 2026-10-01）

- **两入口零常驻图标**：媒体块=长按唤出（阅读态零 AI 图标；`SelectionContainer.disabled` 包裹——媒体块须退出选区容器，长按会被系统选字菜单吃掉真机实测；translucent 整块矩形热区——全宽响应不要求精准按住矮控件；点按不受影响照常下传播放/预览）；文本块=划词后选区菜单追加「AI 处理本段」（无常驻 ✨——入口密度=块密度，长文图标泛滥）。
- **选区菜单命中反查**：`BlockAnchorStore` 注册块几何（宿主 dispose 滑出视口即注销），菜单锚点坐标 hitTest——纵向落在块矩形内取**高度最小**块（嵌套取最内层）、落在块间空隙取纵向最近块、超过 tolerance=48 判未命中；**未命中就不追加菜单项**（杜绝「看得见点了没反应」死项）。⚠ 平台缺口：Compose SelectionContainer 无自定义 context menu API（实然）→ **决策点 [T4.12] 文本块 AI 入口原生形态**（见 pending-confirm）。
- **页分叉（block-artifact-workflow.md §4 结构保留只换芯）**：`blockKey` 非空（行内 `local://` 媒体行，逐字相等）且 Executor 块通道回调齐备 → **块工作流页**（产物读写走 block_artifacts）；否则 → 条目级链式卡能力页（顶级媒体区/文本块）。无执行作用域（独立预览）不进页。
- 触觉：唤出 lightImpact；Reset 落手 mediumImpact（与「开始」区分强度档）。

## 2. 行内媒体块渲染（media_blocks.dart；rich-text-media.md §3）

- **InlineMediaImage**：首帧探测定版宽高比——ImageStream 首帧回调写 **session 级 url→ratio 缓存**（不反写 machine_json/无专列/无 sidecar 禁令），首帧前默认比 4:3，AnimatedSize 200ms 吸收跳动，重进/重滚命中缓存零跳动；`cacheWidth=dpr×480` 显式降采样；点按=全屏查看；失败维持容器高度 + ErrorRetryView 重试（三态硬规则：禁布局塌陷/红屏）。
- **InlineMediaAudio**：MediaAudioBar（:app E2 已落——整块点按=播放暂停无例外/横拖=seek〔点轨就近跳转不做〕/波形轨 20 点装饰图案〔0.30,0.55,0.85,…,0.58 固定序列非真实振幅〕/降级静态卡同壳描边结构分层/expandBody 须 bounded 宿主）+ **字幕 cue 叠层**：SubtitteScope 注入 loadBlockSubtitles(blockKey='local://'+url)，播放中条下叠加当前句（二分定位 cueAt，duration≤0 默认 4s 窗口；装载失败 [DEGRADE] 降级无字幕）。
- **InlineMediaVideo**：图标封面卡（VideoCoverImage 提帧失败回落中央播放图标 + label 左下角阴影白字）16:9，**行内不常驻播放器**——点按进全屏浮层。
- **全屏浮层播放器 showInlineVideoPlayer**（行内视频唯一播放出口）：黑底全屏 dialog；**startAt 续播**（顶级视频常驻播放器场景进全屏必须带进度，否则「点了全屏却从头开始」）；就绪后**自动播放**（进全屏=「我要看」意图）；字幕叠层底部浮层 AnimatedSwitcher 200ms（黑底白字，暂停态或 cue 命中即显）；暂停态居中播放箭头（手势提示非按钮）；底部实时进度条（**max 必须显式总时长**否则 value 被钳 1.0 一播就跳末尾——坑照录）；**关闭回传播放位置**供续播回写，走系统返回手势拿不到 → null 兜底调用方保持原位不猜；错误原样给用户（R1 硬解不支持/文件缺失可分辨）。
- **SubtitleScope**：详情页注入 itemId+loadBlockSubtitles 的作用域（InheritedWidget 对位=CompositionLocal），buildRichBlock 链不加 itemId 参数（四层透传改动面过大——同 BlockCapabilityExecutor 模式）。

## 3. 三级能力页·条目级链式卡（BlockCapabilityPage/Card；detail-two-zone.md §5.4）

- 页结构：AppBar 标题=块类型名（不写「区块能力」通称）+ 预览（**限高 kPreviewMaxHeight=280**：首屏必须同现「查看区+操作区」——2026-10-04 真机取证；限高只约束裁切框，子级 OverflowBox 有界宽+无界高排版防内部溢出、居中裁切保主体〔2026-10-05 修〕；图片块点按预览=全屏查看）+ 能力卡 + 独立能力区（standaloneFor(kind) Wrap ActionChip：分类/条码/分析/切片/整片，产出不回注）。
- **能力卡（单卡链式工作台）**：一卡=一条完整能力链（capabilitiesFor(kind) 全量按序编排：识别/转写→翻译→摘要），步骤卡纵向流转、产出原地替换（阶段切换非层级叠加）；卡头=来源锚点（「来自：图片第 N 块」）+ Reset（危险确认后清链）；单步状态 pending/running/done/failed——失败→「重试当前步」双入口前步产出完好；**完成但无产出 ≠ 静默成功（R3）**：按失败停步；完成态回注目标 Wrap（追加到正文下方默认/**替换原文仅文本块**/发送至灵感区）+ 复制轻出口；产出预览「编辑」弹覆盖态文本页（卡不销毁返回自动刷新）；**中断续跑**：initialOutputs（已落库产出）restore 后链从下一步续起。
- **文本块三级页（block_text_page）**：CloseButton+保存 check+锚点 label+能力 chips（capabilitiesFor(text)）+ 全屏 TextField（expands 顶对齐「编辑文本…」）；能力按钮=已开始 Toast（命令组装归调用方）；返回值=保存文本（null=取消）。

## 4. 块工作流页（block_workflow_page；block-artifact-workflow.md §4，2026-10-05 v21）

- 结构保留只换芯：骨架（预览限高 280+锚点行+主体+独立能力）不动，主体区=WorkflowTrack。标题=块类型名；锚点切到音频时随锚点走。
- **锚点切换（§3.6 拍板 2026-10-05）**：video spec 下 audio_file 产物卡「以此继续处理」→ 锚点切 `workflowFor(audio)`、页头「来自：提取的音频」+「切回视频块」入口（返回栈深度不变纯页内状态）；**切换不删前步产物**（同一 blockKey 产物集共享——锚点只是视图编排）；audio_file 由「提取音频」步骤产出，切锚点后转写改用音轨文件省一次解码。
- **Reset（§3.3）**：危险二次确认（产物含人工修订时文案明示「其中含人工修订的内容…修订无法找回」拍板 18⑤ 零静默损失）+ mediumImpact；成败都重载。
- 页面级播放服务：本页经 rootNavigator 推入**不在**详情页 AudioPlaybackService 作用域内——自建 controller 包作用域（进页创建 dispose 回收不泄漏句柄）；audio_file 卡内联 MediaAudioBar（绝对路径直进）。
- 步骤执行：`onRunStep(step, blockKey, sourceKind)` → **成败都重载**（失败无新产物）；无产出 note 红字展示在步骤行 + toast 短因（「任务未产出结果，可重试或到任务队列查看原因」；R1 同一份状态 2026-10-08：completed 但无产物也算未产出）。
- 独立能力块级化（2026-10-05）：顶级 'item' 与行内 local:// 同走 `onRunStandalone(id, blockKey)` 作用到具体图片块；**落定后回刷本页**（_reload 重读 artifacts+标注计数，「已识别结果」不再空要退出重进）。
- **已识别结果展示面**：分类（classification）/条码（barcode）来自 block_artifacts 逐行卡；标注数来自 AnnotationStore（按 blockKey，FutureBuilder）。
- **切片区间展示面（2026-10-06 补）**：块级切片此前只落 clips_json 无展示位——三级页就地可见（区间 m:ss→m:ss·状态/失败 note 红/summary 3 行；尾注「处理进度与产出在 AI 任务队列查看；区间编辑在正文中长按视频块 → 视频切片」）。
- **产物「应用」通道退役（2026-10-06 拍板）**：workflow_track 不再出应用 chip（WorkflowApplyScope 已撤）；回注由用户在正文编辑器自主粘贴。

## 5. 工作流轨（workflow_track.dart；§4 三轮+四轮拍板）

- **全显+折叠**：全部步骤常显，未解锁步骤折叠紧凑单行（灰显 outlineVariant+「需先完成X 或 Y」缺源标记 kindLabel）；完成步骤产物卡默认折叠摘要行（meta 空回落首行预览防空白）。
- **步骤行骨架（2026-10-05 重做）**：状态图标**内联**行首（拆掉左侧进度竖线 rail——结构更扁首屏省纵向）；节点=执行中进度圈/完成 check_circle **中性色 onSurfaceVariant**（完成是状态不是动作，橘红纪律回收：强调色只留「开始/重试」动作与 segmented 选中态）/失败 error 红行/待执行 outline/锁定 outlineVariant；行尾=「执行中…」/缺源标记/「已存」/「开始」TextButton（**失败态行头不再出开始**——入口归一错误行「重试」2026-10-08）；步骤间分隔线区隔。
- **翻译选源嵌入式 segmented control（四轮拍板不弹窗）**：多备选源时未运行未完成时显 SegmentedButton 32dp；绑定值∈备选集否则取首个已有源。
- **产物卡三段式**：卡头（kind 胶囊 secondaryContainer + 耗时 + 「已存/已修订」中性角标〔revised=meta_json.revised 拍板 18⑤〕+ 折叠箭头）/中部预览 kind 分化/底部操作区（编辑〔仅文本类产物——subtitle/audio_file 是文件产物改预览会与文件失同步〕/导出〔文件类产物=系统分享〕/以此继续处理〔仅 audio_file〕/复制〔subtitle 或空文本不给〕）。
- **耗时 formatElapsed**：ms<1000→'Nms'/<10s→一位小数/<60s→'Ns'/m:ss；null=未记录整段缺席**不编造 0s**。
- **转写一卡双视图（拍板 18）**：transcript 与 subtitle 是同一产物两视图——subtitle 卡内 SegmentedButton「字幕时间轴（默认）/纯文本（只读）」，transcript 独立卡退役（renderKinds 双含且 subtitle 已存时合并）；时间轴行=时间戳 56dp（m:ss.d 十分位）+文本 1 行+跳帧箭头**独立热区**（点行=行内编辑〔有 onSaveCues 时；TextField 只改文本时间戳不可改，失焦/onSubmitted 落库，null=放弃，变化才写〕/无保存通道点行=跳帧）；cue 序列=宿主从 SRT parseSrtVtt 反解析注入。
- **纯视图纪律（§3.1 边界 5）**：状态唯一事实源是 block_artifacts——done/ready/locked 由调用方 `availabilityOf(step, existingKinds)` 推导；出卡 renderKinds=produces∪extraKinds（视频转写顺带 audio_file 随生不计入 done 判定，存在即出卡）。

## 6. 视频切片编辑器（clip_editor_sheet；video-clips.md §4 2026-09-29 改版）

- **标记优先**：设为起点/终点只捕获播放位置登记时间点（**标记 ≠ 完成**，不触发处理）；文案钉「标记仅记时间点，处理后才算收藏完成」。
- **源分流（2026-10-04/05 修空白崩溃+永久转圈）**：blockKey 行内 `local://` → 块文件（blockKey 即正文媒体行 url 逐字相等）；条目级 → rawFilePath（content:// → contentUri / 文件）→ **回退 human_md 首个视频块**（速记内嵌视频无条目附件）→ 仍无源=显式错误态「未找到可切片的视频文件」；**初始化 10s 超时兜底**（contentUri 权限/损坏文件可能永不回调）转可行动错误。
- 视频区：点按切换播放暂停/音频源等高占位 140（AspectRatio(0) 溢出坑）/进度条 max 显式坑同全屏播放器/播放行+位置时长。
- 打点流：设为起点（显示「起点 m:ss」）→ 设为终点（`isValidClipInterval`：**1 秒~30 分钟且终点在起点后**，非法回可行动提示）→ 本轮标记列表（可单删）→ 「保存 N 个标记（不触发处理）」= ClipCommand 逐条 execute（ActionException 失败拼 message：hint）；成功 Toast「已标记 N 个区间（处理后才算收藏完成）」+pop(true)。
- 既有区间（按块过滤：行内块只看本块区间，'item' 哨兵归一化条目级 null 与落库口径一致）：区间行+状态（已标记/处理中…/已完成/失败）+**跳转** seekTo 起点+链路子集 FilterChip（提取/转写/摘要；勾摘要自动先转写=动作层规整）+「处理」= ClipProcessCommand（Toast「已开始处理（…），完成后在『关键区间』查看」）。
- 尾注：「处理可勾选…任意子集：片段可止步于本身；勾摘要会自动先转写。处理进度在 AI 任务队列查看。」

## 7. 对拍锚点

- 引擎面 :core（已落）：workflowFor/availabilityOf/availableSources（:core WorkflowSpec.kt）/CapabilityChain（条目级链状态机）/BlockArtifactStore（groupedForItem/deleteBlock/deleteKinds）/ClipSegment（VideoClips.kt）——生成通道直接消费，本清单不重复抽取。
- 源测试：`test/`（audio_playback/og_metadata/subtitle/video_clips/clips 相关）+ widget 测试面（block 相关走真机走查）。
- golden 向量：本节无序列化面（UI-only），验收=block_key 逐字口径走查+块五工具队列闭环真机冒烟。

## 8. 丢失点注记（shiguang 九项对号）

- **IME**：全屏播放器/切片编辑器无文本输入；字幕行内编辑=单行 TextField 失焦保存。
- **进程杀恢复**：三级页产物态全走 block_artifacts 落库（打开页时装载=天然恢复）；条目级链式卡 initialOutputs 由 Executor.loadPersistedOutputs 注入；clip 编辑器本轮未保存标记不持久（实然）。
- **音频播放作用域**：块工作流页自建 controller（页面级单例）；条目级链式卡预览中的音频条出页后播放能力随作用域降级仅作占位预览（可接受，实然照录）。
- **返回手势三态**：三级页 fullscreenDialog rootNavigator 推入——页内再开的编辑页只关编辑页；全屏播放器系统返回=null 兜底。
- **无障碍**：选区菜单项真实按钮节点（Flutter）；Compose 对位面=长按直进（决策点）+ TalkBack 中文 label。

## 9. 动效意图（逐字禁现推）

AnimatedSize 200ms（图片定版）；AnimatedSwitcher 200ms（字幕叠层）；全屏播放器无转场（fullscreenDialog 黑底）；切片编辑器=ModalBottomSheet isScrollControlled；无其他新增动效面。

## 10. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/ui/media_blocks.dart`、`lib/ui/block_capability_page.dart`、`lib/ui/block_capability_card.dart`、`lib/ui/block_capability_host.dart`、`lib/ui/block_text_page.dart`、`lib/ui/block_workflow_page.dart`、`lib/ui/workflow_track.dart`、`lib/ui/clip_editor_sheet.dart`、`lib/ai/capability.dart`、`lib/ai/workflow.dart`、`lib/data/block_artifacts.dart`、设计稿 `detail-two-zone.md` §5.1/§5.4、`block-artifact-workflow.md`。
