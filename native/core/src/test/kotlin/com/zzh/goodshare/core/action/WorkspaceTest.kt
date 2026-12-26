package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.addToWorkspace
import com.zzh.goodshare.core.data.byIdWorkspace
import com.zzh.goodshare.core.data.createWorkspace
import com.zzh.goodshare.core.data.deleteWorkspace
import com.zzh.goodshare.core.data.listItemWorkspaces
import com.zzh.goodshare.core.data.listWorkspaceItems
import com.zzh.goodshare.core.data.listWorkspaces
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/** 工作区命令单测（test/workspace_test.dart 12 例镜像，T1.8；2026-09-30 条目集合容器，ui-design §4.11）。 */
class WorkspaceTest {

    private fun newPair(): Pair<Repository, Connection> {
        val path = Files.createTempFile("ws_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    private fun newItem(repo: Repository, vault: Boolean = false) = repo.add(
        InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "raw body", isVault = vault, createdAt = 1),
    )

    // ── 命令 JSON 往返 ──

    @Test
    fun `create_workspace AI JSON 解析与 UI 组装等价`() {
        val c = ItemCommandJson.fromJson(mapOf("op" to "create_workspace", "name" to "旅行"))
        assertTrue(c is CreateWorkspaceCommand)
        assertEquals("旅行", (c as CreateWorkspaceCommand).name)
        assertNull(c.targetId)
    }

    @Test
    fun `rename delete add remove 四命令往返`() {
        val r = ItemCommandJson.fromJson(mapOf("op" to "rename_workspace", "workspace_id" to "w1", "name" to "新名")) as RenameWorkspaceCommand
        assertEquals("w1", r.workspaceId)
        assertEquals("新名", r.name)

        val d = ItemCommandJson.fromJson(mapOf("op" to "delete_workspace", "workspace_id" to "w1")) as DeleteWorkspaceCommand
        assertEquals("w1", d.workspaceId)
        val dAck = ItemCommandJson.fromJson(mapOf("op" to "delete_workspace", "workspace_id" to "w1", "ack_non_empty" to true)) as DeleteWorkspaceCommand
        assertTrue(dAck.ackNonEmpty)

        val a = ItemCommandJson.fromJson(mapOf("op" to "add_to_workspace", "workspace_id" to "w1", "id" to "i1", "expected_version" to 3L)) as AddToWorkspaceCommand
        assertEquals("w1", a.workspaceId)
        assertEquals("i1", a.targetId)
        assertEquals(3L, a.expectedVersion)

        val rm = ItemCommandJson.fromJson(mapOf("op" to "remove_from_workspace", "workspace_id" to "w1", "id" to "i1")) as RemoveFromWorkspaceCommand
        assertEquals("w1", rm.workspaceId)
        assertEquals("i1", rm.targetId)
    }

    @Test
    fun `supportedOps 含全部工作区命令`() {
        assertTrue(ItemCommandJson.supportedOps.containsAll(
            listOf("create_workspace", "rename_workspace", "delete_workspace", "add_to_workspace", "remove_from_workspace"),
        ))
    }

    // ── handler 执行 ──

    @Test
    fun `创建加入列出成员移出 全链路`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val created = handler.execute(CreateWorkspaceCommand("旅行"))
        val wsId = created.targetId!!
        assertTrue(created.note!!.contains("旅行"))

        val it = newItem(repo)
        val added = handler.execute(AddToWorkspaceCommand(wsId, it.id!!))
        assertTrue(added.note!!.contains("旅行"))

        val members = repo.listWorkspaceItems(wsId)
        assertEquals(listOf(it.id), members.map { e -> e.id })

        handler.execute(RemoveFromWorkspaceCommand(wsId, it.id!!))
        assertTrue(repo.listWorkspaceItems(wsId).isEmpty())
    }

    @Test
    fun `重复加入幂等 不报错成员不重复`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val ws = repo.createWorkspace("收藏")
        val it = newItem(repo)
        handler.execute(AddToWorkspaceCommand(ws.id, it.id!!))
        handler.execute(AddToWorkspaceCommand(ws.id, it.id!!))
        assertEquals(1, repo.listWorkspaceItems(ws.id).size)
    }

    @Test
    fun `加入不存在的条目或工作区 not_found`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val ws = repo.createWorkspace("x")
        val e1 = assertThrows(ActionException::class.java) {
            handler.execute(AddToWorkspaceCommand(ws.id, "no-such-item"))
        }
        assertTrue(e1.toString().contains("条目不存在"))

        val it = newItem(repo)
        val e2 = assertThrows(ActionException::class.java) {
            handler.execute(AddToWorkspaceCommand("no-such-ws", it.id!!))
        }
        assertTrue(e2.toString().contains("工作区不存在"))
    }

    @Test
    fun `空名称拒绝 重命名与删除走 handler`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val e = assertThrows(ActionException::class.java) {
            handler.execute(CreateWorkspaceCommand("  "))
        }
        assertTrue(e.toString().contains("名称不能为空"))

        val ws = repo.createWorkspace("旧名")
        val renamed = handler.execute(RenameWorkspaceCommand(ws.id, "新名"))
        assertTrue(renamed.note!!.contains("新名"))
        assertEquals("新名", repo.byIdWorkspace(ws.id)!!.name)

        // 空工作区无需 ack 即可删
        val deleted = handler.execute(DeleteWorkspaceCommand(ws.id))
        assertTrue(deleted.note!!.contains("已删除工作区「新名」"))
        assertNull(repo.byIdWorkspace(ws.id))
    }

    @Test
    fun `非空守门 无 ack 拒绝 ui 带 ack 快捷删条目保留`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val ws = repo.createWorkspace("收藏")
        val it = newItem(repo)
        handler.execute(AddToWorkspaceCommand(ws.id, it.id!!))

        // 无 ack：被拦，工作区与归属都在
        val e = assertThrows(ActionException::class.java) {
            handler.execute(DeleteWorkspaceCommand(ws.id))
        }
        assertTrue(e.toString().contains("还有 1 条内容"))
        assertNotNull(repo.byIdWorkspace(ws.id))

        // ui 带 ack（弹窗「保留内容并删除」的落点）：删除成功，条目本身保留
        val deleted = handler.execute(DeleteWorkspaceCommand(ws.id, ackNonEmpty = true))
        assertTrue(deleted.note!!.contains("1 条内容保留在「全部」"))
        assertNull(repo.byIdWorkspace(ws.id))
        assertEquals(it.id, repo.byId(it.id!!, includeDeleted = true)!!.id)
        assertTrue(repo.listWorkspaceItems(ws.id).isEmpty(), "关系行随外键级联清理，条目仍在「全部」")
    }

    @Test
    fun `非空守门对 AI 同口径 ack 只认 ui actor D-WS2 对称性`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val ws = repo.createWorkspace("收藏")
        val it = newItem(repo)
        handler.execute(AddToWorkspaceCommand(ws.id, it.id!!))

        // AI 无 ack：普通拦截（带条数）
        val e1 = assertThrows(ActionException::class.java) {
            handler.execute(DeleteWorkspaceCommand(ws.id), actor = CommandActor.ai)
        }
        assertTrue(e1.toString().contains("还有 1 条内容"))
        // AI 自带 ack：仍然拒绝——确认权只在人类 UI
        val e2 = assertThrows(ActionException::class.java) {
            handler.execute(DeleteWorkspaceCommand(ws.id, ackNonEmpty = true), actor = CommandActor.ai)
        }
        assertTrue(e2.toString().contains("仅人类 UI"))
        assertNotNull(repo.byIdWorkspace(ws.id))
    }

    @Test
    fun `Vault 条目对 AI actor 不可加入 隐私后门拦截`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val ws = repo.createWorkspace("私密")
        val secret = newItem(repo, vault = true)
        val e = assertThrows(ActionException::class.java) {
            handler.execute(AddToWorkspaceCommand(ws.id, secret.id!!), actor = CommandActor.ai)
        }
        assertTrue(e.toString().contains("不存在或不可见"))
        // UI（vaultContext）可以加入——保险箱页口径
        val ok = handler.execute(AddToWorkspaceCommand(ws.id, secret.id!!), vaultContext = true)
        assertNotNull(ok.note)
    }

    @Test
    fun `删除工作区级联清关系行 外键 ON DELETE CASCADE`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val ws = repo.createWorkspace("级联")
        val it = newItem(repo)
        handler.execute(AddToWorkspaceCommand(ws.id, it.id!!))
        repo.deleteWorkspace(ws.id)
        assertTrue(repo.listWorkspaceItems(ws.id).isEmpty())
        // 关系行物理消失（级联而非悬空）：再次新建同名工作区后成员为空
        val ws2 = repo.createWorkspace("级联")
        assertTrue(repo.listWorkspaceItems(ws2.id).isEmpty())
        assertFalse(ws2.id == ws.id)
    }

    // ── 数据层 ──

    @Test
    fun `listWorkspaces 按创建时间倒序 一个条目可进多个工作区`() {
        val (repo, _) = newPair()
        val w1 = repo.createWorkspace("a")
        // createdAt 是毫秒时间戳：同毫秒连续创建会打平（排序并列属合法结果），造数跨毫秒再断言
        Thread.sleep(2)
        val w2 = repo.createWorkspace("b")
        val names = repo.listWorkspaces().map { w -> w.name }
        assertTrue(names.indexOf("b") < names.indexOf("a"))

        val it = newItem(repo)
        repo.addToWorkspace(w1.id, it.id!!)
        repo.addToWorkspace(w2.id, it.id!!)
        val owners = repo.listItemWorkspaces(it.id!!)
        assertEquals(setOf(w1.id, w2.id), owners.map { w -> w.id }.toSet())
    }
}
