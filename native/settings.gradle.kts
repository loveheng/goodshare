pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        // 版本取本机已验证组合（goodTools）：Kotlin 2.4.0 + AGP 9.1.0 + Gradle 9.3.1 + Java 21
        id("org.jetbrains.kotlin.jvm") version "2.4.0" apply false
        id("com.android.application") version "9.1.0" apply false
        id("com.android.test") version "9.1.0" apply false
        id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
    }
}

rootProject.name = "goodshare-native"

// goodhub-mcp SDK 解析顺序（2026-12-26 CI 可复现改造）：
// ① GOODHUB_MCP_SDK_REPO 环境变量显式覆盖（同机开发指向 SDK 仓 dist/maven-repo，最快）；
// ② 仓内 vendored 快照 vendor/goodhub-mcp-sdk/maven-repo（免认证、跨机可复现——
//    CI 与无 SDK 本地仓的机器走此路；来源/指纹/维护纪律见该目录 README）；
// ③ mavenLocal()（若曾 publishToMavenLocal 到 ~/.m2/repository）。
// 注：源仓 origin/main 尚落后于已发布 0.6.1（广播式多客户端修复未推送），克隆构建
// 会产出语义不同的旧版——故 vendored 是短期唯一可复现事实源，见 README 切换条件。
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri(System.getenv("GOODHUB_MCP_SDK_REPO") ?: rootProject.projectDir.resolve("../vendor/goodhub-mcp-sdk/maven-repo").absolutePath) }
        mavenLocal()
    }
}

include(":core")
include(":app")
include(":benchmark")
