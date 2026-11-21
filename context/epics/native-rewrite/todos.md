---
memo: todos
format: v3
epic: native-rewrite
---

# native-rewrite · 域内待办

> 阶段编号对应评估 SSOT §6（E0~E5）；验收口径 = §8。
> 子步骤锚用 `T<阶段号>.<序>`（autocheck 机械面只认 T 前缀）：**T0=评估 §6-E0**，依此类推；E1~E5 大节点行待目标时再拆解。

## E0 契约与骨架（=T0）

- [x] [2026-11-21] (功能) T0.1 native/ 零 Flutter Gradle 工程 + PoC privacy_mask 移植 ｜ 验收: gradlew :core:test 9/9 全绿（实测 2026-11-21，复跑 5s） (src: 评估 §6-1)
- [x] [2026-11-21] (功能) T0.2 :app Compose 壳双包构建 + 真机渲染实证 ｜ 验收: assembleDebug/assembleRelease 双绿（release R8 1.48MB）+ adb 装机 screencap 上屏（实测） (src: 评估 §6-1)
- [x] [2026-11-21] (功能) T0.3 pre-commit-gate native 分支接入 ｜ 验收: --self-test PASS + --json 实弹触发 :core:test OK（实测） (src: 评估 §6-1)
- [x] [2026-11-21] (功能) T0.4 goodshare-native-workflow skill + behavior/ 抽取通道 ｜ 验收: skill/AGENTS/docs README 三处登记 + docs-lint OK（实测） (src: 评估 §6-1)
- [x] [2026-11-21] (功能) T0.5 R8 预审计 + keep 三缺口预登记 ｜ 验收: 盘点四实锤落 devlog（minify 缺席/sherpa/uniffi/goodhub SDK 反射）+ proguard-rules.pro 在库 (src: 评估 §6-1)
- [x] [2026-11-21] (功能) T0.6 像素基线采集器工具 ｜ 验收: Flutter debug 包装机后经 debug 桥采 ≥1 帧成功（实测 home_S1 100876 bytes 帧在库目检过；介质=桥 RepaintBoundary——adb screencap 对 Flutter SurfaceView 合成恒黑，实证排除） (src: 评估 §6-1；shiguang 拍板③基线前移)
- [x] [2026-11-21] (功能) T0.7 主干页 S1 静态态首采落盘 ｜ 验收: native/baseline/manifest.json 6 组 + 帧在库目检全过（home/workspace/settings/search/mcp/add_sheet，冷启空 DB 确定态；页面集=主干页可达态：tab 切换+tap 语义导航+navigate 白名单——桥 navigate 白名单仅 mcp，扩白名单避让改 tap 驱动；装机参照=11-09 debug APK，正典构建断链另案修复） (src: 评估 §6-1)

## E1 数据与核心域（=T1，2026-11-21 拆解）

- [x] [2026-11-21] (功能)(层:L3)(重:重) E1 数据与核心域：schema v23 现网基线逐列对齐（SQLDelight/OpenHelper 优先，不引入 Room——shiguang D4 先例）+ 新装≡升级全结构同构对账 + models + action 命令层直译（human-ai-parity 硬约束全量平移）+ 单测对账｜实测 2026-11-21: T1.1~T1.8 全 [x]，157/157 绿，对账清单入 behavior/ (src: 评估 §6-2；2026-11-21 修正)
- [x] [2026-11-21] (功能) T1.1 schema v23 建表面移植（goodshareSchema：_createAll 全表/列/索引/外键逐列对齐 PRD §5.3，OpenHelper 承载待裁决） ｜ 验收: :core schema 快照 JVM 测试绿（fresh v23 全结构 PRAGMA 断言+64 位 1.76e12 钉）｜实测 2026-11-21: 3/3 绿（黄金=真机现网 fresh v23 库 fixture；android_metadata=框架层附带已过滤；D6 同款双索引分叉留痕 T1.2 裁决） (src: 评估 §6-2)
- [x] [2026-11-21] (功能) T1.2 迁移链移植 + 新装≡升级对拍（v1→v23：v<2 弃旧重建、v<4 补表、幂等 ensure 族逐字） ｜ 验收: 升级路径快照同构断言绿（新装≡升级不变量，列按名字典序规范化）｜实测 2026-11-21: 14/14 绿（v1/v8 两升级路径+fresh 三态全收敛含裁决双索引；双索引分叉收敛=同意默认留痕 confirm 台账） (src: 评估 §6-2；shiguang schema-full-structure)
- [x] [2026-11-21] (功能) T1.3 models 移植 I：item/workspace/template（fromMap/toMap/派生字段逐字） ｜ 验收: 三模型 toMap↔fromMap 往返测试绿（镜像 test/ 既有用例）｜实测 2026-11-21: 24/24 绿（10 例往返+字节级 JSON 对齐钉样 md5/FNV 跨语言钉+派生 getter 语义四态；gson 裁决=同意默认 confirm 清零；preview 依赖 markdown_subset 缓办随 E4 留注记） (src: 评估 §6-2)
- [x] [2026-11-21] (功能) T1.4 models 移植 II：draft_store/annotation/annotation_geometry/其余 + 往返测试补全 ｜ 验收: models 全量往返测试绿｜实测 2026-11-21: 32/32 绿（8 例 annotation/geometry/草稿 codec：往返+stroke 别名归一+pin 序号解耦+hit 容差+吸附双向+45° 修正+损坏降级）。缓办留痕：AnnotationStore 文件持久化（path_provider 平台面）随宿主阶段；DraftPersistencer/DraftStore 归 T1.5（协程依赖随 repository 落，:core 端口 JVM 同步化口径）；preview/机器态美化已 E4 注记 (src: 评估 §6-2)
- [x] [2026-11-21] (功能) T1.5 repository 读面移植（lib/data/repository.dart 查询 SQL 逐字 + 端口 JVM 化） ｜ 验收: repository 读面测试绿（JDBC/内存库驱动）｜实测 2026-11-21: 44/44 绿（Repository 全类 881 行同步化移植含通知/事务缓冲语义保形 + TaskActionCodec 全族 + 12 例对拍；协程依赖免除=端口 JVM 同步化 shiguang 先例）。缓办留痕：snapshotTo/restoreFrom/purge 族 + BlockArtifactStore（块产物联动面）归独立批；两个真移植 bug 修复=Dart ?expr null-aware 条件键（updateTemplate body_md/finishTask last_note——null 时整键不落非置 null） (src: 评估 §6-2)
- [x] [2026-11-21] (功能) T1.6 action 命令面移植（commands.dart 命令清单/fromJson/toJson 全量） ｜ 验收: 命令面 golden 对拍测试绿（C4 契约面锚定）｜实测 2026-11-21: 53/53 绿（Commands.kt 30+ 命令类 sealed 层级 + CommandJson 分派器 32 op 全覆盖 + CommandTypes[CommandResult/itemToJson MCP 快照契约/ActionException] + DartJson 严格 codec；9 例对拍含 collect 亦过 reqId 的分派序钉样） (src: 评估 §6-2)
- [x] [2026-11-21] (功能) T1.7 ItemActionHandler 写路径直译（executeAll 事务/乐观锁 version/FIFO 锁语义保形） ｜ 验收: action 写路径测试+对拍绿（human-ai-parity 语义保形）｜实测 2026-11-21: 109/109 绿（handler 44 例=Dart 逐条镜像 + 通道 12 例真解析器在环；markdown 通道裁决=方案 B JNA 直连 Rust 核心，confirm 台账清零；实然怪点四项 devlog 留痕） (src: 评估 §6-2；goodshare-arch 硬约束)
- [x] [2026-11-21] (功能) T1.8 E1 对账收官（Dart 侧 data/action 测试清单逐条镜像核对 + 全量 :core 绿 + 对账清单落盘） ｜ 验收: 全量测试绿 + 对账清单入 behavior/｜实测 2026-11-21: 157/157 绿（新增镜像 48 例；清单入 behavior/e1-data-action.md draft 待人工转正；wal/update 两笔归属改判注记） (src: 评估 §8)
- [x] [2026-11-21] (注意)(暂缓) Flutter 构建断链修复：双包策略下不修（用户拍板 2026-11-21——线上包/现成产物承载参照与基线；release 无桥且 screencap 对 Flutter 恒黑物理不可采，debug 变体为唯一可采介质），构建链随 P5 切换点 Dart 桥退役统一收口 (src: memory 双包并存决策)

## E2 AI 域（=T2，目标时拆解）

- [x] [2026-11-20] (功能)(层:L3)(重:中) E2 AI 域原生接：MLKit/sherpa Kotlin SDK 直译（LiteRT-LM 摘除随 T2.9 拍板；Dart 胶水层消失）｜实测 2026-11-21: T2.1~T2.8b+T2.10 全 [x]，:core 267/267 + 真机 8/8，对账清单入 behavior/ (src: 评估 §6-3)
- [x] [2026-11-20] (功能)(层:L3)(重:重) E2 生态缺口选型收口：pdfrx 渲染替代、pdf 生成、flutter_math_fork 三项逐项选型落稿｜实测 2026-11-21: 评估 §5.1 落稿（①pdfium JNA/bblanchon 复用方案 B 通道 ②PdfDocument+StaticLayout ③JLatexMath 首选+WebView 备选终判挂 E4 PoC；pdfrx 用途实然修正=纯文本提取） (src: 评估 §5)
- [x] [2026-11-21] (功能) T2.1 WorkflowSpec + BlockKind 纯件移植（workflow.dart/capability.dart 类型面；Icons 标签面 UI 专属 E4 注记） ｜ 验收: WorkflowSpec 组 7 例镜像绿（block_artifacts_test WorkflowSpec 组）｜实测 2026-11-21: 164/164 绿（WorkflowSpecTest 7 例逐条镜像） (src: 评估 §6-3)
- [x] [2026-11-21] (功能) T2.2 capability/capability_chain/reconstructor 端口面移植（Registry/Placeholder/链式管线；随件落位 AiCapabilities KV 端口[C5 键位逐字]/StandaloneCapability 剥 icon/ReconstructInput/Registry/translation 纯件层[引擎端口/切句/源语判定/路由/服务，TranslationStore 平台面缓办 E4]） ｜ 验收: capabilities_test 3 + capability_chain_test 7 镜像绿｜实测 2026-11-21: 174/174 绿（CapabilityChainTest 7 + AiCapabilitiesTest 3；translation 23 例镜像挂 T2.4） (src: 评估 §6-3)
- [x] [2026-11-21] (功能) T2.3 文档归一化器族移植（normalizer/item_normalizer/plain_to_md/html_to_md/document_normalize_reconstructor + url_extract 并入[html_to_md 依赖 decodeEntities]；PdfNormalizer 注册随 T2.6） ｜ 验收: item_normalizer_test 10 例镜像绿｜实测 2026-11-21: 195/195 绿（ItemNormalizerTest 10 + OgMetadataTest 11[widget 2 例归 E4]；途中修 firstUrl 括号计数误用正则一坑） (src: 评估 §6-3)
- [x] [2026-11-21] (功能) T2.4 subtitle 字幕 codec + image_labels_zh 数据件移植（SubtitleMode/AsrCue 模型半件与 translation 纯件已随 T2.2 落位） ｜ 验收: subtitle_test 17 例 + translation_test 23 例镜像绿｜实测 2026-11-21: 235/235 绿（SubtitleTest 17 + TranslationTest 23；languageLabel 补挂；途中坑：Subtitle.kt Write 顶掉模型半件致编译断——收账口径修正，验证须查 exit code 非 grep 输出） (src: 评估 §6-3)
- [x] [2026-11-21] (功能) T2.5 QueueConsumer 同步化移植（轮询消费循环+通知面对接 onTaskQueued；随件 OcrReconstructor[OcrEngine 端口化，MLKit 实现留 T2.7]） ｜ 验收: queue_consumer_test 12 例镜像绿｜实测 2026-11-21: 247/247 绿（QueueConsumerTest 12 首跑即绿；Timer/心跳→ScheduledExecutor、Future.timeout→子线程 get(timeout) 平台移位留痕；块媒体解析 documentsDir 未注入 fail-closed 抛错=Dart path_provider 异常同归宿） (src: 评估 §6-3)
- [x] [2026-11-21] (功能) T2.6 PDF 文本提取通道（pdfium JNA 绑定 + pdf_to_md 直译） ｜ 验收: 镜像测试绿 + 与 Dart 侧同 PDF 输入对拍向量｜实测 2026-11-21: 250/250 绿（PdfToMdGoldenTest 3 例：Kotlin 提取与 Dart golden 逐字符一致[同一 libpdfium.so 零漂移]；golden=tool/pdf_golden.dart 生成[夹具双语、启发式序号/中文序号双分支命中]；PdfNormalizer 注册入 DocumentNormalizers；途中坑：KDoc 内 chromium_*/* 通配符提前终止注释致语法错） (src: 评估 §5.1)
- [x] [2026-11-21] (设备) T2.7 MLKit 族直译（ocr/image_label/barcode/translate/palette/document_scan/ml_capability；KV 端口=T2.2 PreferencesPort 已落） ｜ 验收: 真机实证（设备在场窗口）｜实测 2026-11-21: connectedDebugAndroidTest 5/5 真机绿（PLQ110：OCR 夹具/QR 契约面/分类不崩/翻译门禁/Palette）+ assembleRelease R8 绿 175MB（MLKit bundled 主因，E5 发布形态另案） (src: 评估 §6-3)
- [x] [2026-11-21] (设备) T2.8 sherpa ASR 主链直译（asr_model 三档目录/model_manager 同源下载链[Range 续传]/pcm_resample 多相重采样/AsrPipeline VAD 分段+体检+整段兜底/asr_reconstructor/ sherpa AAR 绑定[1.13.8 同引擎]） ｜ 验收: 真机实证｜实测 2026-11-21: 真机冒烟 OK（PLQ110：TTS 中文语音→MediaCodec 解码→16k→paraformer 转写，内容与脚本匹配）+:core 256/256 绿（PcmResampleTest 3/AsrModelManagerTest 3[本地 Range server]）；模型供料=宿主 hf-mirror curl→adb push（同源下载链实测通） (src: 评估 §6-3)
- [x] [2026-11-21] (设备) T2.8b clip/block_extract_audio 重建器 + audio_extract（media3 Transformer 硬编 trim + MediaMuxer 流复制/重编码兜底 + 纯视频拒；extensionForCodec 纯函数） ｜ 验收: 真机片段抽取冒烟｜实测 2026-11-21: 真机 2/2 绿（Transformer 区间时长 ±500ms/aac→m4a 流复制+纯视频拒）；真机坑：Transformer 强制主线程（Handler post）+ exports 目录 mkdirs 职责丢失 ENOENT (src: 评估 §6-3)
- [x] [2026-11-21] (设备) T2.9 LiteRT-LM/GenieX 原生栈集成——**用户拍板不接入，E2 范围摘除**（端侧 LLM 走宿主远程任务面；见 memory 显式决策 2026-11-21） (src: 评估 §6-3；用户裁决)
- [x] [2026-11-21] (功能) T2.10 E2 对账收官（AI 域 Dart 测试清单逐条镜像核对 + 对账清单入 behavior/） ｜ 验收: 全量 :core 绿 + 清单入 behavior/｜实测 2026-11-21: :core 267/267 绿 + 真机 8/8；清单入 behavior/e2-ai-domain.md draft 待人工转正；补挂 ai_tags_guard 6 例；四项归属改判（ai_diff/ai_session→E4、ai_proxy/on_device_service→E3） (src: 评估 §8)

## E3 MCP/goodhub（=T3，目标时拆解）

- [ ] [2026-11-20] (功能)(层:L2)(重:重) E3 MCP/goodhub：MCP server Kotlin 重写 + goodhub SDK 反射派发（@McpTool）接入 + 工具清单/Schema/错误码/-32000 语义逐项对照 (src: 评估 §6-4；对照法同 goodhub #10)

## E4 UI 全量（=T4，目标时拆解）

- [ ] [2026-11-20] (功能)(层:L1)(重:重) E4 UI 全量 Compose 重写：以 docs/project/ui-design.md（mymind 基准）为对账基准逐页迁移 (src: 评估 §6-5)

## E5 验证与发布（=T5，目标时拆解）

- [ ] [2026-11-20] (风险)(层:L1)(重:重) E5 验证与发布：parity checklist（以 docs/project/index.md 功能归属表为清单）+ schema 迁移真机路径 + S3 备份恢复互通 + #9 同签名门禁在原生包实跑 (src: 评估 §8)
