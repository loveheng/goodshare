---
dev-loop: memory
format: v1
epic: native-rewrite
total-merged: 4
last-merge: 2026-11-23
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

## 断点
- [断点] 已完结：native-rewrite 全量原生迁移发布收官：E0~E5 全过 + T5.4 门禁终验 + 切换点 A（Flutter 面退役，tag flutter-pre-retire）+ §8 四条验收全过；native/ 仓根唯一工程
