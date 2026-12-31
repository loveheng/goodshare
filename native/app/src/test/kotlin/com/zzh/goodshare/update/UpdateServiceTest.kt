package com.zzh.goodshare.update

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest

/**
 * 自更新体系 JVM 对账面（镜像 test/update_test.dart 6 例；parity-checklist 第 70 行
 * 「正常链未测」缺口补齐）：清单解析/版本比较/config、非法清单拒、身份比对串包拒、
 * 本地 HttpServer 流式下载 + sha256 正确/错误 + 进度回调。
 *
 * 不测 setSourceUrl/check（依赖 Android SharedPreferences 桩与 Uri.parse，JVM 不可靠）——
 * 这两件的真机面由 T5.1b 更新链 UI 驱动兜底。
 */
class UpdateServiceTest {

    private fun manifest(
        versionCode: Int = 9999,
        versionName: String = "9.9.9",
        apkUrl: String = "http://127.0.0.1/apk.apk",
        sha256: String? = null,
        applicationId: String? = "com.zzh.goodshare",
        minVersionCode: Int? = null,
        changelog: String? = null,
        config: String? = null,
    ): String = buildString {
        append('{')
        append("\"versionCode\":$versionCode,")
        append("\"versionName\":\"$versionName\",")
        append("\"apkUrl\":\"$apkUrl\"")
        if (sha256 != null) append(",\"sha256\":\"$sha256\"")
        if (changelog != null) append(",\"changelog\":\"$changelog\"")
        if (applicationId != null) append(",\"applicationId\":\"$applicationId\"")
        if (minVersionCode != null) append(",\"minVersionCode\":$minVersionCode")
        if (config != null) append(",\"config\":$config")
        append('}')
    }

    private fun sha256Hex(payload: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }

    private fun serveApk(payload: ByteArray, path: String = "/app.apk"): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext(path) { ex ->
            ex.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        server.start()
        return server
    }

    @Test
    fun 清单解析_版本比较_配置热更字段() {
        val m = UpdateManifest.parse(
            manifest(
                minVersionCode = 9000,
                config = """{"announcement":"公告","announcementId":"a1","mcpInstructions":"远程指令","flags":{"x":true},"slogans":{"k":" 口号 "}}""",
            ),
        )
        assertEquals(9999, m.versionCode)
        assertEquals("9.9.9", m.versionName)
        assertEquals(9000, m.minVersionCode)
        assertTrue(m.isNewerThan(8071))
        assertFalse(m.isNewerThan(9999))
        // 强制最低版本：低于 minVersionCode 必须升级；达标/Old清单缺省不强制
        assertTrue(m.isMandatoryFor(8071))
        assertFalse(m.isMandatoryFor(9000))
        assertFalse(m.isMandatoryFor(9999))
        assertEquals("公告", m.config.announcement)
        assertEquals("a1", m.config.announcementId)
        assertEquals("远程指令", m.config.mcpInstructions)
        assertEquals(true, m.config.flags["x"])
        assertEquals(" 口号 ", m.config.slogans?.get("k"))
    }

    @Test
    fun 旧清单缺字段_身份放行() {
        val m = UpdateManifest.parse(manifest(applicationId = null, sha256 = null, changelog = null))
        assertEquals(null, m.applicationId)
        assertEquals(null, m.sha256)
        assertEquals(null, m.minVersionCode)
        assertFalse(m.isMandatoryFor(1))
        assertTrue(m.matchesApplication("com.zzh.goodshare"))
    }

    @Test
    fun 非法清单一律拒() {
        listOf(
            "not json",
            "{}",
            """{"versionCode":"x","versionName":"1","apkUrl":"u"}""",
            """{"versionCode":3.5,"versionName":"1","apkUrl":"u"}""",
            """{"versionCode":1,"apkUrl":"u"}""",
            """{"versionCode":1,"versionName":"1"}""",
            """{"versionCode":1,"versionName":"1","apkUrl":"u","minVersionCode":"x"}""",
            """{"versionCode":1,"versionName":"1","apkUrl":"u","minVersionCode":2.5}""",
        ).forEach { raw ->
            try {
                UpdateManifest.parse(raw)
                fail("应拒: $raw")
            } catch (e: UpdateException) {
                assertTrue(e.message.orEmpty().contains("清单格式错误"))
            }
        }
    }

    @Test
    fun 身份比对_异包名拒() {
        val m = UpdateManifest.parse(manifest(applicationId = "com.other.app"))
        assertFalse(m.matchesApplication("com.zzh.goodshare"))
        assertTrue(m.matchesApplication("com.other.app"))
        assertTrue(m.matchesApplication(null))
    }

    @Test
    fun manifestUri_拼装() {
        val s = UpdateService("com.zzh.goodshare")
        assertEquals("http://x/goodshare-update.json", s.manifestUri("http://x"))
        assertEquals("http://x/goodshare-update.json", s.manifestUri("http://x/"))
    }

    @Test
    fun 本地下载_sha256正确_进度回调() {
        val payload = "APK二进制模拟数据-中文-✅".toByteArray(Charsets.UTF_8)
        val server = serveApk(payload)
        try {
            val dir = Files.createTempDirectory("upd_ok_").toFile().absolutePath
            val progress = mutableListOf<Long>()
            val file = UpdateService("com.zzh.goodshare").downloadApk(
                "http://127.0.0.1:${server.address.port}/app.apk",
                dir,
                expectedSha256 = sha256Hex(payload),
                onProgress = { received, _ -> progress.add(received) },
            )
            assertTrue(file.exists())
            assertEquals(payload.size.toLong(), file.length())
            assertEquals(payload.size.toLong(), progress.last())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun 本地下载_sha256不符_删件拒() {
        val payload = "some apk bytes".toByteArray(Charsets.UTF_8)
        val server = serveApk(payload)
        try {
            val dir = Files.createTempDirectory("upd_bad_").toFile().absolutePath
            try {
                UpdateService("com.zzh.goodshare").downloadApk(
                    "http://127.0.0.1:${server.address.port}/app.apk",
                    dir,
                    expectedSha256 = "0".repeat(64),
                )
                fail("sha256 不符应拒")
            } catch (e: UpdateException) {
                assertTrue(e.message.orEmpty().contains("SHA-256 校验失败"))
            }
            assertFalse("校验失败应删 .part", File(dir, "updates/update.apk.part").exists())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun 下载入口_串包声明不符_拒下() {
        val payload = "apk".toByteArray(Charsets.UTF_8)
        val server = serveApk(payload)
        try {
            val dir = Files.createTempDirectory("upd_reject_").toFile().absolutePath
            try {
                UpdateService("com.zzh.goodshare").downloadApk(
                    "http://127.0.0.1:${server.address.port}/app.apk",
                    dir,
                    expectedApplicationId = "com.other.app",
                )
                fail("串包应拒下")
            } catch (e: UpdateException) {
                assertTrue(e.message.orEmpty().contains("更新源指向其他应用"))
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun 下载入口_旧清单无身份_放行() {
        val payload = "apk".toByteArray(Charsets.UTF_8)
        val server = serveApk(payload)
        try {
            val dir = Files.createTempDirectory("upd_compat_").toFile().absolutePath
            val file = UpdateService("com.zzh.goodshare").downloadApk(
                "http://127.0.0.1:${server.address.port}/app.apk",
                dir,
                expectedApplicationId = null,
            )
            assertTrue(file.exists())
        } finally {
            server.stop(0)
        }
    }
}
