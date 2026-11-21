---
status: draft
updated: 2026-11-21
---

# E1 数据与核心域 · 对账清单（T1.8 收官，2026-11-21）

> 对账对象 = Dart 侧 data/action 域测试清单（test/*.dart）↔ Kotlin 镜像（native/core :core:test）。
> 规程：评估稿 §9（AI 施工规程）/ 本文为 T1.8「逐条镜像核对」产物，AI 起草 draft，人工过目写回后转 `active`。
> 验证基线：`cd native && ./gradlew :core:test` → **157/157 全绿**（2026-11-21）。

## 域内测试镜像对照

| Dart 测试 | 例数 | Kotlin 镜像 | 状态 |
|---|---|---|---|
| action_handler_test.dart | 44 | `ItemActionHandlerTest` 44 例（35 命令全量：门禁族/CAS/executeAll 原子性/TOCTOU 双线程钉/护城河/打码/块通道/todoState） | ✅ T1.7 |
| repository_test.dart | 8 | `RepositoryTest` 12 例（T1.5；含五处正语义期望修正留痕） | ✅ T1.5 |
| template_test.dart | 17 | `TemplateTest` 17 例（CRUD/CAS/只追加钉子×3/打码/版本锚/ai_visible 门禁/入队互斥/远程链路） | ✅ T1.8 |
| workspace_test.dart | 12 | `WorkspaceTest` 12 例（JSON 往返/非空守门 D-WS2/Vault 后门/级联/倒序） | ✅ T1.8 |
| video_clips_test.dart | 17 | `VideoClipsTest` 12 例 + `RepositoryTest` codec 钉样 2 例（任务动作往返、无 ffmpeg 残留锁）+ 备份白名单 2 例**归 E5**（sync/backup_service.dart 域） | ✅ T1.8（E5 注记 2） |
| block_artifacts_test.dart | 14 | `BlockArtifactStoreTest` 7 例（数据层组：删盘/级联/路径寻址/多块隔离）+ WorkflowSpec 纯函数 7 例**归 E2**（ai/workflow.dart 域） | ✅ T1.8（E2 注记 7） |
| privacy_mask_test.dart | 9 | `PrivacyMaskTest` 9 例 | ✅ E0 PoC |
| db.dart schema/迁移链 | — | `GoodshareSchemaTest` 5 例（fresh≡现网黄金/升级幂等/64 位钉/FK 级联） | ✅ T1.1/T1.2 |
| models（item/annotation/geometry/draft） | — | `ModelsRoundtripTest` 10 + `AnnotationModelsTest` 8 | ✅ T1.3/T1.4 |
| commands.dart 命令面 | — | `CommandsTest` 9 例（op 覆盖面/分派序钉样/序列化契约） | ✅ T1.6 |
| wal_two_conn_test.dart | 2 | **N/A**——WAL 双连接为 sqflite 平台面；Kotlin 单连接制拍板（lessons【数据-选型】shiguang D4 先例），并发语义由 `ItemActionHandler` FIFO 公平锁 + JDBC 事务承载 | 📝 平台差异注记 |
| update_test.dart | 6 | **归属改判**——应用自更新（update/ 模块，APK 下载/安装/manifest）非 data/action 域，原生版随平台壳层（E5 发布链）处置 | 📝 归属改判 |

## markdown 媒体行通道（写路径三消费点的行为事实源）

- **裁决**（pending-confirm T1.7，用户拍板 2026-11-21）：**方案 B**——:core 经 JNA 直连
  `librich_text_uniffi.so`（`rt_parse_to_json` 扁平 C-ABI），与 Flutter 侧 `lib/src/ffi.dart`
  同一 Rust 核心，解析语义**单一事实源零漂移**；Dart 侧前置（\r\n 归一 + R3 引用定义/引用链接）
  由 `RichTextNative.parseBlocks` 对位移植。
- 消费点：`lostMediaUrls`（_update 孤儿 GC + apply_ai_result 护城河，**顶层媒体行，不递归引用块**——
  实然钉样）/ `findMediaRow`（_blockMediaOf，**QuoteBlock 递归**——与护城河口径刻意不对称）/
  `normalizeAiMarkdown`（纯函数逐字移植，无解析器依赖）。
- 通道钉样：`MarkdownMediaTest` 12 例（真解析器在环对拍 + Dart Uri 窄口径 19 形实证镜像）。
- 实然怪点（迁移保留，禁「现代化」）：① `local://v.mp4`（无路径段）host 吸收文件名 → path 空 →
  `classifyMediaUrl` unknown，媒体链接行不成立块；② Dart `copyWith(note: null)` = 保留旧 note；
  ③ Dart Uri authority 宽松（空格/管道不判失败）；④ lostMediaUrls/findMediaRow 递归口径不对称。

## E1 交付面清点

- 数据：GoodshareSchema（v23 DDL + 迁移链）、Repository（读写面 + 工作区/模板/队列/修订/草稿/向量）、
  BlockArtifactStore（v21 块产物 + 纪律 7 删盘）、TaskActionCodec（动作串全族）。
- 模型：InboxItem/AppendixEntry/TodoMark/Workspace/Template/Annotation 族/ClipSegment/QuickNoteDraft/
  ClipSegment codec + DartJson（gson 字节级对齐）。
- 动作：ItemCommand sealed 层级 + ItemCommandJson（32 op）+ CommandTypes（CommandResult/itemToJson/
  ActionException）+ **ItemActionHandler**（35 命令，Human-AI parity 硬约束全量平移，C4 契约面）。
- 缓办留痕（T1.5 起）：snapshotTo/restoreFrom 快照恢复族 + DraftPersistencer/DraftStore（协程依赖，
  归宿主阶段）；InboxItem.preview（markdown_subset 派生，E4）；WorkflowSpec 纯函数（E2）。

## 对拍判据锚点（评估 §10 C3/C4）

- C3 数据契约：schema v23 逐列对齐 = `GoodshareSchemaTest`（新装≡升级全结构同构快照）；乐观锁
  version 语义 = `ItemActionHandlerTest` 乐观锁 4 例 + `RepositoryTest` CAS。
- C4 命令面：命令清单/CommandResult 回最新快照/executeAll 事务/human-ai-parity 对称性 =
  `ItemActionHandlerTest` 44 例（Dart action_handler_test.dart 逐条镜像）+ golden 钉样见各文件。
