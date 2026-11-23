plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(21)
}

// rich_text uniffi Kotlin 绑定源集直挂（E4 preview 通道：rt_markdown_to_plain /
// rt_title_to_plain 走 UniFFI 脚手架导出，扁平 C-ABI 桥未覆盖；绑定文件为兄弟仓
// 生成件只读，源集挂载零拷贝防漂移；库装载 sysprop 见 test 块）
sourceSets.main {
    kotlin.srcDir(projectDir.resolve("../../").canonicalFile.resolve("../rich_text/native/rich_text_uniffi/bindings/kotlin"))
}

dependencies {
    // Dart jsonEncode 字节级对齐 codec（T1.3 裁决：gson 2.11.0 + disableHtmlEscaping，
    // goodhub/goodTools 迁移同款先例；Apache-2.0 零传递依赖）
    implementation("com.google.code.gson:gson:2.11.0")

    // 纯 JVM 协程（T4.15 W6-a 消费服务轮询循环：Mirror on_device_service.dart 的
    // suspend 形状；版本取 :app compose 传递链同代缓存件，锁显式声明防版本漂移）
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")

    // rich_text Rust 核心 JNA 直连（T1.7 用户拍板 B：单一事实源零漂移，与 Dart 侧 lib/src/ffi.dart
    // 同一 librich_text_uniffi.so 扁平 C-ABI；运行时库查找序见 RichTextNative.kt）
    implementation("net.java.dev.jna:jna:5.17.0")

    // JUnit 5 的 BOM 是 org.junit:junit-bom，junit-jupiter 是聚合库非 BOM——三坑②
    // （goodTools lesson：platform() 误用聚合库即 variant 不匹配）
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // SQLite 引擎测试驱动（T1.1 裁决：OpenHelper 手写 DDL + sqlite-jdbc，shiguang D4 同款）
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.0")
}

tasks.test {
    useJUnitPlatform()
    // rich_text 原生核心测试期查找（RichTextNative 兜底序 ③ 的构建面等价物）：
    // RICH_TEXT_LIB 环境变量直通；缺省探测兄弟仓 cargo 产物（release 优先，debug 兜底）
    val envSo = System.getenv("RICH_TEXT_LIB")
    val richTextSo = envSo?.takeIf { it.isNotEmpty() }
        ?: listOf("release", "debug")
            .map {
                projectDir.resolve("../../").canonicalFile
                    .resolve("../rich_text/native/rich_text_uniffi/target/$it/librich_text_uniffi.so")
            }
            .firstOrNull { it.isFile }?.absolutePath
    // 同一 .so 双通道供给：env=扁平 C-ABI 直连面；sysprop=uniffi Kotlin 绑定通道（preview 走 rtMarkdownToPlain）
    if (richTextSo != null) {
        environment("RICH_TEXT_LIB", richTextSo)
        systemProperty("uniffi.component.rich_text_uniffi.libraryOverride", richTextSo)
    }
    // pdfium 测试期查找（PdfiumNative 兜底序 ③ 等价物）：PDFIUM_LIB 直通；缺省探测仓内
    // pdfrx native-assets 缓存（与 Flutter 测试同引擎同版本，提取语义零漂移）
    val envPdfium = System.getenv("PDFIUM_LIB")
    if (envPdfium.isNullOrEmpty()) {
        val repoRoot = projectDir.resolve("../../").canonicalFile
        val hooks = repoRoot.resolve(".dart_tool/hooks_runner/shared/pdfium_dart/build")
        val so = hooks.listFiles()?.sortedDescending()
            ?.map { it.resolve("linux-x64/libpdfium.so") }
            ?.firstOrNull { it.isFile }
            ?: repoRoot.resolve("build/native_assets/linux/libpdfium.so").takeIf { it.isFile }
        if (so != null) environment("PDFIUM_LIB", so.absolutePath)
    }
}
