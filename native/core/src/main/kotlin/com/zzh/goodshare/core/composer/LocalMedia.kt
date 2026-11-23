package com.zzh.goodshare.core.composer

import java.io.File

/** 行内本地媒体 url（`local://` 口径；lib/share/attachments.dart 镜像——IO 侧）。
 *  SSOT：docs/design/rich-text-media.md §2：human_md 里写 `local://<documents 内相对路径>`
 *  （如 local://shares/x.jpg），**绝不写绝对路径**——沙盒容器 UUID 段随升级/恢复变动，
 *  绝对路径硬编码进内容等于下次打开全裂。渲染/IO 层经 [resolve] 动态拼接当前 documents
 *  目录；迁移多端同步时只需把 local:// 整体替换为云端 url。
 *  documents 路径由宿主（:app 组合根）启动时注入（warmDocumentsPath 对位）。 */
object LocalMedia {
    @Volatile
    var documentsPath: String? = null

    /** 启动时预热 documents 路径缓存（main 组合根调用）——渲染层是同步解析，
     *  缓存未就绪的窗口会把 local:// 原样透传导致加载失败，必须先于首帧完成。 */
    fun warm(path: String?) {
        documentsPath = path
    }

    /** 行内媒体 url → 渲染/IO 可用的源：local:// 解析为当前 documents 绝对路径；
     *  http(s) / 历史绝对路径（本口径启用前的存量块）原样透传。 */
    fun resolve(url: String): String {
        if (!url.startsWith("local://")) return url
        val rel = url.substring("local://".length)
        val base = documentsPath
        if (base.isNullOrEmpty()) {
            // 理论不可达（组合根预热）；真发生则透传并留痕，渲染层走失败三态不丢内容
            println("[DEGRADE] local_media_base_not_ready url=$url")
            return url
        }
        return "$base/$rel"
    }

    /** app 内绝对路径 → 行内媒体 url（local:// 相对标记）。路径不在 documents 内
     *  （理论不可达：作曲器文件均由 copyToAppDir 落盘）返回原路径，渲染层按历史
     *  绝对路径口径兼容。 */
    fun toLocalUrl(absPath: String, base: String = documentsPath.orEmpty()): String =
        if (base.isNotEmpty() && absPath.startsWith("$base/")) {
            "local://${absPath.substring(base.length + 1)}"
        } else {
            absPath
        }
}

/** 媒体回收站会话（延迟删除，2026-10-04 拍板；attachments.dart MediaTrashSession 逐字镜像）。
 *  「移除媒体」不再立即删文件：先 rename 进同目录 `.trash_media/<会话>/`（同卷 rename 原子、
 *  不依赖 documents 路径缓存），撤销移除时 rename 回原位，编辑器销毁时清空自己的桶
 *  （此刻撤销已不可达，语义收敛回「删除」）。每编辑器实例独立会话（多编辑器并存互不清桶）；
 *  入桶时顺手清扫同父目录下超过 24h 的陈旧桶——进程被杀未走 dispose 的孤儿不至于永久滞留。
 *  全同步 IO：本地 rename/Create/Delete 是微秒级 syscall，同步执行消除「入桶未落完成、
 *  账目先行」的竞态窗口。 */
class MediaTrashSession {
    private val id: String = "e${System.currentTimeMillis()}_${System.identityHashCode(this)}"
    private val buckets = mutableListOf<File>()
    private var stashSeq = 0

    private fun bucketFor(parent: String): File = File("$parent/.trash_media/$id")

    /** 移入回收站，返回回收站内新路径；失败返回 null（调用方保文件原位，宁滞留不丢数据）。 */
    fun stash(file: File): String? = try {
        val bucket = bucketFor(file.parent)
        bucket.mkdirs()
        if (buckets.none { it.path == bucket.path }) buckets.add(bucket)
        sweepStaleBuckets(file.parent)
        val name = file.path.substringAfterLast('/')
        val dest = File("${bucket.path}/${System.currentTimeMillis()}_${stashSeq++}_$name")
        if (!file.renameTo(dest)) throw java.io.IOException("rename failed")
        dest.path
    } catch (e: Exception) {
        println("[DEGRADE] media_trash_stash_failed path=${file.path} error=$e")
        null
    }

    /** 从回收站还原（撤销移除）：rename 回原位。原位已存在视为已还原。 */
    fun restore(trashedPath: String, originalPath: String): Boolean = try {
        if (File(originalPath).exists()) return true
        val f = File(trashedPath)
        if (!f.exists()) return false
        if (!f.renameTo(File(originalPath))) throw java.io.IOException("rename failed")
        true
    } catch (e: Exception) {
        println("[DEGRADE] media_trash_restore_failed path=$trashedPath error=$e")
        false
    }

    /** 清空本会话所有桶（编辑器 dispose 时调用；幂等）。 */
    fun purge() {
        for (b in buckets.toList()) {
            try {
                if (b.exists()) b.deleteRecursively()
            } catch (e: Exception) {
                println("[DEGRADE] media_trash_purge_failed path=${b.path} error=$e")
            }
        }
        buckets.clear()
    }

    /** 清扫同父目录下其他会话的陈旧桶（进程被杀的孤儿；kTrashStaleAge=24h 按 lastModified）。 */
    private fun sweepStaleBuckets(parent: String) {
        try {
            val root = File("$parent/.trash_media")
            if (!root.exists()) return
            val now = System.currentTimeMillis()
            val staleMs = 24L * 60 * 60 * 1000
            for (e in root.listFiles() ?: emptyArray()) {
                if (!e.isDirectory) continue
                if (e.path.endsWith("/$id")) continue
                if (now - e.lastModified() > staleMs) {
                    e.deleteRecursively()
                }
            }
        } catch (e: Exception) {
            println("[DEGRADE] media_trash_sweep_failed parent=$parent error=$e")
        }
    }
}
