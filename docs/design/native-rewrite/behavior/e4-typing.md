---
status: active
updated: 2026-11-22
---

# E4 详情批 · 打字面富文本节行为清单（T4.8 门前件「播种」面，2026-11-22 抽取）

> 对应冻结契约：**C6**（富文本数据形状：编辑序列化出口 ↔ 解析往返同源）+ **C4**（保存落库走 CollectCommand/UpdateItemCommand）。
> 本清单只抽**富文本节**（段模型/文本真相 runs 模型/序列化与播种/三层护栏）——T4.8 三层护栏「播种」层的语义源；编辑器外壳（格式转盘/贴键浮层/草稿三口 flush 细目/保存路由整编/形变交叉淡化）归 **本文 §11–§16（T4.11 续抽面，2026-11-22 落）**（§6 只登记与富文本直接相交的边界）。
> 生成通道（T4.8 播种测试 / T4.11 编辑器内核）只读本文 + rich-text-media.md §2 + note-format-guidance-layer.md + e4-theme-components.md（令牌）。
>
> ⚠ **§11–§16 = T4.11 续抽面**——2026-11-22 用户「默认建议 开工」过目放行转 **active**（决策点 [T4.11] 转盘件挂载位=A 不挂载，报位留痕可否决回滚）；§1–§10 为 T4.8 门前已过目面。

## 1. 拆解修正注记（拍板口径）

- **编辑器统一（2026-10-03 拍板）**：「详情编辑与新增页一模一样」——详情就地编辑与速记条共用同一编辑器内核（NoteComposerEditor/段模型/文本真相引擎），本文语义对两面同时成立。
- **所见即所得（2026-10-03 拍板）**：编辑区**无 md 标记可见**（速记不再出现 `**`/`<u>` 字样）——plain 是编辑区唯一文本，行内样式走 runs 坐标模型；序列化出口后移至保存/落草稿时（下游 TextCollector/CollectCommand/MCP 零感知）。
- **标题独立（2026-10-03 拍板）**：`noteTitleOf` 取**第一个一级标题行**（`# 标题`，跨段按序扫描，`## ` 不算），**保留行内标记**原文落 `human_title`；剥壳/样式由渲染层按消费面各自决定（顶栏/卡片纯文本剥壳、正文阅读态呈现格式）——口径不同源是**有意设计**非漂移。
- 段模型方案 A：段持有 ctrl/focus/key 三个 Flutter 活引用——原生对位不需要照搬（Kotlin 无此包袱），但**语义面**（段身份/活闭包随动/坐标模型）逐位冻结。

## 2. 段模型（作曲器最小单元）

- `NoteSeg`（sealed）：
  - **NoteTextSeg**：`id`（`seg_N` 递增计数器，**段身份持久对象**——拆/合/撤销按 id 定位，不依赖序列下标）+ `spans`（QuickNoteSpans 文本真相）+ `ctrl`（SpanTextEditingController：text 与 `spans.plain` 恒同源，runsProvider/levelRunsProvider/codeRangesProvider 为**活闭包**——媒体插入拆段时 spans 对象整体替换，闭包自动跟随，无陈旧窗口）+ focus/key。
  - **NoteMediaSeg**：`url`（**`local://<documents 内相对路径>` 相对标记，绝不写绝对路径**——沙盒 UUID 段随升级/恢复变动；非 final：媒体替换钩子就地改写）+ `kind`（image/audio/video）+ `label`（图=alt、音/视频=label；空串=默认文案「录音」/「视频」序列化时回填）+ `file`（`resolveLocalMediaSrc(url)` 统一解析口，渲染预览与删除清理共用）。
- 草稿行编码（与 QuickNoteDraft/静态缓存同源）：文本段 `['t', serializeTextTruthSpans(spans)]`；媒体段 `['i'|'a'|'v', url, label?]`（label 空省略）。
- 撤销参数（富文本相交面）：连击合并窗 `kUndoCoalesce = 800ms`、快照栈深 `kUndoCap = 100`。

## 3. 文本真相模型（QuickNoteSpans，所见即所得三维度）

- **plain**：编辑区唯一文本，**含线级标记**（`- `/`# ` 前缀保留在字面），**无行内 md 标记**。
- **runs**：字符级行内样式 `InlineRun(start, end, mark, url?)`——纯文本坐标 `[start,end)`（标记字符已剥除）；嵌套（如粗体含于下划线）以**重叠 run** 表达，渲染侧按字符合成样式。`InlineMark` 八种：**bold / italic / code / underline / link / strikethrough / highlight / math**；仅 link run 携带 `url` 载荷（plain 只含 label，url 由 run 保全——**数据无损防线**，序列化时重建 `[label](url)`）。
- **levelRuns**：行级标题 `SpanLevelRun(start, end, level)`——标题是**行属性**（速记一段多行，与详情页块级标题属性不同源），整行表达恒与实际整行对齐（宿主侧按行 snap）；level 0 正文/1 一级/2 二级（0 不参与渲染，序列化侧消费）。
- **listRuns**：行列表 `SpanListRun(start, end, kind, done)`——bullet（`- `/`* `）/ todo（`- [ ]`/`- [x]`）/ ordered（`N. `/`N) `）；**ordered 序号不由 run 存储**——始终由所处连续有序组实时推算（增删项自动重排，与详情页解析器「每个 ListBlock 从 1 重排」同口径）；`done` 仅 todo 有意义（渲染侧消费不改正文）；run 覆盖一整行（不含行尾 `\n`），多行列表项续行（≥2 空格缩进）**几何延伸**进 end 仍算一个列表项（凹槽只按首行画一次）；标题与列表互斥（一行只认一种前缀，**标题优先**）。
- **codeRuns**：围栏代码块区域 `SpanCodeRun(start, end)`（含两道围栏行本体；未合栏到文本末）——**派生视图**（deriveLineRuns 维护，坐标随文本派生永不手写），渲染等宽+底色，文本真相下不参与任何随动。
- **deriveLineRuns**：文本变更后的**唯一行级事实源**——变更后调用一次即完成随动（无坐标搬运）；逐行 parseLine → levelRuns/listRuns/codeRuns 重算。
- `quickNoteLevelAt(s, caret)`：光标行当前档位（胶囊「格式 · 二级标题」依据）。

## 4. 序列化与播种（codec 面，T4.8 往返同源）

- **播种** `seedTextTruth(md)`：逐行 `parseLine` 剥**线级**标记保留在 plain + `inlineSpansOf` 剥**行内**标记转 runs（bodyStart = 行标记长度偏移累加）；派生行级 runs。
- **回写** `serializeTextTruthSpans(spans)`：plain（已含线级标记）+ 行内 runs → human_md（只剩行内 runs 需重建标记；幂等——seed→serialize 复原同串）。
- **human_md → 草稿行** `noteMdToDraftRows(md)`：按空行（`\n[ \t]*\n`）分块，trim 后逐块：
  - 单行且整体匹配 `local://` 媒体行 → 媒体段行（`!` 前缀=图；否则按后缀 classifyMediaUrl 分 audio/v——**不可读后缀归视频占位卡**）；alt/label `\X` 反转义。
  - 其余（含 `# ` 标题、行内样式、**列表/引用/代码块/外链图片行等段模型不认识的结构**）→ `['t', chunk]` **字面保留**（保存原样回写，查看态渲染不受影响；用户拍板「字面文本保留」，防误吞）。
  - 非 local:// 的媒体行（http 图片/链接行）不认——字面保留。
- **保存序列化** `serializeNoteMd(segments, {todoMode})`：段间空行分隔（**媒体行必须整行独立**）；文本段 trim 非空才收；todoMode 开 = 文本段逐行转 `- [ ] `（空行跳过——便利贴待办模式既有语义）；图片 `![alt](path)`、音/视频 `[label](path)`；alt/label 行内字面转义（`\X` 对 `]` `\` `[`，与规则层 serializeInline 口径一致；url 为 local:// 相对标记无括号原样透传）；全空返回空串。
- **标题派生** `noteTitleOf`：见 §1；无一级行返回 null（速记保存不写 human_title，详情页落时间标题）。
- **保存路由** `noteHasMedia`：含媒体段（任一非文本段）→ **豁免合并窗口**（直发 CollectCommand itemType=note mode=scatter **永不并链**）；纯文本走 TextCollector（合并逻辑不变，2026-09-30 拍板）。媒体段不做 AI 处理（用户领地），note 类型摄入不入队（taskActionFor=null，AI 回写无冲刷路径）。

## 5. 三层护栏（T4.8 验收口径，lessons 富文本节）

凡行内格式跨状态/跨页面一致的场景，格式必须走同一套「序列化↔解析↔渲染」同源链；验收三层各锁一环，任一侧改口径即红（源模式 = `test/underline_roundtrip_test.dart`，加高亮/删除线等新标记照此补三层用例）：

1. **codec 往返**：`seedTextTruth(src)` → plain + runs 断言 → `serializeTextTruthSpans` 复原同串且幂等；`MarkdownSubsetParser.parse` → 行内节点类型断言 → `serializeInline` 复原同串。
2. **编辑组件播种**：编辑器 `initialRows: [['t', src]]` → 段 `ctrl.text` **无 md 标记**（所见即所得）+ `spans.runs` 携带对应 InlineMark → `toNoteSegments` → `serializeNoteMd` 复原落库串（详情页据此渲染）。
3. **阅读态双渲染断言**：落库 md 渲染出真实样式（如 `TextDecoration.underline`）在组件树。

## 6. 编辑态富文本行为（与 T4.11 外壳的边界）

- **先选后打**：`applyMarkToSelection` 选区套标记（复用纯函数 `toggleInlineMarkRuns`——rich_text.dart 纯件，无 UI 依赖）；选区塌缩则无操作（调用方回退到激活未来输入）。
- **输入随动**：`syncSegFromCtrl` 文本变更 → `spanChangeRange`（最长公共前/后缀夹「删旧+插新」窗口）→ runs 坐标随动 + 新输入继承 activeMarks；行级派生走 `deriveLineRuns`（唯一行级事实源，无坐标搬运）。
- **行内码例外**：code run 区间经 `codeRangesProvider` 进控制器（等宽渲染区间），编辑语义与其余 mark 同坐标模型。
- **粘贴/导入 md 列表** → 无标记列表/待办（listRuns 语义，2026-10-06 拍板）；围栏代码块粘贴进 codeRuns 派生视图。
- 媒体插入**拆段**：光标处拆文本段 + 插媒体段（spans 对象整体替换，活闭包随动）——插入交互细节归 T4.11。
- **编辑器外壳锚点（§6 登记，正文=本文 §11–§16 续抽面）**：格式转盘三态/反悔停留/打断=强确认、贴键浮层、草稿三口 flush、保存路由整编、形变交叉淡化、格式引导层 BlockPresentation+侧轨语义角标。

## 7. 对拍锚点

- 源测试：`test/underline_roundtrip_test.dart`（三层护栏母本）、`test/rich_text_parser_test.dart`（解析器全量）、`quick_note_bar_test`/composer 族（草稿行编码）。
- rich_text 包纯件：`rich_text.dart`（InlineMark/InlineRun/SpanLevelRun/SpanListRun/toggleInlineMarkRuns/inlineSpansOf/serializeInline）、`markdown_subset.dart`（parseLine/inlineSpansOf/scanTodoTexts）。
- 原生落点：:core **现无** NoteSegment/ComposerDoc 镜像（grep 实证）——T4.8 播种层配套向量与 T4.11 纯件镜像面（ComposerDoc/段模型）为**待落件**，expect 与源断言逐字段机械核对后入库（golden-镜像纪律）。
- 契约面：C6 解析往返（parser 族）+ C4 保存命令；MCP `get_item` 契约零改动（媒体行=文件路径语义）。

## 8. 丢失点注记（shiguang 九项对号）

- **IME**：composing 期间 runs 随动照常（文本真相模型对 composing 无特殊态——实然）；中文输入不设防抖门控。
- **进程杀恢复**：编辑器内存段序列不持久（详情就地编辑实然；速记条草稿三口是 T4.3/T4.11 独立面）；段 id 计数器会话内递增不持久（重启重编，无跨会话语义）。
- **link url 载荷**：plain 只含 label——丢失 url 载荷 = 数据丢失，播种/序列化两侧必须保全（护栏 ①② 各锁）。
- **无障碍**：编辑区语义随 Compose TextField 默认面；待办 Checkbox 语义在阅读态（e4-detail §8）。
- **状态观测**：段身份/选区/档位一律模型状态（QuickNoteSpans.selBase/selExtent 纯 int），禁 UI 树推断。

## 9. 动效意图

本节（富文本节）**无新增动效面**——转盘/贴键浮层/形变交叉淡化等编辑器外壳动效归 T4.11 续抽面（逐字禁现推纪律同口径）。

## 10. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/share/note_seg.dart`（段模型）、`lib/ui/composer_doc.dart`（纯逻辑引擎）、`lib/share/quick_note_text_actions.dart`（seedTextTruth/serializeTextTruthSpans/deriveLineRuns/parseLine）、`lib/share/quick_note_span_codec.dart`（QuickNoteSpans 模型）、`lib/share/note_composer.dart`（段↔md 序列化）、`lib/ui/span_text_controller.dart`（控制器对位）、`lib/ui/note_composer_editor.dart`（富文本节内相交段）、`test/underline_roundtrip_test.dart`、兄弟仓 `rich_text/lib/rich_text.dart` + `markdown_subset.dart` + `src/ffi.dart` + `src/ast_json.dart`（**规则层 = Rust 核心单一事实源，T1.7 拍板**）。

---

# T4.11 续抽面（以下 §11–§16 全部为 draft，抽取 2026-11-22，未人工过目）

> 抽取范围 = 编辑器族（编辑器内核装配/呈现原语/速记条展开态内容面/退役转盘件）；§1–§10 已抽面（段模型/文本真相/序列化/三层护栏）为 T4.8 门前件，不重复。抽取通道白名单在 §10 基础上追加：`lib/ui/format_dial.dart`、`lib/ui/rotary_dial.dart`、`lib/ui/smart_floating_hub.dart`、`lib/ui/quick_note_bar.dart`（内容面）、`lib/ui/theme/block_presentation.dart`、`lib/share/quick_note_reveal.dart`、`lib/share/quick_note_line_shape.dart`、`lib/share/attachments.dart`（MediaTrashSession/resolveLocalMediaSrc 签名面）、设计稿 `note-format-guidance-layer.md`（active）/`quick-note-format-dial.md`（deprecated 墓碑）/`ui-design §4.6`、测试族（composer_* ×11 / format_dial_test / rotary_dial_test / quick_note_* ×5 / note_composer_* ×3 / note_composer_editor_ux_test）。

## 11. 编辑器内容引擎 ComposerDoc（纯件镜像面，:core 待落装）

**职责与契约面**：实现件（关联 C6 往返 + C4 保存命令）。段序列 + 撤销栈 + 文本/结构编辑**纯逻辑引擎**——不持焦点（只认 segId+offset）、不 setState、不调宿主回调；宿主 State 经 `EditOutcome` 反射（焦点/重建/落盘/撤销钮态/帧尾 dispose）。Flutter 落点 `lib/ui/composer_doc.dart`。

**输入/输出/状态空间**：

- 构造 `ComposerDoc(initialRows)`：`_rebuildSegs` 播种（`['t'|'i'|'a'|'v', …]` 行编码）+ `_ensureTrailingText`（**不变量：序列末尾恒为文本段**——媒体段之后用户要能继续书写）+ 设撤销基线。
- `EditOutcome{focusSegId, focusCaret(默认 -1=不动光标), needsRebuild, undoRedoChanged, textEdited, clearActiveMarks, removedSegs}`，`merge`=逐字段 OR（focusSegId 后到者优先、且其 caret 才生效）；引擎内部 `_pending` 累积、`consumeOutcome()` 取走——取走后**恒补 `present=变更后态` 快照**（撤销恢复 PRE 后重做才能回到正确 POST 的关键）。
- 活跃段 `activeText`：以 UI 注入 `activeSegId` 为准（替代 hasFocus 轮询）；无焦点回退**最后一个文本段**（拍完照回来焦点归零的常态）。
- 撤销 = 快照制（undo 栈 / redo 栈 / present + presentAt + presentWasTextEdit）：
  - 文字变更点 `_trackUndo(textEdit:true)`：变更已应用后记账；连击合并窗 `kUndoCoalesce=800ms`（presentWasTextEdit 且窗内→不入栈只推 present）；栈深 `kUndoCap=100` 溢出裁最旧；非合并步**清空 redo 栈**。
  - 结构操作 `beginStructuralStep(asTextEdit)`：**变更前**压 present 入栈（结构步的焦点段可能随变更离场，必须趁其在场时取快照）；`asTextEdit:true`（回车拆段/列表回车/软换行）并入打字连击窗=「连打带敲回车一步撤销」。
  - `replaceAll(rows)`：程序化整篇替换（AI 还原/恢复 AI 改动）在 loadRows 之上**清空 undo/redo 栈**——程序化替换不是用户编辑，留栈会让 Ctrl+Z 退回被替换版产生「悬浮条说已还原、正文却是 AI 版」的 mismatch。
  - `loadRows(rows)`：草稿快照重建（宿主恢复/保存后清空），**撤销栈保留**、不触发脏通知（装载不是用户变更）。
  - undo/redo `_applyFrom`：快照 `_rebuildSegs` 重建 + `_ensureTrailingText` + **媒体文件对账**（撤销移除→回收站还原原位；重做移除→再次入桶，防「重做后文件滞留原位成孤儿」）+ 焦点按快照 (focusIndex, caret) 反射（caret clamp、selBase/extent 同步）；恢复后下一次输入恒开新步。
- **opLog（阶段二蓄力，零行为变更）**：`InsertTextOp(segId,pos,text)/DeleteOp(segId,start,end)/FormatRangeOp(segId,start,end,mark)/StructureOp(segId,kind,detail?)` 恒追加、环形 `kOpLogCap=200` 裁最旧；独立于撤销栈（undo 不清 opLog）；文本变更按 spanChangeRange 夹窗记插入/删除两条。
- 草稿行快照缓存：`toRows(changedSegId)` 命中则只重序列化该段（P2 性能防线），未命中段复用缓存；无 changedSegId 全清重算。

**边界与怪点（逐条照录）**：

- `applyTextEdit(seg, next, activeMarks)` 四入口（物理回车/软键盘/IME/粘贴）合一分流（`planTextEdit` 纯函数表驱动；判据只能从文本变更侧——软键盘无 shift 语义、粘贴无按键事件）：
  - `inline`（插入不含 \n）：`adjustRuns` runs 随动（删除区裁剪/其后位移/run 内插入延展；重叠模型不做合并）+ 新插入区逐 activeMark 落 run + `deriveLineRuns` + 选择区同源记账；「打字落定」由派生视图自动表达（`- ` 留在文本里即列表项）。
  - `listEnter`（插入恰单 `\n` ∧ 非组合期 ∧ 落在列表首行）：**去掉 IME 已插入的 \n** 交 `enterWithMarker` 统一裁决（续标记/空项退出）；空项退列 latch（见下）；`renumberOrderedGroup` 编号物化；`clearActiveMarks`。
  - `splitLines`（插入含 `\n`，含组合期含 \n 的兜底）：**先随动段状态（含 \n 全文本）**，再按新插 `\n` 逐一物化拆段（拆点=\n 前一位，**\n 本体不进任何段**；run/level 按 splitQuickNoteSpansAt 分配两侧，标题档留上侧=回车语义）；undo 与打字同窗连击；焦点落最尾段末尾（打字=新空段段首、粘贴=续写位）。
  - **B+ 收口（治编辑期空洞序号 #3）**：非组合态（**门禁1 IME 绝热：组合态绝不重写文本**）∧ `detectStructuralDeletion`（删区跨行或含有序 marker；纯中段删字 O(1) 放行=**门禁2**；替换型等长改写不视为删除防误伤）→ `renumberOrderedGroup(finalText, caret)` 内存一次性合成最终文本+单步撤销；重编号光标重映射（前缀宽度变化如 9→10 跨位计入，杜绝显示序号/光标 offset/buffer 字符数三者错位雪崩）。
- **空项退列 latch（中困惑 #C 防误退）**：`_armedEmptyExit=(segId, lineStart)` 按 (段,行首) 作用域隔离防跨段误触；**预存空项首次回车**吞键/回退插入的 \n 保留列表（需再按一次才退列）；**新建空项**（上一回车刚生成）latch 已武装=「再按即退」自然双击离开手势；非列表回车使 latch 失效。
- `shiftEnter`/`softNewline`：组合期/非塌缩选区放行（前者=提交拼音、后者=替换文本照常拆段）；程序化赋值不触发 onChanged→随动就地完成（若平台仍回调，重入 syncSegFromCtrl 无变化双跑安全）；列表项内插 `\n  `（2 空格缩进→续行并入同一项）、普通块插 `\n`。
- `enterOnListLine`：物理回车门（列表行）；`enterWithMarker` 返回 null（纯文本行）→放行 applyTextEdit splitLines 拆段。
- `backspaceOutdentAt`：光标塌缩标记行行首（前一字符 \n 或文本首）→删标记回正文（`renumberOrderedGroup` 跟进）；非列表标记行返回 false 放行段首合并/原生删字。
- `mergeIntoPrev(seg, prev)`：spans 平移拼接（runs/levels 零丢失）+ 光标落合并点=prev 文末；**activeSegId 迁移**到宿主段（被并段即将 dispose，否则快照按末段回退与焦点实际落点错位）；removedSegs 交 State **帧尾** dispose（其 TextField 先随重建卸载再回收，dispose 顺序不能倒）。
- `insertMedia(url, kind, label, atSeg?)`：焦点段按光标位拆三段（左文本段 text=left.plain+selection 段尾 / 媒体卡 / 右文本段 text=right.plain+selection 段首）；无焦点挂末尾；焦点落媒体后文本段段首；段状态改写必须**同步控制器文本**（光改 spans 会让 TextField 显示旧全文、光标偏移越界）。
- `removeMedia(m)`：相邻文本段合并回一体（mergeQuickNoteSpansInto）+光标自动定位合并点（原媒体处续写直觉位）；文件 `MediaTrashSession.stash` 入回收站（账目=原绝对路径→回收站路径，dispose 时 purge 清桶）；stash 失败 [DEGRADE] `note_media_trash_unavailable` 文件保持原位成孤儿（可观测，不丢数据）。
- **IME 守卫 `_finalizeComposing`（#2）**：手势触发结构动作（浮层选块/勾选框/转盘档位/划词套格式）前第 0 毫秒强制组合区落地（清 composing 标记+收拢选区到段末；组合字符本已在 text 内）——防 Android InputConnection 遭内存突变吞字/IndexOutOfBounds 崩溃收起；`setLineKind`/`setListLevel`/`toggleTodo`/`applyMarkToSelection` 统一经此；非组合态空操作零干扰打字链路。
- `setLineKind(seg, LineKindTarget)`：六显式类型 plain/h1/h2/bullet/quote/todo（**有序=自动派生变体不直设**，走回车续号；待办 2026-10-08 回归浮层——建行走此、翻勾选走 toggleTodo）；复用 parseLine.markerEnd 原子替换行首标记区零坐标搬运；**已是目标返回 null 不记撤销步**（防重复改写搅动 undo）。
- `setListLevel(seg, level)`：转盘标题扇区 H1/H2/正文直选（0 回正文）；前缀与 headingRe 同源（写成 `#1 ` 派生产不出档位保存即丢）。
- `toggleTodo(seg, run)`：改写行内 `[ ]`/`[x]` 字面（`[X]` 大写同归翻转；翻转后光标 cbStart+2）；非待办行 null（文本真相下不应发生）。
- `applyMarkToSelection(seg, mark)`：选区塌缩无操作（调用方回退先选后打）；`toggleInlineMarkRuns` 坐标数学（边界切分→覆盖度判定→先清后盖）；**选区保持**以便连续切多个 mark。
- md 导入 `_insertSeededFragment` **顺序红线**：先 `insertSeededSpans` 更新 spans 再写 ctrl 文本——先写 ctrl 会让多行片段被误判为「敲进来的换行」逐行拆成独立段；导入=结构变更记一步撤销；片段的线级标记已进文本，行级身份必须由 deriveLineRuns 重算（insertSeededSpans 内 adjust* 只搬不建）。

**对拍锚点**：test/composer_undo_test（连击合并/结构步/清 redo/撤销后新输入）、composer_doc_op_log_test（op 序列/环形裁剪/undo 不清 opLog）、composer_doc_ordered_list_deletion_test（门禁1 绝热/门禁2 充要/跨组删/单步撤销含空洞还原）、composer_doc_set_line_kind_test（六档+IME 守卫两态）、composer_list_enter_test（B3 出列/续行不走出列/latch 三态/逐字打标记即时成项/有序字面续排）、composer_enter_split_test（软键盘回车/段首空段/Shift+Enter/连击合并/标题档留上侧/多段空行）、composer_paste_split_test（空行保留/CRLF 归一/尾随换行/段中分裂）、composer_media_trash_test（stash/撤销还原/重做再入桶/dispose 收敛删除）、composer_md_import_test、composer_inline_mark_test（浮层 B/I 档/先选后打/单选制/再点关闭）、`rich_text.dart` 的 spanChangeRange/adjustRuns/toggleInlineMarkRuns 纯函数（:core 同名镜像落装）。

## 12. 编辑器装配面 NoteComposerEditor（widget 语义）

**职责与契约面**：实现件。**纯编辑器**组件——保存路由、草稿持久化、面板外壳归宿主；速记条与详情页编辑态**同一实现**（2026-10-03 编辑器统一拍板，e4-detail §9 消费）；宿主必须给有界高度（作曲层 ListView + 浮层 Stack 挂载封装在组件内部，宿主零感知）。

**输入/输出**：

- 参数：`initialRows`（草稿行编码）/ `onDirty(rows)`（结构+文字变更都回调，宿主防抖落盘；dispose 前最后一次回调即最新态）/ `onChanged`（轻量通知，宿主刷新内容感知）/ `pendingTags`+`onPendingTagsChanged`（回调为 null=标签按钮整体隐藏——详情页标签走独立区）/ `onMediaReplace`（媒体替换钩子：详情注入、速记不传）/ `audioController`（单实例红线：宿主注入复用，缺省自建自毁）/ `hintText`（默认「记点什么…」）。
- State 公开：`segs`（勿持跨帧引用）/ `hasContent`（媒体或非空文本；标签/待办宿主级状态宿主并）/ `toNoteSegments()`（序列化出口后移唯一收口）/ `loadRows(rows)` / `replaceAll(rows)`（额外清撤销栈）/ `requestFocusFirst()`（无焦点落最后一段文本）。

**状态空间与行为**：

- `_activeMarks` 行内激活集（先选后打，与详情页同拍板）：作用于激活段光标**之后输入**的文字；光标离开段即失效（多段 composer 无「聚焦块」概念，按光标所在段作用）。D5 口径放宽（2026-10-08 用户实测「选中即加粗」反直觉）：**有非折叠选区→直接套选中文字**（复用 applyMarkToSelection，选区保持，可叠加 B+I 嵌套）；**无选区→先选后打单选制**（B/I 互斥：新选 clear+add，再点同项关闭）。
- **⑤ 格式退化自动恢复**：文字变更前后 `lineKindOf` 对比——段首行结构标记被编辑冲掉（结构型→plain：删光重打/整体替换）自动 `setLineKind` 恢复原结构型（如空列表项/空标题），防「格式静默丢失」；主动退出（浮层选 plain/段首退格）不经此路径不误恢复。
- **按键门 `_segKeyGate`（挂段 TextField 祖先 Focus——自身 onKeyEvent 会被 TextField 内部焦点处理覆盖/绕过，真机与测试双证）**：Shift+Enter=块内软换行；无修饰回车→`enterOnListLine`（列表行就地起新项/空项退列；非列表行放行拆段）；退格→行首出列 `backspaceOutdentAt` →不中则**段首并入上一文本段**（拦截从严：有选区/组合期/首段放行；**上一段是媒体卡不拦**——退格顺手删录音/照片文件太危险，移除走卡片按钮与回收站语义同源）；软键盘删无可删时 Android 嵌入层转发 KEYCODE_DEL 平台键事件同路。
- **浮层收盘路径**（`_closeFormatDial` 统一入口）：①打字即收（onSegChanged textEdited）②用户拖动滚动（ScrollUpdateNotification.dragDetails 非空；程序性滚动不收）③场景切换（拍照/相册/录音/视频/标签动作前）④切后台回来（resumed 时键盘已失、回显过期）⑤角标 toggle（开着再点即收）⑥返回键不拦（PopScope canPop:true 直接退出——浮层是 Stack 内临时层随 pop 销毁，「先关面板再退出」看着像没反应）。
- 硬件键盘撤销/重做：顶层 Shortcuts Ctrl/Cmd+Z、Ctrl+Y、Ctrl/Cmd+Shift+Z（比应用级文本编辑默认映射更近优先命中本编辑器栈）。
- 点空白聚焦文末（① 输入阻碍审计 P3）：未命中文本/媒体的点按→末段文末+弹键盘；TextField/媒体卡手势竞用胜出不受影响。
- 焦点反射 `_focusSeg`：offset≥0 先写 selection 再 post-frame requestFocus + `Scrollable.ensureVisible(180ms, alignment 0.15)`。
- **侧轨语义角标（引导层 Step 1，兼浮层入口）**：段首 24dp 徽标 AnimatedContainer 120ms；**失焦 opacity 0.32 常驻入口**（拍板：避免「完全隐身」找不到格式入口）、聚焦实色 1.0；内容=光标所在行 BlockKind 的 badge（按 ctrl 监听实时重算，多行段切行即换类型）；**列表/待办段同样显示**（2026-10-08 拍板：不给角标就没有改类型出口；列表段左侧合计 52dp=角标 24+凹槽 28，331dp 窄屏正文余 279dp 可接受）；点角标=浮层开关 toggle（关→同步锁定活跃段+聚焦+开）。
- **贴键浮层（Step 3 打样面板）**：Positioned(left/right Insets.sm, bottom=kComposerToolLayerHeight+Insets.sm)——浮在工具层上沿、软键盘上方，绝不挤占正文；横向 SingleChildScrollView 容 6 档（331dp 窄屏需横滚）；档位序=**语义层级**不按频次（正文→标题→列表→待办→引用；正文作回退档置首=错误预防）：[plain h1 h2] + 细分隔线(1dp×22) + [B I] + 细分隔线 + [bullet todo quote]（两类语义不同：块级=整行、行内=之后输入的文字，视觉分组防混读）；瓦片=22dp badge 块+`blockPresentationOf(kind).resolveStyle` 渲染的样例文字（所见即所选：标题一/标题二/列表项/待办项/引用文字/正文）；当前档 primaryContainer 高亮；**结构档选完保持展开**（⑥ 拍板：与行内统一，消除「同一面板两种行为难预测」）；B/I 开关型保持展开可连点试错/再点关闭；落地=`_applyBlockKind`→`ComposerDoc.setLineKind`（IME 守卫内建）+选后 requestFocus。
- **列表凹槽**：仅含列表行的文本段启用 `kListGutterWidth=28`（无列表段直接原样返回，排版零变化）；逐**逻辑行**单独 TextPainter 量 tops/heights（整段量出的视觉行拿不到行号映射——LineMetrics 无 start/end 偏移）行顶累加镜像排版；todo=IconButton 20dp 勾选框（done=primary/未勾=onSurfaceVariant，点按 toggleTodo）；ordered=实时序号 `quickNoteOrderedOrdinals`（增删中项自动重排无需改正文，**必须按 run 而非文本行推算**——续行不产生 run，按行扫会把续行误判断组）；bullet=8dp 圆点；行盒内垂直居中 top=行顶+Insets.xs（校平依赖文本框 contentPadding 纵向值）。
- **媒体卡**：图=220dp 卡 GoodshareImage cover `cacheWidth=(dpr×480)`，点按全屏查看器；视频=220dp 卡 VideoCoverImage 原生提帧封面（失败回落图标占位）+中央播放钮，点按全屏预览（草稿态无所属条目、无字幕轨 itemId=''）；音频=64dp 紧凑条 MediaAudioBar（blockId=`'note-audio-<identityHashCode>'`、label 空=「录音」、点按整卡=播放/暂停、expandBody 撑满；**音频不享点按重录特权**——点按一律归播放，2026-10-04 拍板防「想听一下变成重录」）；文件缺失=「图片文件丢失」/「视频文件丢失」缺省卡；**长按=换文件/重录**（onMediaReplace 注入时三类同口径；钩子内自行改 seg.url 就地改写非 final；引擎先记结构撤销步，取消=url 不变无脏扩散）；**滑动删除确认式**（2026-10-03 二次拍板防误删）：按住横向拖**跟手平移**（双向语义一致）露红色底（icon+「删除」随进度显现 redAccent@0.85），滑过卡宽 **60%** 对侧阈值**或**同向快甩（|v|>1200 且 |dx|>48）松手确认删除，否则 180ms easeOutCubic 回弹归位；音频条内 Slider 横拖竞技场优先不误删。
- **视频门槛**（note-video.md §2）：入口二选一 BottomSheet（**相册首位**=主路径收集心智：「支持 MP4 / MOV，建议 5 分钟内」；拍摄：「最长 60 秒，自动停止」）；mp4/mov 白名单、100MB 拦截、>5min 非阻断确认弹窗（「视频较长…仍要添加」）；拦截类已拷入私有目录副本立即删除防孤儿 [DEGRADE] `note_video_reject_copy_delete_failed`；相机直拍=自建拍摄页+进度环；`_pendingVideoPath` 每次选前清陈值（取消/失败不得残留上一次待插路径）。
- **动作行（工具层 `kComposerToolLayerHeight=48` 常驻底部，悬浮球迁出后格式行退役让出一行）**：钉住区=撤销/重做（误操作救命键绝不进滚动，canUndo/canRedo 禁用态）；横滚区=拍照/相册/录音/视频/md 导入/软换行/标签（插入类聚合，md 紧跟视频语义同类相邻）；可滚才画右缘 16dp 渐隐 affordance（**不能滚却画渐隐=「UI 被截断」误导**；IgnorePointer 不吞点击）；标签按钮 Badge 计数+限宽 88 截断文本（滚动区内不给 Expanded——无界宽会让滚动区撑满滚动失效）；`_sending` 期间媒体/标签按钮禁用；作曲层视口底边止于工具层上沿（光标与末段永不滑进工具层底下）。
- **md 导入弹框**（2026-10-06 拍板）：受控输入框**刻意**不钩系统粘贴——md 片段走 seedTextTruth 显式解析（线级标记留文本，导进来的待办点勾选框有字面可翻），桌面/移动两条粘贴链路（Ctrl+V/长按菜单）语义统一零歧义；AlertDialog 自持控制器生命周期跟 dialog 自身（退场动画期间仍可达控制器，挂宿主侧 dispose 会 use after disposed）；minLines 4 maxLines 10；取消不落任何内容。

**对拍锚点**：test/note_composer_editor_ux_test（①③⑤⑥⑦ 全组）、composer_input_friction_test（点空白聚焦文末）、note_composer_audio_test（点按播放/长按重录）、quick_note_bar_test（视频门槛两例）。

**丢失点注记**：无障碍=编辑区语义随 TextField 默认面（Compose BasicTextField 对位）；进程杀编辑态不持久（速记条草稿三口是另一套面）。

**动效意图**：角标 120ms 容器动画；焦点滚动 180ms alignment 0.15；滑动删除回弹 180ms easeOutCubic；浮层无动画=直接显隐。

## 13. 呈现原语补遗（排版扫描线/标记显隐/粘贴归一/类型词汇表）

**职责与契约面**：实现件。§3 已抽文本真相**模型**；本节抽**呈现侧**四件。Flutter 落点 `lib/ui/span_text_controller.dart` + `lib/share/quick_note_reveal.dart` + `lib/share/quick_note_line_shape.dart` + `lib/ui/theme/block_presentation.dart`。

- **buildSpanTextSpan（单控件派核心）**：由纯文本+样式维度构建带样式 TextSpan 树注入 TextField 自身渲染管线——文字/光标/选择柄/换行**同一次排版**，结构性消灭叠层位移（英文粗体字宽差不再累积偏移）。**性能红线：纯内存映射，禁正则/解析**——runs 增量随动全在上游完成。
  - 区间扫描线归并（P2）：runs/levelRuns/composing/hidden/faint/codeRanges 全转端点事件排序后单趟扫描产出 O(r) 样式段（r=区间数通常个位数）；**同位排序 end 先于 start**（相邻同样式区间无缝拼接）。
  - 样式映射逐 mark 照录：bold=w700；italic=italic；underline=underline；code=monospace+surfaceContainerHighest 底；link=primary 色+primary 下划线；strikethrough=lineThrough；highlight=secondaryContainer@50%；math=monospace+surfaceContainerHighest（编辑态数学保持等宽源码渲染不内嵌 Widget 预览，回写经 serializeInline 还原 `$…$`）。
  - 行级档位：整档取 titleLarge(L1)/titleMedium(L2) 为底 + w600 + **叠回段内已有行内属性**（颜色/装饰/背景/斜体/等宽保住不被主题默认色覆盖）。
  - composing：underline（重写 buildTextSpan 会覆盖默认组合下划线必须手动接回——中文拼音组合期主输入路径）。
  - **标记区隐藏**：透明占位（保留宽度不动字号；零宽版是否必要留真机定夺）；**标题标记 2026-10-08 拍板回归隐藏**（真机实测「标题行看得见 #」被当成 bug——列表/引用/待办都透明唯独标题淡灰=「没做成所见即所得」；#G 淡显方案废弃，faint 通道保留恒空）。
- **显隐判据（契约 5）**：`reveal = 光标在该行内 ∧ (标记区之后无正文 ∨ 光标 ≤ 标记区末端) ∧ 非冻结`；纯文本行恒 false（无标记可显，无变化即无闪烁）；**空列表项恒显**（防「看不见、点不到、删不掉」陷阱）；引用/围栏行同口径（caret ≤ markerEnd 显；空引用行恒显）。**纯谓词+有界 latch 分离**：RevealLatch{freeze/settle/heldValue} 冻结期沿用进入前状态（连按退格穿越数行不闪；拖选跨行冻结抬手结算）；**控制器侧 `_hiddenMarkerRanges` 恒 frozen:false 无 latch**（paint 时对光标行当帧求值禁跨帧缓存；latch 件保留未接线——实然照录）。谓词 false 且该行有标记→隐藏 `[行首, markerEnd)`；所有标记同口径（标题/列表/待办/引用）。
- **SpanPasteNormalizeFormatter**：仅 CRLF/CR→`\n` 归一**不折叠空行**（D 专项 2026-10-08：旧折叠会把用户连敲的第二个回车当场吃掉——永远敲不出空行；文本真相下拆段不丢样式折叠已无必要）；只对**单次编辑插入区**作用（公共前/后缀夹窗），此前敲出的空行不被后续粘贴连带抹掉；折叠后坐标重映射（区内偏移吸附折叠尾）。
- **BlockPresentation 规约表（Step 0 统一排版规约 SSOT）**：BlockKind 六值 plain/h1/h2/bullet/quote/todo ↔ badge `T/H1/H2/•/▎/☑` ↔ markerPrefix `''/'# '/'## '/'- '/'> '/'- [ ] '`；样式一律从 TextTheme token 解析不写裸 fontSize（arch-guard R7）：plain/bullet/todo=bodyLarge；h1=titleLarge+w700+**primary**；h2=titleMedium+w700+**primary**（2026-10-08 三件套拍板：标记区透明隐藏后 H2 与正文只差字重会糊成一片——字号档+加粗+主色一眼可辨，不依赖被隐藏的 `##`）；quote=bodyLarge+italic+onSurfaceVariant。三消费方同源=正文渲染/侧轨角标/浮层瓦片（「所见即所选」逐像素一致）。
- **lineKindOf**：光标所在行 parseLine→BlockKind；level==1→h1 其余标题档→h2（>2 归并）；**ordered 归并 bullet**（编辑器列表视觉只有 bullet）；quote→quote。

**对拍锚点**：test/underline_paint_test、quick_note_reveal_test（显隐场景 10 例含冻结期）、quick_note_line_shape_test（parseLine 全量：七级降级/裸勾选框/混合写法优先级/引用围栏/标题列表互斥/纯函数性）、block_presentation_test。

## 14. 速记条展开态内容面（宿主侧；壳面=e4-home §4 不重复）

**职责与契约面**：实现件（保存路由挂 **T4.13 锚**——TextCollector/CollectCommand 原生落点随 T4.13 整编；本节抽 UI 侧语义）。`lib/ui/quick_note_bar.dart` 壳只保留面板外壳，编辑器内核全部下沉 NoteComposerEditor（编辑器统一拍板）。

- **顶栏三件**：收起 IconButton（KeyboardArrowDown，tooltip「收起（内容保留在便签）」——收合**不保存**，「没点保存就留在便签里」拍板；收合 flush 草稿）/ 今日日期居中 titleSmall onSurfaceVariant（「YYYY年M月D日 周X」）/ 保存 FilledButton。
- **内容感知 CTA（拍板）**：空=**实色禁用态**（disabledBackgroundColor=surfaceContainer + disabledForegroundColor=onSurfaceVariant@60%，**禁 M3 默认半透明罩**——onSurface@12% 罩叠面板即「脏」的来源）；有内容（文字/媒体/挂签/待办模式任一）=点亮橘红+onPrimary 白字（「橘红仅动作与选中」纪律正向应用；白字+橘红是设计好的 onPrimary 对非脏源）；刷新=编辑器 onChanged→`_ctaRevision` ValueNotifier bump→ValueListenableBuilder **局部重评**（打字不整壳 setState，P2 性能防线）。
- **保存路由**（序列化出口后移唯一收口）：`toNoteSegments()` → `serializeNoteMd(models, todoMode)` → 空串=Toast「先写点什么吧」拒存；`noteHasMedia`=true → 直发 `CollectCommand(itemType=note, sourceApp='速记', rawContent=body, humanTitle=noteTitleOf(models)——无一级行不写 title 详情落时间标题, tags)`（豁免合并窗口永不并链）；纯文本 → `TextCollector.collectText(body, sourceApp:'速记', tags)`（合并窗口逻辑不变）。成功：清 pendingTags/todoMode + `loadRows(const [])` 清空编辑器（**面板保持张开可连续记**）+ 删持久草稿 + Toast「已记下」；失败：原因原样告知 Toast「保存失败：$e」（R1 不编造兜底文案）。**路由整编随 T4.13**（原生 TextCollector 未移植）。
- **草稿持久化（quick-note-draft.md；codec :core QuickNoteDraft 已落）**：drafts 表持久事实源 id=`quick_note_bar` + 静态热缓存（rows/tags/todo/expanded 四件——系统相机/权限弹窗 Activity 重建幸存）+ 800ms 防抖 + **三口 flush**（收合/dispose/退后台订阅）+ 磁盘恢复**防覆盖前置**（`_rowsHaveContent`〔行快照有文字或媒体〕|| 挂签非空 || todoMode 任一 → 跳过；异步窗口内用户已起笔则新内容下个变更点覆盖旧草稿）+ 损坏 tryDecode null [DEGRADE] 不阻断书写；形变进度与展开态同源恢复防「态开形未开」；静态缓存与磁盘两恢复路径不竞速（静态空才走磁盘）。
- **todoMode 口径**：「保存期整段逐行转 `- [ ]`」入口已移除（2026-10-03 拍板），仅存量待办草稿恢复后保留；与浮层**建行级待办档**（BlockKind.todo）是两回事（2026-10-08 收窄注记）。
- **音频播放作用域**：便利贴级 AudioPlaybackController 单实例跨收合/展开周期持有，注入编辑器复用（单实例红线）。
- 展开态装配：Column[顶栏, xs, Expanded(NoteComposerEditor)]——编辑器拿有界高度；收合态 Semantics label「速记便签，点按或上滑展开」（TalkBack 需中文 label，拉手无文字）。

**对拍锚点**：test/quick_note_bar_test（保存路由 UI 侧/内容感知禁用实色/视频门槛两例）、quick_note_topbar_test（顶栏不被状态栏遮挡）。

## 15. 退役转盘件（format_dial / rotary_dial / smart_floating_hub 无宿主可复用纯件）

**职责与契约面**：实现件 + 决策点（原生去留/挂载位见 pending-confirm [T4.11]）。**实然状态照录**：格式入口 2026-10-08 由「悬浮球三级径向转盘」切换为**格式引导层**（§12 角标+浮层；SSOT=note-format-guidance-layer.md active）；转盘设计稿墓碑化（quick-note-format-dial.md deprecated），**组件本体保留**——零业务语义可复用件（菜单/几何/手感全经 Spec 注入），format_dial 单测 30 条守护；调用侧全清；smart_floating_hub 无宿主（引导层文档记「已删」但文件仍在——实然=孤儿件照录）。

### 15.1 FormatDial（径向格式转盘）

- **三态状态机**：根态（stageCat=null）→三级态（stageCat=类 index，内外两环**同显**——真机拍板）→反悔停留（pendingLeaf/pendingCat 互斥；2026-10-05 扩至二级直选）。
- **几何常量（真机 10-05 定标，数值 SSOT=kDial* 常量）**：hub r20（d40——展开态连续手势盘内可低于 48dp 触控线；收起态圆钮仍 48dp）/ L2 环带 26→76（带宽 50 ≥ hub 直径，环为盘面主体）/ L3 76→128（带宽 52 等宽协调）/ hub-环缝 6dp（<26 全算 hub）/ 回根死区 14 / fanoutOvershoot 10 / 总扇角 90°（>90° 包围盒自动放宽）/ 磁吸迟滞 6°。
- **命中纯函数**：`dialSectorStarts(weights)` 权重→归一累计起点（命中/绘制/文字三处共用同一映射防漂移）；`dialHitRingWeighted`（**镜像归一** canonical upLeft——锚点右下、扇形向左上；手心弧域 angle∈(-180°, -180°+sweep]；u=(angle+π)/sweep ∈[0,1]，index 0 贴水平递增趋向竖直，镜像保序）；`dialHitRingHysteresisWeighted`（扇区交界 ±hysteresis 保持已高亮扇区防边缘高频闪烁）。
- **手势状态机（pointer down/move/up/cancel）**：down（退场期不吃手势；双击加速判定=反悔窗内再按同项→`_doubleTapCommit`，挂起与倒计时原样保留；否则清挂起=反悔+高亮设置）→ move（三级态 r<14 回根；根态=高亮+越 L2 外缘+fanout **无需抬手**扇出三级〔仅 hasLeaves 且非禁用〕；三级态=外环优先、无叶子命中内环跟随——滑到直选类收外环回根、滑到别的类**联动即时换装**）→ up（死区松手：根态收合 onDismiss(timeout)、三级回根；扇外空选收合；直选类=leafDwellEnabled?挂起停留:立即提交；叶子=armDwell；双击同项立即提交；点按 L2 分类切类联动/原类重按保持展开；置灰类不响应保持展开）→ cancel=_close。
- **反悔停留（2026-10-04 拍板替代「松手即选」）**：叶子/直选松手挂起 `kDialLeafDwell=1500ms`（由 1s 放慢——真机反馈「节奏赶」）倒计时——hub 外缘弧顺时针填充（r=hub+3、strokeWidth 3）+ 持续高亮 + mediumImpact 挂起震感；窗口内**反悔两式**：再按压（改选别的选项重新挂起）/滑回深处回根（放弃）；倒计时走完提交+onDismiss(selected)。
- **打断=强确认（lessons ui/转盘·真机事故）**：宿主 `closing` 置位（打字 keyPressed/失焦 timeout）→ didUpdateWidget **post-frame 先 `_commitPending(notifyDismiss:false)` 落地挂起选择再退场，绝不作废**——否则「选完立刻打字」高频流静默丢提交（真机实证「选了没效果」）；无挂起才纯取消。post-frame 落地原因：宿主正处 build 期（onChanged→setState→rebuild），此刻反向回调 setState 会触发 during-build 断言。
- **分级退场（V11 质感层）**：timeout=400ms 柔和收缩（由 200ms 放慢）/ keyPressed=80ms 极速淡出（指尖触键菜单即灭不挡候选框）/ selected=高亮反馈后收合；曲线 easeInCubic（由快变慢体面收拢）。
- **提交脉冲（commitPulse）**：selected 退场期保留三级态+选中叶主色实底+微放大 1.0→1.15 随退场进度（零额外退场时长——「退比进快」不违背）；false=提交即回根整体淡出。
- **错峰入场**：叶子环 stagger 80ms 后 0.85→1.0 生长淡入 easeOut（水波纹由内向外；换类重放）；入场半径 0.7→1.0 生长 **hub 恒定不缩放**（整面板 ScaleTransition 会膨胀挤占 L2——真机实证）；easeOutBack 否决（overshoot 冲过定标半径挤压缝隙）。
- **盘面字恒定（去路径字拍板）**：活动二级不升级完整路径（`H›H1`/`H›` 废除）——反悔期是松手挂起、外环完整可见，叶子高亮+倒计时弧+触觉已三重冗余；事后文字确认由 hub 角标承担。
- **宿主接线面**：`panelSize/anchorInPanel` 静态助手（宿主与 painter 同一数学防漂移；锚点按象限内收 hub 半径——漏内收=扇环外漂/hub 半圆被屏缘裁掉真机实证）；DialSpec{geometry,menu,feel} 三节全默认值按需覆盖；sectorBuilder 自定义扇区内容（定位仍归组件，真实 Text 可测可读）；`disabledCategories` 动态置灰∪静态 disabled 位（**lessons ui/转盘①：随运行态变化的开关真值必须取自组件入参/状态，禁读常量表 disabled 位**）；appliedInner/appliedLeaf 生效回显宿主直给（生效弱高亮 primary vs 悬停强高亮 primaryContainer 分层；活动分类 secondaryContainer 持久着色）；onLeavesChanged 联动瞬间宿主拉回键盘事件；收合出口全景 9 条（hub 点按/空选松手/选中生效/打字即收/失焦超时收 1.5s/返回键/拖动滚动/动作行操作/切后台回来）全部经统一 `closing` 分级退场管道。
- 默认菜单：H(H1/H2)/Aa(直选)/BIU(B/I/U)——业界通俗标识拍板（中文二字 36dp 环宽局促）。

### 15.2 RotaryDial（可旋转圆盘）

- 双模式：**stepped**（外环均分档位，拖动实时换档+selectionClick 触觉，松手指示点吸附段中心 `(_index+0.5)/n` 180ms easeOutCubic）/ **continuous**（弧内角度线性映射 [min,max] 连续回调，可配刻度线）。
- 几何：radius 96 / ringWidth 26 / hub 58（hub 内按压不响应防中心误触跳值）/ 总弧 270° 缺口朝正下（startAngle=135° y-down atan2 系顺时针推进）/ hitSlop 12 / 段间分隔 1.5°。
- `rotaryProgressFromAngle` 纯函数：弧内线性 d/sweep；**缺口区回就近端**（end 侧半缺口=1、start 侧=0）；外部回写（index/value 变更）非拖动/吸附期才生效防与手势打架。
- 中心显示 title+当前档位标签（stepped）/格式化值（continuous formatValue 缺省 toStringAsFixed(2)）；环上档位标签真实 Text 可测可读。
- Flutter 实然：无宿主（mermaid_view 注记「与 rotary_dial/format_dial 同口径评估清偿」）。

### 15.3 SmartFloatingHub（磁吸悬浮球）

- 职责三件：边界内跟手拖拽 + 松手磁吸最近缘（球心距四边最近者吸附该轴、另一轴保持松手位钳制界内——「缘上停留不遮内容流」底线保留）+ tap/drag 手势分流（kTouchSlop 未超=tap）。
- snapDuration 160ms easeOutCubic（拖动中零时长跟手）；位置 ValueNotifier 宿主持有（跨页记忆/持久化 SSOT 在宿主）；onDragEnd 供宿主持久化（点按不触发）；RepaintBoundary 性能隔离；默认 48×48 达 MD 最小触控。
- 四缘吸附宿主配套（设计稿 §2.6，调用侧已清）：拖动范围=作曲层视口（底缘吸附落在动作行上沿**永不遮动作行图标**）；扇出象限随停靠缘泛化；停靠位=缘+缘上分数双键持久化+边界尺寸变化（键盘起落/旋转）按缘×分数重播种；旧布尔键首次恢复迁移——**实然未接线，随决策点**。

**对拍锚点**：test/format_dial_test（30 条：四象限镜像保序/死区缝隙边界语义/磁吸 ±6°/权重 3:1 边界/120° 扇角/反悔停留全流/双击加速三态/强确认打断/错峰入场/提交脉冲/配置化/sectorBuilder）——**几何边界断言一律旁值双探针**（恰 r=32 外即命中、恰 -150° 这类精确边界经双精度 atan2/sqrt 往返必抖动，lessons ui/转盘②）；rotary_dial_test（弧内线性/缺口就近端/全圆 2π/hub 不响应/松手吸附/连续自定义域/hub 内按压不响应/外部回写）。

**丢失点注记**：判手（触点统计推断操作手）仅可作首启默认侧播种、运行中自动换侧否决（自移动 UI 反模式）；格式作用域恒=光标所在段与球停靠位置无关（球位置不暗示作用域）；IME 动态避让（光标行距键盘顶端 <160dp 触发斜向扇出/下移锚点）随挂载决策。

**动效意图**（逐字禁现推）：入场 180ms easeOutCubic 0.7→1.0 / 叶环 stagger 80ms 0.85→1.0 easeOut / 退场 timeout·selected 400ms·keyPressed 80ms easeInCubic / 反悔弧顺时针填充 / 提交脉冲 1.0→1.15 / 悬浮球吸附 160ms·rotary 吸附 180ms easeOutCubic。

## 16. 续抽面丢失点总注记与对拍纪律

- **IME**：composing 期间 runs 随动照常（§8 已载，无门控）；planTextEdit 组合期含 \n 放行拆段兜底；门禁1 绝热（组合态绝不重写文本）+ `_finalizeComposing` 手势前置守卫是**两条独立防线**。
- **焦点**：activeSegId 由 focusManager 全局监听写入（替代 hasFocus 轮询）——撤销快照与活跃段查表唯一真相源；**实然照录**：listener 只记账活跃段 id，initState 注释所述「失焦武装延时器自动收盘」未实装（收盘走 §12 六路径）。
- **进程杀**：编辑器内存段序列不持久（详情就地编辑实然）；速记条草稿三口=§14；段 id 计数器会话内递增不持久（重启重编无跨会话语义）。
- **对拍纪律**：本面无像素基线组（速记条壳面基线=home_S1 已含；编辑器展开态走结构断言+真机走查）；纯件镜像面 golden 向量 expect 与源断言逐字段机械核对后入库（golden-镜像纪律）；**三层护栏②（编辑组件播种）验收锚=initialRows→段 ctrl.text 无 md 标记+spans.runs 携带对应 InlineMark→toNoteSegments→serializeNoteMd 复原落库串**；Compose 对位注记：TextField=BasicTextField、FocusNode=FocusTargeter/Modifier.focusRequester 对位、TextPainter 镜像凹槽=TextMeasurer/Paragraph 对位（凹槽行高与真实输入框排版等价性为真机走查重点）。
