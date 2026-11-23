package com.zzh.goodshare.core.share

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 附件引用状态与可达性镜像（test/attach_test.dart 逐条镜像；T4.13）。 */
class AttachTest {

    // ── 引用状态解析（resolveState 四例镜像）──

    @Test
    fun `引用中且可达 → 保持 ref`() {
        assertEquals(InboxItem.ATTACH_REF, Attach.resolveState(InboxItem.ATTACH_REF, true))
    }

    @Test
    fun `引用中但不可达 → lost`() {
        assertEquals(InboxItem.ATTACH_LOST, Attach.resolveState(InboxItem.ATTACH_REF, false))
    }

    @Test
    fun `已持有但文件丢失 → lost（副本也可能被清）`() {
        assertEquals(InboxItem.ATTACH_LOST, Attach.resolveState(InboxItem.ATTACH_OWNED, false))
    }

    @Test
    fun `lost 后又可达 → 回到 owned`() {
        assertEquals(InboxItem.ATTACH_OWNED, Attach.resolveState(InboxItem.ATTACH_LOST, true))
    }

    // ── 状态判定与文案（两例镜像）──

    @Test
    fun `仅 ref 视为引用中`() {
        assertTrue(Attach.isRef(InboxItem.ATTACH_REF))
        assertFalse(Attach.isRef(InboxItem.ATTACH_OWNED))
        assertFalse(Attach.isRef(InboxItem.ATTACH_LOST))
    }

    @Test
    fun `引用与失效都有明示文案，正常态不占位`() {
        assertNotNull(Attach.statusText(InboxItem.ATTACH_REF))
        assertTrue(Attach.statusText(InboxItem.ATTACH_LOST)!!.contains("不可访问"))
        assertNull(Attach.statusText(InboxItem.ATTACH_OWNED))
    }

    // ── 可达性（两例镜像 + URI 探针钉）──

    @Test
    fun `纯文本条目（无附件）视为可达`() {
        val item = InboxItem(itemType = InboxItem.TYPE_NOTE, rawContent = "x", createdAt = 0)
        assertTrue(Attach.reachable(item))
    }

    @Test
    fun `文件路径不存在 → 不可达，且不抛异常`() {
        val item = InboxItem(
            itemType = InboxItem.TYPE_IMAGE,
            rawFilePath = "/nonexistent/path/to/file.jpg",
            createdAt = 0,
        )
        assertFalse(Attach.reachable(item))
    }

    @Test
    fun `content URI：探针缺失保守可达；探针抛异常亦保守可达（不误报 lost）`() {
        val item = InboxItem(
            itemType = InboxItem.TYPE_VIDEO,
            rawFilePath = "content://media/external/video/1",
            createdAt = 0,
        )
        assertTrue(Attach.reachable(item), "桥缺失（uriProbe=null）≠ 已失效")
        assertTrue(
            Attach.reachable(item) { throw IllegalStateException("resolver dead") },
            "检测异常保守视为可达",
        )
        assertFalse(Attach.reachable(item) { false }, "探针如实判定不可达")
    }
}
