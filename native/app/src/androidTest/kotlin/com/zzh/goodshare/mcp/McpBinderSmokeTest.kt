package com.zzh.goodshare.mcp

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zzh.goodhub.mcp.IMcpChannel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** T3.5 真机冒烟（真机仪器化）：bind 自导出 Binder 服务（同签名=自身，permission 通过），
 *  经 SDK IMcpChannel.call 走完整 JSON-RPC 闭环——initialize/tools list/tools call
 *  读写回路 + Manifest 发现约定验证。
 *  回归钉：撤 Manifest service 声明 / permission / SERVER_ID 即红（发现约定冻结面 C2 锚点）。
 *  注：connectedDebugAndroidTest 后 AGP 卸载双 APK 且数据目录随卸载清空（lessons 前置节）——
 *  本用例不依赖存量数据，fresh DB 即确定性（add_item 自建）。 */
@RunWith(AndroidJUnit4::class)
class McpBinderSmokeTest {

    private fun call(channel: IMcpChannel, id: Int, method: String, params: JSONObject? = null): JSONObject {
        val req = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            if (params != null) put("params", params)
        }
        val resp = channel.call(req.toString())
        return JSONObject(resp)
    }

    @Test
    fun binderSmoke() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val latch = CountDownLatch(1)
        var channel: IMcpChannel? = null
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                channel = IMcpChannel.Stub.asInterface(binder)
                latch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {}
        }
        val intent = Intent("com.zzh.goodhub.action.MCP_SERVER")
            .setClassName(context, "com.zzh.goodshare.mcp.McpBinderService")
        val bound = context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        assertTrue("bindService 失败（Manifest service 声明 / permission / 同签名检查）", bound)
        assertTrue("onServiceConnected 超时（10s）", latch.await(10, TimeUnit.SECONDS))
        val ch = channel ?: throw AssertionError("通道未建立")

        try {
            // 1) initialize：版本协商 + capabilities
            val init = call(ch, 1, "initialize", JSONObject().put("protocolVersion", "2025-06-18"))
            assertEquals("2025-06-18", init.getJSONObject("result").getString("protocolVersion"))
            assertTrue(init.getJSONObject("result").getJSONObject("capabilities").has("tools"))

            // 2) tools/list：44 全量（C1 清单冻结面）
            val list = call(ch, 2, "tools/list")
            assertEquals(44, list.getJSONObject("result").getJSONArray("tools").length())

            // 3) tools/call 读写闭环：add_item → list_items → get_item
            val add = call(
                ch, 3, "tools/call",
                JSONObject()
                    .put("name", "add_item")
                    .put("arguments", JSONObject().put("content", "https://example.com/binder-smoke")),
            )
            assertTrue("add_item 应无错误帧", !add.has("error"))
            assertTrue(add.getJSONObject("result").getBoolean("isError").not())

            val listItem = call(
                ch, 4, "tools/call",
                JSONObject()
                    .put("name", "list_items")
                    .put("arguments", JSONObject().put("query", "binder-smoke")),
            )
            val payload = JSONObject(
                listItem.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"),
            )
            assertTrue("list_items 应能搜到刚写入的链接", payload.getJSONArray("items").length() > 0)
            val id = payload.getJSONArray("items").getJSONObject(0).getString("id")

            val get = call(
                ch, 5, "tools/call",
                JSONObject().put("name", "get_item").put("arguments", JSONObject().put("id", id)),
            )
            val getItemJson = JSONObject(
                get.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"),
            )
            assertTrue("get_item 正文应含链接", getItemJson.getString("text").contains("example.com"))
        } finally {
            context.unbindService(conn)
        }
    }
}
