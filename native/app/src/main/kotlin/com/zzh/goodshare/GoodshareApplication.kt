package com.zzh.goodshare

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import coil.memory.MemoryCache
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.wiring.MediaPaths
import java.io.File

/**
 * 应用壳（main.dart 装配序 ①② 的 Android 对位）：documents 路径同步预热 +
 * 组合根装配 + Coil 全局装载器（SVG 解码 + 内存水位 100MB——imageCache 100MB/500 张
 * 对位，Coil 字节上限承载，条目数上限无平台对应）。
 */
class GoodshareApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // 渲染层同步解析依赖 documents 路径——先于任何 UI（warmDocumentsPath 对位）
        MediaPaths.init(File(filesDir, "app_flutter"))
        AppGraph.init(this)
    }

    /** Coil 全局装载器（AsyncImage 无显式 loader 时取用）。 */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components { add(SvgDecoder.Factory()) }
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizeBytes(100 * 1024 * 1024)
                .build()
        }
        .build()
}
