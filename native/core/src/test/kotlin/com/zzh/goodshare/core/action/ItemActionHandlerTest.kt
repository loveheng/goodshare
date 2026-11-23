package com.zzh.goodshare.core.action

import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.model.AppendixEntry
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.model.TodoMark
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

/** 共用动作层契约单测（test/action_handler_test.dart 44 例镜像，T1.7；PRD §7 / D4·F7 决策 +
 *  Human-AI 对称性）。UI 与 MCP 的写路径都经此层，差异只在 actor——故越权用例在此断言。 */
class ItemActionHandlerTest {

    private fun newPair(): Pair<Repository, Connection> {
        val path = Files.createTempFile("action_test", ".db")
        path.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$path")
        GoodshareSchema.open(conn)
        return Repository(conn) to conn
    }

    private fun newItem(
        type: String? = null,
        sourceType: String? = null,
        locked: Boolean = false,
        vault: Boolean = false,
        aiEditable: Boolean = false,
        createdAt: Long = System.currentTimeMillis(),
    ): InboxItem = InboxItem(
        itemType = type ?: InboxItem.TYPE_NOTE,
        sourceType = sourceType,
        rawContent = "raw body",
        editLocked = locked,
        isVault = vault,
        aiEditable = aiEditable,
        createdAt = createdAt,
    )

    // ───────── §1 命令模式：UI 与 AI 同一入参 ─────────

    @Test
    fun `命令 JSON 往返 toJson fromJson 与 UI 组装等价`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(aiEditable = true)) // 已授权：AI 方可改写人类笔记
        val uiBuilt = UpdateItemCommand(id = "x", title = "t", tags = listOf("a", "b"), humanMd = "# m")
        val fromAi = ItemCommandJson.fromJson(uiBuilt.toJson())
        assertTrue(fromAi is UpdateItemCommand)
        val c = fromAi as UpdateItemCommand
        assertEquals(uiBuilt.id, c.id)
        assertEquals(uiBuilt.tags, c.tags)

        // AI 侧从 JSON 组装的命令，落到同一条目上与 UI 组装的效果一致
        val r = handler.execute(
            ItemCommandJson.fromJson(mapOf("op" to "update", "id" to it.id, "title" to "来自 AI")),
            actor = CommandActor.ai,
        )
        assertEquals("来自 AI", r.item!!.humanTitle)
    }

    @Test
    fun `update 写回标题标签人类态并返回最新快照`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        val r = handler.execute(
            UpdateItemCommand(id = it.id!!, title = "新标题", tags = listOf("x"), humanMd = "# md"),
        )
        assertEquals("update", r.op)
        assertEquals("新标题", r.item!!.humanTitle)
        assertEquals(listOf("x"), r.item!!.tags)
        assertEquals("# md", r.item!!.humanMd)
    }

    @Test
    fun `合并锁定条目拒绝编辑解锁后方可写`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(locked = true))
        assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = it.id!!, title = "偷改"))
        }
        handler.execute(UnlockEditCommand(it.id!!))
        val after = handler.execute(UpdateItemCommand(id = it.id!!, title = "解锁后改"))
        assertEquals("解锁后改", after.item!!.humanTitle)
        assertFalse(after.item!!.editLocked)
    }

    @Test
    fun `machine_json 强校验 非法JSON 未知schema 缺必填 合法invoice`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = it.id!!, machineJson = "{oops"))
        }
        assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = it.id!!, machineJson = "{\"schema\":\"nope.v9\"}"))
        }
        assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = it.id!!, machineJson = "{\"schema\":\"invoice.v1\",\"amount\":1}"))
        }
        val ok = "{\"schema\":\"invoice.v1\",\"amount\":12.5,\"date\":\"2026-09-27\",\"merchant\":\"店家\"}"
        val after = handler.execute(UpdateItemCommand(id = it.id!!, machineJson = ok))
        assertEquals(ok, after.item!!.machineJson)
    }

    @Test
    fun `重分类退役 UI与MCP主体 item_type 改判拒绝仅管线保留`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val note = repo.add(newItem())

        // UI 主体：update 的 item_type 分支拒绝
        assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = note.id!!, itemType = InboxItem.TYPE_DOCUMENT))
        }
        // AI（MCP）主体：同拒
        assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = note.id!!, itemType = InboxItem.TYPE_DOCUMENT), actor = CommandActor.ai)
        }
        // 管线回写（AI 管线自动纠偏，内部机制）：保留放行
        val r = handler.execute(
            UpdateItemCommand(id = note.id!!, itemType = InboxItem.TYPE_DOCUMENT),
            actor = CommandActor.pipeline,
        )
        assertEquals(InboxItem.TYPE_DOCUMENT, r.item!!.itemType)
    }

    @Test
    fun `setVault 进出保险箱 非 vaultContext 动作对 Vault 条目不可见`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        handler.execute(SetVaultCommand(it.id!!, true))
        assertTrue(repo.list().isEmpty(), "Vault 条目对默认查询不可见")
        assertEquals(1, repo.list(vault = true).size)
        // MCP 口径（actor=ai）看不到 Vault 条目
        assertThrows(ActionException::class.java) {
            handler.execute(DeleteItemCommand(it.id!!), actor = CommandActor.ai)
        }
        // UI 保险箱页口径（vaultContext=true）可操作
        handler.execute(DeleteItemCommand(it.id!!), vaultContext = true)
        assertTrue(repo.list(vault = true, includeDeleted = true).first().isDeleted)
    }

    @Test
    fun `reprocess 重置处理态并入队 note 类型用 null action 走通用重构`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        repo.update(it.id!!, mapOf("is_processed" to 1L))
        handler.execute(ReprocessCommand(it.id!!))
        val after = repo.byId(it.id!!)
        assertEquals(0L, after?.isProcessed?.toLong())
        val tasks = repo.pendingTasks()
        assertEquals(1, tasks.size)
        assertEquals(it.id, tasks.first()["item_id"])
        assertNull(tasks.first()["task_action"], "note 无专属 task_action，由消费者按类型通用重构")
    }

    @Test
    fun `delete 软删除并入最近删除`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        handler.execute(DeleteItemCommand(it.id!!))
        assertNull(repo.byId(it.id!!))
        assertEquals(1, repo.listDeleted().size)
    }

    // ───────── §1b AI 可见性分层（v20，ai-visibility）─────────

    @Test
    fun `AI 编辑人类笔记需授权 未开启被拒 UI 授权后可改`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem()) // 人类笔记，默认 ai_editable=false
        assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = it.id!!, title = "AI 想改"), actor = CommandActor.ai)
        }
        // 人类在手机端开启授权（仅 UI 可改）
        handler.execute(SetAiEditableCommand(it.id!!, true), actor = CommandActor.ui)
        assertEquals(true, repo.byId(it.id!!)!!.aiEditable)
        val r = handler.execute(UpdateItemCommand(id = it.id!!, title = "AI 已获授权改"), actor = CommandActor.ai)
        assertEquals("AI 已获授权改", r.item!!.humanTitle)
    }

    @Test
    fun `AI 不得翻转可见性编辑授权开关本身 仅UI可改`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        assertThrows(ActionException::class.java) {
            handler.execute(SetAiEditableCommand(it.id!!, true), actor = CommandActor.ai)
        }
        handler.execute(SetAiVisibleCommand(it.id!!, true), actor = CommandActor.ui)
        assertEquals(true, repo.byId(it.id!!)!!.aiVisible)
    }

    @Test
    fun `AI 建条默认对 AI 可见且可编辑 人类收集默认不可见不可编辑`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val human = repo.add(newItem()) // 经 newItem：人类，ai_visible/editable 默认 false
        assertEquals(InboxItem.AUTHOR_HUMAN, human.author)
        assertFalse(human.aiVisible)
        assertFalse(human.aiEditable)

        // 经 CollectCommand（正式建条入口）创建 AI 笔记：默认值按 author 推导（见 collect）
        val ai = handler.execute(
            CollectCommand(itemType = InboxItem.TYPE_NOTE, rawContent = "AI 写的", author = InboxItem.AUTHOR_AI),
        )
        val aiItem = ai.item!!
        assertEquals(InboxItem.AUTHOR_AI, aiItem.author)
        assertTrue(aiItem.aiVisible, "AI 建条默认对 AI 可见")
        assertTrue(aiItem.aiEditable, "AI 建条默认可编辑")
    }

    // ───────── §2 防呆下沉：越权在动作层拦截，不在传输层 ─────────

    @Test
    fun `AI 越权拦截 移出保险箱 彻底删除 管线回写 均被拒`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())

        // 移出保险箱：原规则写在 MCP 层，现已下沉——换个入口也绕不过
        assertThrows(ActionException::class.java) {
            handler.execute(SetVaultCommand(it.id!!, false), actor = CommandActor.ai)
        }
        // 彻底删除：不可逆，仅 UI
        assertThrows(ActionException::class.java) {
            handler.execute(DeleteForeverCommand(it.id!!), actor = CommandActor.ai)
        }
        // 管线特权入口：AI 不得借它绕过 edit_locked
        assertThrows(ActionException::class.java) {
            handler.execute(
                ApplyAiResultCommand(it.id!!, ReconstructResult(humanMd = "x")),
                actor = CommandActor.ai,
            )
        }
        // UI 与管线各自放行（彻底删除 UI 通道）
        handler.execute(DeleteForeverCommand(it.id!!))
    }

    @Test
    fun `collect 防呆 正文与附件皆空 未知类型 被拒`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        assertThrows(ActionException::class.java) {
            handler.execute(CollectCommand(itemType = InboxItem.TYPE_NOTE))
        }
        assertThrows(ActionException::class.java) {
            handler.execute(CollectCommand(itemType = "nope", rawContent = "x"))
        }
        val r = handler.execute(
            CollectCommand(itemType = InboxItem.TYPE_NOTE, sourceApp = "测试", rawContent = "内容"),
        )
        assertEquals("内容", r.item!!.rawContent)
        assertEquals(1, repo.pendingTasks().size, "入库即入队")
    }

    @Test
    fun `Vault 隐私 AI 把条目移入保险箱后返回值不再含条目内容`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        val r = handler.execute(SetVaultCommand(it.id!!, true), actor = CommandActor.ai)
        assertNull(r.item, "移出可见域后不回传内容")
        assertTrue(r.note!!.contains("已移入"))

        // UI 保险箱页口径可移出，且能拿到快照
        val out = handler.execute(SetVaultCommand(it.id!!, false), vaultContext = true)
        assertFalse(out.item!!.isVault)
    }

    @Test
    fun `锁定条目被拒时带机器可读 code 加 hint 供 AI 自我纠正`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(locked = true))
        val e = assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = it.id!!, title = "x"))
        }
        assertEquals(ActionErrorCode.EDIT_LOCKED, e.code)
        assertTrue(e.hint!!.contains("unlock_edit"))
    }

    // ───────── §4 原子性：批量全成功或全回滚 ─────────

    @Test
    fun `批量原子性 中途失败整批回滚不留半成品脏数据`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(locked = true))
        assertThrows(ActionException::class.java) {
            handler.executeAll(
                listOf(
                    UnlockEditCommand(it.id!!),
                    UpdateItemCommand(id = it.id!!, title = "改了标题"),
                    UpdateItemCommand(id = it.id!!, machineJson = "{非法"),
                ),
            )
        }
        val after = repo.byId(it.id!!, includeVault = true)
        assertTrue(after!!.editLocked, "解锁已被回滚")
        assertNull(after.humanTitle, "标题改动已被回滚")
    }

    @Test
    fun `批量成功 解锁改字打标签一次提交返回每条结果与最终快照`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(locked = true))
        val results = handler.executeAll(
            listOf(
                UnlockEditCommand(it.id!!),
                UpdateItemCommand(id = it.id!!, title = "复合标题", tags = listOf("a", "b")),
            ),
        )
        assertEquals(2, results.size)
        assertEquals("unlock_edit", results.first().op)
        val last = results.last()
        assertEquals("复合标题", last.item!!.humanTitle)
        assertEquals(listOf("a", "b"), last.item!!.tags)
        assertFalse(last.item!!.editLocked)

        val fresh = repo.byId(it.id!!)
        assertEquals("复合标题", fresh!!.humanTitle)
        assertEquals(listOf("a", "b"), fresh.tags)
        assertFalse(fresh.editLocked)
    }

    @Test
    fun `collect 合并模式 建链即锁定首段记入 appendix`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val r = handler.execute(
            CollectCommand(
                itemType = InboxItem.TYPE_NOTE,
                sourceApp = "test",
                rawContent = "第一段",
                collectMode = InboxItem.MODE_MERGE,
            ),
        )
        assertEquals(InboxItem.MODE_MERGE, r.item!!.collectMode)
        assertTrue(r.item!!.editLocked)
        assertEquals("第一段", r.item!!.appendix.single().text)
    }

    @Test
    fun `append_segment 合并链可追加 edit_locked1 仍允许`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val chain = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                rawContent = "首段",
                collectMode = InboxItem.MODE_MERGE,
                editLocked = true,
                aiEditable = true, // 已授权：AI 主体同样可往合并链追加
                createdAt = System.currentTimeMillis(),
            ),
        )
        val r = handler.execute(AppendSegmentCommand(chain.id!!, "第二段", sourceApp = "test"))
        assertTrue(r.item!!.rawContent!!.contains("第二段"))
        assertTrue(r.item!!.editLocked, "追加是链的生长，不改变锁定态")
        assertEquals(1, r.item!!.appendix.size)
        // AI 主体同样可用（Human-AI 对称：人类连续速记能做的事 AI 也能）
        val byAi = handler.execute(
            AppendSegmentCommand(chain.id!!, "AI 段", sourceApp = "MCP (AI 写入)"),
            actor = CommandActor.ai,
        )
        assertTrue(byAi.item!!.rawContent!!.contains("AI 段"))
    }

    @Test
    fun `append_segment 防呆 散列条目超窗口空文本均被拒`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val plain = repo.add(newItem())
        assertThrows(ActionException::class.java) {
            handler.execute(AppendSegmentCommand(plain.id!!, "x"))
        }

        val old = System.currentTimeMillis() - 30 * 60 * 1000
        val stale = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                rawContent = "旧段",
                collectMode = InboxItem.MODE_MERGE,
                editLocked = true,
                appendix = listOf(AppendixEntry(ts = old, text = "旧段", source = "wechat")),
                createdAt = old,
            ),
        )
        assertThrows(ActionException::class.java) {
            handler.execute(AppendSegmentCommand(stale.id!!, "新段"))
        }

        val fresh = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                rawContent = "f",
                collectMode = InboxItem.MODE_MERGE,
                editLocked = true,
                createdAt = System.currentTimeMillis(),
            ),
        )
        assertThrows(ActionException::class.java) {
            handler.execute(AppendSegmentCommand(fresh.id!!, "   "))
        }
    }

    // ───────── §5 乐观锁 + 串行化 ─────────

    @Test
    fun `乐观锁 version 随每次写入递增 带正确版本可写`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        assertEquals(0L, it.version)
        val r1 = handler.execute(UpdateItemCommand(id = it.id!!, title = "A", expectedVersion = 0L))
        assertEquals(1L, r1.item!!.version)
        val r2 = handler.execute(UpdateItemCommand(id = it.id!!, title = "B", expectedVersion = 1L))
        assertEquals(2L, r2.item!!.version)
        assertEquals("B", r2.item!!.humanTitle)
    }

    @Test
    fun `乐观锁 过期版本写入被拒 AI 的改动不被人类静默覆盖`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        handler.execute(UpdateItemCommand(id = it.id!!, title = "AI 先改的"))
        // 人类拿着进入编辑器时的旧 version 保存 → 必须被拒
        val e = assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = it.id!!, title = "人类慢速保存", expectedVersion = 0L))
        }
        assertEquals(ActionErrorCode.VERSION_CONFLICT, e.code)
        assertTrue(e.hint!!.contains("expected_version"))
        assertEquals("AI 先改的", repo.byId(it.id!!)!!.humanTitle, "AI 的改动未被静默覆盖")
    }

    @Test
    fun `乐观锁 不带 expectedVersion 不校验`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        handler.execute(UpdateItemCommand(id = it.id!!, title = "A"))
        val r = handler.execute(UpdateItemCommand(id = it.id!!, title = "B"))
        assertEquals("B", r.item!!.humanTitle)
        assertEquals(2L, r.item!!.version)
    }

    @Test
    fun `乐观锁 删除同样受 CAS 保护`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        handler.execute(UpdateItemCommand(id = it.id!!, title = "x"))
        assertThrows(ActionException::class.java) {
            handler.execute(DeleteItemCommand(it.id!!, expectedVersion = 0L))
        }
        assertNotNull(repo.byId(it.id!!))
    }

    @Test
    fun `写路径串行化 并发追加不丢更新 消除 TOCTOU 后写覆盖先写`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val chain = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                rawContent = "首段",
                collectMode = InboxItem.MODE_MERGE,
                editLocked = true,
                createdAt = System.currentTimeMillis(),
            ),
        )
        // 模拟大模型极短时间内甩来的并发请求（Dart Future.wait 对位：双线程）
        val errors = arrayOfNulls<Exception>(2)
        val t1 = Thread { try { handler.execute(AppendSegmentCommand(chain.id!!, "并发段 A")) } catch (e: Exception) { errors[0] = e } }
        val t2 = Thread { try { handler.execute(AppendSegmentCommand(chain.id!!, "并发段 B")) } catch (e: Exception) { errors[1] = e } }
        t1.start(); t2.start(); t1.join(); t2.join()
        assertNull(errors[0]); assertNull(errors[1])
        val after = repo.byId(chain.id!!, includeVault = true)
        assertEquals(2, after!!.appendix.size, "两段都应记入 appendix，不应后写覆盖先写")
        assertTrue(after.rawContent!!.contains("并发段 A"))
        assertTrue(after.rawContent!!.contains("并发段 B"))
    }

    @Test
    fun `批量拒绝不可逆命令 delete_forever 的文件删除不随事务回滚`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        assertThrows(ActionException::class.java) {
            handler.executeAll(listOf(DeleteItemCommand(it.id!!), DeleteForeverCommand(it.id!!)))
        }
        assertNotNull(repo.byId(it.id!!), "整批未执行")
    }

    @Test
    fun `AI 防冲刷护城河 apply_ai_result 丢失行内媒体块 human_md 保留原文`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val md = "前文\n\n![拍照](local://shares/a.jpg)\n\n[录音](local://shares/a.m4a)"
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                sourceType = InboxItem.TYPE_NOTE,
                rawContent = "前文",
                humanMd = md,
                createdAt = 1,
            ),
        )
        // AI 润色产出把媒体块删了 → human_md 必须保留原文，原因进 note 可感知
        val r = handler.execute(
            ApplyAiResultCommand(it.id!!, ReconstructResult(humanMd = "AI 润色后的纯文本")),
            actor = CommandActor.pipeline,
        )
        assertEquals(md, repo.byId(it.id!!)!!.humanMd, "用户媒体资产不被 AI 整替冲刷")
        assertTrue(r.note!!.contains("媒体块"))

        // 媒体全保留（即使文字被改写）→ 放行
        val kept = "重写后的前文\n\n![拍照](local://shares/a.jpg)\n\n[录音](local://shares/a.m4a)"
        handler.execute(
            ApplyAiResultCommand(it.id!!, ReconstructResult(humanMd = kept)),
            actor = CommandActor.pipeline,
        )
        assertEquals(kept, repo.byId(it.id!!)!!.humanMd)

        // 原文无媒体块 → AI 正常整替
        val it2 = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                sourceType = InboxItem.TYPE_NOTE,
                rawContent = "纯文本",
                humanMd = "原文",
                createdAt = 2,
            ),
        )
        handler.execute(
            ApplyAiResultCommand(it2.id!!, ReconstructResult(humanMd = "AI 版")),
            actor = CommandActor.pipeline,
        )
        assertEquals("AI 版", repo.byId(it2.id!!)!!.humanMd)
    }

    @Test
    fun `AI 回填原文占位降级兜底不覆盖用户编辑保存的正文`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        // 用户从「最初摄入的原文」起，在详情页编辑态加了下划线并保存 → human_md 是带 <u> 的版本
        val edited = "原文\n\n<u>带下划线的文字</u>"
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                sourceType = InboxItem.TYPE_NOTE,
                rawContent = "最初摄入的原文",
                humanMd = edited,
                createdAt = 3,
            ),
        )
        handler.execute(
            ApplyAiResultCommand(it.id!!, ReconstructResult(humanMd = "最初摄入的原文")),
            actor = CommandActor.pipeline,
        )
        val after = repo.byId(it.id!!)
        assertEquals(edited, after!!.humanMd, "产出 = raw_content 视为「AI 没产出新正文」，正文保持用户版本")
        assertEquals(1L, after.isProcessed.toLong(), "处理态照常推进（不写正文 ≠ 没跑）")
        assertTrue(after.aiSessionState != "pending", "回填原文不算 AI 动笔，不该挂出空会话（§3.1）")
    }

    @Test
    fun `R2 D1 打码通用出口 AI 产出含敏感号 human_md machine_json 打码 raw_content 明文保留`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_CHATLOG,
                sourceType = InboxItem.TYPE_NOTE,
                rawContent = "张三：我卡号 4111111111111111 身份证 11010519491231002X",
                createdAt = 1,
            ),
        )
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(
                    humanMd = "整理：卡号 4111111111111111，身份证 11010519491231002X",
                    machineJson = mapOf("schema" to "og.v1", "title" to "卡号 4111111111111111"),
                ),
            ),
            actor = CommandActor.pipeline,
        )
        val after = repo.byId(it.id!!)!!
        assertTrue(after.humanMd!!.contains("4111****1111"))
        assertTrue(after.humanMd!!.contains("1101**********002X"))
        assertFalse(after.humanMd!!.contains("4111111111111111"))
        assertTrue(after.machineJson!!.contains("4111****1111"))
        assertTrue(after.rawContent!!.contains("4111111111111111"), "D1：raw_content 保留明文（原文事实源）")
    }

    @Test
    fun `R2 D1 打码通用出口补齐 summary_md 同样打码`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_URL,
                sourceType = InboxItem.TYPE_URL,
                rawContent = "r",
                createdAt = 1,
            ),
        )
        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(
                    humanMd = "正文",
                    summaryMd = "摘要：作者卡号 4111111111111111，身份证 11010519491231002X",
                    tags = listOf("财经"),
                ),
            ),
            actor = CommandActor.pipeline,
        )
        val after = repo.byId(it.id!!)!!
        assertTrue(after.summaryMd!!.contains("4111****1111"))
        assertTrue(after.summaryMd!!.contains("1101**********002X"))
        assertFalse(after.summaryMd!!.contains("4111111111111111"))
    }

    @Test
    fun `R2 D1 打码开关关闭 AI 产出明文落库`() {
        val (repo, _) = newPair()
        val off = ItemActionHandler(repo, isMaskEnabled = { false })
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                sourceType = InboxItem.TYPE_NOTE,
                rawContent = "r",
                createdAt = 2,
            ),
        )
        off.execute(
            ApplyAiResultCommand(it.id!!, ReconstructResult(humanMd = "卡号 4111111111111111")),
            actor = CommandActor.pipeline,
        )
        assertTrue(repo.byId(it.id!!)!!.humanMd!!.contains("4111111111111111"))
    }

    @Test
    fun `管线回写不再要允许 AI 处理授权 未授权直接落库`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                sourceType = InboxItem.TYPE_NOTE,
                rawContent = "r",
                humanMd = "原文",
                createdAt = 1,
            ),
        ) // 默认 ai_process=false
        // 门禁已移除：管线（CommandActor.pipeline）回写直接落库
        handler.execute(
            ApplyAiResultCommand(it.id!!, ReconstructResult(humanMd = "AI 版")),
            actor = CommandActor.pipeline,
        )
        assertEquals("AI 版", repo.byId(it.id!!)!!.humanMd)
    }

    // ───────── 引用附件迁移（content-pipeline §7 兜底）─────────

    @Test
    fun `migrate_attach ref 态加副本存在 换路径并转 owned`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val f = Files.createTempFile("migrate_test", ".jpg")
        Files.write(f, byteArrayOf(1, 2, 3))
        f.toFile().deleteOnExit()
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_IMAGE,
                rawFilePath = "content://share/origin.jpg",
                attachState = InboxItem.ATTACH_REF,
                createdAt = 1,
            ),
        )
        val r = handler.execute(MigrateAttachCommand(id = it.id!!, ownedPath = f.toString()))
        val fresh = repo.byId(it.id!!)!!
        assertEquals(InboxItem.ATTACH_OWNED, fresh.attachState)
        assertEquals(f.toString(), fresh.rawFilePath)
        assertTrue(r.note!!.contains("迁移"))
    }

    @Test
    fun `migrate_attach 非 ref 态拒绝防重迁移`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val f = Files.createTempFile("migrate_owned", ".jpg")
        Files.write(f, byteArrayOf(1))
        f.toFile().deleteOnExit()
        val it = repo.add(newItem())
        val e = assertThrows(ActionException::class.java) {
            handler.execute(MigrateAttachCommand(id = it.id!!, ownedPath = f.toString()))
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
    }

    @Test
    fun `migrate_attach 副本文件不存在拒绝`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_IMAGE,
                rawFilePath = "content://share/origin.jpg",
                attachState = InboxItem.ATTACH_REF,
                createdAt = 1,
            ),
        )
        assertThrows(ActionException::class.java) {
            handler.execute(MigrateAttachCommand(id = it.id!!, ownedPath = "/nonexistent/copy.jpg"))
        }
        // 条目原样保留（仍是 ref + 原 URI）
        val fresh = repo.byId(it.id!!)!!
        assertEquals(InboxItem.ATTACH_REF, fresh.attachState)
        assertEquals("content://share/origin.jpg", fresh.rawFilePath)
    }

    @Test
    fun `listRefs 仅返回 ref 态未删条目迁移后从清单消失`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_IMAGE,
                rawFilePath = "content://share/a.jpg",
                attachState = InboxItem.ATTACH_REF,
                createdAt = 1,
            ),
        )
        repo.add(newItem()) // owned 条目不进清单
        assertTrue(repo.listRefs().map { e -> e.id }.contains(it.id))

        // 迁移后从清单消失
        val f = Files.createTempFile("migrate_list", ".jpg")
        Files.write(f, byteArrayOf(1))
        f.toFile().deleteOnExit()
        handler.execute(MigrateAttachCommand(id = it.id!!, ownedPath = f.toString()))
        assertFalse(repo.listRefs().map { e -> e.id }.contains(it.id))
    }

    // ───────── 顶级条目块通道（§2.7）：blockKey='item' 与行内块同口径 ─────────

    @Test
    fun `顶级图片条目同走块通道 OCR分类条码以 blockKey=item 入队`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(type = InboxItem.TYPE_IMAGE))

        val o = handler.execute(OcrCommand(it.id!!, blockKey = BlockArtifactKind.TOP_LEVEL_KEY))
        assertEquals("ocr", o.op)
        val cls = handler.execute(ClassifyCommand(it.id!!, blockKey = BlockArtifactKind.TOP_LEVEL_KEY))
        assertEquals("block_classify", cls.op)
        val bc = handler.execute(ScanBarcodeCommand(it.id!!, blockKey = BlockArtifactKind.TOP_LEVEL_KEY))
        assertEquals("block_scan_barcode", bc.op)

        val actions = repo.pendingTasks().map { it["task_action"] }
        assertTrue(actions.contains("block_ocr:item"))
        assertTrue(actions.contains("block_classify:item"))
        assertTrue(actions.contains("block_scan_barcode:item"))
    }

    @Test
    fun `顶级非媒体条目块任务仍被拒 text 类型无块媒体防呆不下放`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem()) // note
        val e = assertThrows(ActionException::class.java) {
            handler.execute(OcrCommand(it.id!!, blockKey = BlockArtifactKind.TOP_LEVEL_KEY))
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e.code)
        assertTrue(repo.pendingTasks().isEmpty(), "拒绝不入队")
    }

    // ───────── 块转写空载荷「重跑即重算」（2026-10-08）─────────

    @Test
    fun `块转写空载荷加清空清单 删该块 transcript subtitle 旧产物 audio_file 不连坐`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(type = InboxItem.TYPE_VIDEO))
        val key = "local://v.mp4"
        // 字幕文件由被测路径按纪律 7 删盘（下方断言），不另挂 tearDown 二次删除
        val f = Files.createTempFile("reset_sub", ".srt")
        Files.write(f, "WEBVTT".toByteArray())
        repo.blockArtifacts.upsertAll(
            it.id!!, key, listOf(
                BlockArtifactInput(BlockArtifactKind.TRANSCRIPT, text = "."),
                BlockArtifactInput(BlockArtifactKind.SUBTITLE, text = ".", filePath = f.toString()),
                BlockArtifactInput(BlockArtifactKind.AUDIO_FILE, filePath = "$f.m4a"),
            ),
        )

        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(
                    humanMd = "raw body",
                    blockKey = key,
                    blockArtifacts = emptyList(),
                    blockResetKinds = listOf(BlockArtifactKind.TRANSCRIPT, BlockArtifactKind.SUBTITLE),
                    note = "未识别出任何语音内容",
                ),
            ),
            actor = CommandActor.pipeline,
        )

        val rest = repo.blockArtifacts.listForItem(it.id!!, blockKey = key)
        assertEquals(listOf(BlockArtifactKind.AUDIO_FILE), rest.map { a -> a.kind },
            "被清 kind 删行，audio_file（提取音轨独立产物）不连坐")
        assertFalse(Files.exists(f), "subtitle 文件产物删行必删盘（纪律 7）")
    }

    @Test
    fun `块转写成功载荷走 upsert 覆盖 blockResetKinds 被忽略`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(type = InboxItem.TYPE_VIDEO))
        val key = "local://v.mp4"
        repo.blockArtifacts.upsertAll(
            it.id!!, key, listOf(BlockArtifactInput(BlockArtifactKind.TRANSCRIPT, text = ".")),
        )

        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(
                    humanMd = "raw body",
                    blockKey = key,
                    blockArtifacts = listOf(BlockArtifactInput(BlockArtifactKind.TRANSCRIPT, text = "你好")),
                    // 成功载荷下声明了清空清单也必须忽略——upsert 覆盖路径优先
                    blockResetKinds = listOf(BlockArtifactKind.TRANSCRIPT),
                ),
            ),
            actor = CommandActor.pipeline,
        )

        val tr = repo.blockArtifacts.get(it.id!!, key, BlockArtifactKind.TRANSCRIPT)
        assertEquals("你好", tr?.text)
    }

    @Test
    fun `空载荷未声明清空清单 旧产物保留`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(type = InboxItem.TYPE_VIDEO))
        val key = "local://v.mp4"
        repo.blockArtifacts.upsertAll(
            it.id!!, key, listOf(BlockArtifactInput(BlockArtifactKind.TRANSCRIPT, text = "旧")),
        )

        handler.execute(
            ApplyAiResultCommand(
                it.id!!,
                ReconstructResult(humanMd = "raw body", blockKey = key, blockArtifacts = emptyList()),
            ),
            actor = CommandActor.pipeline,
        )

        val tr = repo.blockArtifacts.get(it.id!!, key, BlockArtifactKind.TRANSCRIPT)
        assertEquals("旧", tr?.text)
    }

    // ───────── 待办勾选（todo_state_json，2026-10-05 接线）─────────

    @Test
    fun `update todoState 勾选状态平行落库不碰正文 空表清空`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem())
        val body = "- [ ] 买牛奶\n- [ ] 缴房租"
        handler.execute(UpdateItemCommand(id = it.id!!, humanMd = body))

        val h1 = TodoMark.hashOf("买牛奶")
        val r = handler.execute(
            UpdateItemCommand(
                id = it.id!!, todoState = listOf(
                    TodoMark(hash = h1, done = true, ts = 1L),
                    TodoMark(hash = TodoMark.hashOf("缴房租"), done = false, ts = null),
                ),
            ),
        )
        assertEquals(listOf(true, false), r.item!!.todoState.map { m -> m.done })
        assertEquals(body, r.item!!.bodyText, "勾选不改正文")

        val fresh = repo.byId(it.id!!)!!
        assertEquals(2, fresh.todoState.size)
        assertTrue(fresh.todoState.first().done)

        // 空表 = 清空（null = 不动由另一用例覆盖）
        handler.execute(UpdateItemCommand(id = it.id!!, todoState = emptyList()))
        assertTrue(repo.byId(it.id!!)!!.todoState.isEmpty())
    }

    @Test
    fun `update todoState 乐观锁生效 AI fromJson 不解析 todo_state`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = repo.add(newItem(aiEditable = true)) // AI 改标题用例需授权
        // 先制造一次落库（version 0→1），stale=0 即成过期版本
        handler.execute(UpdateItemCommand(id = it.id!!, title = "先改一次"))
        val stale = 0L

        // 过期版本被拒（勾选窗口虽小，CAS 口径不豁免）
        val e = assertThrows(ActionException::class.java) {
            handler.execute(
                UpdateItemCommand(
                    id = it.id!!,
                    todoState = listOf(TodoMark(hash = TodoMark.hashOf("x"), done = true, ts = null)),
                    expectedVersion = stale,
                ),
            )
        }
        assertEquals(ActionErrorCode.VERSION_CONFLICT, e.code)

        // AI 侧 JSON 组装不带 todo_state → 落库不触碰勾选本
        val full = handler.execute(
            UpdateItemCommand(
                id = it.id!!, todoState = listOf(TodoMark(hash = TodoMark.hashOf("x"), done = true, ts = null)),
            ),
        )
        val viaAi = handler.execute(
            ItemCommandJson.fromJson(mapOf("op" to "update", "id" to it.id!!, "title" to "AI 改标题")),
            actor = CommandActor.ai,
        )
        assertEquals("AI 改标题", viaAi.item!!.humanTitle)
        assertEquals(full.item!!.todoState.map { m -> m.hash }, viaAi.item!!.todoState.map { m -> m.hash },
            "AI update 不动勾选本")
    }

    // ───────── 重分类退役（2026-10-09 拍板）─────────

    @Test
    fun `重分类退役 ai 主体 update 改判 item_type 被拒 forbidden`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val note = repo.add(newItem(aiEditable = true))
        val e = assertThrows(ActionException::class.java) {
            handler.execute(UpdateItemCommand(id = note.id!!, itemType = InboxItem.TYPE_DOCUMENT), actor = CommandActor.ai)
        }
        assertEquals(ActionErrorCode.FORBIDDEN, e.code)
    }

    // ───────── AI 写回会话态（test/ai_session_test.dart 动作层 5 例镜像，T4.16；SSOT=behavior/e4-ai-diff.md） ─────────

    /** Dart seeded 对位：pending 会话 + 基线 + ai_revisions 快照。 */
    private fun aiSeeded(repo: Repository, baseline: String? = "人类原文"): InboxItem {
        val it = repo.add(
            InboxItem(
                itemType = InboxItem.TYPE_NOTE,
                humanMd = "AI 版",
                createdAt = System.currentTimeMillis(),
            ),
        )
        repo.update(
            it.id!!,
            mapOf(
                "human_md_baseline" to baseline,
                "doc_meta_json" to """{"ai_session_state":"pending"}""",
            ),
        )
        repo.insertAiRevision(it.id!!, "AI 版")
        return repo.byId(it.id!!)!!
    }

    @Test
    fun `ai_session 还原 human_md 基线 态转 restored 基线保留`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = aiSeeded(repo)
        handler.execute(AiSessionCommand(it.id!!, phase = AiSessionPhase.restored))
        val after = repo.byId(it.id!!)!!
        assertEquals("人类原文", after.humanMd)
        assertEquals("人类原文", after.humanMdBaseline)
        assertEquals("restored", after.aiSessionState)
    }

    @Test
    fun `ai_session 恢复 AI 改动 human_md 取 ai_revisions 最新条（恢复源不在 Meta）`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = aiSeeded(repo)
        handler.execute(AiSessionCommand(it.id!!, phase = AiSessionPhase.restored))
        handler.execute(AiSessionCommand(it.id!!, phase = AiSessionPhase.pending))
        val after = repo.byId(it.id!!)!!
        assertEquals("AI 版", after.humanMd)
        assertEquals("pending", after.aiSessionState)
    }

    @Test
    fun `ai_session 接管闭环 基线置 null 当前文本落库 态 idle`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = aiSeeded(repo)
        handler.execute(AiSessionCommand(it.id!!, phase = AiSessionPhase.idle, humanMd = "手改版"))
        val after = repo.byId(it.id!!)!!
        assertEquals("手改版", after.humanMd)
        assertNull(after.humanMdBaseline, "闭环必须清空基线，否则下次 auto 首捕不触发")
        assertEquals("idle", after.aiSessionState)
    }

    @Test
    fun `ai_session 无基线时还原 恢复一律拒绝（不变量下沉动作层）`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = aiSeeded(repo, baseline = null)
        val e1 = assertThrows(ActionException::class.java) {
            handler.execute(AiSessionCommand(it.id!!, phase = AiSessionPhase.restored))
        }
        val e2 = assertThrows(ActionException::class.java) {
            handler.execute(AiSessionCommand(it.id!!, phase = AiSessionPhase.pending))
        }
        assertEquals(ActionErrorCode.INVALID_REQUEST, e1.code)
        assertEquals(ActionErrorCode.INVALID_REQUEST, e2.code)
    }

    @Test
    fun `ai_session AI 主体不得操作会话态（越权在动作层拦截）`() {
        val (repo, _) = newPair()
        val handler = ItemActionHandler(repo)
        val it = aiSeeded(repo)
        val e = assertThrows(ActionException::class.java) {
            handler.execute(
                AiSessionCommand(it.id!!, phase = AiSessionPhase.idle),
                actor = CommandActor.ai,
            )
        }
        assertEquals(ActionErrorCode.FORBIDDEN, e.code)
    }
}
