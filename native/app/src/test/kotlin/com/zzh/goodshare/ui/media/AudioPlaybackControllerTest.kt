package com.zzh.goodshare.ui.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AudioPlaybackController fake 统计单测（test/audio_playback_test.dart 对位）：
 *  页面级单实例语义/互斥切歌/缓存去重/失败可观测——句柄注入 fake 计数，不碰 ExoPlayer。 */

/** fake 句柄：调用计数 + 可编程行为（统计面=加载次数/播暂停次数/探测次数）。 */
private class FakeHandle(
    var loadFails: Boolean = false,
) : AudioPlayerHandle {
    var loadCount = 0
    var playCount = 0
    var pauseCount = 0
    var seekCount = 0
    var probeCount = 0
    var disposed = false
    var playing = false
    var position = 0L

    override suspend fun load(source: String): Long {
        loadCount++
        if (loadFails) throw IllegalStateException("媒体加载进入 IDLE")
        playing = true
        position = 0
        return 120_000L
    }

    override fun play() {
        playCount++
        playing = true
    }

    override fun pause() {
        pauseCount++
        playing = false
    }

    override fun seekTo(ms: Long) {
        seekCount++
        position = ms
    }

    override fun currentPositionMs(): Long = position

    override fun isPlaying(): Boolean = playing

    override suspend fun probeDuration(source: String): Long {
        probeCount++
        return 45_000L
    }

    override fun disposeHandle() {
        disposed = true
    }
}

class AudioPlaybackControllerTest {

    private fun controller(handle: FakeHandle) = AudioPlaybackController(context = null, handle = handle)

    @Test
    fun `toggle 切歌互斥 - 单实例换 active 块`() = runBlocking {
        val h = FakeHandle()
        val c = controller(h)
        c.toggle("block-a", "local://a.mp3")
        assertEquals("block-a", c.activeBlockId)
        assertTrue(c.playing)
        c.toggle("block-b", "local://b.mp3")
        assertEquals("block-b", c.activeBlockId)
        assertEquals(2, h.loadCount)
        // 同块再点 = 暂停
        c.toggle("block-b", "local://b.mp3")
        assertFalse(c.playing)
        assertEquals(1, h.pauseCount)
    }

    @Test
    fun `release 块滑出组合区 - 正在播自动暂停`() = runBlocking {
        val h = FakeHandle()
        val c = controller(h)
        c.toggle("block-a", "local://a.mp3")
        assertTrue(c.playing)
        c.release("block-a")
        assertNull(c.activeBlockId)
        assertFalse(c.playing)
        assertEquals(1, h.pauseCount)
        // 非活跃块 release 无动作
        c.release("block-x")
        assertNull(c.activeBlockId)
        assertEquals(1, h.pauseCount)
    }

    @Test
    fun `durationFor 会话缓存 - 同源只探测一次`() = runBlocking {
        val h = FakeHandle()
        val c = controller(h)
        assertEquals(45_000L, c.durationFor("local://a.mp3"))
        assertEquals(45_000L, c.durationFor("local://a.mp3"))
        assertEquals(1, h.probeCount)
        assertEquals(45_000L, c.cachedDuration("local://a.mp3"))
    }

    @Test
    fun `加载失败可观测 - error 置位不静默吞`() = runBlocking {
        val h = FakeHandle(loadFails = true)
        val c = controller(h)
        c.toggle("block-a", "local://broken.mp3")
        assertEquals("音频加载失败", c.error)
        assertFalse(c.playing)
        // 失败后 active 残留是有意语义：错误仅显示在 active 块
        assertEquals("block-a", c.activeBlockId)
    }

    @Test
    fun `seek 同步与释放句柄`() = runBlocking {
        val h = FakeHandle()
        val c = controller(h)
        c.toggle("block-a", "local://a.mp3")
        c.seekTo(30_000L)
        assertEquals(30_000L, c.positionMs)
        assertEquals(1, h.seekCount)
        c.dispose()
        assertTrue(h.disposed)
    }
}
