---
status: active
updated: 2026-11-22
---

# E4 · AI 会话态与 Inline Diff（T4.16：ai_session / ai_diff / ai_revision_sheet）

> 抽取源 = E2 归属改判表（behavior/e2-ai-domain.md：ai_diff_test 8 + ai_session_test 15 + OgMetadataTest widget 2）；设计文档 ai-writeback-revert §3~§9。
> 抽取通道白名单见文末；生成通道（AI 写 Kotlin）禁读 Flutter 实现体，只读本清单。

## 职责与契约面

实现件（无 §10 C1~C6 冻结面）。三件：

1. **AiSessionController + AiSessionBar**——写回会话态 UI 状态机与悬浮条；会话态落库唯一写入口 = ItemActionHandler（C4 主锚，AiSessionCommand 已随 T1.7 直译，动作层不变量测试镜像本节点补挂）。
2. **computeAiDiff + AiDiffView/showAiDiffSheet**——Inline Diff 只读视图。
3. **showAiRevisionSheet**——AI 历史 MVP 面板（复制 / 插入正文）。

## 输入 / 输出 / 状态空间

### AiSessionController（ai_session.dart 全镜像，:core 纯件）

- 三态 `AiSessionPhase` idle/pending/restored（复用 core.action 既有枚举）；settle 窗口常量 **1500ms**（落库翻转延迟到「编辑停顿 1.5s」——手滑多打的字在窗口内删掉则会话毫发无损，Ctrl+Z 只恢复文本不重建会话态）。
- **归一出口 aiSessionPhaseOf**：`humanMdBaseline` 空 ⟺ idle（§3.1 不变量唯一出口）——即使外部把 `ai_session_state` 写成 pending 而基线为空（写坏/旧数据），一律归一 idle：宁可不挂悬浮条，也不挂「点了还原毫无变化」的空会话；'restored'→restored、'pending'→pending、其余值→idle。
- **isAiTakeover**：`trim()` 后不等才算接管（首尾空白/换行误触不算；光标/选区移动不产生 onChanged 根本不走此路径；手滑打字又删回原样→未接管、会话保留）。
- 控制器五注入：itemId / **readItem**（实时读条目防竞态 §8.7——判定一律以库里最新态为准）/ **readLatestAi**（ai_revisions 最新条）/ **apply**（唯一写入口=ItemActionHandler）/ **readText**（编辑器活文本——保存前的手改也必须计入接管判定）。附加 settle 时长注入（测试缝）。
- 状态：phase / baseline / onTakeover 回调（宿主 Toast：非阻断，恢复能力交给历史面板）；**isOpen = phase≠idle 且 baseline 非空**（悬浮条显隐依据）。
- 迁移面：
  - `sync(item)`：用最新条目快照对齐内存态（页面刷新/外部写回后调用）；**相位或基线变化时取消 pending settle 计时器**——外部已改写会话态，旧接管判定基准随即失效（§8.7 同源口径）。
  - `noteUserEdit()`：idle 时完全无感；否则**重置** settle 计时器（连续输入只在最后一次停顿后判定一次）。
  - `cancelSettle()`：显式操作优先（§8.7）——悬浮条任意按钮点击第一时间取消 pending 计时器并阻断落库回调，杜绝「点还原后计时器到期误判接管」竞态。
  - `flush()`：生命周期强制落定（§8.3：编辑器 dispose/路由离开/切后台）——settle 把翻转延迟 1.5s，期间 App 被杀或切后台则 DB 停旧会话态而文本已手改→重开 mismatch，故这些点必须立即提交（当前文本与状态翻转缺一不可）。
  - `restore()`：cancelSettle → 实时 readItem（悬浮条可能在库态已被别处改写后才被点到，不依赖内存旧值）→ base 空返回 null → apply(restored) → 内存翻转 → 返回 base（灌回编辑器）。
  - `reapplyAi()`：cancelSettle → readLatestAi → 空返回 null → apply(pending, humanMd=ai) → phase=pending → 返回 ai。
  - `_evaluate()`（settle 到期与 flush 共用）：**每次都以实时库态+实时文本判定**，绝不依赖计时器闭包捕获的旧相位/旧基线；phase=idle 直接返回；**判定基准快照：RESTORED=基线；PENDING=ai_revisions 最新条，缺则 humanMd**（§3.2 与恢复源同口径，不在 Meta 冗余存全文）；未接管（删回原样）→ 会话保留；接管 → `_close(text=当前文本)`。
  - `_close(text)`：apply(idle, humanMd=text) → phase=idle + baseline=null → onTakeover。被放弃的 AI 版**不在此重复追加 ai_revisions**——它在写回时已由 apply_ai_result 落过一条（§5 步骤 1 的持久留痕），此处只负责闭环与留好可找回入口（Toast→历史面板）。
- quirk：dispose 后 apply 仍可能到达——restore/reapplyAi/_close 三处 apply 后判 disposed 提前返回不再 notify。

### AiSessionBar（悬浮条词汇表——**T4.9 落装偏差修正面**）

- pending：icon auto_awesome 18dp primary + 标题「AI 已改写这篇」（w600）+ summary 副行（bodySmall onSurfaceVariant；= computeAiDiff(baseline, 当前活文本).summary，宿主带缓存 key：length 前缀防拼接碰撞）+ 按钮「查看对比」「还原」；restored：icon history +「已还原到你的版本」+ 按钮「恢复 AI 改动」（无 summary 副行）。
- **无「接管」按钮**——源码注释明示「原 [接受] 已按设计移除：满意时的自然动作 = 继续打字触发接管、或关文档触发 settle，悬浮条随之退场」。
- 接管 Toast（§7）：3s 自动消失、非阻断、绝不弹确认框——文案「已切换手动编辑」+ **action 按钮「查看 AI 历史」**（打开 AiRevisionSheet），恢复能力交给历史面板而非拦截写作流。
- 样式：margin LTRB(md, xs, md, 0) + padding LTRB(md, sm, sm, sm) + surfaceContainerHigh + Radii.lg 圆角 + primary 35% 描边。
- 显隐：isOpen=false→零高度不占位；**读态也持有**（打开详情即见待决提示）。

### computeAiDiff（ai_diff.dart 全镜像，:core 纯件）

- DiffKind equal/insert/delete；DiffSpan(text, kind)；DiffLine(spans, kind)；AiDiffResult(lines, added, deleted, firstDiff)。
- firstDiff=-1=两侧完全一致；hasDiff=firstDiff≥0；**summary**：'新增 X 字 · 删除 Y 字' / '与你的版本一致'（无差异也给出明确说法，不静默留空）。
- 统计口径：**整行变更按整行长计**（概览口径）。
- 两阶段算法：先行级 LCS 对齐（行数少代价低）→ **只对成对的改动行**做行内词元级 LCS（中文按字切分、英文按词切分）——最贵的运算圈在单行内。「改」行由相邻一删一增两行表达，行内片段只标真正动过的部分。
- 性能防线常量：LCS 单元格上限 **250000**；行内词元级单行长度上限 **4000**。超限（n·m 过大）一律退化「公共前后缀裁剪+整段替换」——有界降级非静默失败（「长文本不许有 O(n²) 交互路径」口径，代价=超长文本 diff 粒度变粗）。
- 连续删段+连续增段：按行位置两两配对做行内 diff，剩余各自成整行。
- 行内 diff：空侧或任一侧 >4000 字 → 整行标变更；词元 n·m>cap → 整行标变更；**equal 片段两侧都保留**（红/绿两行各自可通读，不是只剩被改动的几个字）；片段同 kind 相邻合并；产出为空侧兜底整行。
- 词元切分：CJK 逐字成词元（4 段范围 0x3400-0x9FFF / 0xF900-0xFAFF / 0x3000-0x303F / 0xFF00-0xFFEF）+ 空格/Tab 各自成元（中文没空格，整段一元会退化成整行标红/绿）；其余按连续非空白串+空白串切分。
- LCS tie-break：`lcs[i+1][j] >= lcs[i][j+1]` → delete 优先（照录，禁「现代化」）。

### AiDiffView / showAiDiffSheet（只读是硬约束）

- **本组件不挂任何输入框**——对比态若允许直接打字接管，覆盖保存会把 diff 着色语义写进 human_md 污染 Markdown；要接管必须先退出对比回到纯 Markdown 渲染态。
- 行背景：insert = green 22% / delete = red 20% / equal 无背景；Radii.sm 圆角；行 margin bottom 2、padding h=sm v=3；删除侧整行 lineThrough。
- 行内 span：insert = green 45% 背景 + w600；delete = red 40% 背景 + lineThrough；equal 无附加。
- 文本样式 bodyMedium height 1.5 onSurface（等宽非必需——对比态追求可读性）。
- Sheet 结构：高 0.72 屏、标题行 compare_arrows 18dp primary +「AI 动笔前 ↔ 当前版本」+ 右侧 summary、提示行「对比为只读：要改动请先关闭本面板。」、Divider、AiDiffView（ListView padding LTRB(lg, sm, lg, xxl)）。
- 动效意图：展开即平滑滚动到首个差异段落（中长篇里手动翻找差异不可接受）——post-frame ensureVisible **300ms easeOutCubic alignment 0.15**（首帧布局完成后才有几何可滚）。

### showAiRevisionSheet（MVP 极简口径）

- 只展示**刚被接管覆盖的那 1 条** AI 文本（ai_revisions 最新条）；完整历史列表属 Roadmap，MVP 不做版本浏览器避免范围蔓延——ai_revisions 后端照常全量写，前端只在接管 Toast 里给这一个入口。
- 结构：高 0.6 屏、标题行 auto_awesome 18dp primary +「上次 AI 版本」、副文「这是你接管前 AI 给出的版本，可复制或插入正文。」、Divider、SelectableText 正文（空→'（空）'，height 1.6）、底部按钮行。
- 按钮：OutlinedButton copy_all「复制」→ Clipboard + pop + Toast success「AI 版本已复制」；FilledButton add_comment「插入正文」（**onInsert 非空=编辑态才给；读态只给复制**）。
- 插入语义（宿主）：**追加到正文末尾**——cur.trim() 空 → ai，否则 cur.trimRight() + '\n\n' + ai；接管后会话已关闭，插入是「取回内容」而非「还原」，**不重建会话态**；走程序化替换故撤销栈同清（§8.4）。
- 程序化整篇替换（还原/恢复/插入共用）：编辑态 replaceAll(整篇)+清撤销栈；读态无编辑器只落库、由 reload 驱动重渲染。

## 边界与失败路径

- restore 返回 null → snack「没有可还原的 AI 改动」；reapplyAi 返回 null → snack「AI 版本已不可恢复」；ActionException → snack(e.message)。
- 无基线时还原/恢复一律拒绝（§3.1 不变量下沉到动作层 → ActionException）；AI 主体不得操作会话态（越权在动作层拦截）。
- flush 失败不阻断退场（DEGRADE 留痕；状态文本 mismatch 由下次打开详情重读 DB 兜底）。
- 对比面板 before 取 baseline，空基线直接不打开。

## 对拍锚点

- test/ai_diff_test.dart **8 例**（基础 4 + 中文词元 2 + 性能防线 2）→ :core `AiDiffTest` 8 例逐条镜像。
- test/ai_session_test.dart **15 例**（纯函数 3 + 状态机 7 + 动作层真库 5）→ :core `AiSessionTest` 10 例 + `ItemActionHandlerTest` ai_session 组 5 例（真库；settle 时长注入缝用真实时钟推进对齐源口径，不引虚拟时钟）。
- test/og_metadata_test.dart **testWidgets 2 例** → :app OgCard 门控结构断言 2 例（ogFromMachineJson 数据面 + 渲染门控；Composable 面板体走真机走查）。
- 真机走查：Diff 呈现（绿增红删/删除线/首差异滚动）/接管 Toast→历史面板/还原·恢复闭环/无基线空会话不挂条。

## 丢失点注记（shiguang 九项对号）

- **进程杀恢复**：settle 期间被杀→DB 停旧态+文本已手改 = mismatch 风险——flush 三口（退后台/deactivate/dispose）强制落定；原生承载 = AppLifecycleHub.onBackgrounded（ON_PAUSE/ON_STOP 合流，deactivate 由 ON_PAUSE 承载——实然注记）+ onDispose 两口。
- **IME**：noteUserEdit 挂编辑器 onChanged（组合中输入也计数，与 Dart onChanged 同口径）。
- **预测性返回**：读态无接管拦截；编辑态 PopScope 归编辑器面（e4-detail §5）。
- **T4.9 既有原生面偏差修正清单**（本节点兑现）：①DetailAiSessionBar「接管」按钮摘除（Flutter 实然无此按钮，接管走 settle 自动判定）；②「查看 AI 历史」从悬浮条按钮改挂接管 Toast action；③flushAiSession 无条件闭环 → evaluate 语义（trim 判定未接管保留 + restored 态也判定 + 实时库态防竞态）；④AiSessionController 纯件落 :core（T4.9 仅落 bar 壳无状态机）。

## 动效意图

- Diff 首差异自动滚动：300ms easeOutCubic alignment 0.15（逐字，禁现推）。
- 接管 Toast：3s 非阻断（ToastManager 现行档位）。

## Flutter 侧参考文件（只读通道白名单——清单抽取者可读，生成通道不可读）

lib/ui/ai_session.dart / lib/ui/ai_diff.dart / lib/ui/ai_revision_sheet.dart / lib/pages/item_detail_page.dart（AiSession 构造与动作接线段）/ test/ai_session_test.dart / test/ai_diff_test.dart / test/og_metadata_test.dart（widget 组）
