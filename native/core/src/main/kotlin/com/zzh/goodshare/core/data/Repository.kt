package com.zzh.goodshare.core.data

import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.Template
import com.zzh.goodshare.core.model.Workspace
import java.io.File
import java.sql.Connection

/** 列表排序（2026-09-30：时光机降为主列表的「排序维度」）。orderBy 唯一定义处。 */
enum class ItemSort(val orderBy: String) {
    NEWEST("created_at DESC, rowid DESC"),
    OLDEST("created_at ASC, rowid ASC"),
    PINNED_NEWEST("pinned_at DESC, created_at DESC"),
}

/** 快照导出结果（备份批对位，暂缓实现时先立载体）。 */
data class SnapshotResult(val itemCount: Long, val vaultExcluded: Long)

/** 恢复导入结果。 */
data class RestoreResult(val itemCount: Long)

/** 单条向量载荷（vec 按 dtype 解释：f32=小端 float32 / int8=量化字节）。 */
data class ItemEmbedding(val chunkIndex: Int, val dim: Int, val dtype: String, val vec: ByteArray)

/**
 * 收集数据仓库：UI 与 MCP 工具共用的唯一入口（lib/data/repository.dart 同步化移植，T1.5）。
 * 查询默认排除 Vault 与已删条目（PRD §7 隐私硬约束：WHERE is_vault=0 AND is_deleted=0）。
 *
 * 并发口径（逐字语义的平台移位，devlog 留痕）：Dart 侧 `synchronized` FIFO 写锁为
 * sqflite 异步交错而设；Kotlin 核心为**同步阻塞** API（JDBC），复合写操作天然串行
 * （调用方单线程写队列约束随 E3 平台层落），核心内无锁。事务内通知缓冲（_txnTouched/
 * _txnEnqueued）语义保形：事务提交后统一 flush。
 */
class Repository(
    private val conn: Connection,
    /**
     * 快照编辑连接工厂（T5.3a 备份批）：VACUUM INTO 产物需**独立连接**打开编辑压实
     * （SQLite VACUUM 只作用于连接的 main 库，无法经 ATTACH 达成）。桌面测试=DriverManager
     * xerial；生产=框架 SQLiteDatabase.openDatabase 包装（AppGraph 注入）。未装配时
     * snapshotTo fail-closed 报「快照通道未装配」——备份是显式功能，禁静默降级。
     */
    private val openSecondary: ((String) -> Connection)? = null,
) {

    // ── 通知面（ChangeNotifier + itemChanges 流的同步对位） ──
    val itemChangeListeners = mutableListOf<(String) -> Unit>()
    val changeListeners = mutableListOf<() -> Unit>()

    /** §3.12 任务入队通知沉降点（Notify-then-Pull）：任务行提交后回调一次，宿主自主触发 claim。 */
    var onTaskQueued: (() -> Unit)? = null

    /** 块产物存取（lib/data/repository.dart `late final blockArtifacts` 对位）。 */
    val blockArtifacts = BlockArtifactStore(conn)

    private val txnTouched = mutableSetOf<String>()
    private var txnEnqueued = false
    private var inTxn = false

    private fun notifyListeners() {
        for (l in changeListeners) {
            try {
                l()
            } catch (e: Exception) {
                println("[DEGRADE] repository listener error=$e")
            }
        }
    }

    private fun touchItem(id: String) {
        if (!inTxn) itemChangeListeners.forEach { it(id) } else txnTouched.add(id)
    }

    private fun emitTaskQueued() {
        val cb = onTaskQueued ?: return
        try {
            cb()
        } catch (e: Exception) {
            // 宿主缺席/通道瞬断在此消化，绝不回灌入队路径（§3.12.4 降级语义）
            println("[DEGRADE] task_queued_notify_failed error=$e")
        }
    }

    /** 批量事务：全成功才提交，中途出错整体回滚；提交后统一 flush 触达缓冲并广播一次。 */
    fun <T> transaction(block: (Repository) -> T): T {
        val prevAutoCommit = conn.autoCommit
        conn.autoCommit = false
        inTxn = true
        try {
            val result = block(this)
            conn.commit()
            if (txnTouched.isNotEmpty()) {
                for (id in txnTouched) itemChangeListeners.forEach { it(id) }
                txnTouched.clear()
            }
            if (txnEnqueued) {
                txnEnqueued = false
                emitTaskQueued()
            }
            notifyListeners()
            return result
        } catch (e: Exception) {
            try {
                conn.rollback()
            } catch (_: Exception) {
                // 回滚失败不吞主异常
            }
            txnTouched.clear()
            txnEnqueued = false
            throw e
        } finally {
            inTxn = false
            conn.autoCommit = prevAutoCommit
        }
    }

    // ── 条目 CRUD ──

    /** 入库；id 为空时生成 uuid。返回带 id 的完整条目。[inTxn]=批量事务中不单独广播。 */
    fun add(item: InboxItem, inTxn: Boolean = false): InboxItem {
        val full = if (item.id.isNullOrEmpty()) item.copyWith(id = InboxItem.newId()) else item
        insertMap(conn, "inbox_items", full.toMap())
        touchItem(full.id!!)
        if (!inTxnFlagForListeners()) notifyListeners()
        return full
    }

    private fun inTxnFlagForListeners(): Boolean = inTxn

    /** 列表/搜索：默认仅公开且未删；关键词命中标题/原文/人类态/标签。 */
    fun list(
        query: String? = null,
        type: String? = null,
        vault: Boolean = false,
        includeDeleted: Boolean = false,
        pinned: Boolean? = null,
        aiVisible: Boolean = false,
        sort: ItemSort = ItemSort.NEWEST,
        limit: Int = 50,
        offset: Int = 0,
    ): List<InboxItem> {
        val (where, args) = filters(query, type, vault, includeDeleted, pinned, aiVisible)
        val sql = "SELECT * FROM inbox_items WHERE $where ORDER BY ${sort.orderBy} LIMIT ? OFFSET ?"
        return conn.prepareStatement(sql).use { st ->
            for ((i, a) in args.withIndex()) st.setObject(i + 1, a)
            st.setInt(args.size + 1, limit)
            st.setInt(args.size + 2, offset)
            st.executeQuery().use { rs -> collectItems(rs) }
        }
    }

    /** 引用附件清单（迁移页）：attach_state=ref 未删条目（含 Vault——持有态修复与隐私无关）。 */
    fun listRefs(limit: Int = 500): List<InboxItem> =
        queryItems("SELECT * FROM inbox_items WHERE attach_state = ? AND is_deleted = 0 ORDER BY created_at DESC LIMIT ?", InboxItem.ATTACH_REF, limit)

    fun count(query: String? = null, type: String? = null, vault: Boolean = false, aiVisible: Boolean = false): Long {
        val (where, args) = filters(query, type, vault, includeDeleted = false, pinned = null, aiVisible = aiVisible)
        return conn.prepareStatement("SELECT COUNT(*) c FROM inbox_items WHERE $where").use { st ->
            for ((i, a) in args.withIndex()) st.setObject(i + 1, a)
            st.executeQuery().use { rs ->
                rs.next()
                rs.getLong("c")
            }
        }
    }

    /** 单条读取；默认不可见 Vault 与已删（MCP 走默认即安全）。 */
    fun byId(id: String, includeDeleted: Boolean = false, includeVault: Boolean = false, aiVisible: Boolean = false, inTxn: Boolean = false): InboxItem? {
        val conds = mutableListOf("id = ?")
        if (!includeDeleted) conds.add("is_deleted = 0")
        if (!includeVault) conds.add("is_vault = 0")
        // AI 可见性读门禁（v20）：保险箱浏览（includeVault）属 UI 口径，不叠加此过滤
        if (aiVisible && !includeVault) conds.add("ai_visible = 1")
        return conn.prepareStatement("SELECT * FROM inbox_items WHERE ${conds.joinToString(" AND ")} LIMIT 1").use { st ->
            st.setString(1, id)
            st.executeQuery().use { rs ->
                if (!rs.next()) null else InboxItem.fromMap(rowMap(rs))
            }
        }
    }

    fun listDeleted(limit: Int = 200): List<InboxItem> =
        queryItems("SELECT * FROM inbox_items WHERE is_deleted = 1 ORDER BY deleted_at DESC LIMIT ?", limit)

    /** 某天的公开条目（本机时区；get_timeline_context 时光机上下文）。 */
    fun listByDate(date: String, limit: Int = 200, aiVisible: Boolean = false): List<InboxItem> =
        conn.prepareStatement(
            "SELECT * FROM inbox_items WHERE is_vault = 0 AND is_deleted = 0 AND ai_visible = ? " +
                "AND date(created_at/1000, 'unixepoch', 'localtime') = ? ORDER BY created_at ASC LIMIT ?"
        ).use { st ->
            st.setInt(1, if (aiVisible) 1 else 0)
            st.setString(2, date)
            st.setInt(3, limit)
            st.executeQuery().use { rs -> collectItems(rs) }
        }

    /** 合并模式的追加候选：最近 merge 条目（同来源、公开、未删），窗口过滤归调用方。 */
    fun recentMergeItems(sourceApp: String? = null, limit: Int = 5): List<InboxItem> =
        conn.prepareStatement(
            "SELECT * FROM inbox_items WHERE collect_mode = 'merge' AND is_deleted = 0 AND is_vault = 0 " +
                "AND source_app IS ? ORDER BY created_at DESC, rowid DESC LIMIT ?"
        ).use { st ->
            if (sourceApp == null) st.setObject(1, null) else st.setString(1, sourceApp)
            st.setInt(2, limit)
            st.executeQuery().use { rs -> collectItems(rs) }
        }

    /** 按 id 更新列（键须合法列名，调用方保证）。乐观锁：成功写恒 +1；CAS 不符返回 false。 */
    fun update(id: String, values: Map<String, Any?>, expectedVersion: Long? = null, inTxn: Boolean = false): Boolean {
        if (values.isEmpty()) return false
        val setSql = values.keys.joinToString(", ") { "$it = ?" } + ", version = version + 1"
        val args = mutableListOf<Any?>(*(values.values.toTypedArray()), id)
        val where = if (expectedVersion == null) "id = ?" else "id = ? AND version = ?"
        if (expectedVersion != null) args.add(expectedVersion)
        val n = conn.prepareStatement("UPDATE inbox_items SET $setSql WHERE $where").use { st ->
            for ((i, a) in args.withIndex()) st.setObject(i + 1, a)
            st.executeUpdate()
        }
        if (n > 0) touchItem(id)
        if (n > 0 && !inTxnFlagForListeners()) notifyListeners()
        return n > 0
    }

    /** 软删除：is_deleted=1 + 取消关联队列任务；乐观锁保护（防 AI 改内容人删旧版本）。 */
    fun softDelete(id: String, expectedVersion: Long? = null, inTxn: Boolean = false): Boolean {
        val args = mutableListOf<Any?>(System.currentTimeMillis(), id)
        val where = if (expectedVersion == null) "id = ?" else "id = ? AND version = ?"
        if (expectedVersion != null) args.add(expectedVersion)
        val n = conn.prepareStatement(
            "UPDATE inbox_items SET is_deleted = 1, deleted_at = ?, version = version + 1 WHERE $where"
        ).use { st ->
            for ((i, a) in args.withIndex()) st.setObject(i + 1, a)
            st.executeUpdate()
        }
        if (n == 0) return false
        conn.prepareStatement(
            "UPDATE ai_task_queue SET status = 'cancelled' WHERE item_id = ? AND status IN ('pending', 'processing')"
        ).use { st ->
            st.setString(1, id)
            st.executeUpdate()
        }
        touchItem(id)
        if (!inTxnFlagForListeners()) notifyListeners()
        return true
    }

    fun restore(id: String, inTxn: Boolean = false): Boolean {
        val n = conn.prepareStatement(
            "UPDATE inbox_items SET is_deleted = 0, deleted_at = NULL, version = version + 1 WHERE id = ?"
        ).use { st ->
            st.setString(1, id)
            st.executeUpdate()
        }
        if (n == 0) return false
        touchItem(id)
        if (!inTxnFlagForListeners()) notifyListeners()
        return true
    }

    /** 立即彻底删除单条已删条目（含附件），不保留恢复窗口（最近删除页手动操作）。
     *  ① 附件删除是文件系统副作用，不随事务回滚——动作层禁止把它放进批量事务；
     *  ② 不做 CAS——物理删除后行即消失，版本语义无意义（且先删文件再删行会留下孤儿文件）。 */
    fun deleteForever(id: String, inTxn: Boolean = false) {
        val item = byId(id, includeDeleted = true, includeVault = true, inTxn = inTxn) ?: return
        val f = item.rawFilePath
        if (!f.isNullOrEmpty()) {
            try {
                val file = java.io.File(f)
                if (file.exists()) file.delete()
            } catch (_: Exception) {
                /* 附件可能已不存在，忽略 */
            }
        }
        // 块产物文件联动清理（§2.2 纪律 7）：先于删行收集 file_path（行删即级联丢路径）
        blockArtifacts.clearForItem(id, inTxn = inTxn)
        conn.prepareStatement("DELETE FROM inbox_items WHERE id = ?").use { st ->
            st.setString(1, id)
            st.executeUpdate()
        }
        if (!inTxn) notifyListeners()
    }

    /** 清空回收站（立即物理删除全部已删条目）。 */
    fun purgeAllDeleted(): Int = purgeDeleted(retentionMs = 0)

    /** 物理删除过期已删条目（含附件与块产物文件联动；Dart purgeDeleted 同步化移植）。 */
    fun purgeDeleted(retentionMs: Long = 30L * 24 * 60 * 60 * 1000): Int {
        val cutoff = System.currentTimeMillis() - retentionMs
        val rows = mutableListOf<Pair<String, String?>>()
        conn.prepareStatement(
            "SELECT id, raw_file_path FROM inbox_items " +
                "WHERE is_deleted = 1 AND deleted_at IS NOT NULL AND deleted_at <= ?"
        ).use { st ->
            st.setLong(1, cutoff)
            st.executeQuery().use { rs ->
                while (rs.next()) rows.add(rs.getString("id") to rs.getString("raw_file_path"))
            }
        }
        for ((id, f) in rows) {
            if (!f.isNullOrEmpty()) {
                try {
                    val file = java.io.File(f)
                    if (file.exists()) file.delete()
                } catch (_: Exception) {
                    /* 附件可能已不存在，忽略 */
                }
            }
            // 块产物文件联动清理（§2.2 纪律 7）：须在删条目行之前——行删即外键级联，产物行与 file_path 一并消失
            blockArtifacts.clearForItem(id)
            conn.prepareStatement("DELETE FROM inbox_items WHERE id = ?").use { st ->
                st.setString(1, id)
                st.executeUpdate()
            }
        }
        if (rows.isNotEmpty()) notifyListeners()
        return rows.size
    }

    /** list/count 共用过滤面（查询逐字对齐 Dart _filters）。 */
    private fun filters(
        query: String? = null,
        type: String? = null,
        vault: Boolean = false,
        includeDeleted: Boolean = false,
        pinned: Boolean?,
        aiVisible: Boolean = false,
    ): Pair<String, List<Any?>> {
        val where = mutableListOf("is_vault = ?")
        val args = mutableListOf<Any?>(if (vault) 1 else 0)
        if (!includeDeleted) where.add("is_deleted = 0")
        if (aiVisible) where.add("ai_visible = 1")
        if (pinned != null) where.add(if (pinned) "pinned_at IS NOT NULL" else "pinned_at IS NULL")
        val q = query?.trim() ?: ""
        if (q.isNotEmpty()) {
            val like = "%$q%"
            where.add("(human_title LIKE ? OR raw_content LIKE ? OR human_md LIKE ? OR tags LIKE ?)")
            args.addAll(listOf(like, like, like, like))
        }
        if (!type.isNullOrEmpty()) {
            where.add("item_type = ?")
            args.add(type)
        }
        return where.joinToString(" AND ") to args
    }    /** 标记条目 AI 处理失败：is_processed=-1（队列内部记账），version +1 并广播。 */
    fun markItemFailed(itemId: String): Boolean {
        val n = conn.prepareStatement(
            "UPDATE inbox_items SET is_processed = -1, version = version + 1 WHERE id = ?"
        ).use { st ->
            st.setString(1, itemId)
            st.executeUpdate()
        }
        if (n > 0) notifyListeners()
        return n > 0
    }
    // ── 工作区（2026-09-30：条目集合容器，多对多；工作区不得成为隐私隔离后门） ──

    fun createWorkspace(name: String): Workspace {
        val ws = Workspace(
            id = InboxItem.newId(),
            name = name.trim(),
            createdAt = System.currentTimeMillis(),
        )
        insertMap(conn, "workspaces", ws.toMap())
        notifyListeners()
        return ws
    }

    fun renameWorkspace(id: String, name: String) {
        conn.prepareStatement("UPDATE workspaces SET name = ? WHERE id = ?").use { st ->
            st.setString(1, name.trim())
            st.setString(2, id)
            st.executeUpdate()
        }
        notifyListeners()
    }

    /** 删除工作区；关系行由外键级联清理（PRAGMA foreign_keys=ON 已开）。 */
    fun deleteWorkspace(id: String) {
        conn.prepareStatement("DELETE FROM workspaces WHERE id = ?").use { st ->
            st.setString(1, id)
            st.executeUpdate()
        }
        notifyListeners()
    }

    fun listWorkspaces(): List<Workspace> =
        conn.prepareStatement("SELECT * FROM workspaces ORDER BY created_at DESC").use { st ->
            st.executeQuery().use { rs ->
                val out = mutableListOf<Workspace>()
                while (rs.next()) out.add(Workspace.fromMap(rowMap(rs)))
                out
            }
        }

    /** 单个工作区（不存在返回 null）。 */
    fun byIdWorkspace(id: String, inTxn: Boolean = false): Workspace? =
        conn.prepareStatement("SELECT * FROM workspaces WHERE id = ? LIMIT 1").use { st ->
            st.setString(1, id)
            st.executeQuery().use { rs ->
                if (!rs.next()) null else Workspace.fromMap(rowMap(rs))
            }
        }

    /** 加入工作区；重复加入**幂等**（主键冲突忽略，不报错）。 */
    fun addToWorkspace(workspaceId: String, itemId: String, inTxn: Boolean = false) {
        conn.prepareStatement(
            "INSERT OR IGNORE INTO workspace_items (workspace_id, item_id, added_at) VALUES (?, ?, ?)"
        ).use { st ->
            st.setString(1, workspaceId)
            st.setString(2, itemId)
            st.setLong(3, System.currentTimeMillis())
            st.executeUpdate()
        }
        notifyListeners()
    }

    fun removeFromWorkspace(workspaceId: String, itemId: String) {
        conn.prepareStatement("DELETE FROM workspace_items WHERE workspace_id = ? AND item_id = ?").use { st ->
            st.setString(1, workspaceId)
            st.setString(2, itemId)
            st.executeUpdate()
        }
        notifyListeners()
    }

    /** 某工作区内的条目——与 list 同口径：默认排除 Vault 与已删。 */
    fun listWorkspaceItems(workspaceId: String, vault: Boolean = false, aiVisible: Boolean = false): List<InboxItem> =
        conn.prepareStatement(
            "SELECT i.* FROM inbox_items AS i JOIN workspace_items AS wi ON wi.item_id = i.id " +
                "WHERE wi.workspace_id = ? AND i.is_vault = ? AND i.is_deleted = 0 " +
                (if (aiVisible) "AND i.ai_visible = 1 " else "") +
                "ORDER BY i.created_at DESC"
        ).use { st ->
            st.setString(1, workspaceId)
            st.setInt(2, if (vault) 1 else 0)
            st.executeQuery().use { rs -> collectItems(rs) }
        }

    /** 某条目所属的工作区（详情页展示「在哪些工作区」）。 */
    fun listItemWorkspaces(itemId: String): List<Workspace> =
        conn.prepareStatement(
            "SELECT w.* FROM workspaces AS w JOIN workspace_items AS wi ON wi.workspace_id = w.id " +
                "WHERE wi.item_id = ? ORDER BY w.created_at DESC"
        ).use { st ->
            st.setString(1, itemId)
            st.executeQuery().use { rs ->
                val out = mutableListOf<Workspace>()
                while (rs.next()) out.add(Workspace.fromMap(rowMap(rs)))
                out
            }
        }

    // ── 内容生产模板（2026-10-14 v23，ai-template：AI 托管 + 双视图；不经条目命令协议） ──

    fun createTemplate(workspaceId: String, name: String, description: String?, bodyMd: String, origin: String = "ai"): Template {
        val now = System.currentTimeMillis()
        val t = Template(
            id = InboxItem.newId(),
            workspaceId = workspaceId,
            name = name.trim(),
            description = description?.trim(),
            bodyMd = bodyMd,
            origin = origin,
            version = 0,
            createdAt = now,
            updatedAt = now,
        )
        insertMap(conn, "templates", t.toMap())
        notifyListeners()
        return t
    }

    /** 更新模板（白名单补丁 + 乐观锁）：CAS 冲突抛 StateError；version 每次 +1。 */
    fun updateTemplate(id: String, name: String? = null, description: String? = null, bodyMd: String? = null, expectedVersion: Long? = null): Template? {
        val cur = byIdTemplate(id) ?: return null
        if (expectedVersion != null && expectedVersion != cur.version) {
            throw IllegalStateException("模板版本冲突（expected $expectedVersion，current ${cur.version}）")
        }
        val patch = linkedMapOf<String, Any?>()
        if (name != null) patch["name"] = name.trim()
        if (description != null) patch["description"] = description.trim()
        if (bodyMd != null) patch["body_md"] = bodyMd  // Dart 'body_md': ?bodyMd null-aware：null 时整键不落
        patch["version"] = cur.version + 1
        patch["updated_at"] = System.currentTimeMillis()
        conn.prepareStatement("UPDATE templates SET ${patch.keys.joinToString(", ") { "$it = ?" }} WHERE id = ?").use { st ->
            for ((i, v) in patch.values.withIndex()) st.setObject(i + 1, v)
            st.setString(patch.size + 1, id)
            st.executeUpdate()
        }
        notifyListeners()
        return byIdTemplate(id)
    }

    /** 删除模板。不影响已产出的 template_output（松散关联无 FK 级联，产出归档保留）。 */
    fun deleteTemplate(id: String) {
        conn.prepareStatement("DELETE FROM templates WHERE id = ?").use { st ->
            st.setString(1, id)
            st.executeUpdate()
        }
        notifyListeners()
    }

    /** 模板列表（按更新时间倒序）；workspaceId 非空则按工作区过滤。 */
    fun listTemplates(workspaceId: String? = null): List<Template> {
        val sql = if (workspaceId == null) "SELECT * FROM templates ORDER BY updated_at DESC"
        else "SELECT * FROM templates WHERE workspace_id = ? ORDER BY updated_at DESC"
        return conn.prepareStatement(sql).use { st ->
            if (workspaceId != null) st.setString(1, workspaceId)
            st.executeQuery().use { rs ->
                val out = mutableListOf<Template>()
                while (rs.next()) out.add(Template.fromMap(rowMap(rs)))
                out
            }
        }
    }

    /** 单个模板（不存在返回 null）。 */
    fun byIdTemplate(id: String, inTxn: Boolean = false): Template? =
        conn.prepareStatement("SELECT * FROM templates WHERE id = ? LIMIT 1").use { st ->
            st.setString(1, id)
            st.executeQuery().use { rs ->
                if (!rs.next()) null else Template.fromMap(rowMap(rs))
            }
        }

    // ── AI 任务队列（§3.12 Notify-then-Pull / §4 占位守卫 / 远程集合单点） ──

    /** 入队后台 AI 任务（摄入与 reprocess 共用）。taskAction 可空＝按 item_type 通用重构。
     *  返回 task_id（= job_id）。无事务=本条 insert 自成原子提交可立即通知；事务内缓冲提交后发。 */
    fun enqueueTask(itemId: String, taskAction: String?, inTxn: Boolean = false): String {
        val taskId = InboxItem.newId()
        insertMap(
            conn, "ai_task_queue", linkedMapOf(
                "task_id" to taskId,
                "item_id" to itemId,
                "task_action" to taskAction,
                "status" to "pending",
                "updated_at" to System.currentTimeMillis(),
            )
        )
        if (!inTxn) emitTaskQueued() else txnEnqueued = true
        return taskId
    }

    /** 某条目 active（pending/processing）任务的 block 动作串（§6.6 入队互斥与 get_item 共用）。 */
    fun activeBlockActionsOf(itemId: String): List<String> =
        conn.prepareStatement(
            "SELECT task_action FROM ai_task_queue WHERE item_id = ? AND status IN ('pending', 'processing')"
        ).use { st ->
            st.setString(1, itemId)
            st.executeQuery().use { rs ->
                val out = mutableListOf<String>()
                while (rs.next()) {
                    val a = rs.getString("task_action")
                    if (TaskActionCodec.isBlockAction(a)) out.add(a)
                }
                out
            }
        }

    /** 某条目是否存在指定动作（完整相等）的 active 任务（ai-template §6 入队互斥）。 */
    fun hasActiveTaskAction(itemId: String, action: String): Boolean =
        conn.prepareStatement(
            "SELECT 1 FROM ai_task_queue WHERE item_id = ? AND status IN ('pending', 'processing') " +
                "AND task_action = ? LIMIT 1"
        ).use { st ->
            st.setString(1, itemId)
            st.setString(2, action)
            st.executeQuery().use { rs -> rs.next() }
        }

    /** 某条目 active 的 block 任务行（get_item 的 block_tasks 字段数据源——软引导，硬拒绝在动作层）。 */
    fun activeBlockTasksOf(itemId: String): List<Map<String, Any?>> =
        conn.prepareStatement(
            "SELECT task_id, task_action, status, updated_at, last_note FROM ai_task_queue " +
                "WHERE item_id = ? AND status IN ('pending', 'processing') ORDER BY rowid"
        ).use { st ->
            st.setString(1, itemId)
            st.executeQuery().use { rs ->
                val out = mutableListOf<Map<String, Any?>>()
                while (rs.next()) {
                    val row = rowMap(rs)
                    if (TaskActionCodec.isBlockAction(row["task_action"] as? String)) out.add(row)
                }
                out
            }
        }

    /** 待处理任务总数（前台服务通知进度用）。 */
    fun pendingCount(): Long =
        conn.prepareStatement("SELECT COUNT(*) c FROM ai_task_queue WHERE status = 'pending'").use { st ->
            st.executeQuery().use { rs ->
                rs.next()
                rs.getLong("c")
            }
        }

    /** AI 任务队列快照（含关联条目信息；条目已删也能查到）。按 rowid 倒序。 */
    fun listTasks(limit: Int = 50): List<Map<String, Any?>> =
        conn.prepareStatement(
            "SELECT q.task_id, q.item_id, q.task_action, q.status, q.updated_at, q.last_note, " +
                "i.human_title, i.item_type, i.is_processed " +
                "FROM ai_task_queue AS q LEFT JOIN inbox_items AS i ON i.id = q.item_id " +
                "ORDER BY q.rowid DESC LIMIT ?"
        ).use { st ->
            st.setInt(1, limit)
            st.executeQuery().use { rs ->
                val out = mutableListOf<Map<String, Any?>>()
                while (rs.next()) out.add(rowMap(rs))
                out
            }
        }

    /** 该条目最近一次任务（失败原因给人看也给 AI 读——2026-09-28 决策）。 */
    fun lastTaskOf(itemId: String): Map<String, Any?>? =
        conn.prepareStatement(
            "SELECT task_id, item_id, task_action, status, updated_at, last_note " +
                "FROM ai_task_queue WHERE item_id = ? ORDER BY rowid DESC LIMIT 1"
        ).use { st ->
            st.setString(1, itemId)
            st.executeQuery().use { rs ->
                if (!rs.next()) null else rowMap(rs)
            }
        }

    /** 条目最近的任务历史（含 completed/failed；D4 链式防重用）。 */
    fun recentTasksOf(itemId: String, limit: Int = 20): List<Map<String, Any?>> =
        conn.prepareStatement(
            "SELECT * FROM ai_task_queue WHERE item_id = ? ORDER BY rowid DESC LIMIT ?"
        ).use { st ->
            st.setString(1, itemId)
            st.setInt(2, limit)
            st.executeQuery().use { rs ->
                val out = mutableListOf<Map<String, Any?>>()
                while (rs.next()) out.add(rowMap(rs))
                out
            }
        }

    /** 按 task_id 查单个任务（MCP get_job_status 用；条目已删也能查到）。 */
    fun taskById(taskId: String): Map<String, Any?>? =
        conn.prepareStatement("SELECT * FROM ai_task_queue WHERE task_id = ? LIMIT 1").use { st ->
            st.setString(1, taskId)
            st.executeQuery().use { rs ->
                if (!rs.next()) null else rowMap(rs)
            }
        }

    /** 暂停任务：pending → paused（不被认领但保留可恢复）；processing 不打断。 */
    fun pauseTask(taskId: String): Boolean =
        conn.prepareStatement(
            "UPDATE ai_task_queue SET status = 'paused', updated_at = ? WHERE task_id = ? AND status = 'pending'"
        ).use { st ->
            st.setLong(1, System.currentTimeMillis())
            st.setString(2, taskId)
            st.executeUpdate() > 0
        }

    /** 启动（恢复）任务：paused / failed / cancelled → pending。 */
    fun resumeTask(taskId: String): Boolean =
        conn.prepareStatement(
            "UPDATE ai_task_queue SET status = 'pending', updated_at = ? " +
                "WHERE task_id = ? AND status IN ('paused', 'failed', 'cancelled')"
        ).use { st ->
            st.setLong(1, System.currentTimeMillis())
            st.setString(2, taskId)
            st.executeUpdate() > 0
        }

    /** 删除任务（仅从队列移除，不删条目）。 */
    fun deleteTask(taskId: String): Boolean =
        conn.prepareStatement("DELETE FROM ai_task_queue WHERE task_id = ?").use { st ->
            st.setString(1, taskId)
            st.executeUpdate() > 0
        }

    /** 待处理队列任务快照（本进程消费者接管，先进先出）。
     *  **占位守卫（ai-app-split §4）**：SQL 层排除远程集合——防 PlaceholderReconstructor
     *  把远程任务「占位完成」，宿主永远 claim 不到。 */
    fun pendingTasks(limit: Int = 20): List<Map<String, Any?>> =
        conn.prepareStatement(
            "SELECT * FROM ai_task_queue WHERE status = 'pending' " +
                "AND COALESCE(task_action, '') NOT IN ('llm_summarize', 'llm_tags') " +
                "AND COALESCE(task_action, '') NOT LIKE 'block_summarize:%' " +
                "AND COALESCE(task_action, '') NOT LIKE 'template_apply:%' " +
                "ORDER BY rowid LIMIT ?"
        ).use { st ->
            st.setInt(1, limit)
            st.executeQuery().use { rs ->
                val out = mutableListOf<Map<String, Any?>>()
                while (rs.next()) out.add(rowMap(rs))
                out
            }
        }

    /** 远程任务认领（claim_ai_task 数据源）：最旧 pending 且 isRemoteTaskAction 的任务，原子置 processing。 */
    fun claimRemoteTask(): Map<String, Any?>? {
        val task = conn.prepareStatement(
            "SELECT * FROM ai_task_queue WHERE status = 'pending' " +
                "AND (task_action IN ('llm_summarize', 'llm_tags') " +
                "OR task_action LIKE 'block_summarize:%' " +
                "OR task_action LIKE 'template_apply:%') ORDER BY rowid LIMIT 1"
        ).use { st ->
            st.executeQuery().use { rs ->
                if (!rs.next()) null else rowMap(rs)
            }
        } ?: return null
        val ok = claimTask(task["task_id"] as String)
        return if (ok) task else null
    }

    /** 认领任务：pending → processing（并发认领只有一个 UPDATE 生效）。 */
    fun claimTask(taskId: String): Boolean =
        conn.prepareStatement(
            "UPDATE ai_task_queue SET status = 'processing', updated_at = ? WHERE task_id = ? AND status = 'pending'"
        ).use { st ->
            st.setLong(1, System.currentTimeMillis())
            st.setString(2, taskId)
            st.executeUpdate() > 0
        }

    /** 放弃认领（§3.12 Release 原语）：processing → pending，立即可被再次认领。 */
    fun releaseRemoteTask(taskId: String): Boolean =
        conn.prepareStatement(
            "UPDATE ai_task_queue SET status = 'pending', updated_at = ? WHERE task_id = ? AND status = 'processing'"
        ).use { st ->
            st.setLong(1, System.currentTimeMillis())
            st.setString(2, taskId)
            st.executeUpdate() > 0
        }

    /** 结束任务：completed / failed / cancelled。note=原因说明（人 AI 同读一份）。 */
    fun finishTask(taskId: String, status: String, note: String? = null) {
        // Dart 'last_note': ?note null-aware：note=null 时整键不落（不清既有 last_note）
        val sql = if (note == null) "UPDATE ai_task_queue SET status = ? WHERE task_id = ?"
        else "UPDATE ai_task_queue SET status = ?, last_note = ? WHERE task_id = ?"
        conn.prepareStatement(sql).use { st ->
            st.setString(1, status)
            if (note != null) {
                st.setString(2, note)
                st.setString(3, taskId)
            } else {
                st.setString(2, taskId)
            }
            st.executeUpdate()
        }
    }

    /** 心跳：刷新 updated_at 标记活跃处理（防误判僵尸回收）。 */
    fun touchTask(taskId: String) {
        conn.prepareStatement("UPDATE ai_task_queue SET updated_at = ? WHERE task_id = ?").use { st ->
            st.setLong(1, System.currentTimeMillis())
            st.setString(2, taskId)
            st.executeUpdate()
        }
    }

    /** 回收僵尸任务：processing 且 updated_at 超时 → pending（心跳持续刷新不误杀）。 */
    fun reclaimStaleTasks(timeoutMs: Long = 30_000L): Int {
        val threshold = System.currentTimeMillis() - timeoutMs
        return conn.prepareStatement(
            "UPDATE ai_task_queue SET status = 'pending' WHERE status = 'processing' " +
                "AND (updated_at IS NULL OR updated_at < ?)"
        ).use { st ->
            st.setLong(1, threshold)
            st.executeUpdate()
        }
    }

    // ── AI 写回可逆日志（ai-writeback-revert §3/§6，schema v19） ──

    /** 追加 AI 写回快照。非事务内调用顺手做有界清理（每篇最近 20 条 + 30 天 TTL）。 */
    fun insertAiRevision(docId: String, snapshot: String, source: String = "ai_writeback", metaJson: String? = null, inTxn: Boolean = false) {
        insertMap(
            conn, "ai_revisions", linkedMapOf(
                "doc_id" to docId,
                "ts" to System.currentTimeMillis(),
                "snapshot" to snapshot,
                "source" to source,
                "meta_json" to metaJson,
            )
        )
        if (!inTxn) pruneAiRevisions(docId)
    }

    /** 有界保留：每篇最近 20 条 + 30 天 TTL。 */
    fun pruneAiRevisions(docId: String, inTxn: Boolean = false) {
        conn.prepareStatement(
            "DELETE FROM ai_revisions WHERE doc_id = ? AND id NOT IN " +
                "(SELECT id FROM ai_revisions WHERE doc_id = ? ORDER BY ts DESC LIMIT 20)"
        ).use { st ->
            st.setString(1, docId)
            st.setString(2, docId)
            st.executeUpdate()
        }
        val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        conn.prepareStatement("DELETE FROM ai_revisions WHERE ts < ?").use { st ->
            st.setLong(1, cutoff)
            st.executeUpdate()
        }
    }

    /** 最新一条 AI 写回快照（RESTORED 态「恢复 AI 改动」的恢复源）。 */
    fun latestAiRevision(docId: String, inTxn: Boolean = false): String? =
        conn.prepareStatement(
            "SELECT snapshot FROM ai_revisions WHERE doc_id = ? ORDER BY ts DESC LIMIT 1"
        ).use { st ->
            st.setString(1, docId)
            st.executeQuery().use { rs ->
                if (!rs.next()) null else rs.getString("snapshot")
            }
        }

    /** 列出某篇的 AI 写回快照（接管后历史检索面，时间倒序，限 50）。 */
    fun listAiRevisions(docId: String, inTxn: Boolean = false): List<Map<String, Any?>> =
        conn.prepareStatement(
            "SELECT * FROM ai_revisions WHERE doc_id = ? ORDER BY ts DESC LIMIT 50"
        ).use { st ->
            st.setString(1, docId)
            st.executeQuery().use { rs ->
                val out = mutableListOf<Map<String, Any?>>()
                while (rs.next()) out.add(rowMap(rs))
                out
            }
        }

    // ── 草稿表（drafts）：大段输入防抖落盘，进程被杀可恢复 ──

    /** 草稿落盘：插入或覆盖（主键冲突替换）。 */
    fun upsertDraft(id: String, targetId: String, content: String) {
        conn.prepareStatement(
            "INSERT OR REPLACE INTO drafts (id, target_id, content, updated_at) VALUES (?, ?, ?, ?)"
        ).use { st ->
            st.setString(1, id)
            st.setString(2, targetId)
            st.setString(3, content)
            st.setLong(4, System.currentTimeMillis())
            st.executeUpdate()
        }
    }

    /** 读取草稿正文；无则返回 null。 */
    fun getDraft(id: String): String? =
        conn.prepareStatement("SELECT content FROM drafts WHERE id = ? LIMIT 1").use { st ->
            st.setString(1, id)
            st.executeQuery().use { rs ->
                if (!rs.next()) null else rs.getString("content")
            }
        }

    /** 删除草稿（保存 / 丢弃后调用）。 */
    fun deleteDraft(id: String) {
        conn.prepareStatement("DELETE FROM drafts WHERE id = ?").use { st ->
            st.setString(1, id)
            st.executeUpdate()
        }
    }

    // ── 向量派生数据（schema v9：派生缓存治理，不 bump 乐观锁、不 notifyListeners） ──

    /** 整体替换某条目在某模型下的全部向量（分块嵌入；事务内删旧插新）。 */
    fun replaceItemEmbeddings(itemId: String, model: String, vectors: List<ItemEmbedding>) {
        val prev = conn.autoCommit
        conn.autoCommit = false
        try {
            conn.prepareStatement("DELETE FROM item_embeddings WHERE item_id = ? AND model = ?").use { st ->
                st.setString(1, itemId)
                st.setString(2, model)
                st.executeUpdate()
            }
            val now = System.currentTimeMillis()
            conn.prepareStatement(
                "INSERT INTO item_embeddings (item_id, model, chunk_index, dim, dtype, vec, created_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?)"
            ).use { st ->
                for (v in vectors) {
                    st.setString(1, itemId)
                    st.setString(2, model)
                    st.setInt(3, v.chunkIndex)
                    st.setInt(4, v.dim)
                    st.setString(5, v.dtype)
                    st.setBytes(6, v.vec)
                    st.setLong(7, now)
                    st.executeUpdate()
                }
            }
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

    /** 删除某条目的向量（缺省全模型；换模型重算前清旧档）。 */
    fun deleteItemEmbeddings(itemId: String, model: String? = null) {
        val sql = if (model == null) "DELETE FROM item_embeddings WHERE item_id = ?"
        else "DELETE FROM item_embeddings WHERE item_id = ? AND model = ?"
        conn.prepareStatement(sql).use { st ->
            st.setString(1, itemId)
            if (model != null) st.setString(2, model)
            st.executeUpdate()
        }
    }

    /** 当前库内向量总行数（体积观测与测试用）。 */
    fun embeddingsCount(): Long =
        conn.prepareStatement("SELECT COUNT(*) c FROM item_embeddings").use { st ->
            st.executeQuery().use { rs ->
                rs.next()
                rs.getLong("c")
            }
        }

    /** 当前 DB schema 版本（备份 manifest 记录用）。user_version=sqflite 维护的应用级版本。 */
    fun schemaVersion(): Long =
        conn.prepareStatement("PRAGMA user_version").use { st ->
            st.executeQuery().use { rs ->
                rs.next()
                rs.getLong(1)
            }
        }

    // ── 快照导出与恢复导入（备份批 T5.3a；test/s3_backup_test.dart 快照三例镜像） ──

    /**
     * 快照导出到 [dest]（lib/data/repository.dart snapshotTo 逐字镜像）：
     * SQLite ≥3.22 门 → `VACUUM INTO ?` 至临时文件 → 独立连接打开快照 →
     * 删 Vault 三连删（队列按 item_id 子查询 / 草稿按 target_id 前缀关联 / 本体）+
     * 派生表整表清（item_embeddings / block_artifacts——可全量重算，备份只保护事实源）
     * → VACUUM 压实（已删正文不得留在文件里）→ 成功才 rename 转正。
     */
    fun snapshotTo(dest: File): SnapshotResult {
        // SQLite 版本门（3.22+ VACUUM INTO）：minSdk 34 系统库恒满足，保留照录为防御语义
        val ver = conn.prepareStatement("SELECT sqlite_version() AS v").use { st ->
            st.executeQuery().use { rs -> rs.next(); rs.getString("v") }
        }
        if (!sqliteVersionAtLeast(ver, 3, 22)) {
            throw IllegalStateException("备份不可用：本机 SQLite $ver 过旧（备份需 3.22+）")
        }
        val opener = openSecondary
            ?: throw IllegalStateException("快照通道未装配（Repository openSecondary 工厂未注入）")
        val temp = File(dest.path + ".snap.part")
        if (temp.exists()) temp.delete()
        conn.prepareStatement("VACUUM INTO ?").use { st ->
            st.setString(1, temp.path)
            st.executeUpdate()
        }
        val snap = opener(temp.path)
        try {
            fun count(sql: String): Long =
                snap.prepareStatement(sql).use { st ->
                    st.executeQuery().use { rs -> rs.next(); rs.getLong(1) }
                }
            val vaultCount = count("SELECT COUNT(*) c FROM inbox_items WHERE is_vault = 1")
            val embCount = count("SELECT COUNT(*) c FROM item_embeddings")
            val blockArtCount = count("SELECT COUNT(*) c FROM block_artifacts")
            if (vaultCount > 0 || embCount > 0 || blockArtCount > 0) {
                val prevAutoCommit = snap.autoCommit
                snap.autoCommit = false
                try {
                    // 先删依赖方（队列按 item_id 级联/草稿按 target_id 前缀 'edit:<itemId>:<field>'），再删本体
                    fun ex(sql: String) = snap.createStatement().use { it.executeUpdate(sql) }
                    ex("DELETE FROM ai_task_queue WHERE item_id IN (SELECT id FROM inbox_items WHERE is_vault = 1)")
                    ex(
                        "DELETE FROM drafts WHERE EXISTS (SELECT 1 FROM inbox_items v " +
                            "WHERE v.is_vault = 1 AND drafts.target_id LIKE 'edit:' || v.id || ':%')"
                    )
                    ex("DELETE FROM inbox_items WHERE is_vault = 1")
                    ex("DELETE FROM item_embeddings")
                    ex("DELETE FROM block_artifacts")
                    snap.commit()
                } catch (e: Exception) {
                    try {
                        snap.rollback()
                    } catch (_: Exception) {
                        // 回滚失败不吞主异常
                    }
                    throw e
                } finally {
                    snap.autoCommit = prevAutoCommit
                }
                snap.createStatement().use { it.execute("VACUUM") } // 物理回收页：已删正文不得留在文件里
            }
            val kept = count("SELECT COUNT(*) c FROM inbox_items")
            snap.close()
            if (dest.exists()) dest.delete()
            if (!temp.renameTo(dest)) throw IllegalStateException("快照转正失败（rename）：${temp.path}")
            return SnapshotResult(itemCount = kept, vaultExcluded = vaultCount)
        } catch (e: Exception) {
            try {
                snap.close()
            } catch (_: Exception) {
                // 主异常优先
            }
            // 失败路径清理半成品快照（2026-12-16 评审）：VACUUM INTO 成功但后续编辑/rename
            // 失败时 .snap.part 残留文件系统；多次失败累积占用存储。rename 成功路径 temp
            // 已转正无需清理，此处只删仍存在的临时文件。
            try {
                if (temp.exists()) temp.delete()
            } catch (_: Exception) {
                // 清理失败不吞主异常（下次成功导出会先删旧 temp，:947）
            }
            throw e
        }
    }

    /** 版本比较：按数字段比较避免字符串序误判（'3.9' vs '3.22'）。 */
    private fun sqliteVersionAtLeast(ver: String, major: Int, minor: Int): Boolean {
        val parts = ver.split('.').map { it.toIntOrNull() ?: 0 }
        val maj = parts.getOrElse(0) { 0 }
        val min = parts.getOrElse(1) { 0 }
        return maj > major || (maj == major && min >= minor)
    }

    /**
     * 从快照文件 [src] 全量恢复（lib/data/repository.dart restoreFrom 逐字镜像；
     * §5 设计：云端为源，本地被整体替换）。ATTACH + 单事务 DELETE+INSERT FROM 六表
     * （含工作区两表=用户事实数据；rowid 随 INSERT...SELECT 保留——FTS5 外容表映射依赖），
     * 中途失败整体回滚；派生向量随事实源一起失效归零；stale 产物文件事务外删盘（不随回滚）。
     */
    fun restoreFrom(src: File): RestoreResult {
        // 恢复即清的文件侧准备：先收本地产物文件路径——事务内清行后文件路径无从再查
        val staleArtifactFiles = blockArtifacts.allFilePaths()
        conn.prepareStatement("ATTACH DATABASE ? AS gs_backup").use { st ->
            st.setString(1, src.path)
            st.executeUpdate()
        }
        try {
            transaction { _ ->
                for (t in listOf(
                    "inbox_items",
                    "ai_task_queue",
                    "daily_metrics",
                    "drafts",
                    "workspaces",
                    "workspace_items",
                )) {
                    conn.createStatement().use { st ->
                        st.executeUpdate("DELETE FROM $t")
                        st.executeUpdate("INSERT INTO $t SELECT * FROM gs_backup.$t")
                    }
                }
                // 派生向量随本地事实源一起失效（快照里本就没有；旧向量指向恢复前条目）→ 清空待重算
                conn.createStatement().use { st ->
                    st.executeUpdate("DELETE FROM item_embeddings")
                    st.executeUpdate("DELETE FROM block_artifacts")
                }
            }
        } finally {
            conn.createStatement().use { it.execute("DETACH DATABASE gs_backup") }
        }
        blockArtifacts.deleteArtifactFiles(staleArtifactFiles)
        val kept = conn.prepareStatement("SELECT COUNT(*) c FROM inbox_items").use { st ->
            st.executeQuery().use { rs -> rs.next(); rs.getLong(1) }
        }
        // 广播已由 transaction{ } 提交后统一发出（ChangeNotifier notifyListeners 对位）
        return RestoreResult(itemCount = kept)
    }

    // ── JDBC helpers（Dart sqflite 调用形态对位） ──

    private fun insertMap(conn: Connection, table: String, values: Map<String, Any?>) {
        val cols = values.keys.joinToString(", ")
        val ph = values.keys.joinToString(", ") { "?" }
        conn.prepareStatement("INSERT INTO $table ($cols) VALUES ($ph)").use { st ->
            for ((i, v) in values.values.withIndex()) st.setObject(i + 1, v)
            st.executeUpdate()
        }
    }

    private fun queryItems(sql: String, vararg args: Any?): List<InboxItem> =
        conn.prepareStatement(sql).use { st ->
            for ((i, a) in args.withIndex()) st.setObject(i + 1, a)
            st.executeQuery().use { rs -> collectItems(rs) }
        }

    private fun collectItems(rs: java.sql.ResultSet): List<InboxItem> {
        val out = mutableListOf<InboxItem>()
        while (rs.next()) out.add(InboxItem.fromMap(rowMap(rs)))
        return out
    }

    companion object {
        /** 行 → Map（Dart rawQuery Map<Object?,Object?> 对位；BLOB→ByteArray，数值→Long）。 */
        fun rowMap(rs: java.sql.ResultSet): Map<String, Any?> {
            val meta = rs.metaData
            val n = meta.columnCount
            val out = linkedMapOf<String, Any?>()
            for (i in 1..n) out[meta.getColumnLabel(i)] = rs.getObject(i)
            return out
        }
    }
}
