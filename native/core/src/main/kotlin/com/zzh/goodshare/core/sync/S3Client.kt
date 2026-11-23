package com.zzh.goodshare.core.sync

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * S3 薄封装（T5.3b 备份批，lib/sync/s3_client.dart 直译；设计 docs/design/s3-backup.md）。
 *
 * 零新依赖拍板对位：SigV4 手写签名用 JDK 自带 MessageDigest/Mac（对位 crypto 包），
 * HTTP 走 HttpURLConnection（对位 dio）。仅实现备份/恢复所需子集：
 * PutObject / GetObject / HeadObject / ListObjectsV2 / DeleteObject。
 *
 * path-style（`https://<endpoint>/<bucket>/<key>`）：兼容 MinIO/群晖/威联通自建
 * 与一切 S3 兼容服务（R2/B2/OSS 均支持）；AWS 新区 virtual-host 风格不覆盖（无需求）。
 * 签名规范：AWS Signature Version 4（payload 以 UNSIGNED-PAYLOAD 走
 * `x-amz-content-sha256` 头，流式上传免预读整文件）。
 */
class S3Client(
    endpoint: String,
    val bucket: String,
    val region: String = "us-east-1",
    private val accessKey: String,
    private val secretKey: String,
) {

    companion object {
        /** 备份包固定根（远端 key 前缀）。 */
        const val BACKUP_ROOT = "goodshare"

        /** Multipart 切换阈值：超过则走分片上传（大文件中断只重传单片）。 */
        const val MULTIPART_THRESHOLD: Long = 100L * 1024 * 1024 // 100MB

        private val INVISIBLE = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\uFEFF]")
        private val XML_CODE = Regex("<Code>([^<]+)</Code>")
        private val XML_MESSAGE = Regex("<Message>([^<]+)</Message>")
        private val XML_UPLOAD_ID = Regex("<UploadId>([^<]+)</UploadId>")
        private val XML_NEXT_TOKEN = Regex("<NextContinuationToken>([^<]+)</NextContinuationToken>")
        private val XML_CONTENTS = Regex("<Contents>(.*?)</Contents>", RegexOption.DOT_MATCHES_ALL)
        private val XML_KEY = Regex("<Key>([^<]+)</Key>")
        private val XML_SIZE = Regex("<Size>(\\d+)</Size>")

        /** Dart Uri.encodeComponent（JS encodeURIComponent 口径）对位：unreserved 不转义。 */
        internal fun encodeComponent(s: String): String {
            val sb = StringBuilder()
            for (b in s.toByteArray(StandardCharsets.UTF_8)) {
                val c = b.toInt() and 0xFF
                if (c in 'A'.code..'Z'.code || c in 'a'.code..'z'.code || c in '0'.code..'9'.code ||
                    c == '-'.code || c == '_'.code || c == '.'.code || c == '!'.code ||
                    c == '~'.code || c == '*'.code || c == '\''.code || c == '('.code || c == ')'.code
                ) {
                    sb.append(c.toChar())
                } else {
                    sb.append('%').append(String.format("%02X", c))
                }
            }
            return sb.toString()
        }

        /** CompleteMultipartUpload 请求体（纯函数，可单测）。 */
        fun completeMultipartBody(parts: List<Pair<Int, String>>): String {
            val b = StringBuilder("<CompleteMultipartUpload>")
            for ((n, etag) in parts) {
                b.append("<Part><PartNumber>$n</PartNumber><ETag>${xmlEscape(etag)}</ETag></Part>")
            }
            b.append("</CompleteMultipartUpload>")
            return b.toString()
        }

        private fun xmlEscape(s: String) =
            s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

        /**
         * 计算分片大小（纯函数，可单测）：目标 16MB/片，但保证总片数 ≤10000
         * （S3 硬上限，超过即整个 upload 被拒）——如 200GB 文件自动放大到 ~20MB/片。
         */
        fun computePartSize(totalBytes: Long): Int {
            val target = 16 * 1024 * 1024
            if (totalBytes <= 0) return target
            val byCount = (((totalBytes + 10000 - 1) / 10000)).toInt() // 不超 10000 片的最小片大小
            return if (byCount > target) byCount else target
        }

        /** ListObjectsV2 `<Contents>` 解析（零 xml 依赖：Key/Size 逐块正则）。 */
        internal fun parseContents(xml: String): List<S3Object> {
            val out = mutableListOf<S3Object>()
            for (m in XML_CONTENTS.findAll(xml)) {
                val block = m.groupValues[1]
                val key = XML_KEY.find(block)?.groupValues?.get(1) ?: continue
                if (key.isEmpty()) continue
                val size = XML_SIZE.find(block)?.groupValues?.get(1)?.toLongOrNull()
                out.add(S3Object(key = decodeComponent(key), size = size))
            }
            return out
        }

        internal fun decodeComponent(s: String): String {
            val bytes = mutableListOf<Byte>()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '%' && i + 2 < s.length) {
                    val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (v != null) {
                        bytes.add(v.toByte())
                        i += 3
                        continue
                    }
                }
                // 字面字符按 UTF-8 追加（S3 list 响应 Key 一般已是 ASCII 编码串，此为兜底）
                bytes.addAll(c.toString().toByteArray(StandardCharsets.UTF_8).toList())
                i++
            }
            return String(bytes.toByteArray(), StandardCharsets.UTF_8)
        }
    }

    private val base: URI

    init {
        val raw = endpoint.trim()
        // 零宽/不可见字符会混进 host（解析器不报错），粘粘贴输入常见——先于解析显式拒绝
        // （保形注记：Dart 侧该检查在解析成功后，此处前移使「合法 URL 混入不可见字符」仍给专属文案）
        if (INVISIBLE.containsMatchIn(raw)) {
            throw S3Exception(S3ErrorKind.PROTOCOL, "endpoint 含不可见字符（复制粘贴混入），请手动重新输入")
        }
        val u: URI = try {
            URI(raw)
        } catch (e: Exception) {
            // 全角字母等非法 scheme 会让解析直接炸，给可读文案
            throw S3Exception(S3ErrorKind.PROTOCOL, "endpoint 格式不正确（示例：https://s3.example.com:9000）")
        }
        if ((u.scheme != "http" && u.scheme != "https") || u.host.isNullOrEmpty()) {
            throw S3Exception(S3ErrorKind.PROTOCOL, "仅支持 http/https 的 S3 endpoint")
        }
        var path = u.path ?: ""
        if (path.endsWith("/")) path = path.substring(0, path.length - 1)
        base = URI(u.scheme, u.userInfo, u.host, u.port, path, null, null)
    }

    /** object key → 请求规范（已编码 path + query 串，签名与请求共用）。 */
    private data class Req(val url: URL, val path: String, val query: String, val hostHeader: String)

    private fun req(key: String, query: Map<String, String>? = null): Req {
        val encodedKey = key.split('/')
            .filter { it.isNotEmpty() }
            .joinToString("/") { encodeComponent(it) }
        val q = query?.entries?.joinToString("&") {
            "${encodeComponent(it.key)}=${encodeComponent(it.value)}"
        } ?: ""
        val path = "${base.path}/$bucket" + if (encodedKey.isEmpty()) "" else "/$encodedKey"
        val urlStr = "${base.scheme}://${base.authority}$path" + if (q.isEmpty()) "" else "?$q"
        val portPart = if (base.port != -1) ":${base.port}" else ""
        return Req(URL(urlStr), path, q, base.host + portPart)
    }

    // ---- SigV4 签名 ----

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { String.format("%02x", it) }

    private fun hmac(key: ByteArray, msg: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(msg.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sha256Hex(s: String): String =
        hex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray(StandardCharsets.UTF_8)))

    /** SigV4 待签名请求规范（UNSIGNED-PAYLOAD，正文不参与哈希）。 */
    private fun canonicalRequest(method: String, path: String, query: String, headers: Map<String, String>): String {
        // canonical query：已编码后按 key 排序重组
        var q = ""
        if (query.isNotEmpty()) {
            val pairs = query.split('&').filter { it.isNotEmpty() }.map { p ->
                val idx = p.indexOf('=')
                if (idx >= 0) listOf(p.substring(0, idx), p.substring(idx + 1)) else listOf(p, "")
            }
            pairs.sortedWith(compareBy({ it[0] }, { it[1] }))
            q = pairs.joinToString("&") { "${it[0]}=${it[1]}" }
        }
        // canonical headers：全部小写、按名排序、值 trim
        val names = headers.keys.map { it.lowercase() }.sorted()
        val canonicalHeaders = names.joinToString("") { n ->
            val v = headers.entries.first { it.key.lowercase() == n }.value.trim()
            "$n:$v\n"
        }
        val signedHeaders = names.joinToString(";")
        return listOf(method, path, q, canonicalHeaders, signedHeaders, "UNSIGNED-PAYLOAD").joinToString("\n")
    }

    /** 签名（[at] 测试缝：固定时间向量对拍用，生产传 null 走系统时钟）。 */
    private fun sign(method: String, r: Req, at: java.time.Instant? = null): MutableMap<String, String> {
        val now = at ?: java.time.Instant.now()
        val amzDate = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(java.time.ZoneOffset.UTC).format(now)
        val dateStamp = amzDate.substring(0, 8)
        val scope = "$dateStamp/$region/s3/aws4_request"

        val headers = linkedMapOf(
            "host" to r.hostHeader,
            "x-amz-content-sha256" to "UNSIGNED-PAYLOAD",
            "x-amz-date" to amzDate,
        )
        val canonical = canonicalRequest(method, r.path, r.query, headers)
        val stringToSign = listOf(
            "AWS4-HMAC-SHA256",
            amzDate,
            scope,
            sha256Hex(canonical),
        ).joinToString("\n")

        var signingKey = hmac("AWS4$secretKey".toByteArray(StandardCharsets.UTF_8), dateStamp)
        signingKey = hmac(signingKey, region)
        signingKey = hmac(signingKey, "s3")
        signingKey = hmac(signingKey, "aws4_request")
        val signature = hex(hmac(signingKey, stringToSign))

        val names = headers.keys.map { it.lowercase() }.sorted()
        headers["Authorization"] =
            "AWS4-HMAC-SHA256 Credential=$accessKey/$scope, SignedHeaders=${names.joinToString(";")}, Signature=$signature"
        return headers
    }

    /** 测试缝：固定时间签名（单测对拍 SigV4 结果；生产路径不受影响）。 */
    fun signForTest(method: String, key: String, utcAt: java.time.Instant): Map<String, String> =
        sign(method, req(key), at = utcAt)

    // ---- HTTP 承载（HttpURLConnection；2xx 外全走错误包装） ----

    private fun open(r: Req, method: String, headers: Map<String, String>): HttpURLConnection {
        val conn = r.url.openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15_000
        // 上传/下载不设读写时限：公网传 GB 级备份耗时正常，断网由 connect 超时与用户取消兜底
        conn.readTimeout = 0
        for ((k, v) in headers) conn.setRequestProperty(k, v)
        return conn
    }

    private fun assertNotCancelled(token: CancelFlag?) {
        if (token?.cancelled == true) throw S3Exception(S3ErrorKind.CANCELLED, "已取消")
    }

    private fun wrap(conn: HttpURLConnection, e: Exception): S3Exception = when (e) {
        is S3Exception -> e
        else -> {
            val s = try {
                conn.responseCode
            } catch (_: Exception) {
                -1
            }
            when {
                s == 401 || s == 403 -> S3Exception(S3ErrorKind.AUTH, "S3 认证失败（AK/SK 错误或无该 bucket 权限）")
                s == 404 || s == 410 -> S3Exception(S3ErrorKind.NOT_FOUND, "远端对象不存在")
                s == 301 -> S3Exception(S3ErrorKind.PROTOCOL, "bucket 位置重定向（region 配置可能不对）")
                s >= 500 -> S3Exception(S3ErrorKind.SERVER, "S3 服务端错误（$s）")
                s > 0 -> {
                    // 4xx（如 R2 的 400）：错误码在响应体 XML 的 <Code>/<Message> 里，必须挖出来给用户
                    val text = try {
                        conn.errorStream?.readBytes()?.toString(StandardCharsets.UTF_8) ?: ""
                    } catch (_: Exception) {
                        ""
                    }
                    val code = XML_CODE.find(text)?.groupValues?.get(1)
                    val msg = XML_MESSAGE.find(text)?.groupValues?.get(1)
                    S3Exception(
                        S3ErrorKind.SERVER,
                        "S3 请求失败（$s${if (code == null) "" else " $code"}）${if (msg == null) "" else "：$msg"}",
                    )
                }
                else -> S3Exception(S3ErrorKind.NETWORK, "网络连接失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    // ---- 对外操作 ----

    /**
     * 连接测试：HeadBucket（认证 + bucket 存在 + 权限一次验证）。
     * HEAD 无响应体；403= 无权限但 AK 可能对——靠状态码区分「bucket 缺失」与「权限不足」。
     */
    fun testConnection(token: CancelFlag? = null) {
        assertNotCancelled(token)
        val r = req("")
        val conn = open(r, "HEAD", sign("HEAD", r))
        try {
            val s = conn.responseCode
            if (s in 200..299) return
            val fake = IOException("http $s")
            if (s == 403) {
                throw S3Exception(S3ErrorKind.AUTH, "S3 拒绝访问（AK/SK 错误，或该凭据无此 bucket 权限）")
            }
            if (s == 404) {
                throw S3Exception(S3ErrorKind.NOT_FOUND, "bucket 不存在（检查 bucket 名与 endpoint）")
            }
            throw wrap(conn, fake)
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }

    /** HeadObject：存在返回大小，不存在返回 null。 */
    fun head(key: String, token: CancelFlag? = null): Long? {
        assertNotCancelled(token)
        val r = req(key)
        val conn = open(r, "HEAD", sign("HEAD", r))
        try {
            val s = conn.responseCode
            if (s in 200..299) {
                val len = conn.getHeaderField("Content-Length") ?: return null
                return len.toLongOrNull()
            }
            if (s == 404 || s == 410) return null
            throw wrap(conn, IOException("http $s"))
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * PutObject：流式上传本地文件（UNSIGNED-PAYLOAD，Content-Length 显式给出）。
     * 文件超过 [MULTIPART_THRESHOLD]（默认 100MB）自动切换 Multipart：
     * 分片独立上传，失败只重传未完成的分片（大视频备份不再整体重传）。
     */
    fun putFile(
        key: String,
        file: File,
        token: CancelFlag? = null,
        onProgress: ((sent: Long, total: Long?) -> Unit)? = null,
    ) {
        val size = file.length()
        if (size > MULTIPART_THRESHOLD) {
            putFileMultipart(key, file, size, token = token, onProgress = onProgress)
            return
        }
        assertNotCancelled(token)
        val r = req(key)
        val headers = sign("PUT", r)
        headers["Content-Length"] = size.toString()
        val conn = open(r, "PUT", headers)
        try {
            conn.setFixedLengthStreamingMode(size)
            conn.doOutput = true
            conn.outputStream.use { out ->
                file.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        assertNotCancelled(token)
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent += n
                        onProgress?.invoke(sent, size)
                    }
                }
            }
            val s = conn.responseCode
            if (s !in 200..299) throw wrap(conn, IOException("http $s"))
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }

    // ---- Multipart Upload（大文件分片上传） ----

    /** CreateMultipartUpload：返回 uploadId（生命周期由调用方经 complete/abort 收口）。 */
    fun createMultipartUpload(key: String, token: CancelFlag? = null): String {
        assertNotCancelled(token)
        val r = req(key, mapOf("uploads" to ""))
        val conn = open(r, "POST", sign("POST", r))
        try {
            val s = conn.responseCode
            if (s !in 200..299) throw wrap(conn, IOException("http $s"))
            val body = conn.inputStream.readBytes().toString(StandardCharsets.UTF_8)
            val id = XML_UPLOAD_ID.find(body)?.groupValues?.get(1)
            if (id.isNullOrEmpty()) {
                throw S3Exception(S3ErrorKind.SERVER, "CreateMultipartUpload 响应缺少 UploadId")
            }
            return id
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }

    /** UploadPart：按 partNumber（1 起）上传一个分片；成功返回该分片 ETag（complete 必需）。 */
    fun uploadPart(
        key: String,
        uploadId: String,
        partNumber: Int,
        bytes: ByteArray,
        token: CancelFlag? = null,
        onProgress: ((sent: Long, total: Long?) -> Unit)? = null,
    ): String {
        assertNotCancelled(token)
        val r = req(key, mapOf("partNumber" to partNumber.toString(), "uploadId" to uploadId))
        val headers = sign("PUT", r)
        headers["Content-Length"] = bytes.size.toString()
        val conn = open(r, "PUT", headers)
        try {
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.doOutput = true
            conn.outputStream.use { out ->
                var sent = 0L
                val total = bytes.size.toLong()
                var i = 0
                while (i < bytes.size) {
                    assertNotCancelled(token)
                    val n = minOf(64 * 1024, bytes.size - i)
                    out.write(bytes, i, n)
                    i += n
                    sent += n
                    onProgress?.invoke(sent, total)
                }
            }
            val s = conn.responseCode
            if (s !in 200..299) throw wrap(conn, IOException("http $s"))
            val etag = conn.getHeaderField("ETag")
            if (etag.isNullOrEmpty()) {
                throw S3Exception(S3ErrorKind.SERVER, "UploadPart($partNumber) 响应缺少 ETag")
            }
            return etag
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }

    /** CompleteMultipartUpload：提交全部分片，服务端原子拼装为完整对象。parts 顺序必须与 partNumber 一致（S3 规范）。 */
    fun completeMultipartUpload(key: String, uploadId: String, parts: List<Pair<Int, String>>, token: CancelFlag? = null) {
        assertNotCancelled(token)
        val r = req(key, mapOf("uploadId" to uploadId))
        val body = completeMultipartBody(parts)
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = sign("POST", r)
        headers["Content-Length"] = bodyBytes.size.toString()
        headers["Content-Type"] = "application/xml"
        val conn = open(r, "POST", headers)
        try {
            conn.setFixedLengthStreamingMode(bodyBytes.size)
            conn.doOutput = true
            conn.outputStream.use { it.write(bodyBytes) }
            val s = conn.responseCode
            if (s !in 200..299) throw wrap(conn, IOException("http $s"))
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }

    /** AbortMultipartUpload：中止并清理已上传分片（幂等：已不存在返回 false）。 */
    fun abortMultipartUpload(key: String, uploadId: String, token: CancelFlag? = null): Boolean {
        assertNotCancelled(token)
        val r = req(key, mapOf("uploadId" to uploadId))
        val conn = open(r, "DELETE", sign("DELETE", r))
        try {
            val s = conn.responseCode
            if (s in 200..299) return true
            if (s == 404 || s == 410) return false
            throw wrap(conn, IOException("http $s"))
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Multipart 上传实现：按固定分片大小切文件，逐片上传后 complete。
     * 每片进度折算到全文件坐标系传给 [onProgress]；失败时 abort 清理已传分片再上抛
     * （若 abort 本身网络失败，残留分片由 S3 生命周期规则或下次重传覆盖，不阻塞报错）。
     */
    private fun putFileMultipart(
        key: String,
        file: File,
        size: Long,
        token: CancelFlag?,
        onProgress: ((sent: Long, total: Long?) -> Unit)?,
    ) {
        val partSize = computePartSize(size).toLong()
        val totalParts = ((size + partSize - 1) / partSize).toInt()
        val uploadId = createMultipartUpload(key, token = token)
        val parts = mutableListOf<Pair<Int, String>>()
        try {
            for (n in 1..totalParts) {
                assertNotCancelled(token)
                val start = (n - 1) * partSize
                val len = if (size - start < partSize) size - start else partSize
                val bytes = ByteArray(len.toInt())
                File(file.path).inputStream().use { input ->
                    input.skipNBytes(start)
                    input.readNBytes(bytes, 0, len.toInt())
                }
                val etag = uploadPart(
                    key, uploadId, n, bytes, token = token,
                    onProgress = onProgress?.let { cb -> { sent, _ -> cb(start + sent, size) } },
                )
                parts.add(n to etag)
            }
            completeMultipartUpload(key, uploadId, parts, token = token)
        } catch (e: Exception) {
            try {
                abortMultipartUpload(key, uploadId, token = token)
            } catch (_: Exception) {
                // abort 失败不阻塞上抛
            }
            throw e
        }
    }

    /** PutObject：字节内容（manifest 等小文件）。 */
    fun put(key: String, data: ByteArray, token: CancelFlag? = null) {
        assertNotCancelled(token)
        val r = req(key)
        val headers = sign("PUT", r)
        headers["Content-Length"] = data.size.toString()
        val conn = open(r, "PUT", headers)
        try {
            conn.setFixedLengthStreamingMode(data.size)
            conn.doOutput = true
            conn.outputStream.use { it.write(data) }
            val s = conn.responseCode
            if (s !in 200..299) throw wrap(conn, IOException("http $s"))
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }

    /** GetObject 下载至 [dest]（流式落盘 + 大小校验防截断 + rename）。[expectedSize] 非空时校验实际大小；[dest] 已存在时调用方需先删除。 */
    fun get(
        key: String,
        dest: File,
        expectedSize: Long? = null,
        token: CancelFlag? = null,
        onProgress: ((received: Long, total: Long?) -> Unit)? = null,
    ): File {
        assertNotCancelled(token)
        val r = req(key)
        val part = File("${dest.path}.part")
        val conn = open(r, "GET", sign("GET", r))
        try {
            val s = conn.responseCode
            if (s !in 200..299) throw wrap(conn, IOException("http $s"))
            val total = conn.contentLengthLong.takeIf { it >= 0 }?.let { it.toLong() }
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var received = 0L
                    while (true) {
                        assertNotCancelled(token)
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        received += n
                        onProgress?.invoke(received, total)
                    }
                }
            }
        } catch (e: Exception) {
            try {
                part.delete()
            } catch (_: Exception) {
                // 主异常优先
            }
            conn.disconnect()
            if (e is S3Exception) throw e
            throw wrap(conn, if (e is IOException) e else IOException(e.message ?: "download failed", e))
        }
        conn.disconnect()
        val size = part.length()
        if (expectedSize != null && size != expectedSize) {
            part.delete()
            throw S3Exception(S3ErrorKind.SERVER, "下载后大小不符（期望 $expectedSize 字节，实际 $size）")
        }
        if (!part.renameTo(dest)) {
            dest.delete()
            if (!part.renameTo(dest)) throw IOException("rename 失败：${part.path}")
        }
        return dest
    }

    /** ListObjectsV2：列出 [prefix] 下全部对象 key（自动翻页，最多 10 页兜底）。返回 (key, size) 列表。 */
    fun list(prefix: String, token: CancelFlag? = null): List<S3Object> {
        val out = mutableListOf<S3Object>()
        var continuation: String? = null
        for (page in 0 until 10) {
            assertNotCancelled(token)
            val query = mutableMapOf("list-type" to "2", "prefix" to prefix)
            continuation?.let { query["continuation-token"] = it }
            val r = req("", query)
            val conn = open(r, "GET", sign("GET", r))
            val xml: String
            try {
                val s = conn.responseCode
                if (s !in 200..299) throw wrap(conn, IOException("http $s"))
                xml = conn.inputStream.readBytes().toString(StandardCharsets.UTF_8)
            } catch (e: IOException) {
                conn.disconnect()
                throw wrap(conn, e)
            }
            conn.disconnect()
            out.addAll(parseContents(xml))
            val next = XML_NEXT_TOKEN.find(xml)?.groupValues?.get(1)
            if (next.isNullOrEmpty()) break
            continuation = next
        }
        return out
    }

    /** DeleteObject：不存在返回 false（幂等，不视为失败）。 */
    fun delete(key: String, token: CancelFlag? = null): Boolean {
        assertNotCancelled(token)
        val r = req(key)
        val conn = open(r, "DELETE", sign("DELETE", r))
        try {
            val s = conn.responseCode
            if (s in 200..299) return true
            if (s == 404 || s == 410) return false
            throw wrap(conn, IOException("http $s"))
        } catch (e: IOException) {
            throw wrap(conn, e)
        } finally {
            conn.disconnect()
        }
    }
}

/** ListObjectsV2 返回的对象条目。 */
data class S3Object(val key: String, val size: Long?)

/** 取消缝（Dio CancelToken 对位）：BackupService 持有，cancel() 置位，传输循环边界检查。 */
class CancelFlag {
    @Volatile
    var cancelled: Boolean = false
}

/** 错误分类：UI 侧按 kind 给可行动文案（项目规约：错误必须可感知）。 */
enum class S3ErrorKind { AUTH, NOT_FOUND, PROTOCOL, NETWORK, SERVER, CANCELLED }

class S3Exception(val kind: S3ErrorKind, override val message: String) : Exception(message) {
    override fun toString(): String = "[s3:${kind.name.lowercase()}] $message"
}
