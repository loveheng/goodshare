package com.zzh.goodshare.core.composer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

/** 媒体回收站 + 不变量（composer_media_trash_test 镜像；临时目录实证）。 */
class ComposerDocMediaTest {

    private fun lastText(doc: ComposerDoc): NoteTextSeg = doc.segs.filterIsInstance<NoteTextSeg>().last()

    private fun type(doc: ComposerDoc, seg: NoteTextSeg, s: String) {
        doc.applyTextEdit(seg, TextValue(s, s.length, s.length))
    }

    @Test
    fun `移除媒体入回收站撤销还原重做再入桶`() {
        val tmp = Files.createTempDirectory("t411trash")
        LocalMedia.warm(tmp.toString())
        try {
            val shares = tmp.resolve("shares").also { Files.createDirectories(it) }
            val mediaFile = shares.resolve("a.txt").also { it.toFile().writeText("x") }
            val doc = ComposerDoc(listOf(listOf("t", "")))
            doc.insertMedia(LocalMedia.toLocalUrl(mediaFile.toString()), NoteMediaKind.IMAGE)
            assertEquals(3, doc.segs.size) // 文本 / 媒体 / 尾部文本
            val media = doc.segs[1] as NoteMediaSeg
            doc.removeMedia(media)
            assertEquals(1, doc.segs.size, "相邻文本段合并回一体")
            assertFalse(mediaFile.toFile().exists(), "文件已入回收站（原位不存在）")
            doc.undo()
            assertTrue(mediaFile.toFile().exists(), "撤销移除：文件从回收站还原原位")
            doc.redo()
            assertFalse(mediaFile.toFile().exists(), "重做移除：文件再次入回收站")
            doc.disposeAll()
            assertTrue(doc.segs.filterIsInstance<NoteTextSeg>().isNotEmpty(), "dispose 后段序列不受影响")
        } finally {
            tmp.toFile().deleteRecursively()
            LocalMedia.warm(null)
        }
    }

    @Test
    fun `媒体后恒有文本段不变量`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        doc.insertMedia("local://shares/b.jpg", NoteMediaKind.IMAGE)
        assertTrue(doc.segs.last() is NoteTextSeg, "ensureTrailingText 不变量")
        // 光标拆段：左段文本+媒体+右段文本，焦点落媒体后文本段段首
        val out = doc.consumeOutcome()
        assertEquals(doc.segs[2].let { (it as NoteTextSeg).id }, out?.focusSegId)
        assertEquals(0, out?.focusCaret)
    }

    @Test
    fun `无焦点媒体挂末尾`() {
        val doc = ComposerDoc(listOf(listOf("t", "甲")))
        doc.insertMedia("local://shares/c.m4a", NoteMediaKind.AUDIO, label = "会议")
        val media = doc.segs[1] as NoteMediaSeg
        assertEquals(NoteMediaKind.AUDIO, media.kind)
        assertEquals("会议", media.label)
        assertTrue(doc.segs.last() is NoteTextSeg)
    }
}
