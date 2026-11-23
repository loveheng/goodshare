# pending-confirm · native-rewrite 决策点台账

> 锚点 = todos.md 条目号；一次产出 ≥2 个待裁决点须同轮登记+抛问；未决期间大动作冻结、回复列「未确认 N 项」；清零后条目移入底部归档段。

## 待裁决

- [T5.3] behavior/e5-s3-backup.md 转正（T5.3 JIT 抽取，2026-11-23 落盘 draft）：C5 备份包格式与 manifest schema v1 防御语义逐字 / S3Client 五操作族+SigV4 三头+错误六类 / snapshotTo/restoreFrom 数据原语（VACUUM INTO 删 Vault 三连删+ATTACH 六表全量替换+派生缓存归零）/ BackupService 状态机与 manifest 最后=提交标记 / 白名单制收集器 / 设置页区块 / RemoteConfigStore instructionsProvider 补挂。无语义分歧点（源实现+设计稿+9 例测试向量三源一致）→ **已按默认建议落装（2026-11-23 开工指令，报位留痕可否决回滚）**：代码面全绿（:core 632/:app 28+双包），抽取得怪点 2 条照录（AK/SK 首帧不回填覆写风险/total=0 不定态进度条）；真机面挂 T5.3d（并入 T5.1b 批次）。清单待用户过目转 active。


## 归档

- [T5.6] 双包切换点 = Flutter 面退役时点 → **裁决 A 立即退役**（2026-11-23 用户拍板，报位留痕）：①归档 tag `flutter-pre-retire` 锚定 HEAD 54b1f32（含完整 Flutter 面 340 文件，可 `git checkout flutter-pre-retire -- <path>` 回溯）②物理删除 android/ios/lib/test/integration_test/assets/tool + pubspec×2 + analysis_options + 构建缓存/IDE/Flutter 元数据残留 ③native/ 升格仓根唯一工程（mcp-bridge 非迁移对象保留）④口径切换：README/AGENTS/接入指南 mcp-integration/self-update 切单版本（Dart 热更 Shorebird 节删除、发布命令切 gradle assembleRelease）+ pre-commit-gate 去 lib/arch-guard 分支（self-test 改测 docs-lint）+ 4 个 Flutter skill 退役横幅 + 3 个 Flutter 脚本（bump-version/build-apk/release-r2）退役标注 ⑤验证全绿：native :core 633/:app 46 零失败+双包 R8+docs-lint+pre-commit-gate self-test/实跑。B（双包观察窗）/C 否决留档。

- [T5.2] 终态包定型批次四点 → **裁决 A 全授权 + 8071/"1.3.3"**（2026-11-23 用户拍板，报位留痕）：覆盖装升级链+种子方案+.native 卸载全部执行，版本口径取 pubspec 线上版本线 1.3.3+8071。执行实录见 todos T5.2 [x] 实测段；对拍逮两缺陷（McpController C5 键位断联/同版本开口盲区）修对齐并 lessons 两则入库。

- [T4.17] behavior 三清单转正 → **按默认建议放行**（2026-11-23 用户「默认建议 ::auto」，报位留痕可否决回滚）：e4-ai-diff.md（T4.16 抽取）/e4-workspace.md（T4.4 抽取，台账漂移同步——T4.4 行原写 active 实然 draft）/e4-selection.md（T4.3b2 JIT 抽取）三份转 active；README 状态注记同步。e4-workspace 两处与基线实测不符（FAB bottom=96 vs 实然 15.71、空态 240gap vs 实然 Center）按 compare_report 注记修正登记。

- [T4.12] 文本块 AI 入口原生形态（背景：Flutter 实然=文本块经**划词选区菜单追加「AI 处理本段」**进三级文本页——BlockAnchorStore 几何反查命中块、未命中不追加死项；但 **Compose SelectionContainer 无自定义 context menu 项的官方 API**（实然平台缺口，1.7 仍无），等价实现的选项=自实现选区 toolbar（SelectionContainer 内部 hacking，成本大且随版本脆）。候选：**A（默认建议）**=文本块长按直进三级文本页（与媒体块触发统一，保底可用；入口语义偏离 Flutter 基线但功能闭环）+ 划词菜单能力挂 (候) 待 Compose 官方 API/自实现评估；**B**=自实现选区 toolbar 追加菜单项（严格等价基线，成本约 2-3 天+版本脆性）；**C**=文本块页常驻能力 chips（block_text_page 本身已有——把入口改成详情页正文每个文本块尾部小图标，图标密度问题回归=2026-10-01 拍板否决过的形态）。 → **裁决 A 按默认建议落**（2026-11-22 用户「默认建议 开工 ::auto」，报位留痕可否决回滚）：文本块长按直进三级文本页（与媒体块触发统一）；划词菜单能力挂 (候) 待 Compose SelectionContainer 官方 API/自实现评估。e4-blocks.md 随同轮过目放行转 active。
- [T4.11] 转盘件挂载位 → **裁决 A 按默认建议落**（2026-11-22 用户「默认建议 开工」，报位留痕可否决回滚）：按实然镜像——格式入口只落引导层（角标+贴键浮层）；format_dial/rotary_dial/smart_floating_hub 三件按零业务可复用组件镜像落装（几何命中纯函数+旁值双探针单测齐装），**不挂载为入口**，parity 基线不破。续抽面 §11–§16 随同轮「默认建议 开工」过目放行转 active。
- [T4.8] ①mermaid ②切片熔断 ③待办删除线 → **按默认建议落**（用户「下一步 开始」推进，2026-11-22，报位留痕可否决回滚）：①按实然冻结=代码块渲染，todo 行改写（Coil svg 项清退，转码 SVG 路径 10-09 已下线实然）②按实然冻结=虚拟化+8k 解析阈值后台调度（ui-design §4.6 旧规清退）③修实现对齐=待办完成态删除线+置灰（Flutter strike 死参补齐）。全部落进 todos T4.8 行改写+实现。
- [T4.9] AI 写回会话悬浮条归属 → **按默认建议落**（2026-11-22）：随 T4.9 公共区一起落（AiSessionController/AiSessionBar/三口 flush/接管 Toast/还原·恢复·历史插入，e4-detail.md §1 已载实然面）。

- [T3.11] SERVER_ID 对撞长效处置 → **已裁决 A 停用轮换**（2026-11-21 用户拍板）：零代码改动、SERVER_ID 冻结不动；探针/联调窗口 `pm disable-user com.zzh.goodshare` 切包、用毕 `pm enable` 恢复；经网关双包同时挂载需求若随双包并存期延长出现，再立项 SERVER_ID 拆分（B 否决，留档防重蹈）。背景与语义 = T3.10 devlog 实测注记 + same_sign_coord.md §8.4。
