---
status: active
updated: 2026-12-31
---

# E5 S3 备份域行为清单（T5.3 JIT 抽取）

> 对应契约：**C5 备份格式**（备份包结构 + manifest schema v1 字段逐字——跨端互通判据）；其余为实现件。
> 设计 SSOT：[s3-backup.md](../s3-backup.md)（2026-09-29 拍板稿）；测试向量源：`test/s3_backup_test.dart`（9 例）。
> 抽取日期 2026-11-23；生成通道只读本清单，禁读 Flutter 实现体。

## 1. 职责与契约面

三件直译 + 两件 :core 数据原语 + 一块 UI 区块：

| 件 | 原生落点 | 契约面 |
|---|---|---|
| s3_client | `:core/sync/S3Client.kt`（java.net.HttpURLConnection，JVM stdlib 零新依赖对位 dio） | 实现件（SigV4 规范面） |
| backup_manifest | `:core/sync/BackupManifest.kt` | **C5**：字段名/类型/防御语义逐字 |
| backup_service | `:app/sync/BackupService.kt`（StateFlow 对位 ChangeNotifier） | 实现件（编排语义） |
| Repository.snapshotTo/restoreFrom | `:core/data/Repository.kt`（载体已立：SnapshotResult/RestoreResult） | 数据层维护原语 |
| settings S3 区块 | `:app SettingsPage`（替换「未移植」装配锚 tile） | 实现件 |
| RemoteConfigStore 消费面 | `AppGraph` McpEngine 构造补 `instructionsProvider` | T4.6 挂账兑现 |

互通判据（C5）：**Flutter 版备份产物 → 原生版恢复** 与 **原生版备份 → Flutter 版恢复** 均须成功（JSON 语义等价，pretty 缩进不逐字节对拍）。

## 2. 备份包格式（C5 冻结）

远端固定根 `goodshare/`：`manifest.json` + `db/goodshare.db` + `attachments/<relpath>`。

manifest schema v1 字段逐字：`schema`(=1) / `ts`(毫秒>0) / `schema_version`(缺省 1) / `device`(可空) / `item_count`(缺省 0) / `vault_excluded`(缺省 0，仅计数不含内容——清单不得泄露 Vault 文件名) / `db_size`(缺省 0) / `attachments[]`：`rel`(非空 String) / `size`(≥0) / `item_id`(可空，展示用)。

防御解析：`schema` 非 1 → FormatException（不支持即拒绝）；`ts` 缺/≤0 → FormatException；**attachments 坏条目跳过不整体失败**（项目约定）；其余字段缺失走缺省（0/null）。

## 3. S3Client 行为面

- **path-style URL**：`<endpoint>/<bucket>/<key>`；endpoint 规范化=trim → 仅 http/https + host 非空（否则 protocol 错误）→ 零宽/不可见字符（U+200B-200F/202A-202E/2060/FEFF）显式拒绝（protocol）→ 尾斜杠去。key 逐段 `Uri.encodeComponent`、`/` 保留；query 键值分别编码。
- **SigV4 三头签名**：`host`（含端口）/ `x-amz-content-sha256: UNSIGNED-PAYLOAD`（流式免预读）/ `x-amz-date`（yyyyMMddTHHmmssZ）；canonical query 已编码对按 key 再 value 排序重组；canonical headers 全小写按名排序值 trim；签名链 `AWS4<sk>` → date → region → `s3` → `aws4_request`。固定时间测试缝供向量对拍。
- **操作族**（备份/恢复所需子集，path-style）：
  - `testConnection`=HEAD bucket 根（HeadBucket）；403→auth「AK/SK 错误或无权限」、404→notFound「bucket 不存在（检查 bucket 名与 endpoint）」——HEAD 无响应体，靠状态码区分。
  - `head(key)`=HeadObject → Content-Length（不存在 404/410 → null，**不抛**）。
  - `put(key, bytes)`（manifest 小文件）/ `putFile(key, file, onProgress)`（流式 + Content-Length 显式；**>100MB 自动切 Multipart**）。
  - Multipart：`CreateMultipartUpload`（POST `?uploads=`，正则挖 `<UploadId>`）→ 逐片 `UploadPart`（PUT `?partNumber&uploadId`，响应挖 ETag）→ `CompleteMultipartUpload`（POST body XML，PartNumber 升序，ETag XML 转义 &<>）→ 失败 `AbortMultipartUpload`（DELETE，404/410 幂等 false；abort 自身失败吞掉不阻塞上抛）。
  - `computePartSize(totalBytes)`：目标 16MB；`ceil(total/10000) > 16MB` 时放大保证 ≤10000 片；total≤0 返回 16MB。
  - `get(key, dest, expectedSize?, onProgress?)`：`.part` 临时落盘 → 大小校验（不符删 part 抛 server「下载后大小不符（期望 X 字节，实际 Y）」）→ rename 转正；失败删 part 再抛。
  - `list(prefix)`：GET `?list-type=2&prefix&continuation-token` 翻页（最多 10 页兜底）；`<Contents>` 正则解析 Key/Size，Key decodeComponent。
  - `delete(key)`：DELETE；404/410 → false（幂等不视为失败）。
- **错误分类六 kind**：`auth`(401/403) / `notFound`(404/410) / `protocol`(endpoint 格式+301 region 重定向) / `network`(无响应) / `server`(≥500；其余 4xx 挖响应体 XML `<Code>/<Message>` 组装文案) / `cancelled`（取消统一映射）。
- HTTP 口径：连接超时 15s；发送/接收**不设时限**（GB 级备份耗时正常，断网靠 connect 超时+用户取消兜底）；2xx 外全走错误包装。

## 4. Repository.snapshotTo / restoreFrom（:core）

**snapshotTo(dest)**：①SQLite 版本门 ≥3.22（`SELECT sqlite_version()`；Android 14 系统库恒满足，保留照录为防御语义）②`VACUUM INTO ?` 至 `dest.snap.part` ③独立连接开快照库 ④计数 `is_vault=1` / `item_embeddings` / `block_artifacts` 三者，任一 >0 则事务删：队列 `item_id IN (SELECT id FROM inbox_items WHERE is_vault=1)` → 草稿 `EXISTS(vault v AND drafts.target_id LIKE 'edit:'||v.id||':%')` → 本体 `is_vault=1` → `item_embeddings`/`block_artifacts` 整表 ⑤`VACUUM` 压实（已删正文不得留文件）⑥kept 计数 ⑦成功才 rename 转正。返回 SnapshotResult(itemCount=kept, vaultExcluded=vault 计数)。

**restoreFrom(src)**：①事务外先收 `blockArtifacts.allFilePaths()`（产物文件删盘不随回滚）②`ATTACH DATABASE ? AS gs_backup` ③单事务 DELETE+`INSERT INTO t SELECT * FROM gs_backup.t` 六表：`inbox_items / ai_task_queue / daily_metrics / drafts / workspaces / workspace_items`（含软删行随数据走；rowid 随 INSERT...SELECT 保留——FTS5 外容表映射依赖）④同事务 DELETE `item_embeddings`+`block_artifacts`（事实源替换+派生缓存归零）⑤DETACH ⑥删 stale 产物文件 ⑦kept 计数 + changeListeners 统一广播一次。

## 5. BackupService 编排（:app）

状态机 `idle|working|done|failed|cancelled`（StateFlow 对位 ChangeNotifier）；busy 门（working 再入抛 protocol「已有备份/恢复正在进行」）；取消（对位 CancelToken）→ cancelled 态「已取消（远端旧备份不受影响）」。

- **配置**：五 prefs 键 + `s3_last_backup`（经 PrefsPort 同文件 `flutter.` 前缀——**C5 键位**，与 Flutter 版互读）；saveConfig 全 trim；`hasConfig` = endpoint+bucket 非空；region 缺省 `us-east-1`。
- **runBackup 顺序**（§4 设计）：`snapshot` → 附件白名单收集 → 逐附件（`attachments/<rel>`：head 增量跳过「远端存在且 size 一致」/putFile；phase=attachments 带 done/total/currentLabel/transferredBytes/totalBytes）→ `db/goodshare.db`（phase=db）→ **manifest.json 最后=提交标记**（phase=manifest；S3 单对象 PUT 原子，失败/取消时旧 manifest 仍在=远端保持上一次完整备份）→ done + LastBackup 落 `s3_last_backup`（JSON：ts/item_count/vault_excluded/message）。结果文案「备份完成：N 条（Vault 排除 M），上传 X / 跳过 Y」。临时快照 finally 必删。
- **runRestore 顺序**（§5 设计，UI 先二次确认）：`restore_manifest` 下载+强校验（逐条 isSafeBackupRel，一条不安全**整体拒绝**）→ `restore_db` 下载（expectedSize=manifest.dbSize 防截断）→ restoreFrom 全量替换（**本地 Vault 条目及其队列/草稿事务内暂存并回填，兑现「保险箱不受影响」**；结果 itemCount 按快照面统计）→ `restore_attachments` 逐条（本地存在且 size 一致跳过；不符删了重下；单文件失败记 failed 列表**不阻断**；cancelled 上抛）。文案「恢复完成：N 条；附件 恢复 X / 跳过 Y / 失败 Z[；Vault M 条未备份（未加密）]」。
- **estimateBackup**：与 runBackup **同一收集器**（显示=真实集合，禁另算一套）；视频条目（typeVideo）关联文件单独计数（源视频+切片产物均按 itemId 归属）；只读 stat，失败返 null（UI 兜底不展示，绝不阻断备份）。语义=**本地待传总量**（实际上传增量跳过会更少）。
- **collectBackupFiles 白名单制**（绝不整扫 documents——模型目录不得进备份）：①行内媒体=human_md 解析 Image/Audio/Video 块 url `local://` 前缀→rel（seenRels 去重）②rawFilePath（`isWithin(docs)` 纵深防御 + isSafeBackupRel + size>0；**不按 item_type 排除**——过门槛收进来的视频就在备份里，引用型自然被 isWithin 排除）③四派生目录逐 File 扫描 `annotations/subtitles/translations/clip_segments`（派生文件名首段=来源条目 id，∈vaultIds → 排除）。docs 基径=Flutter documents=`filesDir/app_flutter`（原生 MediaPaths/AppGraph 同口径已定，无漂移）。
- **isSafeBackupRel**：空/`/` 开头/含空段或 `.`/`..` 段/段内含 <0x20 或 0x7f 控制字符 → false。`derivedArtifactItemId(basename)`=首段。

## 6. 设置页 S3 区块（:app UI）

替换既有「未移植」锚 tile。功能面（Flutter settings_page.dart §623-970 实然）：配置五行（endpoint hint `https://s3.example.com:9000` / bucket / region / AK / **SK 掩码**）+ 保存 + 测试连接（Toast）+ 立即备份（说明行「数据库 + 附件增量上传；已收进的视频随备份上传（体积较大，首次备份较慢）；保险箱条目不备份（未加密）」）+ 体积估算行（「正在计算待上传体积…」→「N 个文件 约 X MB（视频 M 个 Y MB）」，备份后刷新）+ 进度条（phase 文案映射：snapshot=生成数据库快照 / attachments=上传附件 / db=上传数据库 / manifest=写入备份清单（提交）/ restore_manifest=校验备份清单 / restore_db=恢复数据库 / restore_attachments=恢复附件；已传/总量字节可见；total=0 时**不定态动画**）+ 取消（「取消（远端旧备份不受影响）」）+ 从备份恢复（二次确认 Dialog：**「将用备份覆盖本机全部数据（条目 / 附件 / 草稿 / 任务队列）。已收进的视频作为原始附件随备份恢复（引用型/未收进的仍需重新分享收集）；保险箱条目从未进备份，不受影响。建议先做一次备份。」**）+ 最近备份状态行。

**实然怪点（照录不修复）**：①AK/SK 输入框首帧**留空不回填**（initState 只回填 endpoint/bucket/region 三项），「保存配置」以屏幕当前值覆写存储——SK 不重填即保存会清空已存 SK（存量键仍在 prefs，仅表单覆写风险；跨端同形）②测试连接=先保存再测（测屏幕当前值，防「我明明填了 https」困惑）③Toast 消息语义：结果消息 ok→success、失败/异常→error、进行中→info。非 https 明示「明文传输」（设计 §6，随 T5.3d 走查核对 UI 呈现位）。

## 7. RemoteConfigStore 消费面（T4.6 挂账兑现）

AppGraph McpEngine 构造补 `instructionsProvider = { RemoteConfigStore.current.mcpInstructions }`（非空覆盖内置说明——mcp_controller.dart:71 语义对位）。

## 8. 对拍锚点

- `test/s3_backup_test.dart` 9 例全镜像（:core/desktop xerial JDBC）：manifest 往返+缺字段抛 / 路径白名单 7 断言 / **SigV4 固定时间向量**（endpoint `https://s3.example.com:9000`、bucket `mybucket`、region `cn-north-1`、AK `AKIDEXAMPLE`、SK `wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY`、UTC 2026-09-29T08:15:30、key `goodshare/manifest.json`、PUT——测试侧独立派生签名链比对 Signature 值） / ListObjects XML 3 条解析（含 %20 解码） / computePartSize 4 断言（0/100MB/恰好 10000 片/+1 字节放大） / completeMultipartBody ETag 转义 / 快照 Vault 物理排除+正文不残留（开快照库双查询） / 恢复全量替换含软删行不残留 / 向量表不进快照+恢复归零。
- 真机面（T5.3d）：配置→测试连接→备份（增量二次跳过）→恢复四域对拍→取消中途→Flutter 版备份互通恢复。

### 8.1 T5.3d R2 真机走查实证（2026-12-31，emulator-5554）

- **配置与连接**：endpoint=`https://<account>.r2.cloudflarestorage.com` / region=`auto` / bucket/AK/SK 经 UI 录入并点「测试连接」→ Toast `已连接，S3 bucket 可用`（R2 实测通过）。
- **首次备份**：3 条公开条目 + Vault 1 条 → `备份完成：3 条（Vault 排除 1），上传 1 / 跳过 0`；R2 manifest schema=1/ts>0/schema_version=23/item_count=3/vault_excluded=1/db_size=131072/attachments 仅含 `shares/e2e_seed_image.jpg`(760B)；快照 DB `is_vault=0`、无 Vault 明文/草稿/队列行，Vault 附件对象 404；仅计数不含文件名。
- **增量跳过**：二次备份 → `上传 0 / 跳过 1`，manifest ts 刷新（新提交标记）。
- **恢复四域对拍**：恢复前本地删条目/删队列/改草稿/删附件并新增额外条目/队列/草稿 → 恢复完成 3 条、附件恢复 1（sha256 与备份一致）；条目/队列/草稿回到快照、本地增量消失；**本地 Vault 条目保留**（修复后回归：恢复后 `vault-code-001` 仍在、itemCount=3 不计 Vault）。
- **取消中途**：64MB 测试附件备份进行中点击取消（+1.76s）→ `已取消（远端旧备份不受影响）`；R2 manifest 哈希前后一致、大附件对象 404（原子提交标记未破）。
- **Flutter 互通（C5）**：以 Flutter `BackupManifest.encode` 形态（2 空格 pretty + `device=flutter-1.3.3` + schema_version=23 DB）构造备份产物上传 R2 → 原生恢复成功（条目内容/草稿标记落库）；反向校验原生 manifest 字段/类型/顺序与 DB `user_version=23` 符合 Flutter 解析器口径（Flutter 端已随切换点 A 物理退役无运行环境，按格式等价实证）。

## 9. 丢失点注记（平台移位）

- dio CancelToken → Kotlin 取消缝（volatile 标志 + HttpURLConnection disconnect）；进度广播节流 300ms 照录。
- path_provider：getTemporaryDirectory→`context.cacheDir`；getApplicationDocumentsDirectory→`filesDir/app_flutter`（已对位）。
- JsonEncoder.withIndent(2 空格) → Kotlin 手写序列化（保持 2 空格 pretty，互通只判语义等价）。
- ChangeNotifier → StateFlow；SharedPreferences → PrefsPort（同文件同前缀）。
- minSdk 34 下 SQLite 版本门恒真（保留照录）。

## 10. 动效意图

进度条线性更新，节流 300ms（`_onSend` 口径照录）；无其余动效面。

## 11. Flutter 侧参考文件（抽取者白名单，生成通道禁读）

`lib/sync/s3_client.dart` / `lib/sync/backup_manifest.dart` / `lib/sync/backup_service.dart` / `lib/data/repository.dart`（snapshotTo/restoreFrom/向量段）/ `lib/pages/settings_page.dart`（S3 区块）/ `test/s3_backup_test.dart` / `docs/design/s3-backup.md`
