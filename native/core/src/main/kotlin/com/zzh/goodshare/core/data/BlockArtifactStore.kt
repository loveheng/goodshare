package com.zzh.goodshare.core.data

import java.io.File
import java.sql.Connection

/** 产物类型与块 key 常量（编译期封闭集合：新 kind 须同步设计稿 §2.3 表与产物卡渲染）。
 *  lib/data/block_artifacts.dart BlockArtifactKind 逐字移植。 */
object BlockArtifactKind {
    /** 顶级条目（整条音/视频/图片）的固定 block_key。 */
    const val TOP_LEVEL_KEY = "item"

    const val TRANSCRIPT = "transcript"
    const val SUBTITLE = "subtitle"
    const val OCR_TEXT = "ocr_text"
    const val TRANSLATION = "translation"
    const val SUMMARY = "summary"
    const val AUDIO_FILE = "audio_file"

    // 图片块独立能力产物（标注/分类/识别条码块级化，2026-10-05）
    const val CLASSIFICATION = "classification"
    const val BARCODE = "barcode"

    /** 有 file_path 的 kind（磁盘联动删除的作用域）。 */
    val FILE_BACKED = setOf(SUBTITLE, AUDIO_FILE)
}

/** 一次 upsert 的载荷：kind → 内容（text / filePath / metaJson 至少其一非空）。 */
data class BlockArtifactInput(
    val kind: String,
    val text: String? = null,
    val filePath: String? = null,
    val metaJson: String? = null,
)

/** 单条块产物（读取行模型）。 */
data class BlockArtifact(
    val itemId: String,
    val blockKey: String,
    val kind: String,
    val text: String?,
    val filePath: String?,
    val metaJson: String?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object {
        fun fromRow(r: Map<String, Any?>): BlockArtifact = BlockArtifact(
            itemId = r["item_id"] as String,
            blockKey = r["block_key"] as String,
            kind = r["kind"] as String,
            text = r["text"] as String?,
            filePath = r["file_path"] as String?,
            metaJson = r["meta_json"] as String?,
            createdAt = (r["created_at"] as Number).toLong(),
            updatedAt = (r["updated_at"] as Number).toLong(),
        )
    }
}

/** block_artifacts 表存取（schema v21，lib/data/block_artifacts.dart BlockArtifactStore 同步化移植，
 *  JDBC 直驱；派生缓存原语，不经 ItemActionHandler，同 replaceItemEmbeddings 口径）。
 *
 *  派生缓存治理：不 bump 乐观锁 version、不 notifyListeners；不进 S3 备份、UNIQUE 重跑覆盖、
 *  条目删除外键级联；**文件产物磁盘联动删除**（§2.2 纪律 7）——先删 DB 行，后删物理文件
 *  （失败仅记日志：产物可重算，孤儿文件可接受）。**双产物原子落库**（§2.5）：转写
 *  transcript+subtitle 经 [upsertAll] 单事务全有或全无。 */
class BlockArtifactStore(private val conn: Connection) {

    /** 单事务落一批产物（同块同任务多产物必须一起落：转写双产物原子性）。
     *  ON CONFLICT 覆盖（重跑 Reset 的存储侧语义）；被顶替的旧文件产物（file_path 变化的
     *  subtitle/audio_file）在新行写入后删盘（纪律 7 覆盖重跑路径）。 */
    fun upsertAll(itemId: String, blockKey: String, artifacts: List<BlockArtifactInput>, inTxn: Boolean = false) {
        if (artifacts.isEmpty()) return
        // 先快照将被顶替的旧文件路径（upsert 前），写完再删盘
        val kinds = artifacts.map { it.kind }
        val placeholders = kinds.joinToString(", ") { "?" }
        val oldRows = mutableListOf<String>()
        conn.prepareStatement(
            "SELECT file_path FROM block_artifacts " +
                "WHERE item_id = ? AND block_key = ? AND kind IN ($placeholders) " +
                "AND file_path IS NOT NULL AND file_path != ''"
        ).use { st ->
            st.setString(1, itemId)
            st.setString(2, blockKey)
            for ((i, k) in kinds.withIndex()) st.setString(i + 3, k)
            st.executeQuery().use { rs ->
                while (rs.next()) oldRows.add(rs.getString("file_path"))
            }
        }
        val now = System.currentTimeMillis()
        val write = {
            for (a in artifacts) {
                conn.prepareStatement(
                    "INSERT INTO block_artifacts " +
                        "(item_id, block_key, kind, text, file_path, meta_json, created_at, updated_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
                        "ON CONFLICT(item_id, block_key, kind) DO UPDATE SET " +
                        "text = excluded.text, file_path = excluded.file_path, " +
                        "meta_json = excluded.meta_json, updated_at = excluded.updated_at"
                ).use { st ->
                    st.setString(1, itemId)
                    st.setString(2, blockKey)
                    st.setString(3, a.kind)
                    st.setString(4, a.text)
                    st.setString(5, a.filePath)
                    st.setString(6, a.metaJson)
                    st.setLong(7, now)
                    st.setLong(8, now)
                    st.executeUpdate()
                }
            }
        }
        if (inTxn) {
            write()
        } else {
            val prev = conn.autoCommit
            conn.autoCommit = false
            try {
                write()
                conn.commit()
            } catch (e: Exception) {
                try {
                    conn.rollback()
                } catch (_: Exception) {
                }
                throw e
            } finally {
                conn.autoCommit = prev
            }
        }
        deleteFilesQuietly((oldRows.toSet() - artifacts.mapNotNull { it.filePath }.toSet()).toList())
    }

    /** 读单条产物（动作层校验「源产物已存在非空」用）。 */
    fun get(itemId: String, blockKey: String, kind: String, inTxn: Boolean = false): BlockArtifact? =
        conn.prepareStatement(
            "SELECT * FROM block_artifacts WHERE item_id = ? AND block_key = ? AND kind = ? LIMIT 1"
        ).use { st ->
            st.setString(1, itemId)
            st.setString(2, blockKey)
            st.setString(3, kind)
            st.executeQuery().use { rs ->
                if (!rs.next()) null else BlockArtifact.fromRow(Repository.rowMap(rs))
            }
        }

    /** 读某条目全部产物（可按块过滤，工作流页续跑数据源）。 */
    fun listForItem(itemId: String, blockKey: String? = null, inTxn: Boolean = false): List<BlockArtifact> =
        conn.prepareStatement(
            if (blockKey == null) "SELECT * FROM block_artifacts WHERE item_id = ? ORDER BY rowid"
            else "SELECT * FROM block_artifacts WHERE item_id = ? AND block_key = ? ORDER BY rowid"
        ).use { st ->
            st.setString(1, itemId)
            if (blockKey != null) st.setString(2, blockKey)
            st.executeQuery().use { rs ->
                val out = mutableListOf<BlockArtifact>()
                while (rs.next()) out.add(BlockArtifact.fromRow(Repository.rowMap(rs)))
                out
            }
        }

    /** 按块分组读取（三级页一次拉全，按 block_key 归桶渲染工作流轨）。 */
    fun groupedForItem(itemId: String): Map<String, List<BlockArtifact>> {
        val grouped = linkedMapOf<String, MutableList<BlockArtifact>>()
        for (a in listForItem(itemId)) {
            grouped.getOrPut(a.blockKey) { mutableListOf() }.add(a)
        }
        return grouped
    }

    /** 清一个块**指定 kind** 的产物（转写空/失败重跑「重跑即重算」，2026-10-08：
     *  transcript+subtitle 成对清，audio_file/ocr_text 等其他 kind 不连坐）。
     *  先删行后删盘，纪律 7 同 [deleteBlock] 口径。 */
    fun deleteKinds(itemId: String, blockKey: String, kinds: List<String>, inTxn: Boolean = false) {
        if (kinds.isEmpty()) return
        val placeholders = kinds.joinToString(", ") { "?" }
        val files = mutableListOf<String>()
        conn.prepareStatement(
            "SELECT file_path FROM block_artifacts WHERE item_id = ? AND block_key = ? AND kind IN ($placeholders) " +
                "AND file_path IS NOT NULL AND file_path != ''"
        ).use { st ->
            st.setString(1, itemId)
            st.setString(2, blockKey)
            for ((i, k) in kinds.withIndex()) st.setString(i + 3, k)
            st.executeQuery().use { rs ->
                while (rs.next()) files.add(rs.getString("file_path"))
            }
        }
        conn.prepareStatement(
            "DELETE FROM block_artifacts WHERE item_id = ? AND block_key = ? AND kind IN ($placeholders)"
        ).use { st ->
            st.setString(1, itemId)
            st.setString(2, blockKey)
            for ((i, k) in kinds.withIndex()) st.setString(i + 3, k)
            st.executeUpdate()
        }
        deleteFilesQuietly(files)
    }

    /** 清一个块的全部产物（Reset / 编辑 GC：媒体行被移除）。 */
    fun deleteBlock(itemId: String, blockKey: String, inTxn: Boolean = false) {
        val files = filePathsOf("item_id = ? AND block_key = ?", listOf(itemId, blockKey))
        conn.prepareStatement("DELETE FROM block_artifacts WHERE item_id = ? AND block_key = ?").use { st ->
            st.setString(1, itemId)
            st.setString(2, blockKey)
            st.executeUpdate()
        }
        deleteFilesQuietly(files)
    }

    /** 清某条目全部产物（条目删除级联；先收文件路径再删行，删行后删盘）。
     *  事务内行删除随事务提交/回滚；文件删除是文件系统副作用不随事务回滚（同 deleteForever 附件口径）。 */
    fun clearForItem(itemId: String, inTxn: Boolean = false) {
        val files = filePathsOf("item_id = ?", listOf(itemId))
        if (files.isEmpty()) {
            conn.prepareStatement("DELETE FROM block_artifacts WHERE item_id = ?").use { st ->
                st.setString(1, itemId)
                st.executeUpdate()
            }
            return
        }
        conn.prepareStatement("DELETE FROM block_artifacts WHERE item_id = ?").use { st ->
            st.setString(1, itemId)
            st.executeUpdate()
        }
        deleteFilesQuietly(files)
    }

    /** 清全表（恢复即清：事实源全量替换后缓存归零）。 */
    fun clearAll(inTxn: Boolean = false) {
        val files = filePathsOf("1 = 1", emptyList())
        conn.prepareStatement("DELETE FROM block_artifacts").use { st -> st.executeUpdate() }
        deleteFilesQuietly(files)
    }

    /** 全表文件产物路径（备份侧判定 / 测试断言用）。 */
    fun allFilePaths(): List<String> = filePathsOf("1 = 1", emptyList())

    /** 删除指定产物文件（restoreFrom 专用：文件系统副作用不随事务回滚，同 deleteForever 口径）。 */
    fun deleteArtifactFiles(paths: Iterable<String>) = deleteFilesQuietly(paths.toList())

    private fun filePathsOf(extraWhere: String, args: List<String>): List<String> =
        conn.prepareStatement(
            "SELECT file_path FROM block_artifacts WHERE file_path IS NOT NULL AND file_path != '' AND ($extraWhere)"
        ).use { st ->
            for ((i, a) in args.withIndex()) st.setString(i + 1, a)
            st.executeQuery().use { rs ->
                val out = mutableListOf<String>()
                while (rs.next()) out.add(rs.getString("file_path"))
                out
            }
        }

    /** 删行后删盘（失败仅记日志：派生缓存可重算，孤儿文件不阻断）。 */
    private fun deleteFilesQuietly(paths: List<String>) {
        for (path in paths) {
            try {
                val f = File(path)
                if (f.exists()) f.delete()
            } catch (e: Exception) {
                println("[BlockArtifactStore] artifact file delete failed (kept): $path: $e")
            }
        }
    }
}
