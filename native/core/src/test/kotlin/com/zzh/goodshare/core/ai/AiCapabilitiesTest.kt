package com.zzh.goodshare.core.ai

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** AI 能力开关与一次性检测持久化契约单测（test/capabilities_test.dart 3 例镜像，T2.2；2026-09-27 决策）。
 *  SharedPreferences 对位 = 内存 fake PreferencesPort（键位逐字，C5 契约面）。 */
class AiCapabilitiesTest {

    private class FakePrefs : PreferencesPort {
        val map = linkedMapOf<String, Any?>()
        override fun getBool(key: String): Boolean? = map[key] as? Boolean
        override fun setBool(key: String, value: Boolean) {
            map[key] = value
        }
        override fun getString(key: String): String? = map[key] as? String
        override fun setString(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun `默认开关为开 检测结果默认未知`() {
        val caps = AiCapabilities(FakePrefs())
        caps.load()
        assertTrue(caps.ocrEnabled)
        assertTrue(caps.urlFetchEnabled)
        assertNull(caps.ocrAvailable)
        assertEquals(false, caps.detected)
    }

    @Test
    fun `首次 ensureDetected 执行检测并持久化 之后幂等不再检测`() {
        // bundled 语义：OCR 恒可用（不依赖 GMS）；持久化键位逐字（C5 契约面）
        val store = FakePrefs()
        val caps = AiCapabilities(store)
        caps.load()
        caps.ensureDetected()
        assertTrue(caps.detected)
        assertTrue(caps.ocrAvailable == true, "非 Android 平台 OCR 不依赖 GMS")
        assertEquals(true, store.map["ai_capability_detected"])
        assertEquals(true, store.map["ai_ocr_available"])

        // 新实例从持久化恢复结果（模拟下次启动），不再触发检测
        val caps2 = AiCapabilities(store)
        caps2.load()
        assertTrue(caps2.detected)
        assertTrue(caps2.ocrAvailable == true)
        caps2.ensureDetected() // 幂等：不应重新检测（无断言爆炸即通过）
    }

    @Test
    fun `开关切换持久化`() {
        val store = FakePrefs()
        val caps = AiCapabilities(store)
        caps.load()
        caps.setOcrEnabled(false)

        val caps2 = AiCapabilities(store)
        caps2.load()
        assertEquals(false, caps2.ocrEnabled)
    }
}
