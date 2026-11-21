package com.zzh.goodshare.core.privacy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 镜像 test/privacy_mask_test.dart（native-rewrite E0 PoC，2026-11-21 逐字段核对转正）。 */
class PrivacyMaskTest {
    // ── maskIdCards（18 位身份证 + GB 11643 校验位）──

    @Test
    fun `合法身份证打码 保留前4后4`() {
        // 11010519491231002X 为 GB 11643 标准示例号（校验位 X）
        val id = "11010519491231002X"
        val out = maskIdCards("身份证：$id")
        assertTrue(out.contains("1101**********002X"), out)
        assertFalse(out.contains(id), out)
    }

    @Test
    fun `校验位不符的18位数字不动 防误伤编号`() {
        val fake = "110105194912310021" // 末位 1 不合校验
        val out = maskIdCards("编号：$fake")
        assertTrue(out.contains(fake), out)
    }

    @Test
    fun `普通18位长数字 订单号类不动`() {
        val no = "202610091234567890" // 出生段 9112 非法月份
        assertEquals(no, maskIdCards(no))
    }

    // ── maskBankCards（13 到 19 位 + Luhn）──

    @Test
    fun `合法银行卡打码 保留前4后4`() {
        // 4111111111111111 为 Luhn 校验通过的测试卡号
        val card = "4111111111111111"
        val out = maskBankCards("卡号 $card 请查收")
        assertTrue(out.contains("4111****1111"), out)
        assertFalse(out.contains(card), out)
    }

    @Test
    fun `Luhn不通过的数字串不动`() {
        val no = "4111111111111112"
        assertTrue(maskBankCards("单号 $no").contains(no))
    }

    @Test
    fun `紧邻字母数字的长token不动 订单号守卫`() {
        val no = "4111111111111111"
        assertEquals("ORD$no", maskBankCards("ORD$no")) // 前邻字母 R
        assertEquals("${no}X", maskBankCards("${no}X"))
    }

    @Test
    fun `混合场景 同一文本两类号码都打`() {
        val text = "身份证 11010519491231002X 卡 4111111111111111"
        val out = maskSensitiveText(text)
        assertTrue(out.contains("1101**********002X"), out)
        assertTrue(out.contains("4111****1111"), out)
    }

    // ── maskSensitiveText 开关 ──

    @Test
    fun `enabled为false原样返回`() {
        val text = "卡号 4111111111111111"
        assertEquals(text, maskSensitiveText(text, enabled = false))
    }

    @Test
    fun `空串安全`() {
        assertEquals("", maskSensitiveText(""))
    }
}
