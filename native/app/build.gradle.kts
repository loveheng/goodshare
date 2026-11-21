// goodshare 原生应用壳（native-rewrite E0）：AGP 9.x 内置 Kotlin（不另挂
// org.jetbrains.kotlin.android），Compose 由 buildFeatures.compose + compose 插件开启
// （goodTools 已验证组合）。基线对齐 Flutter 侧：compileSdk 37 / minSdk 34 / targetSdk 34
// （targetSdk 固定 34——dataSync 前台服务 6h 限制，MCP 常驻不可接受，评估 §3）。

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.zzh.goodshare"
    compileSdk = 37

    defaultConfig {
        // 骨架期 applicationId 加 .native 后缀与生产包隔离（真机现装 Flutter 版防覆盖），
        // E5 切换点摘除后缀换同包名升级链（契约冻结面 C5）。
        applicationId = "com.zzh.goodshare.native"
        minSdk = 34
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0-native"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // 与 Flutter 侧同口径：debug key 签名（个人使用口径；#9 同签名门禁依赖同源 keystore）。
            signingConfig = signingConfigs.getByName("debug")
            // E0 即开 R8：管线早实证，keep 缺口（sherpa/uniffi/goodhub SDK 反射）已预登记在
            // proguard-rules.pro，依赖落地轮逐条实证（shiguang 纠偏：Flutter 时代 release 从未真正缩减）。
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
    }

    // Compose-only 工程无 Fragment 依赖时的误报（goodTools 同款）。
    lint {
        disable += "InvalidFragmentVersionForActivityResult"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))

    // goodhub-mcp 本地插件 SDK（:plugin-core，AIDL 语义 IMcpChannel/IMcpCallback + 基类 onBind
    // 由此承载；版本与 Flutter 侧同源 = goodhub-local-plugin #6）。传输面走 SDK 基类
    // （handleJsonRpc/onHostCallback/onHostAnswerReverse 三接管口），工具派发保持 :core
    // ToolRegistry（自有 @McpTool 经 handleJsonRpc 路由）——SDK 自带 @McpTool 反射派发器
    // 不启用（Flutter 侧同款接管模式，thirdconnect 契约面经 SDK 冻结）。
    implementation("com.zzh.goodhub.mcp:goodhub-mcp-plugin-core:0.6.0")

    // 版本取 goodTools 本机已缓存组合（compose-bom 2024.12.01 / activity-compose 1.9.3）。
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")

    // ── ML Kit 族（T2.7 直译；bundled 变体离线可用，国内无 GMS 也能跑）──
    // OCR（中文脚本，模型随 APK 打包）+ 分类 base + 条码 + 翻译（语言包 Play 下发，国内常走 Noop）
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mlkit:translate:17.0.3")
    // 文档扫描（GMS API，运行时优雅降级）
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")
    // 主色调（palette_generator 对位）
    implementation("androidx.palette:palette-ktx:1.0.0")
    // 片段 trim（media3 Transformer 硬编导出，clip 步骤①对位）
    implementation("androidx.media3:media3-transformer:1.5.1")

    // 仪器化测试（T2.7 真机实证）：MLKit 引擎逐个过真机
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    // 夹具生成：QR 码位图（test-only，不入产物）
    androidTestImplementation("com.google.zxing:core:3.5.3")

    // ── sherpa-onnx ASR（T2.8）：官方 release AAR，与 Dart 插件同引擎同版本 1.13.8 ──
    // AAR 不入仓（native/.gitignore libs/）；获取令见 goodshare-native-workflow skill。
    implementation(files("../libs/sherpa-onnx-1.13.8.aar"))
}
