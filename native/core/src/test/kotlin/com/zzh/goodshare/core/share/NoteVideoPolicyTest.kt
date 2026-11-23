package com.zzh.goodshare.core.share

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

/** 便签视频门槛策略回归钉（behavior/e4-capture.md §10 四态 + 边界；T4.13）。 */
class NoteVideoPolicyTest {

    private fun makeFile(name: String, bytes: ByteArray = ByteArray(16)): String {
        val f = Files.createTempDirectory("video_policy").toFile().resolve(name)
        f.writeBytes(bytes)
        f.deleteOnExit()
        return f.absolutePath
    }

    @Test
    fun `白名单外格式硬拦截（webm）`() {
        val r = NoteVideoPolicy.checkAlbum(makeFile("v.webm")) { 1000L }
        assertEquals(NoteVideoPolicy.Kind.UNSUPPORTED_FORMAT, r!!.kind)
        assertTrue(r.blocking)
    }

    @Test
    fun `无扩展名路径按白名单外拦截（extOf 空串不在白名单）`() {
        val r = NoteVideoPolicy.checkAlbum(makeFile("vnoext")) { 1000L }
        assertEquals(NoteVideoPolicy.Kind.UNSUPPORTED_FORMAT, r!!.kind)
    }

    @Test
    fun `mp4 正常通过返回 null`() {
        assertNull(NoteVideoPolicy.checkAlbum(makeFile("v.mp4")) { 1000L })
        assertNull(NoteVideoPolicy.checkAlbum(makeFile("v.MOV")) { 1000L }, "扩展名小写归一后命中白名单")
    }

    @Test
    fun `超 100MB 阻断 tooLarge`() {
        val path = makeFile("v.mp4", ByteArray((NoteVideoPolicy.ALBUM_MAX_BYTES + 1).toInt()))
        val r = NoteVideoPolicy.checkAlbum(path) { 1000L }
        assertEquals(NoteVideoPolicy.Kind.TOO_LARGE, r!!.kind)
        assertTrue(r.blocking)
    }

    @Test
    fun `超 5min 非阻断提示 tooLong（长视频归档合法诉求）`() {
        val r = NoteVideoPolicy.checkAlbum(makeFile("v.mp4")) { NoteVideoPolicy.ALBUM_WARN_MS + 1 }
        assertEquals(NoteVideoPolicy.Kind.TOO_LONG, r!!.kind)
        assertFalse(r.blocking)
    }

    @Test
    fun `时长探测失败 null 不阻断（照录实然）`() {
        assertNull(NoteVideoPolicy.checkAlbum(makeFile("v.mp4")) { null })
    }

    @Test
    fun `时长探测抛异常不阻断（端口异常吞为 null 语义）`() {
        assertNull(NoteVideoPolicy.checkAlbum(makeFile("v.mp4")) { throw IllegalStateException("retriever dead") })
    }
}
