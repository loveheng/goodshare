# todo 周期巡检执行记录

## 2026-11-16（首次执行）

- 机械件：`sh ~/.agents/toolbox/scripts/context-lint.sh --root .`（首跑 7 违规 12 告警 → 复跑 5 违规 8 告警）
- 已处理（本轮范围 = TODOS/DONE 行格式 + RECLAIM + 去重）：
  - 行格式：`context/todos.md:18` 非枚举类型 (清理)→(优化)；`epics/goodhub-local-plugin/todos.md` 4 条把 `#7~#10` 编号从类型位挪到元数据后（标题首）以满足 v3 正则
  - 回收：23 条 `[x]` 移入 `context/done.md`（ai-app-split×6、ai-template×7、goodhub-local-plugin×6、instant-sampling×4）；其中 goodhub #1 与 ai-app-split M1 已在 done.md（done.md:30/33）→ 去重仅删源行，实际新增 21 行
  - 去重：无其它同 src/同诉求重复项
- 复跑结果：TODOS / DONE / RECLAIM 全清；残留告警均为范围外（HDR×4、CHECKPOINT×1、MERGE×2、ORPHAN×3、SIZE×1、GROOM 60>30、MIGRATE×1）
- 遗留观察（未处置，非本轮职责）：`epics/instant-sampling/todos.md` 仅剩 T5 一条 `[~]`（进行中双状态，lint 不校验）；待办总量 60 条 > 30 建议下次 @todo-groom；4 个 epic 的 memory/devlog 头部 HDR 与断点重复需 @audit 侧处理
