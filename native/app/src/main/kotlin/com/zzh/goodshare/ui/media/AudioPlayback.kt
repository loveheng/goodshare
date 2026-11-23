package com.zzh.goodshare.ui.media

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.zzh.goodshare.wiring.MediaPaths
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 页面级音频播放服务单例红线（SSOT rich-text-media.md §3；behavior/e4-detail-types.md §4 逐字照录）。
 *
 *  严禁在 LazyColumn 块 widget 内实例化播放器——长列表每个音频条各持一个播放器会击穿
 *  内存水位。页面级唯一 [AudioPlaybackController] 经 [LocalAudioPlayback] 下发；块 widget
 *  只订阅状态不持有播放器；块滑出组合区 dispose 时调 [AudioPlaybackController.release]，
 *  正在播的块自动暂停——sliver 回收即停，内存红线由机制保证而非纪律约定。
 *
 *  just_audio → media3 ExoPlayer 对位；**流回调三件套教训**（lessons【Flutter】：订阅存引用
 *  + 回调判生命周期 + dispose cancel/removeListener）→ 本面 listener 全部一次性自摘除 +
 *  invokeOnCancellation 对称摘除。 */

/** 播放器句柄（依赖收敛口，测试注入 fake 统计实例数）。 */
interface AudioPlayerHandle {
    /** 加载音源（http(s) 网络源或本地文件路径），返回时长 ms（未定 -1）；失败抛异常。 */
    suspend fun load(source: String): Long

    fun play()
    fun pause()
    fun seekTo(ms: Long)

    /** 实时位置（Ticker 逐帧读——Compose 面无 positionStream，逐帧轮询语义等价）。 */
    fun currentPositionMs(): Long

    /** 播放态实时读（同上）。 */
    fun isPlaying(): Boolean

    /** 仅取总时长（临时 player 探测后销毁，不占播放句柄）；失败 -1。 */
    suspend fun probeDuration(source: String): Long

    fun disposeHandle()
}

/** media3 ExoPlayer 生产实现（唯一出口）。 */
class ExoPlayerHandle(context: Context) : AudioPlayerHandle {

    private val app = context.applicationContext
    private val player: Player = ExoPlayer.Builder(app).build()

    init {
        // 播完自然停止：回零待重播（just_audio completed 对位）
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    player.seekTo(0)
                    player.pause()
                }
            }
        })
    }

    /** local://（便签行内媒体）统一解析为绝对路径——播放链路的唯一收口。 */
    private fun resolveSource(source: String): Uri {
        val src = MediaPaths.resolveLocalMediaSrc(source)
        return if (src.startsWith("http://") || src.startsWith("https://")) {
            Uri.parse(src)
        } else {
            Uri.fromFile(File(src))
        }
    }

    override suspend fun load(source: String): Long = suspendCancellableCoroutine { cont ->
        player.setMediaItem(MediaItem.fromUri(resolveSource(source)))
        player.prepare()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        player.removeListener(this)
                        cont.resume(if (player.duration == C.TIME_UNSET) -1L else player.duration)
                    }
                    Player.STATE_IDLE -> {
                        player.removeListener(this)
                        cont.resumeWithException(IllegalStateException("媒体加载进入 IDLE"))
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                player.removeListener(this)
                cont.resumeWithException(error)
            }
        }
        player.addListener(listener)
        cont.invokeOnCancellation { player.removeListener(listener) }
    }

    override fun play() {
        player.play()
    }

    override fun pause() {
        player.pause()
    }

    override fun seekTo(ms: Long) {
        player.seekTo(ms)
    }

    override fun currentPositionMs(): Long = player.currentPosition

    override fun isPlaying(): Boolean = player.isPlaying

    override suspend fun probeDuration(source: String): Long =
        suspendCancellableCoroutine { cont ->
            val probe = ExoPlayer.Builder(app).build()
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    when (state) {
                        Player.STATE_READY -> {
                            probe.removeListener(this)
                            probe.release()
                            cont.resume(if (probe.duration == C.TIME_UNSET) -1L else probe.duration)
                        }
                        Player.STATE_IDLE -> {
                            probe.removeListener(this)
                            probe.release()
                            cont.resume(-1L)
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    probe.removeListener(this)
                    probe.release()
                    cont.resume(-1L) // 探测失败静默回 -1（不抛——与会话缓存语义一致）
                }
            }
            probe.setMediaItem(MediaItem.fromUri(resolveSource(source)))
            probe.prepare()
            probe.addListener(listener)
            cont.invokeOnCancellation { probe.removeListener(listener); probe.release() }
        }

    override fun disposeHandle() {
        player.release()
    }
}

/** 页面级播放控制器：唯一句柄 + 当前播放块（Compose states 广播给块 widget）。
 *  context 仅在缺省生产句柄（ExoPlayer）时需要；注入 fake handle 的测试可传 null。 */
class AudioPlaybackController(context: Context?, handle: AudioPlayerHandle? = null) {

    private val app = context?.applicationContext
    private val h: AudioPlayerHandle = handle ?: ExoPlayerHandle(app!!)

    /** 当前播放（或最近激活）的块 id；null = 空闲。 */
    var activeBlockId: String? by mutableStateOf<String?>(null)
        private set
    var playing: Boolean by mutableStateOf(false)
        private set
    var positionMs: Long by mutableStateOf(0L)
        private set
    var durationMs: Long by mutableStateOf(0L)
        private set

    /** 当前块的加载/播放错误（仅 active 块显示）。 */
    var error: String? by mutableStateOf<String?>(null)
        private set

    fun isActive(blockId: String) = activeBlockId == blockId

    /** 会话内 source → 总时长缓存：播放前探测一次，避免重复探测/常驻多实例。 */
    private val durationCache = mutableMapOf<String, Long>()

    fun cachedDuration(source: String): Long = durationCache[source] ?: 0L

    suspend fun durationFor(source: String): Long {
        durationCache[source]?.let { return it }
        val d = h.probeDuration(source).coerceAtLeast(0L)
        durationCache[source] = d
        return d
    }

    /** 实时状态同步（Bar 的 Ticker 每帧调；暂停/切换后由 toggle 主动调一次）。 */
    fun syncNow() {
        positionMs = h.currentPositionMs()
        playing = h.isPlaying()
    }

    /** 点按某播放条：播它 → 暂停它；播别的 → 自动切歌（单实例天然互斥）。 */
    suspend fun toggle(blockId: String, source: String) {
        if (isActive(blockId)) {
            if (playing) h.pause() else h.play()
            syncNow()
            return
        }
        activate(blockId, source)
    }

    private suspend fun activate(blockId: String, source: String) {
        try {
            error = null
            activeBlockId = blockId
            positionMs = 0
            durationMs = h.load(source).coerceAtLeast(0)
            syncNow()
            h.play()
            syncNow()
        } catch (e: Exception) {
            Log.w("AudioPlayback", "[DEGRADE] audio_playback_load_failed source=$source", e)
            error = "音频加载失败"
            playing = false
        }
    }

    fun seekTo(ms: Long) {
        h.seekTo(ms)
        syncNow()
    }

    /** 块 widget dispose（滑出组合区）时调用：正在播的块自动暂停。 */
    fun release(blockId: String) {
        if (!isActive(blockId)) return
        h.pause()
        playing = false
        activeBlockId = null
    }

    fun dispose() {
        h.disposeHandle()
    }
}

/** 页面级下发（CompositionLocal 对位 InheritedWidget）：不在服务作用域内（编辑器
 *  dialog 未透传、独立预览等场景）取值为 null——调用方降级为不可播放的静态呈现，
 *  **绝不自行实例化播放器**。 */
val LocalAudioPlayback = staticCompositionLocalOf<AudioPlaybackController?> { null }
