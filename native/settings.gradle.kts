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

include(":core")
include(":app")
