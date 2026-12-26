package com.zzh.goodshare.wiring

import android.util.Log
import com.zzh.goodshare.ui.components.MediaPathResolver
import java.io.File

/**
 * documents 媒体路径面（lib/share/attachments.dart 逐字移植；behavior/e4-wiring.md §4）。
 *
 * - **local:// 相对标记 SSOT**（rich-text-media §2）：human_md 行内媒体一律写
 *   `local://<documents 内相对路径>`，绝不写绝对路径（沙盒 UUID 升级后变）；
 *   渲染层经 [resolveLocalMediaSrc] 动态拼接当前 documents 目录。
 * - **平台承载差异（改进非漂移）**：Android filesDir 同步可得 → [init] 于
 *   Application.onCreate 完成，Flutter 的预热竞态窗口消失；[DEGRADE] 分支保留为防御。
 * - Flutter documents = getApplicationDocumentsDirectory = filesDir/app_flutter
 *   （McpEngineHost 同口径约定——E5 同包升级链下存量附件可直读）。
 */
object MediaPaths : MediaPathResolver {

    @Volatile
    private var base: String? = null

    /** documents 基路径（未初始化 = 空串防御）。 */
    fun base(): String = base ?: ""

    /** Application.onCreate 调用（同步初始化）。 */
    fun init(appDocumentsDir: File) {
        base = appDocumentsDir.absolutePath
    }

    private fun docDir(): File = File(base ?: "").apply { mkdirs() }

    /** app 私有附件目录 documents/shares/，不存在则创建。 */
    fun appShareDir(): File = File(docDir(), "shares").apply { mkdirs() }

    /**
     * 附件落盘：外源文件复制进 app 私有目录（不依赖源 app 的 content URI——防撤销/失效）。
     * 命名 `{ts}.{ext}`，ext 缺失或 >8 字符退 `{ts}`。失败返回 null（调用方按降级处理）。
     */
    fun copyToAppDir(sourcePath: String): String? = try {
        val src = File(sourcePath)
        if (!src.exists()) {
            null
        } else {
            val ts = System.currentTimeMillis()
            val ext = if (sourcePath.contains('.')) sourcePath.substringAfterLast('.') else null
            val name = if (ext.isNullOrEmpty() || ext.length > 8) "$ts" else "$ts.$ext"
            val dest = File(appShareDir(), name)
            src.copyTo(dest, overwrite = true)
            dest.absolutePath
        }
    } catch (e: Exception) {
        Log.e("MediaPaths", "[DEGRADE] media_copy_failed path=$sourcePath", e)
        null
    }

    /** 行内媒体 url → 渲染/IO 可用源：local:// 解析为当前 documents 绝对路径；其余透传。 */
    fun resolveLocalMediaSrc(url: String): String {
        if (!url.startsWith("local://")) return url
        val rel = url.substring("local://".length)
        val b = base
        if (b.isNullOrEmpty()) {
            // 理论不可达（Application 同步 init）；真发生则透传留痕，渲染层走失败三态不丢内容
            Log.w("MediaPaths", "[DEGRADE] local_media_base_not_ready url=$url")
            return url
        }
        return "$b/$rel"
    }

    /** MediaPathResolver 端口（ContentCard 卡面消费）：解析失败/文件缺失 = null。 */
    override fun resolve(path: String): File? = try {
        File(resolveLocalMediaSrc(path)).takeIf { it.exists() }
    } catch (e: Exception) {
        Log.w("MediaPaths", "[DEGRADE] media_resolve_failed path=$path", e)
        null
    }

    /** app 内绝对路径 → 行内媒体 url（local:// 相对标记）；不在 documents 内 → 原样返回
     *  （历史绝对路径兼容口径：作曲器文件均由 copyToAppDir 落盘，理论不可达）。 */
    fun toLocalMediaUrl(absPath: String): String {
        val b = base ?: return absPath
        return if (absPath.startsWith("$b/")) "local://${absPath.substring(b.length + 1)}" else absPath
    }
}

/**
 * 媒体移除回收站会话（每编辑器实例一个；2026-10-04 拍板，behavior/e4-wiring.md §4 逐字）：
 * 移除媒体不即删——rename 进同目录 `.trash_media/<会话>/`（同卷 rename 原子）；
 * 撤销移除 rename 回原位；编辑器销毁清空自己桶；入桶顺手清扫同父 >24h 陈旧桶
 * （进程杀孤儿）。全同步 IO：本地 rename/Create/Delete 微秒级，消除「入桶未落完成、
 * 账目先行」竞态窗口。失败返回 null 调用方保文件原位（宁滞留不丢数据）。
 */
class MediaTrashSession {

    companion object {
        /** 陈旧桶清扫阈值（进程被杀未走 dispose 的孤儿滞留上限）。 */
        const val STALE_AGE_MS: Long = 24 * 60 * 60 * 1000
        private const val TRASH_DIR = ".trash_media"
    }

    private val id: String =
        "e${System.nanoTime()}_${System.identityHashCode(this)}"

    private val buckets = mutableListOf<File>()
    private var stashSeq = 0

    private fun bucketFor(parent: String): File = File(File(parent, TRASH_DIR), id)

    /** 移入回收站，返回回收站内新路径；失败返回 null（调用方保文件原位）。 */
    fun stash(file: File): String? = try {
        val bucket = bucketFor(file.parent ?: return null).apply { mkdirs() }
        if (buckets.none { it.path == bucket.path }) buckets.add(bucket)
        sweepStaleBuckets(file.parent)
        val dest = File(bucket, "${System.currentTimeMillis()}_${stashSeq++}_${file.name}")
        if (!file.renameTo(dest)) null else dest.path
    } catch (e: Exception) {
        Log.e("MediaPaths", "[DEGRADE] media_trash_stash_failed path=${file.path}", e)
        null
    }

    /** 从回收站还原（撤销移除）：rename 回原位；原位已存在视为已还原。 */
    fun restore(trashedPath: String, originalPath: String): Boolean = try {
        if (File(originalPath).exists()) {
            true
        } else {
            val f = File(trashedPath)
            if (!f.exists()) false else f.renameTo(File(originalPath))
        }
    } catch (e: Exception) {
        Log.e("MediaPaths", "[DEGRADE] media_trash_restore_failed path=$trashedPath", e)
        false
    }

    /** 清空本会话所有桶（编辑器销毁时调用；幂等）。 */
    fun purge() {
        for (b in buckets.toList()) {
            try {
                if (b.exists()) b.deleteRecursively()
            } catch (e: Exception) {
                Log.e("MediaPaths", "[DEGRADE] media_trash_purge_failed path=${b.path}", e)
            }
        }
        buckets.clear()
    }

    /** 清扫同父目录下其他会话的陈旧桶（进程被杀的孤儿）。 */
    private fun sweepStaleBuckets(parent: String?) {
        if (parent == null) return
        try {
            val root = File(parent, TRASH_DIR)
            if (!root.exists()) return
            val now = System.currentTimeMillis()
            for (e in root.listFiles() ?: emptyArray()) {
                if (e.path.endsWith("/$id")) continue
                if (now - e.lastModified() > STALE_AGE_MS) e.deleteRecursively()
            }
        } catch (e: Exception) {
            Log.e("MediaPaths", "[DEGRADE] media_trash_sweep_failed parent=$parent", e)
        }
    }
}
