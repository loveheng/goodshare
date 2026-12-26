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
| SDK 基线 | compileSdk 36 / minSdk 34 / targetSdk 34 | native/app/build.gradle.kts 实然；targetSdk 固定 34=dataSync 6h 限制（评估 §3） |

## 命令唯一出处

```sh
# 单测（pre-commit-gate 对 native/ 改动自动跑 :core:test :app:test，与 CI 门禁同口径；warm ~5s）
cd native && ./gradlew :core:test :app:test
# :app:test 需 sqlite-jdbc 测试依赖（McpHttpServerBodyTest 经 DriverManager 起库，:core 同款驱动）——删依赖前先看此测试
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
- R8 keep 六面已落地（2026-12-26 依赖落地轮实证回填 `native/app/proguard-rules.pro`）：① sherpa JNI 包级 ② uniffi 绑定 ③ goodhub AIDL 契约 ④ 本仓 @McpTool 反射面（工具类逐个登记，**新增工具类须同轮加行**）⑤ JNA 核心 ⑥ jlatexmath。实证口径：mapping.txt 类名保留原名 + usage.txt 裁剪数归零 + APK dex 字符串可读（`「T5.6 双包 R8 绿」仅编译/启动不崩，运行时反射面当时全部存疑）；JNA `Native$AWT` 引用桌面 `java.awt.*` 的 `-dontwarn` 四行系 R8 官方生成。真机 release 包运行时实证（ASR 转写 + MCP 工具派发）仍待真机窗口。
- Flutter 侧（lib/ test/ android/）**冻结只读**：参照系保绿（`flutter test` 790 例照跑），禁加功能；迁移期新需求绝对冻结，唯一开口 = 阻断 E0~E5 施工或门禁判定的缺陷修复（评估 §7）。
- `native/local.properties` 不入库（.gitignore）；SDK 路径变更只改它，勿动 gradle 文件。

## 依赖解析与 CI 构建（2026-12-26 改造）

- **goodhub-mcp-plugin-core 解析序**（`native/settings.gradle.kts`）：① `GOODHUB_MCP_SDK_REPO` 环境变量（同机开发指向 SDK 仓 `dist/maven-repo`，最快）→ ② **仓内 vendored 快照 `vendor/goodhub-mcp-sdk/maven-repo`**（默认，免认证跨机可复现）→ ③ mavenLocal()。vendored 是短期唯一可复现事实源——SDK 源仓 origin/main 尚落后于已发布 0.6.1（广播式多客户端修复未推送），克隆构建会产出语义不同旧版；来源/指纹/升级纪律见 `vendor/goodhub-mcp-sdk/README.md`。
- **sherpa-onnx AAR 不入库**（`native/libs/` 被 gitignore，仅 `*.aar.sha256` 指纹入库）：本地手动下载放 `native/libs/sherpa-onnx-1.13.8.aar`（官方 release：`https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-1.13.8.aar`，sha256 `633c2432…bd96` 与 `native/libs/sherpa-onnx-1.13.8.aar.sha256` 对账）；CI 自动下载 + 校验（`.github/workflows/android.yml`）。
- **CI**（`.github/workflows/android.yml`）：push main/PR 跑 `:core:test :app:test` + `lintVitalRelease` 门禁；v* 标签另出 arm64 release APK（R8）+ GitHub Release。签名凭据走 `.env` 的 RELEASE_*（CI 无 .env 回退 debug 签名，正式发布须配 secrets——与 goodhub 同 keystore 否则 Binder 拒绑）。
- jniLibs 纯 arm64-v8a（T5.5 拍板）：`rich_text_uniffi.so` 仅 arm64 一份在仓，v7a 残留已清（2026-12-26）。
