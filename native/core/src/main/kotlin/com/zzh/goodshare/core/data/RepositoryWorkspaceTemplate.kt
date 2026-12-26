package com.zzh.goodshare.core.data

import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.Template
import com.zzh.goodshare.core.model.Workspace

/** 工作区与内容生产模板存储——自 Repository 巨石类原样迁出（P1-1 拆解第三刀，按聚合切片）。
 *  **public** 扩展函数形态（与原成员可见性一致，:app 调用面保持）；跨包调用点须 import 本文件符号。
 *  共享 JDBC helper（conn/notifyListeners/insertMap/collectItems）由 private 放宽为 internal，
 *  仅 :core 模块内可见；rowMap 为 public 伴生成员，经 Repository.rowMap 限定调用。 */

// ── 工作区（2026-09-30：条目集合容器，多对多；工作区不得成为隐私隔离后门） ──

fun Repository.createWorkspace(name: String): Workspace {
    val ws = Workspace(
        id = InboxItem.newId(),
        name = name.trim(),
        createdAt = System.currentTimeMillis(),
    )
    insertMap(conn, "workspaces", ws.toMap())
    notifyListeners()
    return ws
}

fun Repository.renameWorkspace(id: String, name: String) {
    conn.prepareStatement("UPDATE workspaces SET name = ? WHERE id = ?").use { st ->
        st.setString(1, name.trim())
        st.setString(2, id)
        st.executeUpdate()
    }
    notifyListeners()
}

/** 删除工作区；关系行由外键级联清理（PRAGMA foreign_keys=ON 已开）。 */
fun Repository.deleteWorkspace(id: String) {
    conn.prepareStatement("DELETE FROM workspaces WHERE id = ?").use { st ->
        st.setString(1, id)
        st.executeUpdate()
    }
    notifyListeners()
}

fun Repository.listWorkspaces(): List<Workspace> =
    conn.prepareStatement("SELECT * FROM workspaces ORDER BY created_at DESC").use { st ->
        st.executeQuery().use { rs ->
            val out = mutableListOf<Workspace>()
            while (rs.next()) out.add(Workspace.fromMap(Repository.rowMap(rs)))
            out
        }
    }

/** 单个工作区（不存在返回 null）。 */
fun Repository.byIdWorkspace(id: String, inTxn: Boolean = false): Workspace? =
    conn.prepareStatement("SELECT * FROM workspaces WHERE id = ? LIMIT 1").use { st ->
        st.setString(1, id)
        st.executeQuery().use { rs ->
            if (!rs.next()) null else Workspace.fromMap(Repository.rowMap(rs))
        }
    }

/** 加入工作区；重复加入**幂等**（主键冲突忽略，不报错）。 */
fun Repository.addToWorkspace(workspaceId: String, itemId: String, inTxn: Boolean = false) {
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

fun Repository.removeFromWorkspace(workspaceId: String, itemId: String) {
    conn.prepareStatement("DELETE FROM workspace_items WHERE workspace_id = ? AND item_id = ?").use { st ->
        st.setString(1, workspaceId)
        st.setString(2, itemId)
        st.executeUpdate()
    }
    notifyListeners()
}

/** 某工作区内的条目——与 list 同口径：默认排除 Vault 与已删。 */
fun Repository.listWorkspaceItems(workspaceId: String, vault: Boolean = false, aiVisible: Boolean = false): List<InboxItem> =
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
fun Repository.listItemWorkspaces(itemId: String): List<Workspace> =
    conn.prepareStatement(
        "SELECT w.* FROM workspaces AS w JOIN workspace_items AS wi ON wi.workspace_id = w.id " +
            "WHERE wi.item_id = ? ORDER BY w.created_at DESC"
    ).use { st ->
        st.setString(1, itemId)
        st.executeQuery().use { rs ->
            val out = mutableListOf<Workspace>()
            while (rs.next()) out.add(Workspace.fromMap(Repository.rowMap(rs)))
            out
        }
    }

// ── 内容生产模板（2026-10-14 v23，ai-template：AI 托管 + 双视图；不经条目命令协议） ──

fun Repository.createTemplate(workspaceId: String, name: String, description: String?, bodyMd: String, origin: String = "ai"): Template {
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
fun Repository.updateTemplate(id: String, name: String? = null, description: String? = null, bodyMd: String? = null, expectedVersion: Long? = null): Template? {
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
fun Repository.deleteTemplate(id: String) {
    conn.prepareStatement("DELETE FROM templates WHERE id = ?").use { st ->
        st.setString(1, id)
        st.executeUpdate()
    }
    notifyListeners()
}

/** 模板列表（按更新时间倒序）；workspaceId 非空则按工作区过滤。 */
fun Repository.listTemplates(workspaceId: String? = null): List<Template> {
    val sql = if (workspaceId == null) "SELECT * FROM templates ORDER BY updated_at DESC"
    else "SELECT * FROM templates WHERE workspace_id = ? ORDER BY updated_at DESC"
    return conn.prepareStatement(sql).use { st ->
        if (workspaceId != null) st.setString(1, workspaceId)
        st.executeQuery().use { rs ->
            val out = mutableListOf<Template>()
            while (rs.next()) out.add(Template.fromMap(Repository.rowMap(rs)))
            out
        }
    }
}

/** 单个模板（不存在返回 null）。 */
fun Repository.byIdTemplate(id: String, inTxn: Boolean = false): Template? =
    conn.prepareStatement("SELECT * FROM templates WHERE id = ? LIMIT 1").use { st ->
        st.setString(1, id)
        st.executeQuery().use { rs ->
            if (!rs.next()) null else Template.fromMap(Repository.rowMap(rs))
        }
    }
