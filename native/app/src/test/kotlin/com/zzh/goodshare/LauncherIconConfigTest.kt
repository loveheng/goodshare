package com.zzh.goodshare

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 守住 native 迁移的桌面图标配置：manifest 声明 + 五套密度资源缺一即失败。 */
class LauncherIconConfigTest {

    private val moduleRoot: File = generateSequence(File(".").absoluteFile) { it.parentFile }
        .first { File(it, "src/main/AndroidManifest.xml").isFile }

    @Test
    fun manifestDeclaresLauncherIcon() {
        val manifest = File(moduleRoot, "src/main/AndroidManifest.xml").readText()
        val applicationTag = Regex("""<application\b[^>]*>""", RegexOption.DOT_MATCHES_ALL)
            .find(manifest)?.value ?: error("Manifest 缺少 <application> 节点")
        assertTrue(
            "<application> 必须声明 android:icon=\"@mipmap/ic_launcher\"",
            applicationTag.contains("""android:icon="@mipmap/ic_launcher"""")
        )
    }

    @Test
    fun allLauncherIconDensitiesArePresentAndValid() {
        val expected = linkedMapOf(
            "mdpi" to 48,
            "hdpi" to 72,
            "xhdpi" to 96,
            "xxhdpi" to 144,
            "xxxhdpi" to 192,
        )
        expected.forEach { (density, size) ->
            val icon = File(moduleRoot, "src/main/res/mipmap-$density/ic_launcher.png")
            assertTrue("缺失 $density 启动图标：${icon.path}", icon.isFile)
            val bytes = icon.readBytes()
            assertTrue("$density 图标不是 PNG", bytes.copyOf(8).contentEquals(PNG_MAGIC))
            val (width, height) = pngSize(bytes)
            assertTrue(
                "$density 图标尺寸应为 ${size}x$size，实为 ${width}x$height",
                width == size && height == size
            )
        }
    }

    companion object {
        private val PNG_MAGIC = byteArrayOf(
            0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
            0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte(),
        )

        private fun pngSize(bytes: ByteArray): Pair<Int, Int> {
            require(bytes.size >= 24) { "PNG 头不完整" }
            fun u32(offset: Int) = ((bytes[offset].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)
            return u32(16) to u32(20)
        }
    }
}
