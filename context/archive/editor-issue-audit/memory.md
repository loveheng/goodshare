---
dev-loop: memory
format: v1
epic: editor-issue-audit
kind: temp
total-merged: 1
last-merge: 2026-12-31
state: maintenance
---

# editor-issue-audit（临时）

- [挂载] docs/design/editor-issue-audit.md

## 结论块（收尾，2026-12-31）
- 核实清单三项全部收口并真机复验：①沉浸编辑（工具行常驻不隐藏、键盘 adjustNothing 覆盖+光标滚动兜底、速记展开真全屏、工具行 windowInsetsPadding 顺序修复）②格式入口方案 A（Aa 开关钮+贴工具行弹层、FocusBadge/panelOpen 持久化退役、点外即收）③行属性真相重构（SpanModel listRuns/plain 属性单一真相源、零宽隐藏、SeedSerialize/TextActions/ComposerDocText 重写、IME 退格/回车门 diff 锚与出列渲染收口）及详情页复制全文。
- 评审余量/收尾批：ShareIntake 失败兜底、seed-ui-items 种子自建（2026-12-31 已并入 ui-e2e 自动种子）、QuickNoteBar 容器根因评估结论、失败恢复等阶段0决策转 misc/全局台账；release 保存闪退双根因（debug services 作用域+JNA NativeMapped keep）与 HtmlToMd 表格 GFM 演进（12-27）。
- 12-31 最后批：EditorState 镜像层收敛（EditOutcome.writeBackSegIds；onSegValueChange INLINE 接受 IME 缓冲+reflect 按标记/新段回写，修 composition 期拆段残留失效 compositionRange 与多段并发 reflect 清 B 段组合态两漏网）；新增 app EditorStateMirrorTest 5 例 + core ComposerDocWriteBackTest 3 例；`:core:test --tests "com.zzh.goodshare.core.composer.*"` 与 `:app:testDebugUnitTest` 全绿。
- 遗留去向：域内待办已清零（全部入 done.md）；原阶段1 真机窗口候选 S3 备份 T5.3d / FLAG_SECURE T4.15b / W6-a deferred T4.15d 继续由 native-rewrite 域内 todos 跟踪，e2e 种子闭环已由 2026-12-31 A 批完成；决策 SSOT = docs/design/editor-issue-audit.md + context/misc-decisions.md，旧 devlog 过程记录保存在 git 历史。
- 临时 epic 收尾归档，不再接收新编辑器问题；新问题按正式流程另立/epic 或归 native-rewrite。

## 断点
- [断点] 已完结：编辑器问题核实清单3项全部修复+EditorState镜像层收敛+评审余量清零；域内待办清零，临时epic收尾归档
