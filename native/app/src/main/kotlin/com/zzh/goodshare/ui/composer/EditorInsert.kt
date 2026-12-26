package com.zzh.goodshare.ui.composer

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.FileProvider
import com.zzh.goodshare.wiring.MediaPaths
import java.io.File
import java.io.FileOutputStream

/** 媒体获取链（两宿主同源；note_composer_editor.dart 内部链路对位）：
 *  选/拍 → copyToAppDir 落盘（local:// 相对标记，绝不写绝对路径）→ 后置校验 → 插入。
 *  拍照 maxWidth 2400 对位：解码后 JPEG 压缩重写。 */

/** 相机临时文件（cache-path 已在 file_paths.xml 授权——TakePicture 需 content Uri）。 */
internal fun cameraImageUri(context: Context): Uri {
    val f = File(context.cacheDir, "camera/img_${System.currentTimeMillis()}.jpg").apply {
        parentFile?.mkdirs()
        createNewFile()
    }
    return FileProvider.getUriForFile(context, "${context.packageName}.fileProvider", f)
}

/** 相机视频临时文件。 */
internal fun cameraVideoUri(context: Context): Uri {
    val f = File(context.cacheDir, "camera/vid_${System.currentTimeMillis()}.mp4").apply {
        parentFile?.mkdirs()
        createNewFile()
    }
    return FileProvider.getUriForFile(context, "${context.packageName}.fileProvider", f)
}

/** content Uri → 私有目录落盘 → local:// 相对标记（图片可选降采样到 [maxDim]）。 */
internal fun insertFromUri(context: Context, uri: Uri, maxDim: Int? = null): String? = try {
    val copied = MediaPaths.copyToAppDir(copyUriToCache(context, uri) ?: return null) ?: return null
    if (maxDim != null) {
        downscaleInPlace(copied, maxDim)
    }
    MediaPaths.toLocalMediaUrl(copied)
} catch (e: Exception) {
    null
}

/** Uri 流拷贝到 cache（copyToAppDir 吃文件路径——先落 cache 再进私有目录）。 */
private fun copyUriToCache(context: Context, uri: Uri): String? = try {
    val f = File(context.cacheDir, "pick/pick_${System.currentTimeMillis()}.bin").apply {
        parentFile?.mkdirs()
        createNewFile()
    }
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(f).use { output -> input.copyTo(output) }
    } ?: return null
    f.path
} catch (e: Exception) {
    null
}

/** 拍照 maxWidth 2400 对位：超宽图等比降采样压缩重写（JPEG 90）。 */
internal fun downscaleInPlace(path: String, maxDim: Int) {
    try {
        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, opts)
        if (opts.outWidth <= maxDim) return
        var sample = 1
        while (opts.outWidth / (sample * 2) >= maxDim) sample *= 2
        val bmp = android.graphics.BitmapFactory.decodeFile(
            path,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return
        FileOutputStream(path).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
    } catch (e: Exception) {
        // DEGRADE: 降采样失败保留原图（宁大不丢）
        android.util.Log.w("EditorInsert", "[DEGRADE] image_downscale_failed path=$path", e)
    }
}

/** 视频门槛校验（note-video.md §2）：mp4/mov 白名单、100MB 拦截、>5min 非阻断确认。 */
internal sealed class VideoGate {
    data object Ok : VideoGate()
    data class Block(val reason: String) : VideoGate()
    data object LongVideo : VideoGate()
}

internal fun checkVideoGate(path: String): VideoGate {
    val ext = path.substringAfterLast('.', "").lowercase()
    if (ext != "mp4" && ext != "mov") {
        return VideoGate.Block("暂不支持该格式，建议使用 MP4 或 MOV")
    }
    val f = File(path)
    if (f.length() > 100L * 1024 * 1024) {
        return VideoGate.Block("视频过大（>100MB），建议剪短后再嵌入")
    }
    val durationMs = try {
        val r = MediaMetadataRetriever()
        r.setDataSource(path)
        val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        r.release()
        d ?: 0L
    } catch (e: Exception) {
        0L
    }
    if (durationMs > LONG_VIDEO_THRESHOLD_MS) return VideoGate.LongVideo
    return VideoGate.Ok
}

/** 便签内嵌视频长度门槛（note-video.md 附件态 5min 上限；与 RECORD_MAX_MS 同值不同语义——录音上限，分开声明防误共）。 */
private const val LONG_VIDEO_THRESHOLD_MS = 5L * 60 * 1000

/** 拦截类已拷入私有目录副本立即清理，防孤儿文件（[DEGRADE] 清理失败可观测）。 */
internal fun deleteOrphan(path: String) {
    try {
        File(path).delete()
    } catch (e: Exception) {
        android.util.Log.w("EditorInsert", "[DEGRADE] note_video_reject_copy_delete_failed path=$path", e)
    }
}
