---
dev-loop: devlog
format: v1
epic: native-rewrite
total-merged: 1
last-merge: 2026-11-21
---
- [2026-11-21] [变更]: [归并] §4 双文件压缩落账（commit 后执行，git 保留面已保全）：devlog 42 条清空提炼（决策类已沉淀 memory 显式决策+confirm 台账+评估稿，过程流水靠 git log -p）；lessons 流水 native-rewrite 三条（screencap 介质/跨仓 path/printf 尾换行）升舱正文规则区，别 epic 流水保留
- [2026-11-21] [验证]: git 6ea9af3 提交（102+1 文件）；dlog 归档 0 条；devlog clear total-merged=1；lessons 流水 3 条升舱正文
- [2026-11-21] [变更]: T2.7 落地：:core MlCapability.kt（统一抽象 implements AiReconstructor——前置 ensureReady+执行 run+后置 normalize 组合模板/R1 降级 note 语义；ImageLabelCapability[0.5 置信过滤+离线中文映射]/BarcodeCapability[format 名=Dart enum 名逐字，C4 facets 契约]/DocumentScanCapability[foregroundUi 无脆性 GMS 预检运行时降级]，引擎端口 LabelEngine/BarcodeEngine/DocumentScannerPort）+ PaletteReconstructor.kt（color.v1 六/八位 hex 往返+64px 口径注释）+ :app ml/MlKitEngines.kt（OCR 中文脚本 bundled/Label base/Barcode 全格式/Translate[TranslatorOptions 内部 code+TranslateRemoteModel 模型管理+Noop 门禁]/Palette 降采样，Tasks.await 20s 超时对位）+ build.gradle 五依赖+zxing(test)。真机坑两笔：translate 17.0.3 API=TranslatorOptions 吃 fromLanguageTag 内部 code（非 Dart 插件的字符串直灌）；R8 体积 1.48MB→175MB=MLKit bundled 模型主因
- [2026-11-21] [验证]: connectedDebugAndroidTest → 5/5 真机绿（PLQ110 24s）+ assembleRelease R8 绿（175MB）
- [2026-11-21] [变更]: T2.8 主链落地：AsrModels.kt（三档目录逐字+hf-mirror 基址）+ AsrModelManager.kt（同源下载链：Range 断点续传/.part 校验改名/大小自愈/选中 C5 键位；baseUrl 可注入单测本地 server）+ media/PcmResample.kt（多相重采样逐字：黑曼窗 1024 相/流式 push-flush/WAV 头补写；途中修 pending 回灌产出 bug）+ AsrPipeline.kt（SherpaNative 端口：readWave/recognizer 缓存/VAD 分段[512 窗+flush 收尾+pop 必须弹首]/整段兜底[峰值≥0.01 且 ≤300s]/体检 diag）+ AsrReconstructor.kt（门控/模型未下载/块双产物原子/字幕译文覆盖逐字+SubtitleStorePort 文件名契约）+ :app AsrEngines.kt（sherpa AAR 1.13.8 同引擎绑定[TranslatorOptions 类 API 实情：fromLanguageTag 返回内部 code/OfflineRecognizer 首参 AssetManager 传 null 走文件路径/Vad Kotlin 类名非 VoiceActivityDetector]+MediaMonoPcmDecoder[MediaExtractor+MediaCodec 下混+区间 seek]）+ 真机冒烟：TTS 合成中文→解码→16k→paraformer→转写内容匹配。T2.9 LiteRT-LM 用户拍板不接入（E2 摘除）。clip/block_extract_audio 拆 T2.8b 待走。真机坑三笔：connectedAndroidTest 后 AGP 卸载双 APK 且 external files 随卸载清空（供料流程=装后 push+am instrument）；translate/recognizer/Vad 三处 API 实情各异
- [2026-11-21] [验证]: connectedDebugAndroidTest 5/5 + am instrument ASR 冒烟 OK（真机 TTS→转写）+ :core 256/256 绿
- [2026-11-21] [变更]: T2.8b + T2.10 收官：:core ClipReconstructor.kt（三段串行逐字：①Transformer trim[音频源 m4a 块维度 stem]②区间解码→ASR[usableCues 口径]③摘要宿主占位[T2.9 同源拍板]；R1 note 三分支实然对齐——clip 通道无首条输出尾串[asr_reconstructor 专有]）+ BlockExtractAudioReconstructor + AudioExtractor（流复制/重编码兜底/extensionForCodec）+ :app MediaClipEngines.kt（media3 Transformer 1.5.1[主线程强制 Handler post]+MediaMuxer 流复制+AAC 重编码[pts 本地计数]+MediaCodecProber）+ 真机 2/2（区间时长钉样/纯视频拒）。T2.10：behavior/e2-ai-domain.md 对账清单（15 行镜像 + 6 项归属改判 + 交付面清点）+ ai_tags_guard 补挂 6 例 + README 登记 + docs-lint OK。E2 大节点收官（T2.1~T2.10 全 [x]，T2.9 拍板摘除）
- [2026-11-21] [验证]: :core:test → 267/267 全绿（ClipReconstructorTest 5 + AiTagsGuardTest 6）+ connectedDebugAndroidTest/am instrument → 真机 8/8（PLQ110 全套含 ASR 冒烟）
