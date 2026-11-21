# MCP golden 向量集（T3.2，2026-11-21）

C1 契约（评估 §10）的对拍向量：`tools/call` 请求-响应对 + 协议帧形状。**只读契约**——
修改向量 = 契约变更，须走 [SSOT 修正] 并同步源断言核对记录。

## 来源与核对纪律（评估 §9）

- 每条向量的 `source` 字段标注出处：`test/mcp_*_test.dart <test 名>`（镜像既有断言，
  落盘前与源断言逐字段机械核对）或 `behavior/e3-mcp-face.md §n`（人工过目转正清单）。
- **边界向量**（源测试与 face 清单均未覆盖、由 AI 提候选）单独标注 `"kind_of_vector":
  "boundary"`，人工确认语义后方可固化入库——2026-11-21 首批边界候选见 T3.2 转正记录。
- 生成通道（T3.3/T3.4 Kotlin）禁读 Flutter 实现体，只读本目录 + behavior/e3-mcp-face.md。

## runner 契约（T3.3 协议面/T3.4 工具面测试据此实现）

- `kind: "dispatch"` = 无事件发射器（HTTP 等价：无 _async/sampling 通道）；`kind: "binder"`
  = 接线 onEvent 捕获（Binder 等价）。入口均为引擎分发（dispatch 级字符串进字符串出），
  HTTP 状态码映射不在向量内（:app T3.6 层断言）。
- **seed 有序操作**（按数组顺序执行，产生绑定变量；步骤间可再插 `{"seed":[op…]}` 补种）：
  - `{"op":"item","as":<名>,"fields":{item_type,source_type,raw_content,human_md,collect_mode,edit_locked,is_vault,ai_visible,ai_editable,ai_process,created_at,tags,title}}` → 绑定 `<名>.id` / `<名>.version`（seed 时刻值）
  - `{"op":"enqueue_task","item":<名>,"action":<动作串>,"as":<名>}` → 绑定任务 id
  - `{"op":"finish_task","task":<名>,"status":...,"note":...}`
  - `{"op":"update_item_cmd","item":<名>,"fields":{title,tags,human_md,machine_json}}`（actor=ui）
  - `{"op":"repo_update","item":<名>,"fields":{<列>:<值>}}`（绕过命令面的直写，如 is_processed——仅复刻源测试准备动作）
  - `{"op":"vault_cmd","item":<名>}`（SetVaultCommand(on=true) actor=ui）
  - `{"op":"block_artifact","item":<名>,"block_key":...,"kind":...,"text":...}`
  - `{"op":"save_subtitle","item":<名>,"cues":[{start,duration,text}],"mode":...,"target_lang":...}`
  - `{"op":"workspace","as":<名>,"name":...}` ／ `{"op":"template","as":<名>,"workspace":<名>,"name":...,"body_md":...}` ／ `{"op":"template_apply_ui","item":<名>,"template":<名>}` ／ `{"op":"apply_ai_result_cmd","item":<名>,"result":{human_md,summary_md,tags}}`（actor=pipeline）
  - `{"op":"tmp_file","as":<名>,"bytes":n,"ext":"jpg"}`（临时附件文件）→ 绑定 `<名>.path`；item fields 支持 `raw_file_path`（可内插）
  - `{"op":"delete_forever_cmd","item":<名>}`（DeleteForeverCommand actor=ui，claim.not_found/永删向量前置）
  - 种子字段值可用生成器 `{"gen":"utf8","bytes":n}` / `{"gen":"utf8","chars":n}`（确定性填充，供大结果边界向量），并可内插 `"$\{名.字段\}"` 变量（如 raw_file_path 引用 tmp_file.path）。
  - 绑定变量以 `"${名.字段}"` 内插进后续 params/断言；runner 注入 `$TODAY`/`$TODAY_MS`/`$NOW_MS`/`$STALE_MS`（当日日期/当日毫秒/当前毫秒/当前-6 分钟——禁真实时钟直取的注入口）。
- **步骤类型**：
  - `{"call":{"id":..,"method":..,"params":{..}},"expect":{路径:匹配器..},"capture":{名:payload路径}}`（capture 从响应 payload 抓值供 `${名}` 内插）
  - `{"raw":"<非标准帧字符串>"}`（坏 JSON 等解析面）
  - `{"event_wait":{"method":..},"capture":{..},"expect":{..}}`（binder 帧等待；`{"id":n,"no_method":true}` 匹配 _async 终帧；capture 抓 `id` 得 srv_ 请求 id）
  - `{"reverse":{"id":"${名}","result":{..}}}` 或 `"error":{...}`（宿主回程唤醒）／`{"reverse_raw":"<坏串>"}`
  - `{"notify_task_queued":true}`（触发 task_queued 广播）
  - `{"seed_item":{<item fields>}}`（步骤间 repo 直写）
  - `{"capture_workspace":{"as":<名>,"name":...}}`（按名绑定已建工作区）
  - `{"event_expect_silence":{"ms":500}}`（窗口内断言无事件帧——退订即停）
  - `{"noop":{"ms":50}}`（fire-and-forget 泵轮转）
  - `{"assert":{"kind":..}}` —— 库态检查：`pending_task_actions`（expect=动作串数组，元素 null=task_action 为 null）／`task_status`（task+expect）／`task_note`（task+expect，支持 contains）／`task_touch_bumped`（task——touch 前后 updated_at 单调）／`item_field`（item+field+expect；field 用 itemToJson 键名如 human_title/summary/version）／`block_artifact_field`（item+block_key+kind+expect=text）／`workspace_item_count`（workspace+expect）／`item_absent`（item——含已删域在内物理不存在；block_artifact_field 的产物种类键 = art_kind）
- **expect 路径**：`error.code` `error.message` `error.data.code` `error.data.hint` → 错误帧；
  `result.<path>` → 原始 result（initialize 等）；`payload.<path>` → 解析
  `result.content[0].text` 为 JSON 后取路径；其余 → 帧根（`id`/`method`/`params.uri`）。
- **匹配器**：字面量（含 null=字段值为 null）｜数组字面量=逐元素精确相等｜`{"contains":s}`
  （字符串子串或数组元素）｜`{"containsAll":[s…]}`（字符串全含）｜
  `{"notContains":s}`｜多键匹配器=各键子断言联合（如 contains+notContains / contains+maxLen）｜`{"exists":true|false}`（键在场/缺席）｜`{"length":n}`｜`{"notLength":n}`｜
  `{"eqVar":"名.字段"}`（= seed 时刻绑定值）｜`{"containsUri":s}`（数组含字符串元素）｜
  `{"containsName":s}`（对象数组含 name 字段）｜`{"maxLen":n}`（字符串长度上限——截断面钉子）。
- **边界向量**：`"kind_of_vector": "boundary-confirmed"` = 人工确认语义后固化（2026-11-21
  T3.2 两项裁决「同意默认」：六项批量 + batch delete_forever 照实然镜像裁决 A）。
- 向量内消息文本（如「已更新」提示文案）按 face 清单实然照录；文案属实现可润色面，
  对拍以 `contains` 关键词为准而非全文相等。
- HTTP 传输专属语义（Origin/X-Api-Key 状态码、SSE 帧流/心跳、GET 下行）不在本向量集——
  归 T3.6 :app 层镜像断言；dispatch 级向量以引擎入口为准。

## 原生增量注记（T3.11，2026-11-21）

- `tools/list` 输出每工具含 `_meta.goodhub.visibility="shared"`——goodhub 海关 F1.9
  （thirdconnect.md §9）PC 投影只收显式 shared 的工具，缺发即零投影（T3.11 真机实测恒 0）。
  **原生增量，Dart face 无此字段**（Flutter 侧冻结不回补）；对照法 diff 以预期漂移豁免
  （native/scripts/mcp_schema_diff.py `EXPECTED_FIELDS={'_meta'}`），钉子 =
  GoldenRunnerTest「_meta goodhub visibility 每工具显式 shared」。本向量集不含 tools/list
  快照向量，故存量 76 向量不受此增量影响。
