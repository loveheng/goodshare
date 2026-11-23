---
status: active
updated: 2026-11-22
---

# E4 主干批 · 全屏搜索页行为清单（T4.5 抽取，2026-11-22）

> 对应冻结契约：**无**（实现件）；视觉对账 = 像素基线 `search_S1`（空态帧，11-09 debug 变体采集）。
> 生成通道（T4.5 Kotlin）只读本文 + ui-design §2/§3（令牌/导航口径）+ e4-theme-components.md（组件/令牌）。

## 1. 拆解修正注记（实然 vs ui-design —— 文档语义 ≠ 实现，按实然冻结）

- **终态 = 纯关键词搜索，无筛选 chips、无排序切换**。时间线（git 实证）：
  - **2026-09-30**（58a1489）搜索页出生：类型入口 chips（便签/链接/图片/视频/…）+ 固定最新排序——**排序切换从未存在**（出生注释即「固定最新排序，用户拍板不要排序切换」）。
  - **2026-10-03 拍板**「去掉分类的筛选，现在没有分类了」→ **2026-10-05**（9801461）落地移除 chips，搜索回归纯关键词（页面头注释照录）。
- T4.3 拆解修正注记与断点注记「筛选 chips 四维度/排序切换已迁搜索页」**停在 09-30 中间态**，漏 10-05 移除——实然修正（[SSOT 修正] 2026-11-22）；ui-design §4.2「筛选/排序在全屏搜索页」+ §4.1 排序维度/§4.10 标签 facets = **文档滞后，照录不修**（Flutter 侧冻结只读）。
- 基线帧互证：`search_S1.png`（11-09 采集）即纯关键词空态（搜索框 + 空态图标/文案，无 chips 行）。
- **类型浏览职责归首页 tab**（10-03 拍板语义）；搜索页不承担分类导航。

## 2. 页面结构与查询语义（照录）

- **入口**：首页顶栏搜索条 tap → `MaterialPageRoute` push 路由页（非 tab 子态、非 bottomSheet）；原生对位 = `Routes.SEARCH` 路由（返回口径①：路由页无返回箭头，系统返回天然 pop）。
- **AppBar**：`automaticallyImplyLeading=false`（无返回箭头，全面屏拍板）；`titleSpacing=sm`；title = 搜索输入框——autofocus（进页即弹键盘）、hint「搜索标题 / 正文 / 标签」、isDense、filled `surfaceContainerHighest`、圆角 **xl20** 无边框（去胶囊收口）、suffix × IconButton（tooltip「清空 / 关闭」）。AppBar 下方 `Divider(height: 1)`。
- **查询语义**：`onChanged` **每键击实时触发** reload（无防抖，composing 中间态也触发——实然照录）→ `repo.list(query: trim, vault: false, sort: NEWEST, limit: 500)`：
  - 命中面 = `human_title / raw_content / human_md / tags` 四列 `%q%` LIKE（OR）——`:core Repository.filters` 逐字对齐已落（E1 ✓），**搜索页零数据层补工**；
  - `vault=false` 硬过滤（保险箱不进搜索，MCP 同口径隐私隔离）+ 已删排除（filters 默认）；
  - `limit 500` 截断无提示、无分页无加载更多（quirk 照录）；
  - initState 首帧 reload（loading=true 起）。
- **四态渲染**：
  1. loading：Center `CircularProgressIndicator`（首帧）；
  2. 无查询（trim 后空）：Center Column = search icon **48dp** outlineVariant + sm→md 间距 +「输入关键词搜索」bodyMedium（基线帧形态）；
  3. 查询无结果：Center「没有匹配的条目」bodyMedium；
  4. 有结果：MasonryGridView 2 列、main/cross spacing **sm**、padding **md**、ContentCard（与首页同卡片语言）；卡片 onOpen → detail 路由（T4.9 锚占位，同首页 `onOpen={}` 锚口径）。

## 3. 交互面（出口三口 + 空白返回）

- **× 分流**：有字 → clear + reload（留在页内重搜）；无字 → pop 关页。
- **点结果区空白**（Expanded 结果区 GestureDetector，非卡片命中）→ pop 回首页（「点空白回到全部」拍板）；筛选状态随页销毁、首页保持「全部」（首页非结果接收方——无回传参数）。
- **系统返回手势** → pop（路由页①口径）。
- 退出路径合计三口：× 无字 / 空白点按 / 系统返回。查询词不持久化（任何出口后重进即空态）。
- 滚动物理：非选择态 `AlwaysScrollableScrollPhysics`（保持与全部页同手感）；**无 RefreshIndicator**（搜索结果区无下拉刷新——实然）。
- HomeShell 让位矩阵不涉及：搜索页是路由页，速记条/底栏天然不在（push 路由覆盖全屏）。

## 4. 选择模式（T4.3b2 续作锚，本节点恒 false）

- Flutter 实然（完整语义录 T4.3b2 清单，本节只登记搜索页专属接线）：长按卡入（lightImpact 触感）→ AppBar title 换 `SelectionHeaderRow` / 底栏 `SelectionActionBar` 四动作（置顶/工作区/保险箱/删除红）/点卡加减选/点空白**退模式优先于退页**/PopScope `canPop=!active`（返回手势先退选择）/滚动物理切 `ClampingScrollPhysics`。
- 本节点 = 装配锚：ContentCard selected/onLongPress 钩子已带参（T4.1），**本节点不接长按、不换头、无底栏**（与 InboxPage T4.3 同锚口径，恒 false）。

## 5. 对拍锚点

- 像素基线 `search_S1`：图形区（搜索框一体块/空态图标）≤0.5% + 抗锯齿掩膜；hint/口号文字结构断言——**数值对拍归 T4.3b3 同介质端点后统一复拍**（T4.3 裁决口径，介质混用未解前不走像素数值面）。
- 行为断言：query 四列命中（:core `RepositoryTest` 已钉 query 面数条）/ × 双分流 / 空白返回 / 三态切换（空查询 ↔ 无结果 ↔ 有结果）/ vault 隔离（保险箱条目不出现在结果）。
- 源测试：`test/repository_test.dart`（关键词命中标题/原文/标签用例块）；**search 页自身无 widget 测试**（实然照录——镜像断言由原生结构断言补位，非 golden 面无向量配套）。

## 6. 丢失点注记（shiguang 九项对号）

- IME：autofocus 进页即弹键盘；查询中文 IME composing 期间每键触发 reload——Compose `TextField` onValueChange 同语义对位（composing 亦触发，勿加 isFocused/防抖门控）；键盘 action 未定制（默认 done 收键盘，实然）。
- 预测性返回：本节点无 PopScope 接管（canPop 恒 true；T4.3b2 后 = !active）。
- 进程杀恢复：查询词以 back-stack entry 为作用域（`rememberSaveable` 装配决策，2026-11-22 补记）——pop 即弃 = 「筛选状态随页销毁」✓（出页重进恒空态）；搜索→详情(T4.9)→返回词保留 = Flutter State 路由存活同构；进程杀随 nav 栈恢复带词——与 Flutter「杀进程回首页」在路由栈层面已有继承性偏差（navigation-compose 装配面 T4.2），本页不单独回退。结果列表恒 `remember`（重组首查重建）。
- 无障碍：× Semantics「清空 / 关闭」；结果卡语义与首页 ContentCard 共用面；空态图标装饰性（Semantics 隐藏）。
- 状态观测：查询词走状态（StateFlow/remember），禁 UI 树推断。

## 7. 动效意图（逐字，禁现推）

| 项 | 参数 |
|---|---|
| 进出页转场 | Flutter `MaterialPageRoute` Android 平台默认（底部滑入+淡入）——Compose 对位 navigation-compose 默认转场，与 detail/workspace 路由同源，不单独定制 |
| loading spinner | 默认参数（无自定义） |
| hero/自定义曲线 | 无（实然照录） |

## 8. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/pages/search_page.dart`（全量）、`lib/pages/inbox_page.dart`（入口 `_openSearch`）、`lib/ui/actions/item_actions.dart`（selectionBar 四动作 = T4.3b2 面）、`native/baseline/frames/search_S1.png`。
