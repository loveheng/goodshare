package com.zzh.goodshare.core.ai

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * W6-a 端侧异步消费镜像单测（test/on_device_service_test.dart 15 例逐例镜像，T4.15；
 * SSOT = ai-app-split.md §3.11.2 / goodhub on-device-residency.md §7）：
 * 联合态解析纪律 / 持久化续拉 / Pull 状态机（交付、stale、毒丸、过期、not_found、
 * 在途保持）/ 宿主不可用降级。
 *
 * 断言通道注记：Dart 用例以 broadcast 流收事件 + `await Future.delayed(zero)` 冲刷；
 * Kotlin 镜像改用 [OnDeviceAsyncService.eventsSnapshot] 环形快照确定性断言（同信息面：
 * kind/taskId/itemId/result/reason——快照即 emit 单点同步落账，免跨协程时序）。
 * expect 逐字段机械核对（lessons 前置节【golden-镜像】）。
 */
class OnDeviceAsyncServiceTest {

    /** 内存 fake PreferencesPort（键位逐字，C5 契约面）。 */
    private class FakePrefs : PreferencesPort {
        val map = linkedMapOf<String, Any?>()
        override fun getBool(key: String): Boolean? = map[key] as? Boolean
        override fun setBool(key: String, value: Boolean) { map[key] = value }
        override fun getString(key: String): String? = map[key] as? String
        override fun setString(key: String, value: String) { map[key] = value }
    }

    /** 假桥：可编程响应 + 调用留痕（返回 null = 宿主未连入，环境态）。 */
    private class FakeBridge(
        var returnsNull: Boolean = false,
        var responder: ((method: String, params: Map<String, Any?>) -> Any?)? = null,
    ) : OnDeviceBridgePort {
        val calls = mutableListOf<String>()
        override fun call(method: String, params: Map<String, Any?>): Map<String, Any?>? {
            calls.add(method)
            if (returnsNull) return null
            @Suppress("UNCHECKED_CAST")
            return responder?.invoke(method, params) as? Map<String, Any?>
        }
    }

    private companion object {
        /** 宿主 result 信封（content.text 承载联合态/投影）。 */
        fun env(text: String): Map<String, Any?> = linkedMapOf(
            "role" to "assistant",
            "model" to "goodhub-on-device",
            "content" to linkedMapOf<String, Any?>("type" to "text", "text" to text),
        )

        fun proj(status: String, result: String? = null, failReason: String? = null): String {
            val map = linkedMapOf<String, Any?>(
                "taskId" to "t-1",
                "status" to status,
                "retries" to 0,
                "createdAtMs" to 0,
                "expiryAtMs" to 0,
            )
            if (result != null) map["result"] = result
            if (failReason != null) map["failReason"] = failReason
            return com.zzh.goodshare.core.mcp.McpJson.encode(map)
        }
    }

    // ── OnDeviceOutcome.parse（4 例）──

    @Test
    fun `parse 纯文本 Immediate 不嗅探`() {
        val out = OnDeviceOutcome.parse("这是摘要正文")
        assertTrue(out is OnDeviceOutcome.Immediate)
        assertEquals("这是摘要正文", (out as OnDeviceOutcome.Immediate).text)
    }

    @Test
    fun `parse 无 execution_mode 的 JSON Immediate 模型产出 JSON 不误判`() {
        val out = OnDeviceOutcome.parse("""{"foo":"bar"}""")
        assertTrue(out is OnDeviceOutcome.Immediate)
    }

    @Test
    fun `parse deferred 回执 Deferred taskId status expiry`() {
        val out = OnDeviceOutcome.parse(
            """{"execution_mode":"deferred","task_id":"t-9","status":"queued","expiry_ms":86400000}""",
        )
        assertTrue(out is OnDeviceOutcome.Deferred)
        out as OnDeviceOutcome.Deferred
        assertEquals("t-9", out.taskId)
        assertEquals("queued", out.status)
        assertEquals(86400000, out.expiryMs)
    }

    @Test
    fun `parse deferred 缺 task_id 抛错 宿主契约违约显式暴露`() {
        assertThrows(IllegalArgumentException::class.java) {
            OnDeviceOutcome.parse("""{"execution_mode":"deferred","status":"queued"}""")
        }
    }

    // ── OnDeviceAsyncService（11 例）──

    @Test
    fun `complete 桥不可用 OnDeviceHostUnavailable 环境态`() = runBlocking {
        val svc = OnDeviceAsyncService(FakeBridge(returnsNull = true), FakePrefs())
        svc.init(null)
        assertThrows(OnDeviceHostUnavailable::class.java) {
            runBlocking { svc.complete(instruction = "i", input = "x") }
        }
        svc.dispose()
    }

    @Test
    fun `complete 温热态同步直出 Immediate`() = runBlocking {
        val svc = OnDeviceAsyncService(
            FakeBridge(responder = { _, _ -> env("摘要正文") }),
            FakePrefs(),
        )
        svc.init(null)
        val out = svc.complete(instruction = "i", input = "x")
        assertTrue(out is OnDeviceOutcome.Immediate)
        svc.dispose()
    }

    @Test
    fun `complete allow_deferred 透传 冷态入池 Deferred`() = runBlocking {
        var seenParams: Map<String, Any?>? = null
        val svc = OnDeviceAsyncService(
            FakeBridge(responder = { _, params ->
                seenParams = params
                env("""{"execution_mode":"deferred","task_id":"t-9","status":"queued","expiry_ms":3600000}""")
            }),
            FakePrefs(),
        )
        svc.init(null)
        val out = svc.complete(instruction = "i", input = "x", allowDeferred = true)
        assertTrue(out is OnDeviceOutcome.Deferred)
        assertEquals(
            linkedMapOf<String, Any?>("instruction" to "i", "input" to "x", "allow_deferred" to true),
            seenParams,
        )
        svc.dispose()
    }

    @Test
    fun `registerDeferred 持久化 tasksForItem 重启续拉`() = runBlocking {
        val prefs = FakePrefs()
        val svc = OnDeviceAsyncService(FakeBridge(returnsNull = true), prefs)
        svc.init(null)
        svc.registerDeferred(taskId = "t-1", itemId = "i-1", bodyMd5 = "md5-a", instruction = "即时摘要", expiryMs = 86400000)
        assertEquals("t-1", svc.tasksForItem("i-1").single().taskId)
        svc.dispose()

        // 新实例（模拟 App 重启）从 prefs 恢复同一登记。
        val svc2 = OnDeviceAsyncService(FakeBridge(returnsNull = true), prefs)
        svc2.init(null)
        assertEquals("t-1", svc2.tasksForItem("i-1").single().taskId)
        svc2.dispose()
    }

    @Test
    fun `init 已过期任务直接收敛 failed 本地过期清账`() = runBlocking {
        val prefs = FakePrefs()
        prefs.setString(
            OnDeviceAsyncService.PREF_KEY,
            com.zzh.goodshare.core.mcp.McpJson.encode(
                listOf(
                    linkedMapOf<String, Any?>(
                        "taskId" to "t-exp",
                        "itemId" to "i-1",
                        "bodyMd5" to "m",
                        "instruction" to "x",
                        "createdAtMs" to 1,
                        "expiryAtMs" to 2,
                    ),
                ),
            ),
        )
        val svc = OnDeviceAsyncService(FakeBridge(returnsNull = true), prefs)
        svc.init(null)
        val events = svc.eventsSnapshot()
        assertEquals(1, events.size)
        assertEquals("failed", events.single()["kind"])
        assertEquals("任务已过期", events.single()["reason"])
        assertTrue(svc.tasksForItem("i-1").isEmpty())
        svc.dispose()
    }

    @Test
    fun `poll pendingDelivery 正文未变 result 事件 摘登记`() = runBlocking {
        val svc = OnDeviceAsyncService(
            FakeBridge(responder = { _, _ -> env(proj(status = "pendingDelivery", result = "端侧摘要")) }),
            FakePrefs(),
        )
        svc.init { "md5-a" }
        svc.registerDeferred(taskId = "t-1", itemId = "i-1", bodyMd5 = "md5-a", instruction = "x")
        svc.pollOnce()
        val events = svc.eventsSnapshot()
        assertEquals(1, events.size)
        assertEquals("result", events.single()["kind"])
        assertEquals("端侧摘要", events.single()["result"])
        assertTrue(svc.tasksForItem("i-1").isEmpty())
        svc.dispose()
    }

    @Test
    fun `poll 正文已变 stale 事件 时效收敛`() = runBlocking {
        val svc = OnDeviceAsyncService(
            FakeBridge(responder = { _, _ -> env(proj(status = "delivered", result = "端侧摘要")) }),
            FakePrefs(),
        )
        svc.init { "md5-changed" }
        svc.registerDeferred(taskId = "t-1", itemId = "i-1", bodyMd5 = "md5-a", instruction = "x")
        svc.pollOnce()
        val events = svc.eventsSnapshot()
        assertEquals(1, events.size)
        assertEquals("stale", events.single()["kind"])
        assertTrue(svc.tasksForItem("i-1").isEmpty())
        svc.dispose()
    }

    @Test
    fun `poll failedExhausted failed 事件 含宿主原因 毒丸可见不可恢复`() = runBlocking {
        val svc = OnDeviceAsyncService(
            FakeBridge(responder = { _, _ -> env(proj(status = "failedExhausted", failReason = "模型装载失败")) }),
            FakePrefs(),
        )
        svc.init { "md5-a" }
        svc.registerDeferred(taskId = "t-1", itemId = "i-1", bodyMd5 = "md5-a", instruction = "x")
        svc.pollOnce()
        val events = svc.eventsSnapshot()
        assertEquals(1, events.size)
        assertEquals("failed", events.single()["kind"])
        assertTrue((events.single()["reason"] as String).contains("模型装载失败"))
        assertTrue(svc.tasksForItem("i-1").isEmpty())
        svc.dispose()
    }

    @Test
    fun `poll not_found failed 事件 宿主已清账`() = runBlocking {
        val svc = OnDeviceAsyncService(
            FakeBridge(responder = { _, _ -> env(proj(status = "not_found")) }),
            FakePrefs(),
        )
        svc.init { "md5-a" }
        svc.registerDeferred(taskId = "t-1", itemId = "i-1", bodyMd5 = "md5-a", instruction = "x")
        svc.pollOnce()
        val events = svc.eventsSnapshot()
        assertEquals(1, events.size)
        assertEquals("failed", events.single()["kind"])
        assertTrue((events.single()["reason"] as String).contains("不存在"))
        svc.dispose()
    }

    @Test
    fun `poll queued running 保持占位 在途不摘`() = runBlocking {
        for (status in listOf("queued", "running")) {
            val svc = OnDeviceAsyncService(
                FakeBridge(responder = { _, _ -> env(proj(status = status)) }),
                FakePrefs(),
            )
            svc.init { "md5-a" }
            svc.registerDeferred(taskId = "t-1", itemId = "i-1", bodyMd5 = "md5-a", instruction = "x")
            svc.pollOnce()
            assertTrue(svc.tasksForItem("i-1").isNotEmpty()) { status }
            svc.dispose()
        }
    }

    @Test
    fun `poll 宿主未连入 保持占位 下轮重试 不摘登记`() = runBlocking {
        val svc = OnDeviceAsyncService(FakeBridge(returnsNull = true), FakePrefs())
        svc.init { "md5-a" }
        svc.registerDeferred(taskId = "t-1", itemId = "i-1", bodyMd5 = "md5-a", instruction = "x")
        svc.pollOnce()
        assertTrue(svc.tasksForItem("i-1").isNotEmpty())
        svc.dispose()
    }

    @Test
    fun `dropTask 用户取消 摘登记且不再轮询`() = runBlocking {
        val bridge = FakeBridge(returnsNull = true)
        val svc = OnDeviceAsyncService(bridge, FakePrefs())
        svc.init(null)
        svc.registerDeferred(taskId = "t-1", itemId = "i-1", bodyMd5 = "md5-a", instruction = "x")
        svc.dropTask("t-1")
        assertTrue(svc.tasksForItem("i-1").isEmpty())
        svc.pollOnce()
        assertTrue(bridge.calls.isEmpty())
        svc.dispose()
    }
}
