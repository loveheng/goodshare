---
status: active
updated: 2026-12-31
---

# 读侧 Repository 直接访问白名单

> 决策（2026-12-31，阶段 2）：UI/控制器读路径对 `AppGraph.repo` 的直接访问采用**白名单文档化**登记，不引入统一查询层；统一查询层作为后续专项候选项（`context/todos.md` 统一查询层专项）。写路径边界不变：一切写操作走 `ItemActionHandler`（命令层），本白名单只收只读查询、事件订阅与已登记的系统维护面。

## 1. 规则（准入条件）

1. **只读**：仅限 Repository 的只读查询方法（`list`/`byId`/`latestAiRevision`/模板/工作区/任务读取等）；禁止 UI 直调任何写方法（insert/update/delete/set/restore 等）。
2. **UI 展示读路径**：页面/组件加载、搜索、刷新、详情快照、模板/工作区/队列/引用清单读取允许在白名单内直调。
3. **事件订阅**：`RepoReload` 对 `repo.changeListeners` 的注册/注销允许。
4. **任务队列管理按钮**：`TaskQueuePage` 的 `pauseTask`/`resumeTask`/`deleteTask` 属队列管理操作直调（非内容写路径），登记为例外。
5. **系统维护面**：`BackupService` 经组合根构造注入 `Repository`（非 `AppGraph.repo` 直调），执行快照/恢复/清单枚举，登记为合法维护例外。
6. **新增登记纪律**：任何新增的读侧 repo 直调必须在第 2 节表内登记（同轮 PR/文档更新）；未登记视为越界。
7. **非 Repository 服务访问**：设置页等对 `AppGraph.caps/models/gate/drafts/backup` 的读/监听不属本白名单范围，保持原样。

## 2. 白名单清单（当前全部 `AppGraph.repo` 直调点）

| 模块 | 直调用法 | 类别/理由 |
|---|---|---|
| `ui/pages/InboxPage.kt` | `list(pinned=true/false, sort=..., limit=500)` | 主列表分栏读取 |
| `ui/pages/WorkspacePage.kt` | `listWorkspaces()`、`listWorkspaceItems(ws.id)` | 工作区列表/封面条目读 |
| `ui/pages/SearchPage.kt` | `list(query...)` | 搜索页结果读 |
| `ui/pages/VaultView.kt` | `list(vault=true, limit=500)` | 保险箱列表读 |
| `ui/pages/DetailPage.kt` | `byId(itemId, includeVault=true)`、`recentTasksOf(itemId, 20)` | 详情页条目/任务快照读 |
| `ui/pages/DetailAiSessionController.kt` | `byId(..., includeDeleted=true, includeVault=true)`、`latestAiRevision(itemId)` ×3 | AI 会话状态读（readItem/readLatestAi/回滚与加载） |
| `ui/pages/DetailInspiration.kt` | `byIdTemplate(id)`、`listTemplates()` | 灵感区模板名/模板清单 |
| `ui/pages/DetailShare.kt` | `blockArtifacts` | 分享附录块产物读 |
| `ui/pages/MachineViewPage.kt` | `byId(itemId, includeVault=true)` | 机器态页读 |
| `ui/pages/TemplatePreviewPage.kt` | `listTemplates()`、`listWorkspaces()` | 模板预览页分组读 |
| `ui/pages/TaskQueuePage.kt` | `listTasks()`；`pauseTask`/`resumeTask`/`deleteTask` | 任务队列读 + 队列管理按钮（规则 4 例外） |
| `ui/capture/AttachMigrationPage.kt` | `listRefs()` | 附件引用迁移清单读 |
| `ui/components/WorkspacePicker.kt` | `listWorkspaces()` | 工作区选择器读 |
| `ui/blocks/BlockExecutor.kt` | `repo` getter、`blockArtifacts` | 块工作流执行器读 |
| `ui/pages/RepoReload.kt` | `changeListeners.add/remove` | 数据变更事件订阅 |

**维护面例外（非 UI 直调）**：
- `sync/BackupService.kt`：`list(includeDeleted=true, limit=100000)`、`list(vault=true, ...)`、`snapshotTo`、`restoreFrom`、`schemaVersion` — 组合根注入 `Repository`（`mcp/AppGraph.kt` 装配），登记为备份/恢复系统维护例外。

## 3. 机械核对

新增/变更后复核：

```sh
grep -rn 'AppGraph\.repo' native/app/src/main/kotlin --include='*.kt'
```

输出文件集合须与本清单第 2 节一致；出现未登记文件（组合根 `mcp/AppGraph.kt` 除外）须先补登或改走命令层。

## 4. 后续

- 统一查询层专项（候，见 `context/todos.md`）：`Repository` 只读口轻封装后逐步把 UI 读路径迁入，届时同步收窄本清单。
