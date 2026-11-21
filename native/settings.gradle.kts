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
        id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
    }
}

rootProject.name = "goodshare-native"

// goodhub-mcp SDK 解析顺序（对齐 Flutter android/build.gradle.kts 同款）：
// ① 本地离线分发件（免认证，同机开发最快；默认 /home/zzh/app/goodhub-mcp-sdk/dist/maven-repo，
//    可用 GOODHUB_MCP_SDK_REPO 环境变量覆盖，如克隆 SDK 仓后指向其 dist/maven-repo）；
// ② mavenLocal()（若曾 publishToMavenLocal 到 ~/.m2/repository）。
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri(System.getenv("GOODHUB_MCP_SDK_REPO") ?: "/home/zzh/app/goodhub-mcp-sdk/dist/maven-repo") }
        mavenLocal()
    }
}

include(":core")
include(":app")
