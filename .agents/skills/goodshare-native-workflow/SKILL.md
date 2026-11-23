---
name: goodshare-native-workflow
description: 拾贝 goodshare 原生版（native-rewrite，Kotlin+Compose）工作流事实源：native/ 零 Flutter Gradle 工程的构建/测试/装机命令唯一出处、工具链版本基线、AI 施工规程与契约冻结清单指针。native/ 下构建报错、跑测试、真机装包前先读本 skill；Flutter 侧命令仍归 goodshare-workflow（迁移期并存，Flutter 侧冻结只读）。
---

# goodshare-native-workflow（native-rewrite 原生工作流）

> 迁移 SSOT：`docs/design/native-rewrite-eval.md`（§6 阶段 / §9 AI 施工规程 / §10 契约冻结清单）。
> 教训前置：`context/lessons.md` §native-rewrite 前置（15 条，E0 开工前必读，到对应阶段不得重新踩）。
> 本 skill 只登记命令与基线；机制规约不复制正文（指针到评估稿与 lessons，防双源）。

## 工具链基线（本机已验证组合，勿凭记忆升级）

| 件 | 版本 | 出处 |
|---|---|---|
| Gradle | 9.3.1（wrapper 复用 android/ 同款，本地缓存零下载） | android/gradle/wrapper |
| Kotlin | 2.4.0（jvm）+ org.jetbrains.kotlin.plugin.compose | goodTools 验证 |
| AGP | 9.1.0（内置 Kotlin，不挂 kotlin-android） | goodTools 验证 |
| Java | 21（jvmToolchain） | 本机 |
| Compose BOM | 2024.12.01 + activity-compose 1.9.3 | goodTools 缓存组合 |
| SDK 基线 | compileSdk 37 / minSdk 34 / targetSdk 34 | 对齐 Flutter 侧（评估 §3；targetSdk 固定 34=dataSync 6h 限制） |

## 命令唯一出处

```sh
# 单测（pre-commit-gate 对 native/ 改动自动跑；warm ~5s）
cd native && ./gradlew :core:test
# 依赖：rich_text Rust 核心（T1.7 裁决 B，JNA 直连）——查找序 RICH_TEXT_LIB 环境变量 >
# jna.library.path > 兄弟仓 ../rich_text/native/rich_text_uniffi/target/{release,debug} 产物；
# 缺失时 fail-closed 报错（先 cargo build 或设 RICH_TEXT_LIB）

# 双包构建（release 含 R8；debug key 签名与 Flutter 侧同源，#9 同签名门禁依赖点）
cd native && ./gradlew :app:assembleDebug :app:assembleRelease

# 真机装包（T5.2 起终态包同包名 com.zzh.goodshare——覆盖装升级链，versionCode 8071）
adb install -r native/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.zzh.goodshare/com.zzh.goodshare.MainActivity
```

## 布局与纪律

- `native/core`：纯 JVM 模块（移植本体起点，禁依赖 Android/Flutter——goodTools 铁律「:core 禁进 Flutter android/ 根」）；`native/app`：Android 壳（Compose）。
- 移植语义对齐与禁止清单 = 评估 §9；行为清单通道 = `docs/design/native-rewrite/behavior/README.md`（生成通道禁读 Flutter 实现体）。
- R8 keep 三缺口预登记在 `native/app/proguard-rules.pro`（sherpa_onnx JNI / rich_text uniffi / goodhub SDK @McpTool 反射），依赖落地轮逐条实证后启用。
- Flutter 侧（lib/ test/ android/）**冻结只读**：参照系保绿（`flutter test` 790 例照跑），禁加功能；迁移期新需求绝对冻结，唯一开口 = 阻断 E0~E5 施工或门禁判定的缺陷修复（评估 §7）。
- `native/local.properties` 不入库（.gitignore）；SDK 路径变更只改它，勿动 gradle 文件。
