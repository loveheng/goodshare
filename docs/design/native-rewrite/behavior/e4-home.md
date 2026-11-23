---
status: active
updated: 2026-11-22
---

# E4 主干批 · 主列表页行为清单（T4.3 抽取，2026-11-22）

> 对应冻结契约：**无**（实现件）；视觉对账 = 像素基线 `home_S1`（空态冷启帧：顶栏一体块/空态/底栏/拉手为图形区 ≤0.5%；口号文字区走结构断言）。
> 生成通道（T4.3 Kotlin）只读本文 + ui-design §3/§4.2/§4.6 + e4-theme-components.md（组件/令牌）。

## 1. 拆解修正注记（实然 vs ui-design）

- **筛选 chips 四维度/排序切换不在主列表**：2026-09-30 已迁全屏搜索页——首页固定「全部 + 最新排序」（inbox_page 实然照录）。T4.3 拆解行中该二项**归 T4.5 搜索页**；:core `Repository.list` 已带 query/type/vault/pinned/sort/limit/offset 全参数（E1 移植 ✓），搜索页零数据层补工。
- **选择模式（长按批量 card-batch-selection）**= 独立子系统（selection_scope 305 + item_actions 281）→ `(候) T4.3b2` 续作登记；本节点卡片预留 selected/onLongPress 钩子（T4.1 ContentCard 已带参）。

## 2. HomeShell（底栏/抽屉/tab 状态）

- 底栏 3 tab：全部（inbox）/工作区（workspaces）/设置（settings）outlined 图标；IndexedStack 保态语义 → Compose 对位 = `SaveableStateHolder.SaveableStateProvider(tab)`（切 tab 页面级状态幸存）；选中态 = T4.1 `goodshareNavigationBarItemColors`（指示器透明化）。
- **保险箱视图 = 「全部」tab 子态（非路由）**：`vaultOnly` 布尔；切 tab 即放弃选择模式并退保险箱子态（保险箱仅存在于「全部」tab——从工作区/设置切回应回普通列表）；vaultOnly 时**底栏隐藏**（安全域沉浸，2026-10-05 拍板）。
- 速记条显示矩阵：仅 index==0 且非选择模式且非 vaultOnly；保险箱视图不显示（安全域为内容让路）；详情页是 push 路由天然不显示。
- 抽屉（☰ 触发）：Header = primaryContainer 底「拾贝 goodshare」titleLarge +「低频与隐私入口」bodySmall；保险箱（lock icon，副题「不进备份、MCP 不可见」）→ 关抽屉+切 index0+vaultOnly(true)；最近删除（delete_sweep icon，副题「30 天内可恢复 / 彻底删除」）→ push recentDeleted 路由；AI 任务队列（list_alt icon，副题「查看 OCR / 转写任务状态」）→ push taskQueue 路由。

## 3. InboxPage 主列表（全部）

- **v18 双查询双列表**：置顶区（`list(pinned=true, sort=PINNED_NEWEST, limit=500)`）+「置顶」分区标签（labelMedium onSurfaceVariant）+ 主瀑布流（`list(pinned=false, sort=NEWEST, limit=500)`）；vaultOnly 单列表不拆置顶区（置顶仅全部页生效拍板）。
- 顶栏 **SliverAppBar floating+snap**（非 pinned 非 overlay，与列表同源联动——向下滚隐藏/向上滚轻滚即弹回/顶部恒显示；方向由滚动位置天然驱动，禁手写阈值防抖）。
- 下拉刷新：displacement = 状态栏 + toolbar 高 + lg（spinner 落内容区上缘）；选择模式禁刷新。
- **顶栏一体块 44dp**（mymind 同款）：搜索条 = surfaceContainerHighest 底 md12 圆角（☰ IconButton 48×44 嵌左**无接缝** + 「搜索」bodyMedium onSurfaceVariant + md 尾距）；sm 间距；橘红 ＋ 块 = primary 底 md12 圆角 44×44 白 Add 图标。
- ＋ 菜单 = BottomSheet 三项（拍照 photo_camera / 扫描文档 document_scanner / 导入资源 file_open）→ AddSheet（**T4.13 装配锚**：本节点菜单项可点，动作面挂锚 Toast「采集面 T4.13」非静默）。
- 瀑布流：2 列 spacing sm；padding fromLTRB(sm, sm, sm, **96**)（底部 96 让出便利贴拉手——与便利贴同宽语言拍板）。
- 卡接线：常态点按 → detail 路由（带 vaultContext）；长按 → 选择模式（**lightImpact 触感 = 模式信号**）；选择中点按加/减选（T4.3b2 消费）。
- 空态（sliver 与 vault 视面共用）：PoeticText(sloganFor(splash)，vault 用 empty 键) large:false 居中 + 图标 note_add/lock 48dp outlineVariant + 标题（「还没有任何收集」/「保险箱是空的」bodyMedium）+ 副文案（「用底部输入条记下第一条」/「把条目移入保险箱后会出现在这里」bodySmall）。
- **保险箱视面**：PopScope canPop:**false** 返回手势整段拦截（先退选择模式 → 再退视图回「全部」；canPop true 会穿透根 Navigator 退 App——「进保险箱回不到全部」实录）；静态 AppBar（↓ keyboard_arrow_down 显式退出 + 标题「保险箱」；与返回手势双出口防呆）；普通 MasonryGridView 不参与隐显。

## 4. QuickNoteBar 壳（收合拉手 + 跟手形变 + 草稿三口；编辑器内核 T4.11 锚）

- **收合拉手 52dp**：surfaceContainerHighest 底 + top md12 圆角 + outlineVariant 1.5 top 边 + shadow black22% blur6 offset(0,-2)；「记点什么…」bodyMedium onSurfaceVariant 左对齐 md 内边距；SafeArea bottom 包裹、横向 sm 边距（与内容区同宽语言拍板）。
- **跟手渐展（方案 A 用户拍板）**：单容器 progress 0→1 形变（高度 = 52 + progress×travel；travel = available−52 clamp≥120）；拖动中 progress 实时跟手（Δdy÷travel，零时长）；松手 fling velocity<−**120** 或 lifted（progress>52/travel）→ 补间 **260ms easeOutCubic** 到满幅，否则补间回 0；点按直接展开。
- **双静止树**：t=0 纯拉手 / t=1 纯面板（高度 = available，**顶缘锚在状态栏下沿**——raw padding.top，body 内 MediaQuery.padding 已被消费 =0 的陷阱，lessons ui/三连坑）；中间态 IgnorePointer **禁命中**（内容淡入中按钮位置不可信）+ 高度连续增长 + 内容淡入（阈值 0.35 起）上移 24px + 拉手文字 0→0.2 先死后生（「记点什么」同名元素禁同屏——交叉淡化拍板）。
- 展开态：顶 border 橘红 55% 1.5 + shadow blur20；顶栏 = 收起箭头（tooltip「收起（内容保留在便签）」）+ 今日日期「yyyy年M月d日 周X」titleSmall onSurfaceVariant 居中 + 内容感知保存 CTA（空 = 实色禁用 surfaceContainer/onSurfaceVariant60%——**禁 M3 半透明罩**；有内容 = 橘红 FilledButton；刷新经 ValueNotifier 局部重评——打字不整壳 setState P2 性能防线）。
- **草稿三口 flush（「零阻力吞噬」致命考点）**：drafts 表持久事实源（id=`quick_note_bar`，QuickNoteDraft codec :core 已落）+ **静态热缓存**（expanded/pendingTags/todoMode/rows 进程内 static——系统相机/权限弹窗 Activity 重建幸存）+ 800ms 防抖写 + 收合/dispose/退后台三口 flush + 磁盘恢复**防覆盖前置判断**（编辑区已有内容/标签则跳过）+ 损坏 [DEGRADE] 不阻断书写。
- **收合不保存**（拍板：没点保存就留在便签里）。
- 装配锚（非静默）：编辑器内核 NoteComposerEditor（作曲层/媒体卡/格式转盘）→ **T4.11**；保存路由（含媒体 CollectCommand scatter 永不并链/纯文本 TextCollector 合并窗口）→ **T4.13**（TextCollector 未移植）——本节点展开态编辑区为占位容器（明确标注），CTA 可见、保存动作挂锚 Toast。
- 手势门控教训（lessons ui/转盘同源）：onDragCancel 展开态必须忽略（点面板内按钮竞技场落败 cancel 会把已展开面板拽回收合——2026-09-30 实录）。

## 5. 对拍锚点

- 像素基线 `home_S1`（图形区：顶栏一体块/底栏/拉手 ≤0.5% + 抗锯齿掩膜）；空态口号文字区结构断言。
- 行为断言：tab 切换保态 / vaultOnly 进出（返回手势双出口）/ 拉手拖拽阈值（fling −120 / lifted）/ 草稿三口（收合→重开内容在）。
- 源测试：`test/quick_note_bar 相关 widget 测试`（若有）+ tag_editor 草稿键共用面。

## 6. 丢失点注记（shiguang 九项对号）

- IME：面板展开键盘让位由 Scaffold resize 承担（壳不做高度手算——lessons ui 三连坑）；Compose = imePadding 对位（T4.11 编辑器）。
- 预测性返回：vault PopScope 双出口；主列表选择模式 canPop=!active。
- 进程杀恢复：草稿静态热缓存 + drafts 表双通道。
- 无障碍：拉手 Semantics button + 中文 label（「速记便签，点按或上滑展开」/展开态「速记便签」）；TalkBack 不可用自绘件视为未完工。
- 状态观测：tab/index 走状态本身，禁 UI 树显隐推断。

## 7. 动效意图（逐字，禁现推）

| 项 | 参数 |
|---|---|
| 拉手形变补间 | 260ms easeOutCubic（松手/点按）；拖动中零时长跟手 |
| fling 展开阈值 | velocity < −120 |
| 内容淡入阈值 | progress 0.35 起（(t−0.35)/0.65 clamp） |
| 拉手文字消隐 | 0→0.2 段落 |
| 内容上移 | (1−t)×24px |
| 拉手/面板阴影 | 收合/中间态 black22% blur6 offset(0,-2)；展开 blur20 |
| 刷新 spinner | displacement = 状态栏 + 56 + lg |

## 8. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/pages/home_shell.dart`、`lib/pages/inbox_page.dart`、`lib/ui/quick_note_bar.dart`、`lib/ui/repo_auto_reload.dart`（双通道语义已录 e4-wiring §3）、`native/baseline/frames/home_S1.png`。
