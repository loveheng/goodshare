// 依赖仓库：google()（androidx / AGP 产物）+ mavenCentral()（kotlin-stdlib / JUnit 5）。
// pluginManagement 只解析插件，依赖解析须在此 allprojects 声明——独立零 Flutter 工程三坑①
// （goodTools native-migration lesson：「Cannot resolve kotlin-stdlib ... no repositories are defined」）。
allprojects {
    repositories {
        google()
        mavenCentral()
    }
}

// 注（perf-tuning T1.3 实录）：com.android.test 模块若无显式 KGP 插件，AGP 9 内置 Kotlin
// 回落 2.2.0，读不了项目 2.4.0 stdlib/app 类元数据；buildscript classpath 钉 KGP 2.4.0
// 会与内置机制冲突（KotlinAndroidTarget 装配失败，:app 直接挂）——sanctioned 口径见
// :benchmark/build.gradle.kts 的显式 kotlin-android 挂载。
