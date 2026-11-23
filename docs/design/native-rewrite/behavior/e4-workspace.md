---
status: active
updated: 2026-11-22
---

# E4 主干批 · 工作区页行为清单（T4.4 抽取，2026-11-22）

> 对应冻结契约：**C4 命令面消费**（Create/Rename/Delete/Add/Remove WorkspaceCommand :core E1 已落，本节点只消费）；视觉对账 = 像素基线 `workspace_S1`（空区帧，图形区判据）。
> 生成通道（T4.4 Kotlin）只读本文 + ui-design §4.11 + e4-home.md（卡片语言/边距令牌复用）。

## 1. 职责与契约面

- 工作区 = 用户可创建/命名的容器（多对多）；与 AI 标签区分（标签=AI 产出属性）。
- Human-AI 对称性：UI 能建的 AI 也能建（命令层 E1 已落，MCP 五工具 E3 已接）——UI 禁持写路径，全走 handler.execute。
- 隐私隔离：工作区列表/条目查询排除 Vault 与已删（工作区不得成为隐私隔离后门——`listWorkspaceItems(id)` 默认过滤已含）。

## 2. 双层结构（2026-09-30 D2 用户拍板「卡片化」）

- **①工作区列表 = 卡片网格**（mymind Spaces 形态）：GridView 2 列 spacing sm，childAspectRatio **1.15**（贴内容固定比例小卡，禁低密度大卡），padding fromLTRB(sm,sm,sm,96)（底部 96 让出右下角 FAB）。
- **②工作区内条目 = 瀑布流双列**（与「全部」页同一套卡片语言/边距令牌），padding fromLTRB(sm,sm,sm,lg)。
- 状态承载：`_selected: Workspace?` 子态（非路由）——**返回手势分层退出**：选择模式 > 工作区内页 > 工作区列表（PopScope canPop = selected==null && !selection.active；进内页后无返回箭头，出口=系统手势/返回键）。选择模式 T4.3b2 续作（工作区配置：四动作+移出本工作区 §3.3）。
- AppBar 标题 = `_selected?.name ?? '工作区'`；☰ 只保留在「全部」页（拍板）。

## 3. 工作区列表面

- 数据：`listWorkspaces()` + 逐区 `listWorkspaceItems(id)` 取封面素材（工作区数量个位数，N 次小查询可接受——实然照录）；条目一并重拉（仓库通知可能来自条目写入：删除/移出/AI 处理）。
- **工作区卡**：surfaceContainerHighest 底 + **md12 圆角**（区别于条目卡 xl20）+ elevation 0 + clip；内 padding sm；结构 = 封面区 Expanded + xs + 行[名字 titleSmall 单行省略 + xs + 条目数 bodySmall onSurfaceVariant]。
- **封面三分支**：①图片条目拼贴（最多 3 张 take(3)，等宽裁切铺满 Row stretch，格内 sm 圆角，cacheWidth 480 防大图过解码，失败格 = surfaceContainerHigh 底 image_outlined 24 outline）②无图退首条文字预览（bodySmall onSurfaceVariant maxLines 5）③空区 workspaces 图标 40 outlineVariant 兜底居中。
- 空列表态：AlwaysScrollable ListView + 顶部 240 空隙 + EmptyStateView「还没有工作区\n点右下角 + 新建」（下拉刷新可用）。
- **新建 FAB**：右下角 right=lg、bottom=**96**（底栏上沿再抬 ~96——单手拇指扫掠弧拍板，自 AppBar 右上角迁来）；仅列表层显示；tooltip「新建工作区」。
- 长按卡 = 弹层管理（lightImpact 触感）：BottomSheet 两项——重命名「{name}」（edit icon）/ 删除（error 红字+红 icon）；删除仅列表层可达（天然排除「正在浏览的工作区被删」）。

## 4. 工作区内条目面

- `listWorkspaceItems(selected.id)`；空区态「这个工作区还没有条目」（240 空隙 + 下拉刷新可用）；条目卡与主列表同接线（点按详情/长按选择 T4.3b2）。
- 批量动作后重拉条目（本页仓库通知双通道同主列表——RepoReloadEffect 复用）。

## 5. 创建/重命名整页仪式（mymind「Create new space」参照，2026-10-01 拍板）

- **同一表单双语义**：`initialName` 非空 = 重命名模式（预填旧名、标题「重命名工作区」、CTA「保存」、**隐藏创建定位语**）；空 = 新建（标题「新建工作区」、CTA「创建」）。
- 构图（居中滚动视口，minHeight 撑满再居中，maxWidth 360）：绳结插画 96dp 居中（**箭头保留序号已删**——用户拍板资产）→ lg → 衬线标题 headlineMedium serif 居中 → md → 定位语（**仅新建模式**）「聚合点滴记录与热爱。\n不止是为了归档过去，更是为了启发未来。」bodyMedium onSurfaceVariant height1.6 居中（短—长节奏，层级靠行长对比）→ xxl → 大号描边名称框（Outlined lg16 圆角、autofocus、居中文字 titleMedium、hint「工作区名称」、contentPadding lg/lg、done 提交）→ xl → **承诺门主按钮**（FilledButton 52 高、名称空 = onPressed null 实色禁用；ValueListenable 局部刷新）→ xxl。
- 右上角 X 关闭（tooltip「关闭」——关闭语义非导航返回，ui-design §3 例外口径）；系统手势返回同效。
- 空名回车 = SnackBar 兜底「先给工作区起个名字」（承诺门 + onSubmitted 边角双防）。
- **本页只产名称 pop 回**；写路径在 WorkspacePage：`CreateWorkspaceCommand(name)` / `RenameWorkspaceCommand(id, name)`（名称空/同名不执行）。
- V3 口子：图标/配色/描述属性步长在本页（mymind NEXT STEP 同位）。

## 6. 删除守门（workspace.md §3.2 拍板 B 快捷删）

- 空区轻确认（content null，确认文字「删除」）；非空弹窗明示条数与去向（「这个工作区还有 N 条内容。\n删除只解除归属，内容会保留在「全部」页。」确认文字「**保留内容并删除**」）——`DeleteWorkspaceCommand(id, ackNonEmpty: count>0)` 只在人类确认后携带。
- danger: true → 确认钮 error 配色 + heavyImpact（T4.1 ConfirmDialogs ✓）。
- 动作层守门：非空删除 ack 只认 ui actor（AI 端拒绝——C4 对称性）。
- 结果 Toast：成功 note 回写（result.note ?? 默认文案 success）；ActionException 原样 error Toast（重名等不裸抛——失败要被感知）。

## 7. 对拍锚点

- 像素基线 `workspace_S1`（空区帧：AppBar 标题/网格结构/FAB 位置；数据面差异照录）。
- 行为断言：创建→列表出现/重命名复用表单/非空删除守门文案/返回手势分层退出。
- 命令对拍：四命令 C4 golden 已落（T1.6），UI 消费走查。

## 8. 丢失点注记（shiguang 九项对号）

- 返回手势：分层退出 PopScope（canPop 动态）。
- IME：创建页键盘让位（minHeight 撑满内居中——resize 后自动在剩余空间居中，内容超高仍可滚）。
- 无障碍：FAB tooltip；列表卡长按语义。
- 状态观测：selected 状态本身。

## 9. 动效意图

N/A（无签名动效面；FAB/刷新系统默认）。

## 10. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/pages/workspace_page.dart`、`lib/pages/workspace_create_page.dart`、`docs/design/workspace.md`（§3.1/§3.2 拍板，本文已照录）、`native/baseline/frames/workspace_S1.png`。
