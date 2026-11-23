package com.zzh.goodshare.share

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.zzh.goodshare.core.share.SharedKind
import com.zzh.goodshare.core.share.SharedPayload
import com.zzh.goodshare.core.share.ShareIntakePorts
import com.zzh.goodshare.wiring.MediaPaths
import java.io.File
import java.io.FileOutputStream

/**
 * 系统分享 Android 面（lib/share/share_intake.dart 事件抽取 + attach_uri_channel.dart
 * 平台桥对位；behavior/e4-capture.md §1）。receive_sharing_intent 摘除——直接消费
 * SEND/SEND_MULTIPLE intent。
 *
 * **payload 形状坑（lessons share_intake）**：字段形状以平台实现取证为准，禁字段名
 * 想当然——Flutter 版实证 receive_sharing_intent 1.9.0 把 EXTRA_TEXT 写进 path 而
 * message 恒 null；本适配器把 EXTRA_TEXT 归一进 TEXT 载荷的 path 位（与插件形状同构，
 * classify 语义零漂移），文本与流附件并存时双载荷齐发。
 */
object ShareIntentAdapter {

    /** intent → 归一载荷（onCreate 冷启与 onNewIntent 双口共用）。 */
    fun extract(intent: Intent?): List<SharedPayload> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> extractOne(intent)
            Intent.ACTION_SEND_MULTIPLE -> extractMany(intent)
            else -> emptyList()
        }
    }

    private fun extractOne(intent: Intent): List<SharedPayload> {
        val out = ArrayList<SharedPayload>()
        val type = intent.type
        stream(intent)?.let { out.add(SharedPayload(kindOf(type, it), it.toString(), mimeType = type)) }
        intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
            ?.let { out.add(SharedPayload(SharedKind.TEXT, it)) }
        return out
    }

    private fun extractMany(intent: Intent): List<SharedPayload> {
        val out = ArrayList<SharedPayload>()
        val type = intent.type
        streams(intent)?.forEach {
            out.add(SharedPayload(kindOf(type, it), it.toString(), mimeType = type))
        }
        intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
            ?.let { out.add(SharedPayload(SharedKind.TEXT, it)) }
        return out
    }

    /** EXTRA_STREAM 单件（minSdk 34，getParcelableExtra 泛型式直取）。 */
    private fun stream(intent: Intent): Uri? =
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)

    /** EXTRA_STREAM 多件（SEND_MULTIPLE ArrayList）。 */
    private fun streams(intent: Intent): java.util.ArrayList<Uri>? =
        intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)

    /** MIME → kind（image/video 之外全归 FILE——插件 1.9.0 音频归 file 同构，入库 typeDocument）。 */
    private fun kindOf(type: String?, uri: Uri): SharedKind = when {
        type == null -> SharedKind.FILE
        type.startsWith("image/") -> SharedKind.IMAGE
        type.startsWith("video/") -> SharedKind.VIDEO
        else -> SharedKind.FILE
    }
}

/**
 * 分享摄入平台探测端口生产实现（Dart ShareIntake 构造注入 AttachUriChannel /
 * probeImageAspect / probeMediaDuration / copyToAppDir 的 Android 对位）。
 * 探测失败一律 null/false 不挡摄入（实然口径）。
 */
class AndroidSharePorts(private val context: Context) : ShareIntakePorts {

    /** 图片解码头取宽高比（rich-text-component §6.1 V1；BitmapFactory 只读 bounds）。 */
    override fun probeImageAspect(path: String): Double? = try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        if (opts.outHeight > 0) opts.outWidth.toDouble() / opts.outHeight else null
    } catch (e: Exception) {
        null
    }

    /** 音视频时长探测（rich-text-media §3；MediaMetadataRetriever 只读文件头）。 */
    override fun probeMediaDurationMs(path: String, type: String): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (e: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    /** content:// 尝试持久化读权限（attach_uri_channel.dart persistUri 语义）：
     *  非 content 无需持久化返回 true；SecurityException/IllegalArgumentException
     *  吞为失败留痕（条目仍 ref，由迁移清单页兜底）。 */
    override fun persistUri(uri: String): Boolean {
        if (!uri.startsWith("content://")) return true
        return try {
            context.contentResolver.takePersistableUriPermission(
                Uri.parse(uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            true
        } catch (e: Exception) {
            Log.w("AndroidSharePorts", "[DEGRADE] attach_persist_uri_failed uri=$uri error=${e.message}")
            false
        }
    }

    /** 引用态可达性判定（attach_uri_channel.dart checkReachable 对位）：
     *  content:// 开流试探、file:// File.exists；Security/FileNotFound 如实 false，
     *  其余异常**保守 true**（检测缺失 ≠ 已失效，不误报 lost）。 */
    fun checkReachable(uriOrPath: String): Boolean = try {
        when {
            uriOrPath.startsWith("content://") ->
                context.contentResolver.openInputStream(Uri.parse(uriOrPath))?.use { } != null
            uriOrPath.startsWith("file://") ->
                Uri.parse(uriOrPath).path?.let { File(it).exists() } ?: false
            else -> true
        }
    } catch (e: java.io.FileNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    } catch (e: Exception) {
        Log.w("AndroidSharePorts", "[DEGRADE] attach_check_reachable_failed uri=$uriOrPath error=${e.message}")
        true
    }

    /** 附件落盘（attachments.dart copyToAppDir 对位）：content/file URI 经流拷贝中转
     *  cache 再进私有目录；纯路径直走 MediaPaths.copyToAppDir。失败 null。 */
    override fun copyToAppDir(path: String): String? = try {
        if (path.startsWith("content://") || path.startsWith("file://")) {
            val f = File(context.cacheDir, "share_intake/pick_${System.currentTimeMillis()}.bin")
                .apply { parentFile?.mkdirs() }
            context.contentResolver.openInputStream(Uri.parse(path))?.use { input ->
                FileOutputStream(f).use { output -> input.copyTo(output) }
            } ?: return null
            val saved = MediaPaths.copyToAppDir(f.absolutePath)
            f.delete() // cache 中转清场（半成品泄漏无害，尽力而为）
            saved
        } else {
            MediaPaths.copyToAppDir(path)
        }
    } catch (e: Exception) {
        Log.w("AndroidSharePorts", "[DEGRADE] share_copy_failed path=$path error=${e.message}")
        null
    }
}
