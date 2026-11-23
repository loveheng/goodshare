package com.zzh.goodshare.ui.selection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T4.3b2 镜像：选择模式状态机+动作集收敛（e4-selection §2/§4）。 */
class SelectionTest {

    @Test
    fun `enter 进模式并选中且清旧集`() {
        val c = SelectionController()
        c.enter("a")
        c.enter("b") // 第二次长按另一张卡=换选中（清空再选）
        assertTrue(c.active)
        assertEquals(setOf("b"), c.ids)
        assertTrue(c.isSelected("b"))
        assertFalse(c.isSelected("a"))
    }

    @Test
    fun `toggle 减到空仍保持模式（零选中置灰拍板）`() {
        val c = SelectionController()
        c.enter("a")
        c.toggle("a") // 减选到空
        assertTrue(c.active) // 不退出
        assertEquals(0, c.count)
        c.toggle("b") // 保持模式下再点=加选
        assertEquals(setOf("b"), c.ids)
    }

    @Test
    fun `exit 清集且 isActive 归 false`() {
        val c = SelectionController()
        c.enter("a")
        c.exit()
        assertFalse(c.active)
        assertEquals(emptySet<String>(), c.ids)
        assertFalse(c.isSelected("a")) // isActive 口径=active && contains
    }

    @Test
    fun `非 active 的 isSelected 恒 false`() {
        val c = SelectionController()
        assertFalse(c.isSelected("a"))
        c.enter("a")
        c.exit()
        assertFalse(c.isSelected("a"))
    }

    @Test
    fun `selectionBar 全部页=全量四项`() {
        val bar = selectionBar(inVaultView = false, inWorkspaceView = false)
        assertEquals(listOf("set_pin", "workspace", "set_vault", "delete"), bar.map { it.id })
        assertTrue(bar.last().danger)
    }

    @Test
    fun `selectionBar 保险箱视图=去置顶工作区+移出文案`() {
        val bar = selectionBar(inVaultView = true)
        assertEquals(listOf("set_vault", "delete"), bar.map { it.id })
        assertEquals("移出保险箱", bar[0].label)
    }

    @Test
    fun `selectionBar 工作区内页=加移出本工作区`() {
        val bar = selectionBar(inVaultView = false, inWorkspaceView = true)
        assertEquals(listOf("set_pin", "workspace", "remove_from_workspace", "set_vault", "delete"), bar.map { it.id })
    }
}
