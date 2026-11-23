package com.zzh.goodshare.core.sync

import com.google.gson.Gson
import com.google.gson.GsonBuilder

/**
 * 备份 manifest 模型（schema v1；格式见 docs/design/s3-backup.md §3）。
 *
 * manifest 是备份包里**最后上传**的文件 = 提交标记：
 * manifest 未更新时，远端整包仍视为上一次完整备份（部分失败不毁旧备份）。
 *
 * **C5 互通判据**：字段名/类型/防御语义逐字（Flutter 版备份产物 ↔ 原生版恢复双向）；
 * pretty 缩进为 2 空格（JsonEncoder.withIndent 对位），互通只判 JSON 语义等价。
 */
data class BackupManifest(
    val ts: Long, // 备份时刻（毫秒）
    val schemaVersion: Int, // 备份时的 DB schema 版本
    val device: String?, // 可空
    val itemCount: Long, // 快照内条目数（不含 Vault）
    val vaultExcluded: Long, // 被排除的 Vault 条目计数（不含内容，清单不泄露 Vault 文件名）
    val dbSize: Long, // 快照文件大小（恢复时校验）
    val attachments: List<BackupAttachment>,
) {

    companion object {
        const val SCHEMA = 1

        private val gson: Gson = GsonBuilder()
            .setPrettyPrinting() // 2 空格缩进（JsonEncoder.withIndent('  ') 对位）
            .disableHtmlEscaping() // Dart jsonEncode 不做 HTML 转义，互通字节面保形
            .serializeNulls() // device 为 null 时 Dart 侧输出 "device": null
            .create()

        /** 序列化（键序=schema/ts/schema_version/device/item_count/vault_excluded/db_size/attachments 逐字）。 */
        fun encode(m: BackupManifest): String {
            val ordered = linkedMapOf<String, Any?>(
                "schema" to SCHEMA,
                "ts" to m.ts,
                "schema_version" to m.schemaVersion,
                "device" to m.device,
                "item_count" to m.itemCount,
                "vault_excluded" to m.vaultExcluded,
                "db_size" to m.dbSize,
                "attachments" to m.attachments.map { it.toJsonMap() },
            )
            return gson.toJson(ordered)
        }

        /**
         * 防御解析：schema 不支持/关键字段坏 → ManifestFormatException；
         * attachments 坏条目**跳过**（项目约定：坏条目跳过不整体失败）。
         */
        fun decode(text: String): BackupManifest {
            val obj: Any? = Gson().fromJson(text, Map::class.java)
            @Suppress("UNCHECKED_CAST")
            val j = obj as? Map<String, Any?>
                ?: throw ManifestFormatException("备份 manifest 不是 JSON 对象")
            return fromJson(j)
        }

        fun fromJson(j: Map<String, Any?>): BackupManifest {
            val schema = asInt(j["schema"])
            if (schema == null || schema != SCHEMA.toLong()) {
                throw ManifestFormatException("不支持的备份 manifest（schema 版本不符或缺失）")
            }
            val ts = asInt(j["ts"])
            if (ts == null || ts <= 0) throw ManifestFormatException("备份 manifest 时间戳非法")
            val raw = j["attachments"]
            val list = mutableListOf<BackupAttachment>()
            if (raw is List<*>) {
                for (e in raw) {
                    if (e !is Map<*, *>) continue
                    @Suppress("UNCHECKED_CAST")
                    try {
                        list.add(BackupAttachment.fromJson(e as Map<String, Any?>))
                    } catch (_: ManifestFormatException) {
                        continue
                    }
                }
            }
            return BackupManifest(
                ts = ts,
                schemaVersion = (asInt(j["schema_version"]) ?: 1L).toInt(),
                device = j["device"] as? String,
                itemCount = asInt(j["item_count"]) ?: 0,
                vaultExcluded = asInt(j["vault_excluded"]) ?: 0,
                dbSize = asInt(j["db_size"]) ?: 0,
                attachments = list,
            )
        }

        /** Gson 把整数读成 Double——JSON 数语义还原（仅接受整数值）。 */
        private fun asInt(v: Any?): Long? = when (v) {
            is Long -> v
            is Int -> v.toLong()
            is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toLong() else null
            else -> null
        }
    }
}

/** manifest 解析失败（坏清单不可信，拒绝恢复）。 */
class ManifestFormatException(message: String) : Exception(message)

/** 备份包内单个附件的登记项。 */
data class BackupAttachment(
    val rel: String, // 相对 app documents 目录（如 shares/1729.jpg）
    val size: Long, // 备份时大小（增量跳过判定与恢复校验用）
    val itemId: String?, // 来源条目（展示用；条目可能在恢复后已不存在，可空）
) {

    fun toJsonMap(): Map<String, Any?> = if (itemId != null) {
        linkedMapOf("rel" to rel, "size" to size, "item_id" to itemId)
    } else {
        linkedMapOf("rel" to rel, "size" to size)
    }

    companion object {
        fun fromJson(j: Map<String, Any?>): BackupAttachment {
            val rel = j["rel"]
            val size = j["size"]
            val relOk = rel is String && rel.isNotEmpty()
            val sizeOk = size != null && asLong(size)?.let { it >= 0 } == true
            if (!relOk || !sizeOk) throw ManifestFormatException("附件条目非法（rel/size）")
            return BackupAttachment(rel = rel as String, size = asLong(size)!!, itemId = j["item_id"] as? String)
        }

        private fun asLong(v: Any?): Long? = when (v) {
            is Long -> v
            is Int -> v.toLong()
            is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toLong() else null
            else -> null
        }
    }
}

/**
 * 路径穿越纵深防御（设计 §6）：rel 来自自家 DB 正常不该发生，
 * 但恢复端不可信任远端 manifest——拒绝空段 / `.` / `..` / 绝对路径 / 控制字符
 * （NUL 等控制字符在部分文件系统是路径注入的经典手段，一律不落盘）。
 */
fun isSafeBackupRel(rel: String): Boolean {
    if (rel.isEmpty() || rel.startsWith("/")) return false
    for (seg in rel.split("/")) {
        if (seg.isEmpty() || seg == "." || seg == "..") return false
        for (ch in seg) {
            if (ch.code < 0x20 || ch.code == 0x7f) return false
        }
    }
    return true
}

/**
 * 派生产物文件名 → 来源条目 id（`{itemId}.{ext}` / `{itemId}.{lang}.{ext}` → 首段）。
 * 用于 Vault 排除：字幕/译文/标注等按条目命名的派生文件，首段即条目 id。
 */
fun derivedArtifactItemId(basename: String): String? {
    if (basename.isEmpty()) return null
    val head = basename.split(".").first()
    return head.ifEmpty { null }
}
