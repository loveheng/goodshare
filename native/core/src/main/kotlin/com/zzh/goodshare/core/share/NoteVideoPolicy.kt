package com.zzh.goodshare.core.share

import java.io.File

/**
 * 便签内嵌视频（附件态）门槛策略常量 + 后置校验
 * （lib/share/note_video_policy.dart 逐字移植；behavior/e4-capture.md §10）。
 *
 * SSOT：docs/design/note-video.md §2（2026-10-01 用户拍板）：
 * - 用户只感知时长不感知字节；同一条规则两条路径不同时机——拍摄前置限制、
 *   选择后置校验。
 * - 格式白名单 **mp4/mov**（双端原生可播，不转码直接入库）；.webm/.avi/.mkv
 *   等边缘格式**硬拦截提示**「暂不支持该格式」。彻底不用 FFmpeg 转码
 *   （如需压缩走系统硬件编码器，另期）。
 * - 阈值常量集中于此，不散在 UI 判断里——几乎必然随真机数据调整。
 */
object NoteVideoPolicy {

    /** 相机直拍时长上限（拍摄前置限制，到时自动停止，无感中断）。 */
    const val CAPTURE_MAX_MS: Long = 60_000L

    /** 相册选择的时长提示阈值：超限**非阻断**提示（长视频归档是合法诉求）。 */
    const val ALBUM_WARN_MS: Long = 5L * 60 * 1000

    /** 相册选择的大小拦截阈值：超限提示「视频过大」，建议剪短（阻断）。 */
    const val ALBUM_MAX_BYTES: Long = 100L * 1024 * 1024

    /** 附件态格式白名单（双端原生可播；不含 m3u8——附件态不做流媒体概念）。 */
    val ALLOWED_EXT: Set<String> = setOf(".mp4", ".mov")

    enum class Kind { UNSUPPORTED_FORMAT, TOO_LARGE, TOO_LONG, UNREADABLE }

    data class Check(val kind: Kind) {
        val blocking: Boolean
            get() = kind == Kind.UNSUPPORTED_FORMAT || kind == Kind.TOO_LARGE || kind == Kind.UNREADABLE
    }

    private fun extOf(path: String): String {
        val dot = path.lastIndexOf('.')
        return if (dot < 0) "" else path.substring(dot).lowercase()
    }

    /**
     * 后置校验（相册选择路径）：返回 null = 通过；非 null = 拦截/提示文案。
     * 调用方按 ALBUM_WARN_MS 与硬拦截两类文案区分交互。
     * [probeDurationMs] = 时长探测端口（MediaMetadataRetriever 只读元数据，
     * :app 注入；失败返回 null 不阻断）。
     */
    fun checkAlbum(path: String, probeDurationMs: (String) -> Long?): Check? {
        val ext = extOf(path)
        if (ext !in ALLOWED_EXT) return Check(Kind.UNSUPPORTED_FORMAT)
        val len = try {
            File(path).length()
        } catch (_: Exception) {
            return Check(Kind.UNREADABLE)
        }
        if (len > ALBUM_MAX_BYTES) return Check(Kind.TOO_LARGE)
        val duration = try {
            probeDurationMs(path)
        } catch (_: Exception) {
            null
        }
        if (duration != null && duration > ALBUM_WARN_MS) return Check(Kind.TOO_LONG)
        return null
    }
}
