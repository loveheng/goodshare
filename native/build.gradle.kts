// 依赖仓库：google()（androidx / AGP 产物）+ mavenCentral()（kotlin-stdlib / JUnit 5）。
// pluginManagement 只解析插件，依赖解析须在此 allprojects 声明——独立零 Flutter 工程三坑①
// （goodTools native-migration lesson：「Cannot resolve kotlin-stdlib ... no repositories are defined」）。
allprojects {
    repositories {
        google()
        mavenCentral()
    }
}
