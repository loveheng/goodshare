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

    // 版本取 goodTools 本机已缓存组合（compose-bom 2024.12.01 / activity-compose 1.9.3）。
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
}
