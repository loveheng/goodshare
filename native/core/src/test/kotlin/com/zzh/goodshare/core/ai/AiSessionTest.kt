package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.AiSessionCommand
import com.zzh.goodshare.core.action.AiSessionPhase
import com.zzh.goodshare.core.model.InboxItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections

/** AI 写回会话态状态机单测（test/ai_session_test.dart 15 例中的纯函数 3 + 状态机 7
 *  本文件镜像；动作层真库 5 例归 ItemActionHandlerTest ai_session 组——T4.16 归属
 *  改判件，SSOT=behavior/e4-ai-diff.md）。
 *  settle 时长由测试注入（控制器刻意留了这个缝）；用真实时钟推进对齐源口径，
 *  不引虚拟时钟调度器。 */
class AiSessionTest {

    /** 状态机假件：把「库态」建模成几个普通字段，apply 按动作层语义就地改写，
     *  使「实时读库」的判定路径在测试里也真实可验（不靠 mock 库）。 */
    private class Fake(
        var humanMd: String = "AI 版",
        var baseline: String? = "人类原文",
        var phase: AiSessionPhase = AiSessionPhase.pending,
        var aiRevision: String = "AI 版",
    ) {
        var text = "AI 版"
        val applied = Collections.synchronizedList(mutableListOf<AiSessionCommand>())
        var takeovers = 0

        val item: InboxItem
            get() = InboxItem(
                id = "doc1",
                itemType = InboxItem.TYPE_NOTE,
                humanMd = humanMd,
                humanMdBaseline = baseline,
                docMetaJson = """{"ai_session_state":"${phase.name}"}""",
                createdAt = 0,
            )

        suspend fun apply(cmd: AiSessionCommand): Any? {
            applied.add(cmd)
            when (cmd.phase) {
                AiSessionPhase.restored -> humanMd = baseline ?: humanMd
                AiSessionPhase.pending -> humanMd = cmd.humanMd ?: aiRevision
                AiSessionPhase.idle -> {
                    baseline = null
                    if (cmd.humanMd != null) humanMd = cmd.humanMd!!
                }
            }
            phase = cmd.phase
            return null
        }

        fun build(scope: CoroutineScope, settle: Long = 300L): AiSessionController =
            AiSessionController(
                itemId = "doc1",
                readItem = { item },
                readLatestAi = { aiRevision },
                apply = { apply(it) },
                readText = { text },
                settleScope = scope,
                settleMillis = settle,
            ).also { it.onTakeover = { takeovers++ } }
    }

    // ───────── 相位归一与接管判定（纯函数） ─────────

    @Test
    fun `基线为空时即使 meta 写了 pending 也归一为 idle（§3-1）`() {
        val it = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            humanMd = "x",
            humanMdBaseline = null,
            docMetaJson = """{"ai_session_state":"pending"}""",
            createdAt = 0,
        )
        assertEquals(AiSessionPhase.idle, aiSessionPhaseOf(it))
    }

    @Test
    fun `基线非空时按 meta 取相位`() {
        fun mk(state: String) = InboxItem(
            itemType = InboxItem.TYPE_NOTE,
            humanMd = "x",
            humanMdBaseline = "base",
            docMetaJson = """{"ai_session_state":"$state"}""",
            createdAt = 0,
        )
        assertEquals(AiSessionPhase.pending, aiSessionPhaseOf(mk("pending")))
        assertEquals(AiSessionPhase.restored, aiSessionPhaseOf(mk("restored")))
        assertEquals(AiSessionPhase.idle, aiSessionPhaseOf(mk("乱值")))
    }

    @Test
    fun `trim 比较 首尾空白不算接管 真改内容才算`() {
        assertFalse(isAiTakeover("原文", "原文"))
        assertFalse(isAiTakeover("  原文\n", "原文"))
        assertTrue(isAiTakeover("原文改了", "原文"))
    }

    // ───────── AiSessionController 状态机 ─────────

    @Test
    fun `settle 窗口内不落库 到期才闭环（§5-§8-2）`() {
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default)
            val f = Fake()
            val ctl = f.build(scope).also { it.sync(f.item) }
            assertTrue(ctl.isOpen)

            f.text = "AI 版我改了"
            ctl.noteUserEdit()
            delay(100)
            assertTrue(f.applied.isEmpty(), "窗口内手滑改字不得落库")

            delay(400)
            assertEquals(1, f.applied.size)
            assertEquals(AiSessionPhase.idle, f.applied[0].phase)
            assertEquals("AI 版我改了", f.applied[0].humanMd)
            assertFalse(ctl.isOpen)
            assertNull(ctl.baseline)
            assertEquals(1, f.takeovers, "接管要给一次非阻断提示")
            ctl.dispose()
            scope.cancel()
        }
    }

    @Test
    fun `手滑删回原样 判定未接管 会话完整保留`() {
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default)
            val f = Fake()
            val ctl = f.build(scope).also { it.sync(f.item) }
            f.text = "AI 版多打的"
            ctl.noteUserEdit()
            delay(100)
            f.text = "AI 版" // 删回原样
            ctl.noteUserEdit() // 重新起窗
            delay(450)
            assertTrue(f.applied.isEmpty())
            assertTrue(ctl.isOpen)
            assertEquals(0, f.takeovers)
            ctl.dispose()
            scope.cancel()
        }
    }

    @Test
    fun `§8-7 竞态 点还原即取消 pending 计时器 到期不得误判接管`() {
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default)
            val f = Fake()
            val ctl = f.build(scope).also { it.sync(f.item) }
            f.text = "AI 版改了"
            ctl.noteUserEdit() // 起倒计时
            delay(100)

            ctl.restore() // 窗口内点【还原】
            delay(450) // 原计时器到期时刻已过

            assertEquals(
                listOf(AiSessionPhase.restored),
                f.applied.map { it.phase },
                "到期回调必须作废，不能再补一条 idle",
            )
            assertEquals(AiSessionPhase.restored, ctl.phase)
            assertEquals(0, f.takeovers)
            ctl.dispose()
            scope.cancel()
        }
    }

    @Test
    fun `flush 强制落定 不等窗口也立即闭环（§8-3 生命周期）`() {
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default)
            val f = Fake()
            val ctl = f.build(scope).also { it.sync(f.item) }
            f.text = "手改版"
            ctl.noteUserEdit()
            delay(50)
            ctl.flush()
            assertEquals(AiSessionPhase.idle, f.applied[0].phase)
            assertEquals("手改版", f.applied[0].humanMd)
            ctl.dispose()
            scope.cancel()
        }
    }

    @Test
    fun `PENDING 态判定基准是 ai_revisions 最新条（非当前 humanMd）`() {
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default)
            val f = Fake(
                baseline = "人类原文",
                humanMd = "屏幕上的旧 AI 版",
                aiRevision = "最新 AI 版",
            )
            val ctl = f.build(scope).also { it.sync(f.item) }
            // 文本等于 ai_revisions 最新条 → 未改，不接管
            f.text = "最新 AI 版"
            ctl.noteUserEdit()
            delay(450)
            assertTrue(f.applied.isEmpty())

            f.text = "最新 AI 版改了"
            ctl.noteUserEdit()
            delay(450)
            assertEquals(AiSessionPhase.idle, f.applied[0].phase)
            ctl.dispose()
            scope.cancel()
        }
    }

    @Test
    fun `RESTORED 态以基线为判定基准`() {
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default)
            val f = Fake(phase = AiSessionPhase.restored, humanMd = "人类原文")
            val ctl = f.build(scope).also { it.sync(f.item) }
            assertEquals(AiSessionPhase.restored, ctl.phase)

            f.text = "人类原文我又写了"
            ctl.noteUserEdit()
            delay(450)
            assertEquals(AiSessionPhase.idle, f.applied[0].phase)
            assertEquals("人类原文我又写了", f.applied[0].humanMd)
            ctl.dispose()
            scope.cancel()
        }
    }

    @Test
    fun `还原 恢复 AI 改动返回待灌回编辑器的正文`() {
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default)
            val f = Fake()
            val ctl = f.build(scope).also { it.sync(f.item) }

            assertEquals("人类原文", ctl.restore())
            assertEquals(AiSessionPhase.restored, ctl.phase)

            assertEquals("AI 版", ctl.reapplyAi())
            assertEquals(AiSessionPhase.pending, ctl.phase)
            ctl.dispose()
            scope.cancel()
        }
    }
}
