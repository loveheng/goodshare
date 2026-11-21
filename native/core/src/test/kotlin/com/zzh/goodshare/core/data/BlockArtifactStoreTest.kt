package com.zzh.goodshare.core.data

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** 块附件通道数据层护栏（test/block_artifacts_test.dart 数据层组 7 例镜像，T1.8；
 *  block-artifact-workflow.md 收尾批次 3：删盘/级联/路径寻址/多块隔离）。
 *  WorkflowSpec 纯函数组归 E2（ai/workflow.dart 域），对账清单另注。 */
class BlockArtifactStoreTest {

    private fun newPair(): Pair<Repository, Connection> {
        val path = Files.createTempFile("block_art_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    private fun textArt(kind: String, text: String) =
        BlockArtifactInput(kind, text = text, metaJson = "{\"cues\":2}")

    @Test
    fun `upsertAll 落库加 get listForItem 读回 一步双产物`() {
        val (repo, _) = newPair()
        val item = repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "看这个 local://v1.mp4", createdAt = 1))
        val tmp = Files.createTempDirectory("block_art")
        tmp.toFile().deleteOnExit()
        repo.blockArtifacts.upsertAll(
            item.id!!, "local://v1.mp4", listOf(
                textArt(BlockArtifactKind.TRANSCRIPT, "第一句\n第二句"),
                BlockArtifactInput(BlockArtifactKind.SUBTITLE, text = "第一句", filePath = "${tmp.toAbsolutePath()}/v1.srt"),
            ),
        )
        val tr = repo.blockArtifacts.get(item.id, "local://v1.mp4", BlockArtifactKind.TRANSCRIPT)
        assertEquals("第一句\n第二句", tr?.text)
        val arts = repo.blockArtifacts.listForItem(item.id, blockKey = "local://v1.mp4")
        assertTrue(arts.map { a -> a.kind }.containsAll(listOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE)))
    }

    @Test
    fun `upsertAll 覆盖语义 重跑重算 同 key 同 kind 顶替不重复`() {
        val (repo, _) = newPair()
        val item = repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 1))
        val key = "local://v1.mp4"
        repo.blockArtifacts.upsertAll(item.id!!, key, listOf(textArt(BlockArtifactKind.TRANSCRIPT, "旧文本")))
        repo.blockArtifacts.upsertAll(item.id, key, listOf(textArt(BlockArtifactKind.TRANSCRIPT, "新文本")))
        val arts = repo.blockArtifacts.listForItem(item.id, blockKey = key)
        assertEquals(1, arts.count { a -> a.kind == BlockArtifactKind.TRANSCRIPT })
        assertEquals("新文本", arts.first().text)
    }

    @Test
    fun `deleteBlock 删行加文件产物删盘 删行必删盘 纪律7`() {
        val (repo, _) = newPair()
        val item = repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 1))
        val key = "local://v1.mp4"
        val f = Files.createTempFile("v1", ".srt")
        Files.write(f, "WEBVTT".toByteArray())
        repo.blockArtifacts.upsertAll(
            item.id!!, key, listOf(
                textArt(BlockArtifactKind.TRANSCRIPT, "文本"),
                BlockArtifactInput(BlockArtifactKind.SUBTITLE, text = "字幕", filePath = f.toString()),
            ),
        )
        assertTrue(Files.exists(f))
        repo.blockArtifacts.deleteBlock(item.id, key)
        // 表行清零
        assertTrue(repo.blockArtifacts.listForItem(item.id, blockKey = key).isEmpty())
        // fileBacked 物理文件联动删除；text 产物无文件不受影响
        assertFalse(Files.exists(f), "字幕文件删行必删盘（纪律 7）")
    }

    @Test
    fun `deleteKinds 仅删指定 kind 转写重跑即重算 其他 kind 不连坐`() {
        val (repo, _) = newPair()
        val item = repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 1))
        val key = "local://v1.mp4"
        val f = Files.createTempFile("v1", ".srt")
        Files.write(f, "WEBVTT".toByteArray())
        repo.blockArtifacts.upsertAll(
            item.id!!, key, listOf(
                textArt(BlockArtifactKind.TRANSCRIPT, "旧转写"),
                BlockArtifactInput(BlockArtifactKind.SUBTITLE, text = "旧字幕", filePath = f.toString()),
                BlockArtifactInput(BlockArtifactKind.AUDIO_FILE, filePath = "$f.m4a"),
            ),
        )
        repo.blockArtifacts.deleteKinds(item.id, key, listOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE))
        val rest = repo.blockArtifacts.listForItem(item.id, blockKey = key)
        assertEquals(listOf(BlockArtifactKind.AUDIO_FILE), rest.map { a -> a.kind })
        assertFalse(Files.exists(f), "被清 kind 的 file 产物删行必删盘")
        // 空清单不触碰
        repo.blockArtifacts.deleteKinds(item.id, key, emptyList())
        assertTrue(repo.blockArtifacts.listForItem(item.id, blockKey = key).isNotEmpty())
    }

    @Test
    fun `重复媒体引用共享产物 删 A 块不动 B 块 路径寻址红利`() {
        val (repo, _) = newPair()
        val item = repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 1))
        val key = "local://v1.mp4"
        val f = Files.createTempFile("shared", ".srt")
        Files.write(f, "WEBVTT".toByteArray())
        // 两行正文引用同一 url → 同一 blockKey 合法共享（拍板：不搞 #1 序号）
        repo.blockArtifacts.upsertAll(item.id!!, key, listOf(textArt(BlockArtifactKind.TRANSCRIPT, "共享文本")))
        // B 块挂文件产物；删 A 块时 B 块的表行与物理文件都必须完好
        repo.blockArtifacts.upsertAll(item.id, "$key#2", listOf(
            BlockArtifactInput(BlockArtifactKind.SUBTITLE, text = "另一块", filePath = f.toString()),
        ))
        repo.blockArtifacts.deleteBlock(item.id, key)
        val rest = repo.blockArtifacts.listForItem(item.id)
        assertTrue(rest.map { a -> a.blockKey }.contains("$key#2"))
        assertTrue(Files.exists(f), "删 A 块不得误删 B 块正在引用的物理文件")
    }

    @Test
    fun `clearForItem 级联清零 恢复即清口径`() {
        val (repo, _) = newPair()
        val item = repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 1))
        repo.blockArtifacts.upsertAll(item.id!!, "local://v1.mp4", listOf(textArt(BlockArtifactKind.TRANSCRIPT, "t")))
        repo.blockArtifacts.clearForItem(item.id)
        assertTrue(repo.blockArtifacts.listForItem(item.id).isEmpty())
    }

    @Test
    fun `多块互相隔离 删 A 块不误删 B 块物理文件 碰撞修复回归`() {
        val (repo, _) = newPair()
        val item = repo.add(InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 1))
        val fa = Files.createTempFile("a", ".srt")
        val fb = Files.createTempFile("b", ".srt")
        Files.write(fa, "WEBVTT".toByteArray())
        Files.write(fb, "WEBVTT".toByteArray())
        repo.blockArtifacts.upsertAll(item.id!!, "local://a.mp4", listOf(
            BlockArtifactInput(BlockArtifactKind.SUBTITLE, text = "A", filePath = fa.toString()),
        ))
        repo.blockArtifacts.upsertAll(item.id, "local://b.mp4", listOf(
            BlockArtifactInput(BlockArtifactKind.SUBTITLE, text = "B", filePath = fb.toString()),
        ))
        repo.blockArtifacts.deleteBlock(item.id, "local://a.mp4")
        assertFalse(Files.exists(fa))
        assertTrue(Files.exists(fb), "B 块音轨/字幕文件必须完好")
    }
}
