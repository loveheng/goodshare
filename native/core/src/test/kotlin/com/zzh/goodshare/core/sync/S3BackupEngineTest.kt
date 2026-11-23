package com.zzh.goodshare.core.sync

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * S3 备份引擎镜像（T5.3b，test/s3_backup_test.dart 六例逐字段机械核对 + 收集器工程自证例）：
 * SigV4 签名向量校验（测试侧独立派生签名链）、path-style/key 构造、manifest 编解码与路径消毒、
 * 白名单收集（Vault 排除/行内媒体/四派生目录/纵深防御）。纯引擎路径，不触碰网络。
 */
class S3BackupEngineTest {

    // ── 1. manifest 编解码往返一致，字段缺失时报错不静默 ──

    @Test
    fun `manifest 编解码往返一致 字段缺失时报错不静默`() {
        val m = BackupManifest(
            ts = 1761750000000, schemaVersion = 2, device = null,
            itemCount = 10, vaultExcluded = 2, dbSize = 4096,
            attachments = listOf(BackupAttachment(rel = "shares/a.txt", size = 100, itemId = "x1")),
        )
        val back = BackupManifest.decode(BackupManifest.encode(m))
        assertEquals(1761750000000, back.ts)
        assertEquals(2, back.schemaVersion)
        assertEquals(10, back.itemCount)
        assertEquals(2, back.vaultExcluded)
        assertEquals(4096, back.dbSize)
        assertEquals(1, back.attachments.size)
        assertEquals("shares/a.txt", back.attachments.single().rel)
        assertEquals("x1", back.attachments.single().itemId)

        // 缺字段 → 抛异常（坏清单不可信，拒绝恢复），不默认 0 蒙混
        assertThrows(ManifestFormatException::class.java) {
            BackupManifest.decode("""{"ts":1,"schema_version":1,"item_count":1}""")
        }
    }

    // ── 2. 路径白名单：../ 逃逸、绝对路径、空 rel 一律拒绝 ──

    @Test
    fun `路径白名单 逃逸 绝对路径 空 rel 一律拒绝`() {
        assertTrue(isSafeBackupRel("shares/a/b.txt"))
        assertTrue(isSafeBackupRel("annotations/x.png"))
        assertFalse(isSafeBackupRel("../escape.txt"))
        assertFalse(isSafeBackupRel("a/../../b.txt"))
        assertFalse(isSafeBackupRel("/abs.txt"))
        assertFalse(isSafeBackupRel(""))
        assertFalse(isSafeBackupRel("a/b\u0000.txt"))
    }

    // ── 3. SigV4 签名：固定时间向量对拍（测试侧独立派生签名链） ──

    @Test
    fun `SigV4 签名 固定时间向量对拍`() {
        val client = S3Client(
            endpoint = "https://s3.example.com:9000",
            bucket = "mybucket",
            region = "cn-north-1",
            accessKey = "AKIDEXAMPLE",
            secretKey = "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY",
        )
        val at = Instant.parse("2026-09-29T08:15:30Z")
        val headers = client.signForTest("PUT", "goodshare/manifest.json", utcAt = at)

        // 结构断言：日期格式、scope、SignedHeaders 列表
        val auth = headers["Authorization"]!!
        assertTrue(auth.startsWith("AWS4-HMAC-SHA256 "))
        assertTrue(auth.contains("Credential=AKIDEXAMPLE/20260929/cn-north-1/s3/aws4_request"))
        assertTrue(auth.contains("SignedHeaders=host;x-amz-content-sha256;x-amz-date"))
        assertEquals("20260929T081530Z", headers["x-amz-date"])
        assertEquals("UNSIGNED-PAYLOAD", headers["x-amz-content-sha256"])

        // 值断言：测试侧按 SigV4 规范独立重算签名串与派生链，比对最终 Signature
        val amzDate = "20260929T081530Z"
        val scope = "20260929/cn-north-1/s3/aws4_request"
        // canonical request（与客户端实现同一请求形态：path-style、逐段编码 key）
        val canonical = listOf(
            "PUT",
            "/mybucket/goodshare/manifest.json",
            "",
            "host:s3.example.com:9000\n" +
                "x-amz-content-sha256:UNSIGNED-PAYLOAD\n" +
                "x-amz-date:$amzDate\n",
            "host;x-amz-content-sha256;x-amz-date",
            "UNSIGNED-PAYLOAD",
        ).joinToString("\n")
        fun hex(b: ByteArray): String = b.joinToString("") { String.format("%02x", it) }
        val stringToSign = listOf(
            "AWS4-HMAC-SHA256",
            amzDate,
            scope,
            hex(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(StandardCharsets.UTF_8))),
        ).joinToString("\n")
        fun hmac(k: ByteArray, m: String): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(k, "HmacSHA256"))
            return mac.doFinal(m.toByteArray(StandardCharsets.UTF_8))
        }
        var key = hmac("AWS4wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY".toByteArray(StandardCharsets.UTF_8), "20260929")
        key = hmac(key, "cn-north-1")
        key = hmac(key, "s3")
        key = hmac(key, "aws4_request")
        val expected = hex(hmac(key, stringToSign))
        assertTrue(auth.contains("Signature=$expected"))
    }

    // ── 4. ListObjectsV2 XML 解析：Key/Size 提取 ──

    @Test
    fun `ListObjectsV2 XML 解析 Key Size 提取`() {
        val xml = """
            <ListBucketResult>
            <Contents><Key>goodshare/manifest.json</Key><Size>1024</Size></Contents>
            <Contents><Key>goodshare/db/goodshare.db</Key><Size>0</Size></Contents>
            <Contents><Key>goodshare/attachments/shares/a%20b.txt</Key><Size>7</Size></Contents>
            </ListBucketResult>
        """.trimIndent()
        val objs = S3Client.parseContents(xml)
        assertEquals(3, objs.size)
        assertEquals("goodshare/manifest.json", objs[0].key)
        assertEquals(1024L, objs[0].size)
        assertEquals(0L, objs[1].size)
        assertEquals("goodshare/attachments/shares/a b.txt", objs[2].key)
    }

    // ── 5. computePartSize：默认 16MB，超 10000 片自动放大 ──

    @Test
    fun `computePartSize 默认 16MB 超 10000 片自动放大`() {
        val m16 = 16 * 1024 * 1024
        val exact10000 = 10000L * m16 // 10000 片恰好不超上限的边界
        assertEquals(m16, S3Client.computePartSize(0))
        assertEquals(m16, S3Client.computePartSize(100L * 1024 * 1024), "100MB → 7 片，用默认 16MB")
        assertEquals(m16, S3Client.computePartSize(exact10000), "恰好 10000 片，不放大")
        // 比边界多 1 字节 → 需 10001 片 → 片大小放大
        val big = S3Client.computePartSize(exact10000 + 1)
        assertTrue(big > m16)
        assertTrue(
            (exact10000 + 1 + big - 1) / big <= 10000,
            "放大后总片数必须 ≤10000（S3 硬上限）",
        )
    }

    // ── 6. completeMultipartBody：XML 组装与 ETag 转义 ──

    @Test
    fun `completeMultipartBody XML 组装与 ETag 转义`() {
        val body = S3Client.completeMultipartBody(
            listOf(1 to "\"abc123\"", 2 to "\"d&amp;e<>\""),
        )
        assertTrue(body.startsWith("<CompleteMultipartUpload>"))
        assertTrue(body.contains("<PartNumber>1</PartNumber><ETag>\"abc123\"</ETag>"))
        assertTrue(
            body.contains("<ETag>\"d&amp;amp;e&lt;&gt;\"</ETag>"),
            "ETag 内 XML 特殊字符须转义",
        )
        assertTrue(body.endsWith("</CompleteMultipartUpload>"))
    }

    // ── 7.（工程自证例，非 Dart 镜像）白名单收集：行内媒体/原始附件/四派生目录/Vault 排除/纵深防御 ──

    @Test
    fun `collectBackupFiles 白名单制收集`() {
        val docs = Files.createTempDirectory("backup_docs").toFile()
        docs.deleteOnExit()

        // 造文件：原始附件 / 行内媒体 / 派生目录（普通+Vault）/ 模型目录（白名单外）/ 越界文件
        fun write(rel: String, content: String): File {
            val f = java.io.File(docs, rel)
            f.parentFile.mkdirs()
            f.writeText(content)
            return f
        }
        val att = write("shares/a.jpg", "att-bytes")
        val inline = write("media/x.jpg", "inline-bytes")
        write("annotations/b1.png", "derived-plain")
        write("annotations/b2.png", "derived-vault")
        write("subtitles/c.srt", "sub")
        write("translations/c.zh.srt", "trans")
        write("clip_segments/d.bin", "clip")
        write("models/whatever.bin", "model-must-not-enter")

        val itemA = InboxItem(
            itemType = InboxItem.TYPE_NOTE, createdAt = 1,
            rawContent = "正文", humanMd = "![图](local://media/x.jpg)",
            rawFilePath = att.path, id = "a1",
        )
        // 越界引用型：路径在 docs 外（纵深防御排除）
        val outside = Files.createTempFile("outside", ".txt").toFile()
        outside.deleteOnExit()
        val itemRef = InboxItem(
            itemType = InboxItem.TYPE_VIDEO, createdAt = 2,
            rawContent = "引用型", rawFilePath = outside.path, id = "r1",
        )

        val files = collectBackupFiles(
            items = listOf(itemA, itemRef),
            vaultIds = setOf("b2"),
            docsPath = docs.path,
        )
        val rels = files.map { it.rel }.toSet()

        assertTrue("shares/a.jpg" in rels, "原始附件进备份")
        assertEquals(att.length(), files.first { it.rel == "shares/a.jpg" }.size)
        assertEquals("a1", files.first { it.rel == "shares/a.jpg" }.itemId)
        assertTrue("media/x.jpg" in rels, "行内媒体（human_md local://）进备份")
        assertEquals("a1", files.first { it.rel == "media/x.jpg" }.itemId)
        assertTrue("annotations/b1.png" in rels, "普通派生文件进备份")
        assertEquals("b1", files.first { it.rel == "annotations/b1.png" }.itemId)
        assertTrue("annotations/b2.png" !in rels, "Vault 条目派生文件排除（首段=itemId）")
        assertTrue("subtitles/c.srt" in rels)
        assertTrue("translations/c.zh.srt" in rels)
        assertTrue("clip_segments/d.bin" in rels)
        assertTrue("models/whatever.bin" !in rels, "白名单制：模型目录绝不进备份")
        assertTrue(outside.name !in rels.joinToString(), "引用型（docs 外路径）由纵深防御排除")
        assertTrue(inline.exists())

        // 同 rel 去重：原始附件与行内媒体指向同一文件只收一次
        val dedup = collectBackupFiles(
            items = listOf(
                InboxItem(
                    itemType = InboxItem.TYPE_NOTE, createdAt = 1, rawContent = "正文",
                    humanMd = "![图](local://shares/a.jpg)", rawFilePath = att.path, id = "a1",
                ),
            ),
            vaultIds = emptySet(), docsPath = docs.path,
        )
        assertEquals(1, dedup.count { it.rel == "shares/a.jpg" }, "同 rel 只收一次（收集通道各走各但去重）")
    }
}
