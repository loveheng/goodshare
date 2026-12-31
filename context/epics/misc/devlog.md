---
dev-loop: devlog
format: v1
epic: misc
total-merged: 2
last-merge: 2026-12-31
---
- [2026-12-31] [变更]: A 批收口：① Repository 同毫秒排序/僵尸回收临界修复（ai_revisions ORDER BY ts DESC,id DESC；reclaimStaleTasks <=）；② ui-e2e 自动种子自举（ensureAppReady/ensureMcpService + seed-ui-items 自动读 token + debug 动作 e2e_seed_image 建图片种子）与 --no-seed/--seed-only；③ 5 个弹窗/回收站用例切 SDK 0.5.7 语义树锚点；④ 真机复验定位并修复 DetailOverflowSheet scope 离组取消致删除确认/保险箱等挂起动作不落库（[Hypothesis] 根因）+ ConfirmDialogs 取消回收孤儿请求；⑤ systemTap legacy 分支清理 + pixelCompare 按 manifest.device 适配；⑥ docs/design/debug-bridge-e2e.md §9、ui-e2e.sh 帮助同步
- [2026-12-31] [验证]: native ./gradlew :core:test :app:testDebugUnitTest → BUILD SUCCESSFUL（RepositoryTest 3 连跑稳定）；模拟器 emulator-5554 清数据后 --seed-only 三种子自举成功 + 5 用例（add-sheet/detail-tag/media-fullscreen/vault-write/recycle-bin）全 PASS（add_sheet pixelCompare 按设备 skip 留证）；docs-lint OK；context-lint 0 违规（仅 GROOM 告警）
- [2026-12-31] [验证]: 最终顺序复跑 7 个语义化用例全 PASS（add-sheet/detail-tag/media-fullscreen/vault-write/recycle-bin/block-capability/annotation-editor）；docs-lint OK；node --check 两脚本 OK；context-lint 0 违规（仅 GROOM：待办 48>30，需用户拍板洗盘删旧项）
