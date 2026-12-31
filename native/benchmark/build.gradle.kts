// 性能基准模块（perf-tuning T1.3，SSOT = docs/design/perf-tuning.md）。
//
// 口径：Macrobenchmark 官方惯例 = com.android.test 测试专用模块，测试类在 androidTest
// 源集（androidTestImplementation 承载 benchmark-macro）。**不挂 androidx.benchmark
// gradle 插件**（BaselineProfile 生成器接线归 T3.1 落地时再评估——插件对 AGP 9 的
// 兼容性未实证，先以库直连形态采数）。benchmark buildType 经 matchingFallbacks 落到
// :app release 变体（R8 + release 签名）——与真机现装包同签名，覆盖装零数据风险；
// FrameTiming/StartupTiming 依赖 app manifest 的 <profileable>（T1.3 已补）。
plugins {
    id("com.android.test")
    // 显式 KGP 载体（2.4.0 与项目同版）：com.android.test 的 AGP9 内置 Kotlin 回落 2.2.0，
    // 读不了 2.4.0 元数据；kotlin-android 已被 AGP9 拒收（实测），改用 compose 插件作
    // KGP 2.4.0 载体（:app 同款间接路径；本模块无 compose 代码，纯 no-op）
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0"
}

android {
    namespace = "com.zzh.goodshare.benchmark"
    compileSdk = 36

    defaultConfig {
        minSdk = 34
        testInstrumentationRunner = "androidx.benchmark.junit4.AndroidBenchmarkRunner"
    }

    signingConfigs {
        create("benchmark") {
            // 测试 APK 签名 = release keystore（与被测 app 同签名）——instrumentation
            // 对非 debuggable target 强校验签名一致（Permission Denial 实测：debug 签名
            // 的 test APK instrument release app 被拒）。env 解析与 :app release 同款。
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
        create("benchmark") {
            isDebuggable = false
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("benchmark")
            // 与 :app benchmark 变体同名匹配（非 R8 对非 R8——混淆对齐检查天然通过）
        }
    }

    targetProjectPath = ":app"
}

dependencies {
    // AGP 9 的 com.android.test 模块无 androidTestImplementation 配置（test 模块本体即
    // 测试面），基准依赖走 implementation；源集在 src/main（AGP9 test 模块口径）
    // compose 插件载体要求 Compose Runtime 在 classpath（无 compose 代码也校验）——
    // 版本取 :app compose-bom 2024.12.01 同代 runtime
    implementation("androidx.compose.runtime:runtime:1.7.6")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
    // AndroidBenchmarkRunner 类真身（macro-junit4 不传递携带，缺失=instrumentation 实例化
    // ClassNotFoundException 实测）
    implementation("androidx.benchmark:benchmark-junit4:1.5.0")
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test:runner:1.6.2")
}
