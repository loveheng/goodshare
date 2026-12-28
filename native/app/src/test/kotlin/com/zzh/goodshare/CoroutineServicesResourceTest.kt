package com.zzh.goodshare

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 守住 CoroutineExceptionHandler services 文件的变体作用域（2026-12-27 release 保存后闪退）：
 *
 * 11-29 仪表化测试接线把手工合并版 services 文件放进 **main 源集**，其中
 * `kotlinx.coroutines.test.internal.ExceptionCollectorAsService`（coroutines-test 测试类，
 * 仅 debugImplementation）随资源进了 release 包。release 里该类不存在 → 任何未捕获
 * 协程异常走到 CoroutineExceptionHandlerImplKt.<clinit> 时 ServiceLoader 迭代到悬空
 * provider 条目 → ServiceConfigurationError → NoClassDefFoundError 即崩
 * （模拟器实证：速记「保存」后崩溃，栈 Provider ...ExceptionCollectorAsService not found）。
 *
 * 契约：
 * 1. main 源集**不得**携带 coroutines-test provider（release 回落到
 *    kotlinx-coroutines-android AAR 自带条目，与 11-23 前形态一致）；
 * 2. debug 源集保留双条目手工合并版（AndroidExceptionPreHandler +
 *    ExceptionCollectorAsService）——插桩运行时 ExceptionCollector 须在
 *    app 侧 classloader 可注册（测试 APK 类对 app ServiceLoader 不可见）。
 */
class CoroutineServicesResourceTest {

    private val moduleRoot: File = generateSequence(File(".").absoluteFile) { it.parentFile }
        .first { File(it, "src/main/AndroidManifest.xml").isFile }

    private val serviceName = "META-INF/services/kotlinx.coroutines.CoroutineExceptionHandler"
    private val testProvider = "kotlinx.coroutines.test.internal.ExceptionCollectorAsService"
    private val androidProvider = "kotlinx.coroutines.android.AndroidExceptionPreHandler"

    @Test
    fun mainVariantMustNotShipTestProvider() {
        val main = File(moduleRoot, "src/main/resources/$serviceName")
        if (!main.isFile) return // 已移除 = release 完全回落 AAR 条目，契约成立
        assertFalse(
            "main 源集 services 不得引用 coroutines-test provider（release 无此类，" +
                "未捕获协程异常处理即 ServiceConfigurationError 崩溃）：$main",
            main.readText().contains(testProvider)
        )
    }

    @Test
    fun debugVariantKeepsMergedRegistrationForInstrumentation() {
        val debug = File(moduleRoot, "src/debug/resources/$serviceName")
        assertTrue(
            "debug 源集须保留双条目 services 文件（插桩 ExceptionCollector 注册依赖）：" +
                "${debug.path}",
            debug.isFile
        )
        val text = debug.readText()
        assertTrue("debug 条目缺 AndroidExceptionPreHandler（防遮蔽 AAR 条目回归）", text.contains(androidProvider))
        assertTrue("debug 条目缺 ExceptionCollectorAsService（插桩测试类注册）", text.contains(testProvider))
    }
}
