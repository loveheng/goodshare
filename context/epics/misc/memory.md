---
dev-loop: memory
format: v1
epic: misc
total-merged: 1
last-merge: 2026-10-09
---

# misc（散修/小改动挂靠）

## 决策与状态
- [2026-10-03] 速记转盘三轮迭代后于 2026-10-08 **退役**（格式引导层替代：聚焦段侧轨语义角标 + 贴键浮层打样面板 `_blockFormatPanel` 5 档瓦片）；**[SSOT 修正 2026-10-08]** 旧结论「去掉待办列表」已废弃 ➔ 待办保留，回归浮层建行档（LineKindTarget.todo，直设写 '- [ ] '）；保存期整段逐行转待办的 _todoMode 入口仍不恢复
- [2026-10-08] 格式档位收口：LineKindTarget 6 档按语义序（plain/h1/h2/bullet/todo/quote）；标题标记显隐回归隐藏态（#G 淡显困惑修复后定版）；动作行改造=撤销/重做钉左端 + 其余横滚区（右缘 16dp 渐隐 affordance）
- [2026-10-08] 死代码清偿：edit_session/format_toolbar/转盘注释块删除后，format_dial/smart_floating_hub 组件本体经用户拍板**恢复保留**（「组件留着、只删编辑区调用」），零消费方待复用清偿登记 todos
- [2026-10-03] 编辑器统一（note-editor-unification.md）：共享 NoteComposerEditor + noteTitleOf（标题与 md 解耦）+ 图片全屏查看（image_viewer）+ 视频封面（MediaBridge.videoCover + VideoCoverImage 缓存）
- [2026-10-08] quick_note_bar 保存路由按 R5 拆分：UI 侧 _FakeCollector 替身、落库断言搬数据侧 text_collector_test（修 2 红的根）

## 归并摘要（2026-12-31）
- [2026-10-15] 详情页视觉/HCI 对账蓝本 v1→v2 与 §7 七项落地：底栏单行化（常驻编辑/分享/⋯，删除/工作区等进溢出面板）；TLDR 收敛进摘要卡；卡内微观态+AppBar 2dp 线性进度；播放器前置/机器态二级页/灵感 BottomSheet/译文轻分隔；蓝本 SSOT docs/design/detail-page-visual-audit.md。
- [2026-11-09] goodhub-mcp-sdk 依赖 0.2.0→0.6.0（契约 v1 与 AIDL 不变，装配零改动）；[2026-12-19] McpController.enable 包裹 FGS acquire 异常，binder 冷启动不炸 Application.onCreate。
- [2026-12-31] 阶段 0 决策默认通过：失败任务恢复先做（详情页重处理类型扩展 + is_processed=-1 失败态 UI + 队列分页），自动重试/死信另立设计；targetSdk 35+ 暂缓评估先查 dataSync 豁免；读侧 repo 直调白名单已文档化（docs/architecture/read-side-repo-access.md），统一查询层另立专项(候)；layout_audit 小目标登记豁免；Flutter 过期候选清理。阶段 2 批落盘：UpdateManifest.minVersionCode 解析 + UpdatePage 全屏必须升级态 + UpdateServiceTest 补例、release-signing.md、删 llm-manifest.json、旧 epic 清理。
- [2026-12-31] 跨仓修复 app-debug-bridge SDK 能力缺口并发布 0.5.7/compose 0.5.1（Compose 多窗口 Dialog/Popup 采集+bounds 屏幕偏移、label 祖先 clickable 穿透、focused 投影+布尔锚点、stableId 精确锚点、同分焦点优先+全量候选），goodshare 依赖升级并模拟器 emulator-5554 实证弹窗语义树与多段编辑器写入。

## 断点
- [断点] 下一步：真机验收浮层 B/I 档、H2 主色辨识度与动作行横滚；其余等待散修任务
