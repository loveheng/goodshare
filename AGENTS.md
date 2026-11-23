# AGENTS.md（跨 IDE 兜底）

本仓库的 AI 协作体系在 `.agents/skills/`（随仓库版本化），**按需读取对应 SKILL.md**，不要凭记忆猜项目约定：

- **工作流事实源（构建/测试/运行命令唯一出处）**：`.agents/skills/goodshare-workflow/SKILL.md`
- **原生迁移工作流（native-rewrite）**：`.agents/skills/goodshare-native-workflow/SKILL.md`——native/ 零 Flutter Gradle 工程命令唯一出处与工具链基线；迁移评估 SSOT = `docs/design/native-rewrite-eval.md`
- **功能落点索引（改前先定位）**：数据 = `docs/project/index.md`，规约 = `.agents/skills/goodshare-index/SKILL.md`
- **记忆与日志体系（dev-loop）**：`context/`——会话开始先读 `context/CURRENT`，再只读对应 epic 的 `memory.md` 恢复上下文；代码变更须按协议追加 devlog
- **待办列表规范（memo-collector v3）**：全局 skill `~/.agents/skills/memo-collector/` 是 `context/todos.md` 格式 **SSOT**（v3 在类型后可选挂 `(降级)/(暂缓)/(候)` 状态与 `(层:L0-L4)` `(重:轻/中/重)` 元数据，便于跨项目排序）；`@todo-groom` 归并去重，每周自动化巡检防回潮；机械校验由 `context-lint`（toolbox 全局池）覆盖
- **脚本工具箱（agent-toolbox）**：全局池 `~/.agents/toolbox/`，项目池 `scripts/agent-tools/`

冲突裁决链：`context/epics/<epic>/memory.md` 显式决策 ＞ 项目 skill ＞ 通用规约（详见全局 dev-loop skill）。

项目一句话：**拾贝（goodshare）**——原生 Android 分享收集器（Kotlin+Compose，单版本；2026-11-23 Flutter 面已退役，归档 tag `flutter-pre-retire`），内嵌 Streamable HTTP MCP 服务，桌面 AI 客户端经 `mcp-bridge/stdio-bridge.mjs` 或 goodhub 网关读取收集内容。
