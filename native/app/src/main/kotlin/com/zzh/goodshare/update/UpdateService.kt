package com.zzh.goodshare.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.zzh.goodshare.wiring.PrefsPort
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 自更新服务（lib/update/update_service.dart 逐字移植；behavior/e4-settings.md §3）：
 * 一个可配置静态源（gitee/github raw、任意静态托管）放 goodshare-update.json，
 * 检查/下载/校验全在此完成。全部阻塞同步（调用方放 IO 线程——lessons【android-http】前置）。
 *
 * 串包防线：清单 applicationId 与本包双侧非空且不等 → 拒检/拒下（sha256 完整性兜底）。
 * 默认更新源：Dart 编译期 --dart-define 注入；原生骨架期缺省空串（KV 手动配置即用，
 * 发布链 release-r2 对位注入随 P5 收口）。
 */
class UpdateService(private val applicationId: String) {

    companion object {
        /** C5 键位逐字（lib/update/update_service.dart）。 */
        const val PREF_SOURCE_URL = "update_source_url"
        const val MANIFEST_FILE_NAME = "goodshare-update.json"
        const val DEFAULT_SOURCE_URL = ""
    }

    /** 当前更新源：用户手动保存值优先，回退编译期内置默认源；null = 未配置。 */
    fun sourceUrl(): String? {
        val saved = PrefsPort.getString(PREF_SOURCE_URL)
        if (!saved.isNullOrEmpty()) return saved
        return DEFAULT_SOURCE_URL.ifEmpty { null }
    }

    /** 保存更新源；空串=清除回默认；非法 scheme 拒。 */
    fun setSourceUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            PrefsPort.putString(PREF_SOURCE_URL, "")
            return
        }
        val scheme = try {
            Uri.parse(trimmed).scheme?.lowercase()
        } catch (e: Exception) {
            null
        }
        if (scheme != "https" && scheme != "http") {
            throw UpdateException("更新源必须是合法的 http(s) URL")
        }
        PrefsPort.putString(PREF_SOURCE_URL, trimmed)
    }

    fun manifestUri(sourceUrl: String): String {
        val base = if (sourceUrl.endsWith("/")) sourceUrl else "$sourceUrl/"
        return "$base$MANIFEST_FILE_NAME"
    }

    /** 拉取最新清单；源未配置/网络异常/清单错/串包均抛 [UpdateException]。 */
    fun check(): UpdateManifest {
        val source = sourceUrl() ?: throw UpdateException("尚未配置更新源")
        val conn = open(manifestUri(source))
        try {
            if (conn.responseCode != 200) {
                throw UpdateException("清单拉取失败：HTTP ${conn.responseCode}")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val manifest = UpdateManifest.parse(body)
            ensureSameApplication(manifest.applicationId)
            return manifest
        } finally {
            conn.disconnect()
        }
    }

    /** 串包防线（拒检/拒下共用）：任一侧缺失放行；双侧非空不等拒（文案逐字）。 */
    private fun ensureSameApplication(declaredApplicationId: String?) {
        if (declaredApplicationId.isNullOrEmpty()) return
        if (declaredApplicationId != applicationId) {
            throw UpdateException(
                "更新源指向其他应用（$declaredApplicationId），与当前应用（$applicationId）不一致，已拒绝；请检查更新源地址",
            )
        }
    }

    /**
     * 流式下载 APK，边下边算 sha256；[expectedSha256] 非空时下载完成即校验（不符删件拒）。
     * 返回落盘文件（documents/updates/update-<ts>.apk）。
     */
    fun downloadApk(
        url: String,
        docsDir: String,
        expectedSha256: String? = null,
        expectedApplicationId: String? = null,
        onProgress: (received: Long, total: Long?) -> Unit = { _, _ -> },
    ): File {
        ensureSameApplication(expectedApplicationId)
        val dir = File(File(docsDir), "updates").apply { mkdirs() }
        val dest = File(dir, "update.apk.part")
        val conn = open(url)
        try {
            if (conn.responseCode != 200) {
                throw UpdateException("APK 下载失败：HTTP ${conn.responseCode}")
            }
            val total = conn.contentLength.takeIf { it > 0 }?.toLong()
            val hasher = MessageDigest.getInstance("SHA-256")
            var received = 0L
            FileOutputStream(dest).use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        hasher.update(buf, 0, n)
                        received += n
                        onProgress(received, total)
                    }
                }
            }
            val digest = hasher.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha256 != null && expectedSha256.lowercase() != digest) {
                dest.delete()
                throw UpdateException("SHA-256 校验失败，安装包可能被篡改或下载不完整")
            }
            val finalFile = File(dir, "update-${System.currentTimeMillis()}.apk")
            if (!dest.renameTo(finalFile)) throw UpdateException("下载异常：落盘改名失败")
            return finalFile
        } catch (e: UpdateException) {
            throw e
        } catch (e: Exception) {
            throw UpdateException("下载异常：$e")
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        // 下载超时档：连接 30s / 读取 5min（安装包 MB 级、慢网源 30s 读取不够）
        val connectTimeoutMs = 30_000
        val readTimeoutMs = 5 * 60_000
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
        }
        return conn
    }
}

/**
 * 拉起系统安装器（Android 8+ 首次引导授权「安装未知应用」；open_filex 对位——
 * FileProvider 自有 authority，files 子路径内 APK）。
 */
fun installApk(context: Context, apk: File) {
    val authority = "${context.packageName}.fileProvider"
    val uri = FileProvider.getUriForFile(context, authority, apk)
    val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}
