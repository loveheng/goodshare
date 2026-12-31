---
dev-loop: memory
format: v1
epic: native-rewrite
total-merged: 5
last-merge: 2026-12-31
state: maintenance
---

# native-rewrite · goodshare 全量原生 Android 迁移

- [挂载] docs/design/native-rewrite-eval.md

## 目标
Flutter 全量迁移原生 Android（Kotlin+Compose），无 hybrid 中间态、单版本切换；主约束=行为逐项等价证据链，非编码工时。

## 结论块（E0~E5 全收官，2026-11-23）
- **总览**：E0~E5 全 [x]；终态包同包名 `com.zzh.goodshare`/8071/1.3.3/label 拾贝；切换点 A 已执行——Flutter 面物理退役（归档 tag `flutter-pre-retire` 锚 54b1f32，340 文件可回溯），native/ 仓根唯一工程，mcp-bridge 非迁移对象保留，口径切单版本；§8 四条验收全过，收官硬指标 :core 633/:app 46 零失败 + 双包 R8 release 92MB + docs-lint + pre-commit-gate 全绿。
- **E1 数据**：schema v23 逐列对齐 + 157 例；真机升级链 PRAGMA 三腿 IDENTICAL（升级≡新装≡E1 黄金，10 表/116 行）；逮修两缺陷=McpController C5 键位断联（换 PrefsPort 同文件 flutter. 前缀）+ 同版本开口盲区（onSameVersionOpen :core 委派）；工程事实入 lessons【同版本开口盲区】【KV物理键位对账】。
- **E2 AI**：MLKit 族 + sherpa ASR 真机 8/8；markdown 媒体行 JNA 直连 rich_text Rust 核心（T1.7 裁决 B，同库同函数零漂移）；LiteRT-LM/GenieX 不接入（端侧 LLM 走宿主远程任务面）；R8 175MB 主因=MLKit bundled（E5 体积决策输入）。
- **E3 MCP**：实然 44 工具 + golden 76 向量 + 对照法漂移 0；transport 走 goodhub-mcp-plugin-core 0.6.0 基类三接管口，派发保持 :core ToolRegistry @McpTool；HTTP loopback 仅 127.0.0.1 调试面，接入门槛走 Binder 同签名零弹窗；SERVER_ID 对撞裁决 A 停用轮换（同包名后 workaround 退役）；T5.4 门禁复验 D.1 四包指纹 c2939822 同源 + D.2 bind 挂载零 SecurityException。
- **E4 UI**：六主干页像素终判三 PASS（home 0.315%/settings 0.000%/add_sheet 0.498%，workspace/search/mcp 恒定残差注记，报告 native/baseline/compare_report.md）；behavior/e4-* 清单 active；Compose 对位坑族（JNA AAR 变体/组合根 lazy 重入/JDBC 行数/硬件位图软化/失焦语义/manifest 三属性）入 lessons 正文；T4.17b 九类人工面用户拍板跳过 (暂缓) 留痕。
- **E5 验证**：T5.1b delete_item 真机闭环（中文 body 字节级读取修复）+ 更新体系全链（补 JVM UpdateServiceTest 9 例+versionCode 解析缺陷修+network_security_config.xml parity 漏件；真机 check→下载→sha256 逐字一致→配置热更）；T5.4 网关 49=44 短工具中文无损 + R1 WAL 并发 8/8 零锁错；T5.5 纯 arm64-v8a（release 317MB→92MB）；T5.6 切换点 A 执行。
- **挂账留痕（不阻塞）**：(候)×2 TC9 大附件/m-blob 网关 resources/read（契约面引擎向量覆盖，待 goodhub 网关窗口）；T4.17b 九类人工（暂缓）；S3 真机四域/FileProvider 安装/网关 L2 写工具待资源或人工窗口（引擎面 10 例 JVM 绿）。
- **显式决策与 SSOT 修正**：全部沉淀 `docs/design/native-rewrite-eval.md ## 决策日志`（路线/主约束/schema v23/JNA 通道/LiteRT 摘除/双包→切换点/T4/T5 各裁决）与 `pending-confirm.md` 归档段，本文件不再重抄；关键工程事实已入 context/lessons.md §native-rewrite 正文。

## 维护期增量（2026-12-31 归并）
- [2026-11-23] 桌面启动图标漏迁修复：从归档 tag 恢复五套 mipmap ic_launcher.png + manifest `android:icon`，补 LauncherIconConfigTest 2 例锁声明与 PNG 尺寸；双包 badging 六档齐全。
- [2026-11-25] T4.10 模板库预览页落装（TemplatePreviewPage + Routes.TEMPLATE_PREVIEW + 设置页入口，真机走查全过）；QuickNoteBar 键盘口径改 OneNote 式（imePinned，面板恒高不缩、工具行贴键盘上沿，真机回归通过）。
- [2026-12-26] ML Kit 族 R8 keep 缺口修复：补 ⑦ ML Kit keep（MlKitInitProvider/Registrar 反射链），:app:assembleRelease 绿 + 模拟器 release 冷启存活/FATAL 0；后续 12-27 保存闪退两层 R8 与 HtmlToMd 表格 GFM 见 editor-issue-audit/commit 8b060c9。

## 收尾补批（2026-12-31，原 5 条待办全清）
- **T5.3 S3 备份域（R2 实测收口）**：配置 R2（endpoint/region=auto/bucket/AK/SK）→ 测试连接成功；备份（3 公开 + Vault 排除 1）/增量二次跳过/恢复四域对拍/取消中途原子提交（旧 manifest 不变）/Flutter C5 格式互通恢复全过；走查发现并修复恢复整库替换误删本地 Vault（`Repository.restoreFrom` 事务内暂存回填 Vault 条目+队列+草稿，itemCount 只计快照面；ephemeral R2 测试物已清理）。behavior/e5-s3-backup.md 转 active + §8.1 实证。
- **T4.15c 剪贴板**：debug 探针 `clipboard_inspect` 实证保险箱代码块复制 `sensitive=true/extraKeys=IS_SENSITIVE`，公开视图复制 `sensitive=false`；debug 另增 `window_secure_inspect`。
- **T4.15b FLAG_SECURE ROM 实证裁决**：ColorOS PLQ110 API37 WMS 过滤 FLAG_SECURE（before=after=0x81810100）；系统级截图（Power+VolDown）采得保险箱正文；试验透明 secure SurfaceView 覆盖层失败（SF 层存在但捕获仍透出下层 window），已撤除代码；Recents 直接 APP_SWITCH 命中 pause 缓存竞态、HOME 后品牌罩层全遮生效；裁决落 behavior/e4-nav-vault.md §4.1（标准 ROM 保留 FLAG_SECURE + 品牌罩层兜底，ROM 边界留档）。
- **T4.15d W6-a deferred 联调**：跨仓修 goodhub 两缺口（`ai/complete` 回程信封 `content:{type,text}` 对齐 SDK；native 悬空 `host/onDeviceTaskStatus` 反向路由接线按 callerKey M5 过滤）并加 debug `simulate_deferred_result`（无模型环境模拟交付）。联调实证：deferred 占位+登记持久化、前台 30s 轮询 queued、退后台零轮询、回前台拉一次交付预览、进程杀占位恢复、stale（改正文）、not_found（宿主重启清池）；模拟器无端侧模型结果写入走 debug 动作，宿主后台冻结（CachedAppOptimizer）悬挂属环境事实（联调需 unfreeze）。behavior/e4-nav-vault.md §5.7。
- **T4.17b**：⑦ FLAG_SECURE 手势截屏已由 T4.15b 裁决收口；余人工面走查按 2026-11-23 暂缓拍板转全局 `context/todos.md` misc（暂缓）。
- **验证**：goodshare `:core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease`（新增 BackupSnapshotTest Vault 保留 1 例）全绿；goodhub `:core:test :app:testDebugUnitTest`（信封/task_status 用例）全绿 + debug APK 装模拟器联调；最终 release 重装真机（同签名保数据）；docs-lint/context-lint 待终检。
- **挂账（不属本 epic 阻塞）**：T4.17b 人工面在全局 misc 暂缓；TC9 大附件/m-blob 等既有挂账不变。

## 断点
- [断点] 已完结：全量原生迁移发布收官+2026-12-31收尾补批全清：T5.3 S3备份域R2真机走查(含Vault保留修复)/T4.15b FLAG_SECURE ROM裁决/T4.15c剪贴板敏感标记/T4.15d W6-a deferred联调；待办清零，epic完结归档
