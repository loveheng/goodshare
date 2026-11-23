---
status: active
updated: 2026-11-23
---

# E4 主干批 · 列表批量选择模式行为清单（T4.3b2 JIT 抽取，2026-11-23）

> 对应冻结契约：**C4 命令面消费**（批量动作全部走 ItemActionHandler.executeAll 事务）；视觉对账 = 无像素基线（选择模式为瞬态浮层，走结构断言+真机走查，评估 §9）。
> 生成通道（T4.3b2 Kotlin）只读本文 + e4-home.md §3（卡片钩子/长按接线）+ e4-workspace.md §2（工作区配置）。禁读 Flutter 实现体。

## 1. 职责与契约面

- 列表批量选择模式骨架（card-batch-selection.md §3.1）：**长按进模式**（触觉由调用方给）→ 模式中点按加/减选 → 底部批量操作栏执行。
- 拍板口径（2026-10-02）：①零选中不退出模式、四动作按钮置灰（防跳动）；②无全选入口；取消 = ✕/返回手势（PopScope 页面接）；③操作栏取代底部导航/输入条（页面 & HomeShell 协作让位）；④删除批量二次确认只报数量；⑤动作完成后调用方退出模式。
- 组合E 四个列表面共用：全部页/搜索页/工作区内页/保险箱视图（动作集按视图收敛，规则见 §4）。

## 2. 输入 / 输出 / 状态空间

### SelectionController（:app 纯件，Compose 对位 = StateFlow 或 State 类）

- 状态：`active: Boolean` + `ids: Set<String>`；`count`、`isSelected(id)`（恒 `active && contains`）。
- `enter(id)`：进入模式并选中该卡（清空再选——跨次进入无残留）。
- `toggle(id)`：非 active 时等价 enter；否则加/减选——**减到空仍保持模式**（零选中置灰拍板）。
- `exit()`：✕/返回手势/动作成功后退出（清集）。
- 变更驱动局部重绘（Flutter ChangeNotifier → Compose `mutableStateOf` 快照流，禁整页 recomposition）。

### SelectionHeaderRow（选择模式顶栏替换行）

- 结构：`✕ IconButton（tooltip「退出选择」，22dp，onSurfaceVariant）+「已选 N」（titleMedium）`。
- 替换页面顶栏内容（选择模式中）；工作区内页替换「{name}」标题。

### SelectionActionBar（底部操作栏，取代底栏/速记条）

- 容器：surface 底 + SafeArea(bottom) + padding(horizontal sm, vertical xs)；Row spaceEvenly。
- **✕ 出口也放操作栏左端**（顶栏「已选 N」之外的保底出口，双通道同语义）。
- 动作按钮：图标 22dp + 4dp + labelSmall 文字并排竖排；`danger && enabled` 时 error 色，否则 onSurfaceVariant；零选中 opacity 0.38 置灰；圆角 Radii.lg 水波。
- 动作集 = `ItemActions.selectionBar(inVaultView, inWorkspaceView)` 产出（§4 规则源），本组件只呈现不写规则。

### BatchActionExecutor（批量执行收口）

- 全部动作走 **handler.executeAll 事务**；部分失败由动作层整体回滚；异常消息原样上屏（e.message 即 UI 友好文案契约）。
- 成功：`HapticFeedback.mediumImpact`（ui-design §6.0 成功落库触感）+ Toast「{successMsg}（{N} 条）」success → 返回 true（调用方 exit）。
- 失败：Toast(e.message, error) → 返回 false（**不退出模式**，选中集保留）。
- `vaultContext` 透传（保险箱视图动作需 Vault 上下文，否则动作层按不可见拒绝）。

## 3. runSelectionBatch 五动作语义

| actionId | 命令 | 成功文案 | 关键规则 |
|---|---|---|---|
| set_pin | `PinCommand(id, anyUnpinned)`（混合态整批**任一未置顶→整批置顶**，拍板「混合态只显示置顶」） | 已置顶 / 已取消置顶 | 随 anyUnpinned 切文案 |
| set_vault | `SetVaultCommand(id, !vaultView)` | 已移入保险箱 / 已移出保险箱 | vaultContext=vaultView；Vault 条目动作层拒绝→整体回滚 |
| workspace | repo.listWorkspaces() → SimpleDialog「加入工作区」（空区文案「还没有工作区，去「工作区」tab 新建一个」）→ `AddToWorkspaceCommand(chosen, id)` | 已加入工作区 | 选择器取消即中止 |
| remove_from_workspace | `RemoveFromWorkspaceCommand(workspaceId, id)`——**解除归属回「全部」不删条目** | 已移出工作区（条目保留在「全部」） | 仅工作区内页；轻动作无确认，Snackbar 文案与「删除」严格分开 |
| delete | confirmDialog「删除 {N} 条收集？」（content=「删除后 30 天内可在「设置 → 最近删除」恢复。」confirmText=删除，danger）→ `DeleteItemCommand(id)` | 已删除 | 只报数量拍板；vaultContext=vaultView |

## 4. 动作集规则源（ItemActions.selectionBar，禁在页面复刻）

- 全部页/搜索页：全量四项 `set_pin / workspace / set_vault / delete`。
- 保险箱视图：去 set_pin/workspace（置顶仅全部页生效拍板、Vault 条目动作层拒入工作区）；set_vault 文案换「移出保险箱」。
- 工作区内页：加 `remove_from_workspace`（图标 playlist_remove_outlined）。
- delete 恒 danger；图标：push_pin_outlined / workspaces_outlined / lock_outline / delete_outline。

## 5. 边界与失败路径

- 选中集快照：执行时从当前列表 items 过滤 `isSelected`（列表刷新后选中 id 可能失效——**动作层拒绝即可观测**，不预校验）。
- executeAll ActionException → Toast error、**不退出模式**；部分失败整体回滚（事务）。
- 退出通道三口：HeaderRow ✕ / ActionBar ✕ / 返回手势（PopScope canPop=!active——**空白退模式优先于退页**）；动作成功 exit。
- workspace 选择器取消（null）即中止不执行。

## 6. 让位矩阵与页面接线（e4-home §3 装配锚消费）

- **HomeShell 让位**：选择模式 active 时——底栏隐藏 / 速记条隐藏 / 下拉刷新禁用（T4.3 恒 false 装配锚消费）；SelectionActionBar 挂底部（取代两者）。
- **滚动物理**：选择模式中滚动切 Clamping（防边缘 glow 与模式手势打架）。
- **长按接线**：卡片 `onLongPress` → controller.enter(id) + lightImpact（模式信号触感）；点按 → toggle（selected 态卡片视觉由 ContentCard selected 参数承载，T4.1 已预留）。
- **SearchPage/工作区内页**同接线（工作区内页动作集 +remove_from_workspace、workspaceId 传入）。

## 7. 对拍锚点

- 结构断言：SelectionController 状态机镜像测试（enter/toggle 减到空保持/exit 清集/isSelected 口径）+selectionBar 动作集按视图收敛断言 +runSelectionBatch 五动作命令组装断言（命令类型/参数/成功文案）。
- 真机走查：长按进模式→加减选→四动作执行→✕/返回退出；零选中置灰；删除数量确认弹窗；让位矩阵（底栏/速记条隐、操作栏显）；工作区内页移出语义。
- 触感：进入 lightImpact / 成功 mediumImpact（ui-design §6.0）。

## 8. 丢失点注记（shiguang 九项对号）

- 返回手势：PopScope canPop=!active（空白退模式优先于退页）。
- 进程杀恢复：选择态**不恢复**（瞬态，退出即可——拍板未登记恢复诉求，照录不造）。
- 无障碍：✕ tooltip「退出选择」；动作按钮语义=图标+文字（TalkBack 可读）；选中态卡片语义（TalkBack selected 标注）。
- 状态观测：controller.active/ids 即状态真源，禁 UI 树推断。

## 9. 动效意图

- 无签名动效（操作栏出现/消失=布局让位，非动画拍板未登记——照录不造）。

## 10. Flutter 侧参考文件（抽取通道白名单；生成通道禁读）

`lib/ui/selection/selection_scope.dart`（305 行）、`lib/ui/actions/item_actions.dart`（281 行）、`docs/design/card-batch-selection.md`（§3.1/3.2/3.3）、`docs/design/workspace.md`（§3.3 移出转正）。
