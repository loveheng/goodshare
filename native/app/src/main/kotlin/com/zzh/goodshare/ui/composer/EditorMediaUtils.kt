package com.zzh.goodshare.ui.composer

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever

/** 图片降采样解码（cacheWidth=(dpr×480) 对位；解码侧固定 480 上限防大图吞内存）。 */
internal fun loadBitmapDownsampled(path: String, maxDim: Int): Bitmap? = try {
    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, opts)
    var sample = 1
    while (opts.outWidth / sample > maxDim * 2 || opts.outHeight / sample > maxDim * 2) sample *= 2
    android.graphics.BitmapFactory.decodeFile(
        path,
        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
    )
} catch (e: Exception) {
    null
}

/** 视频提帧封面（VideoCoverImage 对位：MediaMetadataRetriever 首帧，失败回落图标占位）。 */
internal fun loadVideoFrame(path: String): Bitmap? = try {
    val r = MediaMetadataRetriever()
    r.setDataSource(path)
    val frame = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    r.release()
    frame
} catch (e: Exception) {
    null
}
