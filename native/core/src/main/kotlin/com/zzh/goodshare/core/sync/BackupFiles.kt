package com.zzh.goodshare.core.sync

import com.zzh.goodshare.core.markdown.RichBlock
import com.zzh.goodshare.core.markdown.RichTextNative
import com.zzh.goodshare.core.model.InboxItem
import java.io.File

/**
 * 备份白名单收集（T5.3b，backup_service.dart `collectBackupFiles` 直译；2026-09-29 D3 拍板，
 * 设计 s3-backup.md §4）——**可单测的文件系统扫描**：
 * - 条目原始附件：**过门槛收进来的视频进备份**（video-subject.md §4「收进来 = 系统认可
 *   = 进备份」——判断条件只有一个，无特例表）；门槛已拦掉超阈值整片，故体积上界有界。
 *   未真正收进来的（SAF 引用型，路径不在 app documents 内）由 isWithin 纵深防御自然排除
 * - annotations/：图片标注；subtitles/ + translations/：转写字幕与译文（关键产物，小体积）
 * - 派生文件名首段为来源条目 id，Vault 条目的派生文件同样排除
 * **白名单制，绝不整扫 documents**（LLM/ASR 模型目录不得进备份）。
 */
fun collectBackupFiles(
    items: List<InboxItem>,
    vaultIds: Set<String>,
    docsPath: String,
): List<LocalBackupFile> {
    val out = mutableListOf<LocalBackupFile>()
    val seenRels = mutableSetOf<String>()

    for (it in items) {
        // 行内媒体（便签作曲器产出，human_md 内 `local://` 标记，2026-09-30 拍板①）：
        // 是条目的用户资产，随条目进备份——与原始附件的收进判定各走各的收集通道
        out.addAll(collectInlineMediaFiles(it, docsPath, seenRels))
        // 收进判定（video-subject.md §4）：**不按 item_type 排除**——「过门槛收进来的就在
        // 备份里」；未真正收进的（引用型，路径不在 app documents 内）由 isWithin 排除。
        val path = it.rawFilePath
        if (path.isNullOrEmpty()) continue
        // 纵深防御：只收 app documents 内的路径（rawFilePath 理论上必然在内）
        if (!isWithin(docsPath, path)) continue
        val rel = relativeTo(path, docsPath)
        if (!isSafeBackupRel(rel)) continue
        if (!seenRels.add(rel)) continue
        try {
            val st = File(path)
            val size = st.length()
            if (size <= 0) continue
            out.add(LocalBackupFile(file = st, rel = rel, size = size, itemId = it.id))
        } catch (_: Exception) {
            // stat 失败单文件跳过（Dart 空口对位：缺失不阻断）
        }
    }

    // clip_segments/ = 用户主动提取的视频片段（关键产物，小体积）
    for (dirName in listOf("annotations", "subtitles", "translations", "clip_segments")) {
        val dir = File(joinPath(docsPath, dirName))
        val entries = dir.listFiles() ?: continue
        for (e in entries) {
            if (!e.isFile) continue
            val itemId = derivedArtifactItemId(e.name)
            if (itemId != null && vaultIds.contains(itemId)) continue // Vault 条目的派生文件同样排除
            try {
                val st = e.length()
                if (st <= 0) continue
                val rel = relativeTo(e.path, docsPath)
                if (!isSafeBackupRel(rel)) continue
                out.add(LocalBackupFile(file = e, rel = rel, size = st, itemId = itemId))
            } catch (_: Exception) {
                // stat 失败单文件跳过
            }
        }
    }
    return out
}

/**
 * 行内媒体收集：解析条目 human_md 的媒体块（RichTextNative JNA 通道——T1.7 禁另起解析实现），
 * `local://` 标记换算成 documents 相对路径收进白名单（同 rel 只收一次；
 * Vault 条目不进本函数的 items——调用方已过滤）。
 */
private fun collectInlineMediaFiles(it: InboxItem, docsPath: String, seenRels: MutableSet<String>): List<LocalBackupFile> {
    val md = it.humanMd
    if (md.isNullOrEmpty()) return emptyList()
    val files = mutableListOf<LocalBackupFile>()
    for (b in RichTextNative.parseRichBlocks(md)) {
        val url = when (b) {
            is RichBlock.ImageBlock -> b.url
            is RichBlock.AudioBlock -> b.url
            is RichBlock.VideoBlock -> b.url
            else -> null
        }
        if (url == null || !url.startsWith("local://")) continue
        val rel = url.substring("local://".length)
        if (!isSafeBackupRel(rel) || !seenRels.add(rel)) continue
        try {
            val f = File(joinPath(docsPath, rel))
            val size = f.length()
            if (size <= 0) continue
            files.add(LocalBackupFile(file = f, rel = rel, size = size, itemId = it.id))
        } catch (_: Exception) {
            // stat 失败单文件跳过
        }
    }
    return files
}

/** 待上传附件条目（本地收集结果）。 */
data class LocalBackupFile(val file: File, val rel: String, val size: Long, val itemId: String?)

// ---- path 包对位原语（Dart p.isWithin / p.relative 词法语义，Android=posix） ----

private fun normalize(p: String): String = p.trimEnd('/').ifEmpty { "/" }

/** 词法包含判定（严格子路径，非相等）：/a/b2/c 不在 /a/b 内（组件级比对）。 */
internal fun isWithin(parent: String, child: String): Boolean {
    val p = normalize(parent)
    val c = normalize(child)
    if (p == "/") return c.startsWith("/") && c != "/"
    if (!c.startsWith(p)) return false
    return c.length > p.length && c[p.length] == '/'
}

internal fun relativeTo(child: String, from: String): String {
    val c = normalize(child)
    val f = normalize(from)
    return if (c.startsWith(f) && c.length > f.length && c[f.length] == '/') {
        c.substring(f.length + 1)
    } else {
        c
    }
}

internal fun joinPath(parent: String, child: String): String {
    val p = parent.trimEnd('/')
    return "$p/$child"
}
