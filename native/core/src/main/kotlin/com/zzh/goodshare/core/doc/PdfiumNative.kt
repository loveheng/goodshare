package com.zzh.goodshare.core.doc

import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.io.File

/** pdfium 原生核心 JNA 直连（T2.6，评估 §5.1 选型①：与 Flutter 侧 pdfrx 同一 pdfium 引擎，提取语义零漂移）。
 *
 *  库查找序：① 环境变量 `PDFIUM_LIB`（绝对路径覆盖）② 库名直查（jniLibs/系统搜索路径，JNA 走
 *  jna.library.path）③ 仓内 pdfrx native-assets 缓存（`.dart_tool/hooks_runner/shared/pdfium_dart/`
 *  下按版本目录前缀匹配 + `build/native_assets/linux/`——Flutter 测试环境已由 pdfrx 钩子备好，
 *  同引擎同版本）④ fail-closed 报错指引。真机面（android-arm64）随 T2.7/E5 装包。 */
object PdfiumNative {

    private val lib: NativeLibrary by lazy { loadLibrary() }

    private fun loadLibrary(): NativeLibrary {
        val envPath = System.getenv("PDFIUM_LIB")
        if (!envPath.isNullOrEmpty()) return NativeLibrary.getInstance(envPath)
        try {
            return NativeLibrary.getInstance("pdfium")
        } catch (_: UnsatisfiedLinkError) {
            // 落到仓内 pdfrx native-assets 缓存兜底
        }
        for (candidate in cacheCandidates()) {
            if (candidate.isFile) return NativeLibrary.getInstance(candidate.absolutePath)
        }
        throw IllegalStateException(
            "libpdfium.so 不可得（pdfrx 同源引擎）：设 PDFIUM_LIB 指向 .so 绝对路径，或将其放入 jna.library.path；" +
                "开发机可跑一次 flutter test/build 由 pdfrx 钩子自动备好 linux-x64 产物"
        )
    }

    private fun cacheCandidates(): List<File> {
        val dir = System.getProperty("user.dir") ?: return emptyList()
        val repoRoot = File(dir).resolve("../../").canonicalFile // native/core → 仓根
        val hooks = repoRoot.resolve(".dart_tool/hooks_runner/shared/pdfium_dart/build")
        val out = mutableListOf<File>()
        hooks.listFiles()?.sortedDescending()?.forEach { v ->
            out.add(v.resolve("linux-x64/libpdfium.so"))
        }
        out.add(repoRoot.resolve("build/native_assets/linux/libpdfium.so"))
        return out
    }

    /** 原生库是否可达；供依赖真提取的测试在无 pdfium 环境下降级跳过，生产路径仍走 fail-closed。 */
    fun isAvailable(): Boolean = try {
        lib
        true
    } catch (_: IllegalStateException) {
        false
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private fun fn(name: String) = lib.getFunction(name)

    private fun strPtr(s: String): Pointer {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val mem = com.sun.jna.Memory(bytes.size.toLong() + 1)
        mem.write(0, bytes, 0, bytes.size)
        mem.setByte(bytes.size.toLong(), 0)
        return mem
    }

    fun initLibrary() {
        fn("FPDF_InitLibrary").invoke(Void.TYPE, arrayOf<Any>())
    }

    fun destroyLibrary() {
        fn("FPDF_DestroyLibrary").invoke(Void.TYPE, arrayOf<Any>())
    }

    /** 打开 PDF 文档；失败返回 null（密码恒 null——app 场景不支持加密 PDF，与 Dart openFile 同径）。 */
    fun loadDocument(path: String): Pointer? {
        val input = strPtr(path)
        val password = com.sun.jna.Memory(1)
        password.setByte(0, 0)
        val doc = fn("FPDF_LoadDocument").invoke(Pointer::class.java, arrayOf<Any>(input, password)) as Pointer?
        return doc
    }

    fun closeDocument(doc: Pointer) {
        fn("FPDF_CloseDocument").invoke(Void.TYPE, arrayOf<Any>(doc))
    }

    fun pageCount(doc: Pointer): Int =
        fn("FPDF_GetPageCount").invoke(Int::class.java, arrayOf<Any>(doc)) as Int

    fun loadPage(doc: Pointer, index: Int): Pointer =
        fn("FPDF_LoadPage").invoke(Pointer::class.java, arrayOf<Any>(doc, index)) as Pointer

    fun closePage(page: Pointer) {
        fn("FPDF_ClosePage").invoke(Void.TYPE, arrayOf<Any>(page))
    }

    fun textLoadPage(page: Pointer): Pointer =
        fn("FPDFText_LoadPage").invoke(Pointer::class.java, arrayOf<Any>(page)) as Pointer

    fun textClosePage(textPage: Pointer) {
        fn("FPDFText_ClosePage").invoke(Void.TYPE, arrayOf<Any>(textPage))
    }

    fun textCountChars(textPage: Pointer): Int =
        fn("FPDFText_CountChars").invoke(Int::class.java, arrayOf<Any>(textPage)) as Int

    /** 逐字符提取（pdfrx loadText 同款口径：FPDFText_GetUnicode 循环，非批量 GetText——
     *  保证与 Flutter 侧文本装配逐位一致，含 \r\n 等控制码原样保留）。 */
    fun textChars(textPage: Pointer): String {
        val fn = fn("FPDFText_GetUnicode")
        val count = fn("FPDFText_CountChars").invoke(Int::class.java, arrayOf<Any>(textPage)) as Int
        val units = CharArray(count)
        for (i in 0 until count) {
            units[i] = (fn.invoke(Int::class.java, arrayOf<Any>(textPage, i)) as Int).toChar()
        }
        return String(units)
    }
}
