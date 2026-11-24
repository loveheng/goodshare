---
dev-loop: memory
format: v1
epic: debug-bridge-e2e
total-merged: 0
last-merge: none
---

# debug-bridge-e2e

- [挂载] docs/design/debug-bridge-e2e.md

## 断点
- [断点] 下一步：保险箱详情 bug 已修（byId includeVault）；五条缺口用例全 PASS；待办：用户真机手感复验（面板/分享/溢出面板/保险箱详情）；遗留：PdfToMdGoldenTest 2 例既有环境失败待另案
- [2026-11-24] [SSOT 修正] 编辑器格式面板：⑥「结构档选完保持展开」→「结构档选完即收」（B/I 保持展开）；同轮修面板锚定 bug（NoteComposerEditor.kt BlockFormatPanel 补 align(BottomCenter)）
- [2026-11-24] [SSOT 修正] 编辑器格式面板：①「打字即收」→「打字不收」（用户拍板：笔记页=无限输入；面板仅由拖动滚动/切后台/动作行/角标 toggle 收盘；动态注入验证未成——adb input text/keyevent 不落 Compose 输入框，静态 grep+截图实证）
- [2026-11-24] [SSOT 修正] 编辑器格式面板：④「切后台回来自动收盘」→「后台切换不收盘」+ panelOpen 随速记草稿持久化（logcat 实证用户侧「IME 展开即收」实为上滑误触回桌面→Thanox 杀进程→运行时态丢失；codec 真值出键保字节金样兼容）
- [2026-11-24] [SSOT 修正] 详情页分享：e4-detail §6「底栏分享→范围勾选面→分流」→「分享直连采集→系统分享」（方案 A：附录改内容感知胶囊+灵感区开关迁 ⋯ 菜单，2026-11-24 用户拍板）
- [2026-11-24] [拍板] 首页双列瀑布流尾差洞（奇数条+两列 1px 高度差→奇数卡落更矮列）为 masonry 固有属性，用户拍板保持现状不改（内容增多后自然缓解）
- [2026-11-24] [增强] app-debug-bridge 升 0.5.5：桥内新 action type_text(ime 通道)/set_text/swipe(dx,dy)/ime_visible/screen/submit_ime/wait_ui/ui_contains；e2e runner 增 type_text/swipe/submit_ime/imeVisible 四 op（注意：瓦片样例文字仍不在语义树，断言用 H1 徽标）；编辑器打字路径动态验证缺口闭合
- [2026-11-24] [修复] 保险箱条目详情打不开：DetailPage.reload byId 缺 includeVault=true（默认滤 is_vault 条目→item=null→加载失败+连锁 scope toast）；与同文件 readItem 口径对齐，真机复测通过
