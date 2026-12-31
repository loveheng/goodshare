// goodshare 原生应用壳（native-rewrite E0）：AGP 9.x 内置 Kotlin（不另挂
// org.jetbrains.kotlin.android），Compose 由 buildFeatures.compose + compose 插件开启
// （goodTools 已验证组合）。基线：compileSdk 36 / minSdk 34 / targetSdk 34
// （targetSdk 固定 34——dataSync 前台服务 6h 限制，MCP 常驻不可接受，评估 §3）。

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.zzh.goodshare"
    compileSdk = 36

    defaultConfig {
        // T5.2 终态包定型：同包名 com.zzh.goodshare（骨架期 .native 后缀已摘除）。
        // versionCode 8071 继任线上版本线（pubspec 1.3.3+8071，> 设备现网 1.3.2+8070
        // 满足覆盖装升级链；契约冻结面 C5 包名口径）。
        applicationId = "com.zzh.goodshare"
        minSdk = 34
        targetSdk = 34
        versionCode = 8071
        versionName = "1.3.3"
        // T5.5 体积拍板（2026-11-23 用户裁决：纯 arm64-v8a）：x86/x86_64 为模拟器 ABI
        // 占 168MB、v7a 为 32 位兼容面——首发真机为 arm64（PLQ110），一并裁撤。
        ndk { abiFilters += listOf("arm64-v8a") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // release 签名（2026-12-25 方案 A：与 goodhub/goodTools/shiguang 同 keystore
    // 对齐同签名私有生态）：凭据走 native/../.env 的 RELEASE_* 键（同一份 jks，gitignore 内）。
    // 缺凭据回退 debug 签名（本地开发不炸，但与 goodhub 不同签名 → Binder signature 权限拒绑）。
    signingConfigs {
        create("release") {
            val envFile = rootProject.file("../.env")
            val env = mutableMapOf<String, String>()
            if (envFile.exists()) {
                envFile.readLines().forEach { line ->
                    val idx = line.indexOf('=')
                    if (idx > 0) env[line.substring(0, idx).trim()] = line.substring(idx + 1).trim().trim('"')
                }
            }
            storeFile = env["RELEASE_STORE_FILE"]?.let { file(it) }
            storePassword = env["RELEASE_STORE_PASSWORD"]
            keyAlias = env["RELEASE_KEY_ALIAS"]
            keyPassword = env["RELEASE_KEY_PASSWORD"]
        }
    }

    buildTypes {
        // 基准变体（perf-tuning T1.3）：非 debuggable + release 签名（与现网装机同签名
        // 覆盖装，零数据风险）+ 非 R8（codelab 基准变体口径——Macrobenchmark 对混淆包
        // 的测试 APK 强制同开 R8，测试面缺类豁免链复杂；非混淆仅绝对值轻微偏悲观，
        // 同变体 A/B 对照不失真）。release 变体（R8 生产形态）不受影响。
        create("benchmark") {
            isDebuggable = false
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("release")
        }
        release {
            signingConfig = signingConfigs.getByName("release")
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

    testOptions {
        // JVM 单测放行 android.* 桩默认值（audio_playback 失败路径 Log.w 不再炸）
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// 单测期 rich_text 原生核心查找（perf-tuning T1.2；:core tasks.test 同款口径）：
// RICH_TEXT_LIB 环境变量直通，缺省探测兄弟仓 cargo 产物（release 优先，debug 兜底）；
// 同一 .so 双通道：env=扁平 C-ABI 直连面，sysprop=uniffi Kotlin 绑定通道（preview 通道）
tasks.withType<Test>().configureEach {
    val envSo = System.getenv("RICH_TEXT_LIB")
    val richTextSo = envSo?.takeIf { it.isNotEmpty() }
        ?: listOf("release", "debug")
            .map {
                projectDir.resolve("../../").canonicalFile
                    .resolve("../rich_text/native/rich_text_uniffi/target/$it/librich_text_uniffi.so")
            }
            .firstOrNull { it.isFile }?.absolutePath
    if (richTextSo != null) {
        environment("RICH_TEXT_LIB", richTextSo)
        systemProperty("uniffi.component.rich_text_uniffi.libraryOverride", richTextSo)
    }
}

dependencies {
    implementation(project(":core")) {
        // jna jar 变体随 :core 传递，与下方 AAR 同类冲突——桌面测试面归 :core 自持，Android 运行时独用 AAR
        exclude(group = "net.java.dev.jna", module = "jna")
    }

    // goodhub-mcp 本地插件 SDK（:plugin-core，AIDL 语义 IMcpChannel/IMcpCallback + 基类 onBind
    // 由此承载；版本与 Flutter 侧同源 = goodhub-local-plugin #6）。传输面走 SDK 基类
    // （handleJsonRpc/onHostCallback/onHostAnswerReverse 三接管口），工具派发保持 :core
    // ToolRegistry（自有 @McpTool 经 handleJsonRpc 路由）——SDK 自带 @McpTool 反射派发器
    // 不启用（Flutter 侧同款接管模式，thirdconnect 契约面经 SDK 冻结）。
    implementation("com.zzh.goodhub.mcp:goodhub-mcp-plugin-core:0.6.1")

    // T4.3b3 同介质采集端点：debug 桥原生库（协议契约与 Flutter 版桥一致，mavenLocal 0.5.7）。
    // 仅 debug 编译面（release 变体 DebugBridgeWiring 空实现，库不进生产产物）。
    debugImplementation("com.appdebugbridge:app-debug-bridge:0.5.7")
    // 桥 Compose 语义树投影（SemanticsNode → DebugNode）：ui-tree/uiContains 观测面数据源。
    // 0.5.1 补多窗口语义采集+焦点投影（ToggleableState → checked/toggleState 自 0.5.0 起），与主桥 0.5.7 同批
    debugImplementation("com.appdebugbridge:app-debug-bridge-compose:0.5.1")

    // 版本取 goodTools 本机已缓存组合（compose-bom 2024.12.01 / activity-compose 1.9.3）。
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // AnimatedSwitcher/together 在 animation 模块（material3 仅传递 animation-core）
    implementation("androidx.compose.animation:animation")
    // 播放器（T4.10：just_audio/video_player 对位 = media3 ExoPlayer；本机缓存 1.5.1
    // 与 compose-bom 2024.12.01 同代基线；流回调三件套教训见 lessons【Flutter】）
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-common:1.5.1")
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

    // ── 相机直拍（T4.13 自建拍摄页 note_video_capture 对位；CameraX 1.4.x 与
    // compose-bom 2024.12.01 同代基线。FLutter camera 插件摘除）──
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-video:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")

    // ── UI 渲染依赖（T4.1；评估 §5 收口：flutter_svg→Coil svg）──
    // JNA Android 变体（AAR 内含 libjnidispatch.so 全 ABI；:core 的 jar 变体仅桌面测试面——
    // jar 资源式 so 在 Android classpath 不可读，真机 UnsatisfiedLinkError，T4.1d 实录）
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    // 注释文件存取 JSON 解析（Stores.kt AnnotationStore；:core 同源 gson 版本）
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    // 数学公式渲染（T4.8 PoC；评估 §5.1③ 首选线 noties fork，Maven Central 0.1.0 在架实证；
    // 终判=覆盖度+时延真机 PoC→结论回写评估，失败降级=等宽源码，MathEngine.ENABLED 开关）
    implementation("ru.noties:jlatexmath-android:0.1.0")
    // Material 全量图标集（类型图标/错误图标对账刚需；R8 按常量引用裁剪）
    implementation("androidx.compose.material:material-icons-extended")

    // 仪器化测试（T2.7 真机实证）：MLKit 引擎逐个过真机
    testImplementation("junit:junit:4.13.2")
    // McpHttpServerBodyTest 经 DriverManager 起 sqlite JDBC 连接（:core 同款测试驱动，
    // T1.1 裁决口径）；2026-12-16 T4.9 退役时误随临时复现组一并移除，致 :app:test 红——补回。
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.0")
    // perf 基准面（perf-tuning T1.2）：list_items → previewOf 走 rich_text JNA 直连——
    // :app 单测 classpath 需桌面 jar 变体供 libjnidispatch.so（主运行时仍独用 AAR，
    // 上方 exclude 口径不变）；原生库查找注入见下方 tasks.withType<Test> 块（:core 同款）
    testImplementation("net.java.dev.jna:jna:5.17.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    // Compose UI instrumented 测试（composer 尾段滚动手感回归；同 BOM 缓存组合）
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.compose.ui:ui-test-manifest")
    // coroutines-test 的服务文件会遮蔽 app APK 的 AndroidExceptionPreHandler 条目
    // （ServiceLoader 报 "Exception handler was not found"）——显式合并进测试 APK
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // ExceptionCollectorAsService 须在 app 侧 classloader 可见（插桩 app APK 资源优先、
    // 测试 APK 类对其不可见）。debug-only 不进 release 产物——**services 注册文件必须
    // 随依赖同变体落 src/debug/resources**：曾放 main 源集，悬空 test provider 随资源进
    // release 包，未捕获协程异常走到 CoroutineExceptionHandlerImplKt.<clinit> 时
    // ServiceLoader 迭代到不存在的类即 ServiceConfigurationError 崩（2026-12-27 模拟器
    // 实证：速记「保存」后闪退）；release 回落 kotlinx-coroutines-android AAR 自带条目。
    // 回归钉 = CoroutineServicesResourceTest
    debugImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test-jvm:1.10.2")
    // 夹具生成：QR 码位图（test-only，不入产物）
    androidTestImplementation("com.google.zxing:core:3.5.3")

    // ── sherpa-onnx ASR（T2.8）：官方 release AAR，与 Dart 插件同引擎同版本 1.13.8 ──
    // AAR 不入仓（native/.gitignore libs/）；获取令见 goodshare-native-workflow skill。
    implementation(files("../libs/sherpa-onnx-1.13.8.aar"))
}
