package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.validateMachineJson
import com.zzh.goodshare.core.model.DartJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** V2 OG 元数据富化对拍（test/og_metadata_test.dart 非部件 11 例镜像，T2.3；rich-text-component.md §6.1）。
 *  详情页 OG 卡片渲染两例为 UI 部件测试（testWidgets），归 E4 对账。 */
class OgMetadataTest {

    // ── extractOgMetadata（HTML 解析）──

    @Test
    fun `标准 property 写法四字段`() {
        val html = """
            <html><head>
            <meta property="og:title" content="页面标题">
            <meta property="og:image" content="https://a.com/cover.jpg">
            <meta property="og:description" content="页面描述">
            <meta property="og:site_name" content="示例站">
            </head></html>"""
        val meta = extractOgMetadata(html)!!
        assertEquals("页面标题", meta.title)
        assertEquals("https://a.com/cover.jpg", meta.image)
        assertEquals("页面描述", meta.description)
        assertEquals("示例站", meta.siteName)
    }

    @Test
    fun `name 写法与属性倒序`() {
        val html = """
            <meta content="倒序标题" property="og:title">
            <meta NAME="og:site_name" content="倒序站">"""
        val meta = extractOgMetadata(html)!!
        assertEquals("倒序标题", meta.title)
        assertEquals("倒序站", meta.siteName)
    }

    @Test
    fun `实体解码与首标签优先 重复 og title`() {
        val html = """
            <meta property="og:title" content="A &amp; B">
            <meta property="og:title" content="后出现的">"""
        assertEquals("A & B", extractOgMetadata(html)!!.title)
    }

    @Test
    fun `og url 等无关键字忽略 全缺返回 null`() {
        assertNull(extractOgMetadata("<meta property=\"og:url\" content=\"https://a.com\">"))
        assertNull(extractOgMetadata("<html><body>正文</body></html>"))
    }

    // ── ogMachineJson ↔ ogFromMachineJson（machine_json og.v1）──

    @Test
    fun `全字段组装且通过 schema 强校验`() {
        val json = ogMachineJson(
            "<meta property=\"og:title\" content=\"T\"><meta property=\"og:image\" content=\"I\">" +
                "<meta property=\"og:description\" content=\"D\"><meta property=\"og:site_name\" content=\"S\">",
        )!!
        assertEquals("og.v1", json["schema"])
        assertNull(validateMachineJson(DartJson.encode(json)), "og.v1 须登记进 validator")
    }

    @Test
    fun `部分字段缺失仍产出 og v1 空 required 集`() {
        val json = ogMachineJson("<meta property=\"og:description\" content=\"只有描述\">")!!
        assertFalse(json.containsKey("title"))
        assertEquals("只有描述", json["description"])
    }

    @Test
    fun `无 OG 标签返回 null 不写 machine_json`() {
        assertNull(ogMachineJson("<html><body>plain</body></html>"))
    }

    @Test
    fun `渲染侧读取往返 坏 JSON 非本 schema 返回 null`() {
        val json = ogMachineJson("<meta property=\"og:title\" content=\"T\">")!!
        val meta = ogFromMachineJson(DartJson.encode(json))
        assertEquals("T", meta!!.title)
        assertNull(ogFromMachineJson("not json"))
        assertNull(ogFromMachineJson("{\"schema\":\"invoice.v1\",\"amount\":1}"))
        assertNull(ogFromMachineJson(null))
    }

    // ── firstUrl（尾部括号剥离）──

    @Test
    fun `markdown 链接后随正文 结尾括号不吃进 URL`() {
        assertEquals("https://x.com/i.png", firstUrl("图 ![a](https://x.com/i.png)"))
        assertEquals("https://a.com/b?q=1", firstUrl("看这个 [链接](https://a.com/b?q=1) 很棒"))
    }

    @Test
    fun `配对括号的合法 URL 保留`() {
        assertEquals(
            "https://en.wikipedia.org/wiki/Comma_(punctuation)",
            firstUrl("见 https://en.wikipedia.org/wiki/Comma_(punctuation) 条目"),
        )
    }

    @Test
    fun `裸 URL 不受影响`() {
        assertEquals("https://a.com/x.png", firstUrl("去 https://a.com/x.png 看看"))
    }
}
