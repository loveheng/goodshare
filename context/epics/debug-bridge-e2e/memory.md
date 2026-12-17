---
dev-loop: memory
format: v1
epic: debug-bridge-e2e
total-merged: 1
last-merge: 2026-11-26
---

# debug-bridge-e2e

- [挂载] docs/design/debug-bridge-e2e.md

## SSOT 修正
- [2026-11-26] [SSOT 修正] 编辑器格式面板：⑥「结构档选完保持展开」→「结构档选完即收」（B/I 开关型保持展开）
- [2026-11-24] [SSOT 修正] ①「打字即收」→「打字不收」（笔记页=无限输入）；④「切后台自动收盘」→「不收盘」+ panelOpen 随速记草稿持久化
- [2026-11-24] [SSOT 修正] 详情页分享：底栏分享→范围勾选面分流 ➔ 分享直连采集→系统分享（附录改内容感知胶囊+灵感区开关迁 ⋯ 菜单）
- [2026-11-26] [SSOT 修正] 键盘口径：OneNote 口径（root 不挂 imePadding+编辑器内 imePinned）已回退为 root imePadding（面板随键盘压缩）——内部 imePadding 以窗口底为基准双重让位产生 ~1100px 遮罩带；恒高诉求如需恢复须以面板底边为基准重算 inset

## e2e 框架与桥
- 框架=scripts/e2e/ui-e2e.mjs 声明式 runner + agent-tools/ui-e2e.sh 壳；真机（3B161700Y0600000）全量 18/18 PASS；每例开头 restart 原语防状态污染
- 桥 SDK 0.5.6：type_text(ime 通道)/swipe/ime_visible/submit_ime/screen/wait_ui/ui_contains/layout_audit（六类几何探针：overlaps/outOfScreen/smallTouchTargets/containments/coveredText/siblingGroups）；CLI 坐标=物理像素直用，勿再乘 dpr
- 硬事实：BottomSheet/Dialog 独立 window 不在主 ComposeView 语义树，断言须走 systemUi（uiautomator）通道；纯 Compose 页语义滚动 no_scrollable，用 pointer swipe；type_text 参数名=value；T 角标与正文档同文本锚歧义，用实时 bounds tap；语义树零 bounds=被视口裁剪（横滚面板为常态）
- 覆盖：10 路由深度 7 页（home/mcp/search/editor/selection/settings/detail）+ gap 用例五条（block-capability/annotation-editor/media-fullscreen/vault-write/recycle-bin）

## 关键修复（均已真机复验）
- InboxPage 置顶迁移 LazyGrid 快照错位 IndexOutOfBounds → items List 重载+稳定 key
- 格式面板锚定 align(BottomCenter) 缺失盖正文；面板布局拍板单排横滚（两排方案已否：破坏交互+占面积；B 半露右缘=可拖动提示）+右缘 16dp 渐隐
- 撤销无效果：反射 applyFrom 重建段 id 而 LazyColumn 无重组触发 → rebuildTick 可观测递增 + key(tick) 包裹 LazyColumn（代价=撤销后滚动位重置）
- 列表/待办：①续行缩进并入 setLineKindAction 替换区（双空格残留修复，ComposerDocKindTest 7/7——⚠ 2026-12-16 核实：该 7/7 不实，测试文件仅 5 例且零续行缩进钉；setLineKindAction 已随重构退役，现行路径无回归钉待补）②IME 路径 ⑤格式退化自动恢复整体移除（标记复活根因；空列表项保留靠双回车退列+行首退格出列）③IME 回车=\n 文本提交不经按键门 → onSegValueChange 识别纯换行插入路由 enterOnListLine 续标记
- 文字不渲染（paint 滞后）：buildSpanAnnotatedString 隐藏区间端点未入边界集 → 无 inline run 行整体透明；补 cuts.add(hidden 端点) 一处
- 键盘遮罩：非 App bug——系统 IME insets 动画卡死中间帧（Gboard/KP2A 同现，dumpsys leash 实证），用户侧重启设备复位
- 保险箱条目详情打不开：DetailPage.reload byId 缺 includeVault=true；首页刷新 3ms 即回卡 M3 半入场态 → 最小驻留 800ms；置顶区 FullLine Spacer 空缺移除

## 未决
- layout_audit 小目标裁决（编辑器收起/保存 140px<48dp、开关 182x112 等，多为既有设计）
- PdfToMdGoldenTest 2 例既有失败（goldens 依赖缺失，环境问题）
- 空 todo 行双回车偶发面板自关闭（单次实测，待观察是否复现）

## 断点
- [断点] 下一步：键盘遮罩修复（OneNote 口径回退 root imePadding）真机复验通过；遗留=layout_audit 小目标裁决+PdfToMdGoldenTest 2 例既有失败；诊断探针已全清
