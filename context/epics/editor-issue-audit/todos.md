---
memo: todos
format: v3
epic: editor-issue-audit
---

# editor-issue-audit · 域内待办
- [ ] [2026-12-16] (优化) (层:L4) (重:重) EditorState.onSegValueChange 四层补丁堆叠需镜像层收敛设计：11-26→12-15 四轮每修一个 IME 竞态加一个差异条件（退格路由/回车门 diff 锚/applyTextEdit/镜像 when 文本‖选区跳过）；漏网=composition 期拆段分叉后 segValues 残留指向不存在区间的 compositionRange、多段并发时 reflect 全量重刷静默清 B 段组合态；结构性问题=12 个 composer 测试全在 :core 引擎层 app 侧 UI 镜像层/IME 交互层零测试（引擎全绿≠镜像收敛） (src: ai, design-review)
- [ ] [2026-12-16] (修复) (层:L0) (重:轻) materializeNewlines 越界拆点 continue 不推进 base：ComposerDocText.kt:117-121 越界拆点被 continue 跳过时 base 不推进→后续拆点 local 级联错位；devlog 11-28「三连回车残留一个多余空段」观察项至今零闭环；当前主路径推演自洽但防御缺口+无测试钉，真机再报残留此为第一嫌疑 (src: ai, design-review)
- [ ] [2026-12-16] (修复) (层:L0) (重:中) extendListContinuations 双重真值+2 空格硬编码：续行判定 startsWith("  ") 只认恰好 2 空格（4 空格/Tab 合法嵌套续行 run 断掉→有序组断组归零落盘序号重排错误）；adjust+extend 全量重建对同一 listRuns 两套真值判定，startsRun 要求 start 精确等行首锚点差 1 即 run 静默吞出；触发=列表行行首附近删字符（高频）；测试只用 2 空格样本 (src: ai, design-review)
- [ ] [2026-12-16] (修复) (层:L0) (重:轻) imeBackspaceOutdentCaret 删 \n 歧义无防御：判据只验「被删字符是 \n」不验「被删的是空项与上一行间分隔符」，对照 emptyItemLineStartAt 有行体非空防御此函数没有→粘贴含 \n 文本后光标落列表项前行尾按 DEL 可误路由出列/整表解除；测试只钉正向命中无反向钉 (src: ai, design-review)
- [ ] [2026-12-16] (测试) (层:L0) (重:轻) lessons「续行缩进三例」假回归钉：inbox 条目声称回归钉子=ComposerDocKindTest 续行缩进三例，实际该文件仅 5 个 @Test 零个续行缩进；debug-bridge-e2e/memory 还声称 7/7 数量不符；对应修复代码 setLineKindAction 已退役但 lessons 仍引用不存在的测试作保障→该 bug 修复实际无测试保护 (src: ai, design-review)
- [ ] [2026-12-16] (修复) (层:L4) (重:中) DetailPage.aiSession.flush() 失败兜底兜不住：fire-and-forget 不 await+catch 仅 Log.w，注释称「重读 DB 兜底」但 flush 未落盘时 DB 即旧值，重读只加载旧 AI 版本→用户手改内容静默永久丢失；「降级不卡死」被误用在数据一致性场景 (src: ai, design-review)
- [ ] [2026-12-16] (修复) (层:L0) (重:轻) insertSeededSpans（md 导入）不搬 frag.codeRuns 且 target 自身 codeRuns 连 adjust 都没调；调用方注释「新行身份靠派生」引用的 deriveLineRuns 已随重构退役成过时死契约→导入围栏片段渲染无代码底色+保存时围栏内行被转义污染 (src: ai, design-review)
- [ ] [2026-12-16] (修复) (层:L0) (重:轻) mergeQuickNoteSpansInto 丢 codeRuns：媒体往返（removeMedia/mergeIntoPrev）后围栏代码区域坐标失效→serializeTextTruthSpans 围栏检测失效→代码块内行被行内转义污染落库变形；splitQuickNoteSpansAt 有 codeRuns 合并侧没跟上；注释「派生重建」是假承诺（全工程零 codeRuns 重建调用点）；SpanCodecTest 往返钉不含 codeRuns 断言 (src: ai, design-review)
