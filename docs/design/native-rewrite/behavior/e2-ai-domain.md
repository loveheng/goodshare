---
status: active
updated: 2026-11-21
---

# E2 AI 域 · 对账清单（T2.10 收官，2026-11-21）

> 对账对象 = Dart 侧 AI 域测试清单（test/*.dart）↔ Kotlin 镜像（native/core :core:test + :app 真机仪器化）。
> 规程：评估稿 §9；AI 起草 draft，人工过目写回后转 `active`。
> 验证基线：`:core:test` → **267/267 全绿**；`connectedDebugAndroidTest`（PLQ110）→ **8/8 真机绿**（2026-11-21）。

## 域内测试镜像对照

| Dart 测试 | 例数 | Kotlin 镜像 | 状态 |
|---|---|---|---|
| block_artifacts_test（WorkflowSpec 组） | 7 | `WorkflowSpecTest` 7 例（§3.3 可用性判定 + 四类 spec 产物面） | ✅ T2.1 |
| capabilities_test | 3 | `AiCapabilitiesTest` 3 例（KV 端口 fake，C5 键位逐字） | ✅ T2.2 |
| capability_chain_test | 7 | `CapabilityChainTest` 7 例（链状态机/D-WS2 能力分发） | ✅ T2.2 |
| item_normalizer_test | 10 | `ItemNormalizerTest` 10 例 | ✅ T2.3 |
| og_metadata_test | 13 | `OgMetadataTest` 11 例（非部件；testWidgets 2 例归 E4 渲染） | ✅ T2.3 |
| subtitle_test | 17 | `SubtitleTest` 17 例 | ✅ T2.4 |
| translation_test | 23 | `TranslationTest` 23 例（含动作层落库 5 例） | ✅ T2.4 |
| queue_consumer_test | 12 | `QueueConsumerTest` 12 例（占位管线端到端/门控/竞态兜底） | ✅ T2.5 |
| video_clips_test | 17 | `VideoClipsTest` 12 例（T1.8 已落）+ 动作层 clip 通道续 + `MediaClipEnginesTest` 2 例真机（trim/音轨提取）+ E5 备份 2 例 | ✅ T2.8b |
| ai_tags_guard_test | 8 | `AiTagsGuardTest` 6 例（纯函数 4 + 动作层 2）；MCP 通道 2 例归 E3 | ✅ T2.10（E3 注记 2） |
| action_handler_test | 44 | `ItemActionHandlerTest` 44 例（T1.7，命令面 C4 主锚） | ✅ T1.7 |
| template_test / workspace_test / repository_test / privacy_mask_test | 17/12/8/9 | TemplateTest / WorkspaceTest / RepositoryTest / PrivacyMaskTest | ✅ T1.x/E0 |
| db schema/迁移 + models + commands | — | GoodshareSchemaTest / ModelsRoundtripTest / AnnotationModelsTest / CommandsTest | ✅ T1.x |
| pcm_resample_test | — | `PcmResampleTest` 3 例（结构契约+包络钉样；浮点多相滤波非字节级对拍——Dart/同算法移植） | ✅ T2.8 |
| **设备面直验**（Dart 无对应——原生引擎真机实证） | 8 | `MlKitEnginesTest` 5（OCR 中文夹具/QR 契约面/分类不崩/翻译门禁/Palette）+ `AsrSmokeTest` 1（TTS 语音→解码→16k→paraformer 转写）+ `MediaClipEnginesTest` 2（Transformer trim 区间/Muxer 流复制+纯视频拒） | ✅ T2.7/T2.8/T2.8b |

## 归属改判（E2 范围外，随对应阶段对账）

| Dart 测试 | 例数 | 归属 | 理由 |
|---|---|---|---|
| ai_diff_test | 8 | **E4** | lib/ui/ai_diff.dart（Inline Diff 视图纯函数） |
| ai_session_test | 15 | **E4** | lib/ui/ai_session.dart（写回会话态 UI 状态机；命令面语义已随 handler 镜像覆盖） |
| ai_proxy_test | 8 | **E3** | lib/mcp/ai_proxy.dart（AI sampling 代理——MCP 传输面） |
| on_device_service_test | 16 | **E3** | lib/service/on_device_service.dart（前台服务/桥接平台面） |
| ai_tags_guard_test（MCP 2 例） | 2 | **E3** | apply_ai_result 的 jsonrpc 传输层 |
| wal_two_conn_test / update_test | 2/6 | E5 / 发布链 | E1 清单已注记（沿用） |
| **T2.9 LiteRT-LM** | — | **摘除** | 2026-11-21 用户拍板不接入（评估 §6-3 改判；端侧 LLM 语义走宿主远程任务面） |

## E2 交付面清点

- **能力编排**：WorkflowSpec（四类块 spec 产物 DAG）/ ContentCapability 族 / CapabilityChain / ReconstructorRegistry。
- **设置与门禁**：AiCapabilities（C5 键位逐字 + bundled OCR 恒可用拍板）/ PreferencesPort。
- **摄入归一**：DocumentNormalizers（md/html/plain + pdf）/ ItemDocNormalizer / DocumentNormalizeReconstructor / UrlExtract（OG + 正文提取）。
- **转写与字幕**：AsrModels（hf-mirror 三档）/ AsrModelManager（Range 续传链）/ PcmResample（多相滤波）/ AsrPipeline（VAD 分段 + 体检 + 兜底）/ AsrReconstructor / Subtitle codec（SRT/VTT/三模式）。
- **ML 能力**：MlCapability 抽象 + ImageLabel / Barcode / DocumentScan / Palette / OCR 引擎端口化（MLKit 实现落 :app）。
- **切片**：ClipReconstructor（Transformer trim + 区间转写 + 宿主摘要占位）/ BlockExtractAudio / AudioExtractor（流复制+重编码兜底）。
- **消费循环**：QueueConsumer（超时分档 60/120/180/600s + 心跳 + 占位守卫衔接）。
- **原生绑定（方案 B 同源通道）**：rich_text Rust 核心（T1.7）+ pdfium（pdfrx 同源）+ sherpa-onnx AAR 1.13.8（同版本）。

## 缓办与衔接

- TranslationStore / SubtitleStore 文件目录面：documents 基路径注入已就位，真机装配（Application wiring）随 E3/E4。
- MLKit 文档扫描：端口 + 运行时降级已移植；真实扫描流（相机 UI）随 E4 走查。
- 真机模型供料流程（ASR 冒烟）：宿主 hf-mirror 下载 → adb push external files → `am instrument`（connectedAndroidTest 会重装清目录——流程已记 skill）。
- WorkflowSpec 页面级 Icons/label 渲染：E4。
