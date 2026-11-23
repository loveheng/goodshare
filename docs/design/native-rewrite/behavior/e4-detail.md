---
status: active
updated: 2026-11-22
---

# E4 详情批 · 详情页公共区行为清单（T4.8 门前/T4.9 门前件，2026-11-22 抽取）

> 对应冻结契约：**C4**（写路径全走命令面：UpdateItem/DeleteItem/SetVault/SetAiVisible/SetAiEditable/UnlockEdit/Reprocess/AddToWorkspace/Summarize/ExtractTags/TemplateApply，CommandResult 回最新快照 + expectedVersion 乐观锁）+ **C6**（正文/摘要/模板产出富文本渲染 = ContentBody 族消费面）。
> 视觉对账：**无像素基线组**（基线 6 组不含 detail）→ 结构断言 + 真机走查（评估 §9 分区域判据）。
> 生成通道（T4.8 渲染器 / T4.9 骨架）只读本文 + ui-design §2.2/§4.3 + e4-theme-components.md（令牌）+ e4-typing.md（富文本节）。
> 本清单只覆盖**公共区**（页面骨架 + 标题 + 底栏 + ⋯面板 + 分享 + 灵感区 + 待办 + 编辑态门面）；类型专属文档流（模板族七类型/播放器/OG 卡/关键区间）归 T4.10 续抽，块能力页归 T4.12。

## 1. 拆解修正注记（实然 vs 设计文档 —— 按实然冻结，文档滞后照录不修）

- **无「工具箱 BottomSheet」**：ui-design §4.3「类型专属工具统一收进『工具』入口 → 工具箱 BottomSheet」**未实现**——实然工具全部走三级能力页（长按媒体块/条目 → 工作流页，detail-two-zone §5.1 二次改版拍板；预置链「提取并翻译」在工作流页内）。`item_detail_page.dart` 全文无工具箱/「工具」入口字样。T4.9 施工按实然（无工具入口），ui-design §4.3 工具矩阵表滞后照录。
- **灵感区无「摘要/标签切换器」**：实然 = 摘要/标签**平行并置**（2026-10-01 拍板，不再页签互斥）；T4.9 拆解行「摘要/标签切换器」为旧态表述。**无呼吸灯**：即时摘要加载态 = 6 行圆角骨架条 + 轮换文案（「正在生成摘要…」→「大模型推理中…」→「马上就好…」）；T4.9 拆解行「呼吸灯等待/逐字流式产出，禁骨架屏」与实然不符——**非流式**（`SummarizeCommand` 异步管线，流式路径挂 goodhub Binder 未来项），且**有骨架**。照实然冻结。
- **附录章节形态分化**：摘要/标签/模板产出/灵感 = `SectionLegendCard` 骑框签卡（§2.2 签名式分区）；**译文 = 无框附录**（轻分隔线 + labelMedium 微标题 + 正文同款 RichTextView，P0-1 拍板「译文是全量正文镜像，不进骑框签卡——万字长文套卡即畸形」）；关键区间在视频模板内（T4.10 面）。T4.9 拆解行「附录章节（摘要/译文/关键区间不叠卡）」中的「摘要不叠卡」为旧态。
- **AI 写回会话悬浮条**（ai-writeback-revert）：公共区实然面之一，T4.9 拆解行未列——`AiSessionController`（读态也持有，打开详情即见待决提示）+ `AiSessionBar` 骑在底栏之上（会话关闭零高度）；退后台/deactivate/dispose 三口 flush；接管 Toast 3s 非阻断 + 「查看 AI 历史」。T4.9 范围裁决项（过目时定：随公共区落 or 挂独立节点）。
- **删除确认文案**：「删除这条收集？/删除后 30 天内可在『设置 → 最近删除』恢复。」→ `DeleteItemCommand` → 成功 toast「已删除（30 天内可恢复）」→ pop 退页。
- **底栏 5 格 → 3 格历史**：331dp 逻辑屏下 5 格横向溢出（1.4px RenderFlex 实录），2026-10-15 单行化拍板裁 3 格 + 删除/工作区移入 ⋯面板；固定操作条**严禁自适应折行吃屏高**（`OverflowBar`/`BottomAppBar` 均被否，残片注释已清理）。

## 2. 页面骨架（照录）

- **路由形态**：pushed 路由页；`SliverAppBar(automaticallyImplyLeading: false, floating+snap, surface 底, elevation 0, titleSpacing md)`——无返回箭头（路由页口径①，与搜索页同构），系统返回天然 pop。
- **顶栏微进度**：本条目有 active 任务（pending/processing）时 Stack 顶层钉 2dp `LinearProgressIndicator`，长文任意滚动位置恒可见（不随 SliverAppBar 隐显）。数据源 = `listTasks` 按 item_id 过滤（`_loadActiveActions`：initState 与 `_reload` 两口刷新——任务状态变化不经 repo 广播）。
- **滚动体**：`CustomScrollView` 外层嵌套（由外到内）：`AudioPlaybackService`（页面级唯一播放器，行内 AudioBlock 与顶级音频区共用，离开页面释放）→ `BlockCapabilityExecutor`（块能力执行作用域，四回调+块通道四回调）→ `RepaintBoundary`（分享截图渲染边界，复用页面既有边界）→ `SubtitleScope`（块字幕装载）→ `BlockAnchorRegistry`（划词菜单↔块几何桥梁，页面级生命周期）→ `SelectionArea`（跨块选择，contextMenuBuilder 追加「AI 处理本段」，未命中块退回纯净系统菜单）→ `NotificationListener`（滚动方向感知）→ `TodoInteractionScope`（待办作用域）→ `CustomScrollView`。
- **slivers 组成**（读态）：`SliverAppBar(title=_buildTitle)` → `SliverPadding(fromLTRB(16, 12, 16, 0))`（内容水平留白 xl16）包 `SliverMainAxisGroup`：正文 slivers（编辑态换 `_editBodySlivers`，读态 = `ItemViewTemplate.bodySlivers`）→ `_attachStatusLine`（附件引用态行）→ `_inspirationSection`（AI 产出区+灵感区）→ 译文附录（有则）→ `_AiTaskStatusLine` → `_sourceLine` → 24dp 底垫 → `PoeticText(sloganFor(detailFooter))` 居中口号。
- **底栏**（`bottomNavigationBar`）：`ClipRect + AnimatedAlign(heightFactor, 200ms, easeOut)` 包 Column[`_aiSessionBar`, `_actionBar`]。**读写两套状态机**：读态 = 方向感知隐显（下滑藏/上滑现/静止保持）+ 键盘弹起让位（viewInsets>0）；编辑态 = **强制常驻**（打字时「保存」被键盘藏掉=就地编辑不可用，最高危缺口拍板）。
- **编辑态返回拦截**：`PopScope(canPop: !_editing)`——侧滑/物理返回**不得直接退页**，降级为放弃确认弹窗（「放弃未保存的改动？」danger，取消=继续编辑），确认才 `_exitEdit`。
- 附件状态行（R1：引用中/失效必须明示，不给破图图标了事）：`hasAttachment` 时 FutureBuilder 查可达性（页面级一次，不进滚动路径）→ ref/lost 态显示 error 色图标（link_off/broken_image）+ bodySmall 红字文案；可达 owned 态不渲染。

## 3. 标题（AppBar 内，非内容区）

- **渲染**：`humanTitle` 非空 → `titleToPlain(title)`（剥行内标记 + 行首 `#` 前缀——速记一级标题派生存量原文以 `# ` 开头；顶栏不承载下划线/不出现 `<u>` 残壳）→ `Text(titleLarge, ellipsis)`；空 → `_timeTitle` 绝对短格式（同年 `M月D日 HH:MM`，跨年带年份；**严禁相对时间**——标题位会过期）。
- **编辑态隐藏**：`_editing` 时顶栏标题 = `SizedBox.shrink`（「标题独立，与 md 无关」拍板——正文首行已进所见即所得编辑器，顶栏再显一份即重复）。
- **长按原地编辑**（`GestureDetector.onLongPress` + `Semantics(button, label '标题，长按可修改标题')`）：先过 `_ensureUnlocked` 门禁 → 标题位置切 `TextField`（`collapsed(hint 标题)`、titleLarge、maxLines 1、autofocus + **全选**、回车/失焦即存）→ 提交 trim 后与现值比对**无变化不落库** → `UpdateItemCommand(title:)` **仅 patch human_title**（动作层 patch 语义，标题与正文互不串改；不滚到底栏、不打断阅读位置）。
- 失焦 listener 挂 `_titleFocus`（`_editingTitle` 守卫防重复落库，mounted 防 dispose 后误触发）。

## 4. 底栏操作条（3 格常显，mymind 连接胶囊）

- 形态：`Material(surface)` + SafeArea + 内层 `Material(surfaceContainerHigh, Radii.lg 圆角, clip antiAlias)` 一体胶囊，Row 三等分 `InkWell` 单元（icon 22 + labelMedium 横排，padding h8 v14，无分隔线）。
- 单元定义：
  1. **编辑/保存**（label = 实际行为拍板）：读态 `edit_outlined`「编辑」→ `_enterEdit`；编辑态 `save_outlined`「保存」→ `_commitEdit`。
  2. **分享** `share_outlined`「分享」→ `_exportPdf`（唯一分享路径）。
  3. **⋯** `more_horiz` 无 label → `_openOverflowSheet`。
- fg 色 `onSurfaceVariant`（danger 单元才 `error`——本条 3 格无 danger 项）。

## 5. ⋯ mymind 升起面板（ItemActions.overflowSheet 词汇表）

- 收录顺序（`whereType` 过滤条件项）：**删除（红字 danger 首位）→ 工作区 → 重新处理（条件）→ [grouped] 保险箱 → 对AI可见 → 允许AI编辑 → 机器态（条件）**。
- 条件收录规则（动作层词汇表收口，页面不写规则）：
  - **重新处理**：仅 `image/url/chatlog` 三类型收录（音/视频走专用「转写」入口、便签/文档收录即死项不渲染）；页面侧 danger 确认（「重新处理这条？将重置为原文并重新执行 AI 处理，当前的 AI 产出与正文修改会被覆盖。」）→ `ReprocessCommand`。
  - **机器态**：设置「机器码」开关开启才收录（默认关——普通人无入口）；标签「机器态」，点击 → `MachineViewPage` 二级页（P1-5 拍板：不再切换读态正文）。
  - **对AI可见**：`author=ai` 条目不收录（AI 自身笔记恒可见）；label 带（已开/已关）+ checked 态；`SetAiVisibleCommand(actor: ui)`。
  - **允许AI编辑**：label 带（已开/已关）+ checked 态；`SetAiEditableCommand(actor: ui)`。
  - **保险箱**：移入 `SetVaultCommand(true)` / 移出 `SetVaultCommand(false, vaultContext: true)`（进出动作层拒/放规则在动作层）。
  - **工作区**：`SimpleDialog`「加入工作区」列用户工作区选择（空态文案「还没有工作区，去『工作区』tab 新建一个」）→ `AddToWorkspaceCommand`（Vault 条目动作层拒绝，UI 不预过滤）。
- 所有动作经 `_run` 统一出口：execute + 成功 mediumImpact 触感 + 命令层回传 toast 优先 + reload。

## 6. 分享分流（唯一分享路径）

- 前置：`bodyText` trim 空 → toast「没有可分享的文本内容」拒发。
- `showShareScopeSheet` 勾选产物内容（灵感区默认关）→「正在准备分享内容…」。
- **附录拼装**（勾选「识别与转写文本」才装载）：顶级块通道 `BlockArtifactKind.topLevelKey` 的 OCR/转写文本 join 双换行——只进 PDF 路径，截图无此项。
- **分流判据（实然）**：`itemType == audio || video` → 直接 PDF；否则截图路径。**按条目类型而非正文行内媒体块**（note 条目正文含行内音视频块仍走截图——quirk 照录）。
- 截图路径：置 `_shareScope`（build 按勾选收起不分享分区）→ 等 2 帧 endOfFrame → 截图窗口内隐藏浮动 AppBar（防烙进每屏顶部）→ `BodyScreenshotRenderer.renderScrollableToFile`（复用页面 RepaintBoundary + 动态挂控制器驱动逐屏滚动拼接）→ `TooTallException`（>8000px）→ 回退 PDF → finally 还原 scope + 滚动位置。
- PDF 路径：`ItemPdfExporter.export(item, scope, blockAppendixText)`（PdfDocument+StaticLayout 对位原生面）。
- 出口：`SharePlus.share(XFile(path))`；path null → toast「分享失败：未生成文件，请重试」；异常 → 「分享失败：$e」（R1 可行动提示）。

## 7. 灵感区（AI 产出区 + 灵感输入，骑框签语言）

- **摘要卡**（`SectionLegendCard '摘要'`）：右上动作行 = 刷新（`SummarizeCommand`「已开始生成摘要」，canProcess=正文非空才可点，空态 outline 色）+ ⚡即时摘要（`ValueKey('instant-bolt')` 调试锚）+ running 时 18px 卡内 spinner 替换 refresh 位（P0-2）+ 形态 B 徽标替换 spinner（pending >10s 未认领 →「等待 Goodhub 启动」可点徽标 → 确认弹窗 → `host_launch` 拉起宿主，未安装 toast 兜底**不误报成功**；判据=时间阈值非通道探测，`updated_at` 入队时刻推算，仅远程任务，DB 恒 pending 不新增存储态）。
- 摘要正文五态（`AnimatedSize 200ms topCenter` 包裹）：即时运行 → 骨架（6 圆角条宽度比例 [0.9, 0.7, 0.95, 0.6, 0.8, 0.5]×屏宽，onSurfaceVariant@12%，+轮换文案+「转后台处理」）；W6-a deferred → 「后台分析中」占位卡（沙漏图标+取消摘本地占位+「宿主空闲时消费…最长 24 小时」说明）；失败/无变化 → 结果行（info 图标+失败 note 原文/「摘要无变化（可能内容过短或模型无新产出）」+转后台+重试）；即时预览 → 描边框卡（outline 边 8dp 圆角 + `RichTextView(shrinkWrap)` + 「生成于 HH:mm」+ 忽略/采用钮）；常态 → `summary_md` 非空 `RichTextView(shrinkWrap)` → `human_tldr` 兜底（卡名统一「摘要」，正文流无独立 TLDR 卡，P0-3）→ 空态文案。
- **标签卡**（`SectionLegendCard '标签'`）：刷新 = `ExtractTagsCommand`「已开始提取标签」（只增不删并集合并）；+ → `showTagEditor` BottomSheet（增删自由，`UpdateItemCommand(tags:)` 整表替换=用户权威快照，空表即清空）；主体 = Wrap Chips 或空态文案。
- **模板产出卡**：无产出 → 一行轻入口（auto_awesome 16 + 「按模板处理」+ chevron，渐进披露规约 2）；有产出 → 骑框签卡「模板产出」：模板名行（「按『名』生成」，模板已删退化不显示）+ 处理钮（18px 权重，stale 时 tooltip「正文已修改，重新按模板处理」）+ stale 明示行 + `RichTextView(templateOutput, shrinkWrap)`；选择器 = 模板 BottomSheet（名称+描述+origin 徽标+模板库预览入口+页脚固定「原文不会被修改」；已有产出先覆盖确认；`TemplateApplyCommand`）。
- **灵感卡**（人的碎片想法，与 AI 产出分家）：有内容 → SelectableText bodyMedium + 编辑图标；空 → 轻入口「写点灵感…」；输入 = `_InspirationSheet`（isScrollControlled 键盘跟随 + viewInsets 内边距，**保存显式按钮**不再失焦即存）；未改动不落库（不空耗乐观锁版本）→ `UpdateItemCommand(inspirationMd:)`。

## 8. 待办勾选（todo_state_json 平行挂账，不回写 human_md）

- **作用域**：`TodoInteractionScope(onToggle: _toggleTodo, done: _todoDone)` 挂正文滚动区外层——**只有 sliver 面正文回落取用**；摘要卡/模板产出等直用 `RichTextView` 的位置不回落（AI 摘要里 `- [ ]` 样式行不是真待办，不可勾）。
- **关联键**（TodoMark.hashOf，2026-10-05 定口径）：待办行**纯文本**（去 `- [ ]`/`- [x]` 标记与行内标记后 trim）的 **FNV-1a 32 位 hex**（offset 0x811c9dc5 / prime 0x01000193，UTF-16 code units 逐字节，hex padLeft 8）；**按内容寻址不掺行号**（重排不丢勾选态）、**改文即新条目**（新 hash 匹配不到旧记录 → 新待办默认未勾，旧记录写侧 GC）、**禁 String.hashCode**（Dart 进程随机化，跨会话不可持久——原生侧同禁用语言默认 hashCode）。
- **渲染侧 lookup**：`_todoDone(text)` 按 hash 查 `_item.todoState`，未命中 false；todoState 无记录但 markdown 字面 `[x]` → 解析器 `item.done` 显示已勾（宿主 lookup 优先）。
- **写路径**（`_toggleTodo`）：`scanTodoTexts(bodyText)`（解析器递归 Quote，todo 项 `lines.map(inlineToPlain).join('\n')`）全量重算 marks——GC 口径只保留当前正文存在的待办行（孤儿丢弃）+ 同文多行共享一条状态（`seen` 去重）；目标行不在正文 → **不写**（极端时序防线：防造孤儿+防误勾他行）→ `UpdateItemCommand(todoState: marks, expectedVersion: _item.version)`（乐观锁防与 AI/编辑互踩，冲突弹动作层提示后重按即可）。done=true 记 ts 毫秒，false 置 null。
- **渲染侧 quirk**（实然照录）：`buildRichBlock` 的 Quote 递归**不传** onTodoToggle/todoDone——引用块内待办渲染 Checkbox 但**只读不可勾**（canToggle=false）；而 scanTodoTexts 写侧递归 Quote 两端口径不对称属实然。

## 9. 编辑态（就地编辑门面；编辑器内核语义归 e4-typing.md / T4.11）

- 入口链：底栏「编辑」→ `_ensureUnlocked`（合并收集 `editLocked` 条目先弹二次确认「解除编辑锁定？」→ `UnlockEditCommand` → 仍锁定即止步不进编辑器）→ `noteMdToDraftRows(bodyText)` 一次转换 → `_editing=true` → 正文 slivers 换 `SliverFillRemaining(NoteComposerEditor)`（进态 post-frame 自动聚焦末段+弹键盘）。
- 编辑态禁入面：TL;DR/标签/灵感区/AI 产出区/附件行/来源行全部不渲染（本拍板只改正文）；顶栏标题隐藏；底栏强制常驻。
- 提交：`toNoteSegments` → `serializeNoteMd` → 与 `bodyText` 逐字比对**无改动明说「无改动」不假装成功** → `UpdateItemCommand(humanMd:)`「已保存」→ 回读态。
- AI 会话随动：`_currentBodyText()` 编辑态取编辑器活文本（保存前手改计入接管判定）；程序化整篇替换（还原/恢复 AI 改动/插入 AI 版）走 `replaceAll(noteMdToDraftRows(md))` 并清撤销栈。

## 10. 对拍锚点

- **C4 命令面**：上述全部写路径命令 + expectedVersion 乐观锁语义 = action 层 golden 向量（E1 已落面对账）。
- **C6 富文本渲染**：正文/摘要/模板产出/译文附录四处 `RichTextView`/`ContentBodySliver` 消费 = 渲染结构断言（e4-typing.md §三层护栏 + 解析往返 parser 族）。
- 源测试：`test/underline_roundtrip_test.dart`（三层护栏）、`test/rich_text_parser_test.dart`（解析器 761 行）、`:core MarkdownMediaTest.kt`/`PreviewInlineMediaTest.kt`（媒体行/卡面预览镜像）。
- 待办勾选：`TodoMark.hashOf` FNV-1a 口径 + GC 重算语义（原生 :core 待镜像向量——T4.8 配套落）。
- 任务状态面：`_AiTaskStatusLine`/卡内 spinner/形态 B 徽标（W6-a Pull 消费端 = E3 遗留面，T4.9 装配）。
- **无像素基线组** → 结构断言（顶栏标题/底栏 3 格/骑框签序列/附录形态）+ PLQ110 真机走查。

## 11. 丢失点注记（shiguang 九项对号）

- **IME**：标题编辑 autofocus+全选；编辑态全程键盘（底栏让位=强制常驻拍板）；灵感 BottomSheet 键盘跟随 viewInsets。
- **预测性返回**：编辑态 `PopScope(canPop: !_editing)` 拦截（先放弃确认）；读态无接管。
- **进程杀恢复**：读态无页面级状态（快照即 DB）；**编辑态未提交草稿不持久**（编辑器内存态，进程杀即丢——实然与 Flutter 同构，速记条草稿三口是另一套 T4.3/T4.11 面）；AI 会话三口 flush（退后台/deactivate/dispose）防状态文本 mismatch。
- **权限态**：解锁门禁 `_ensureUnlocked` 为安全边界（UI 置灰只是快路径）；vault 条目编辑先 `unlock_edit`。
- **无障碍**：标题 Semantics button；⋯面板动作 label 带（已开/已关）语义。
- **状态观测**：activeActions/灵感区状态一律数据驱动（listTasks + repo 广播），禁 UI 树推断。

## 12. 动效意图（逐字，禁现推）

| 项 | 参数 |
|---|---|
| 页面路由转场 | Flutter MaterialPageRoute Android 默认（Compose 对位 navigation-compose 默认，与 detail/search/workspace 同源） |
| SliverAppBar 隐显 | floating+snap 默认物理（与首页顶栏同构） |
| 底栏隐显 | AnimatedAlign heightFactor **200ms easeOut** |
| 摘要区三态切换 | AnimatedSize **200ms** topCenter |
| 顶栏微进度 | LinearProgressIndicator 默认（2dp minHeight） |
| ⋯面板/各 BottomSheet | 组件级默认（T4.1 OverflowSheet/modalBottomSheet 既有） |
| 呼吸灯/逐字流式 | **不存在**（非流式实然照录，见 §1） |

## 13. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/pages/item_detail_page.dart`（公共区各段）、`lib/ui/item_view_template.dart`（骨架+注册表）、`lib/ui/content_body.dart`（TodoInteractionScope/双面）、`lib/ui/rich_text_view.dart`（渲染）、`lib/ui/actions/item_actions.dart`（⋯面板词汇表）、`lib/models/item.dart`（TodoMark/preview/bodyText）、`lib/ui/math_widget.dart`/`media_blocks.dart`/`block_capability_host.dart`（T4.8/T4.12 面）。
