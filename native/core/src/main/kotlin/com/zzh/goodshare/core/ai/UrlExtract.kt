package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.model.DartJson
import com.zzh.goodshare.core.model.InboxItem
import java.net.HttpURLConnection
import java.net.URL

/** URL 抓取与正文提取（2026-09-27 决策：链接离线成内容，设置开关控制；lib/ai/url_extract.dart 逐字移植）。
 *  零依赖实现：拉取 HTML → 去脚本/样式 → 剥标签 → 实体解码 → 压缩空白。
 *  已知限制：非 UTF-8（GBK）站点按 UTF-8 解码会乱码（后续可引入编码探测）；
 *  复杂网页的可读性抽取（readability 级）为后续打磨项。 */

fun firstUrl(raw: String): String? {
    val matched = Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(raw)?.value ?: return null
    // 剥掉不配对的尾部 `)`：贪婪 \S+ 会把 markdown `[a](http://x.png)` 的结尾括号吃进 URL
    //（真机验收实证：OG 预取 404）；含配对括号的合法 URL（如维基词条）不受影响。
    var url = matched
    while (url.endsWith(")")) {
        val opens = url.count { it == '(' }
        val closes = url.count { it == ')' }
        if (closes > opens) {
            url = url.substring(0, url.length - 1)
        } else {
            break
        }
    }
    return url
}

private const val CONNECT_TIMEOUT_MS = 15_000

/** 拉取网页**原始 HTML**（供保结构归一化用；dart HttpClient 连接超时 15s 对位）。 */
fun fetchHtml(url: String): String? =
    fetchAndDecode(url)?.let { html -> html.ifEmpty { null } }

/** 拉取网页并提取可读文本；失败返回 null（调用方回退占位行为）。
 *  注：本函数**丢结构**（剥成纯文本），仅用于不需要富文本结构的场景；
 *  保结构路径请用 [fetchHtml] + htmlToMarkdown。 */
fun fetchReadable(url: String): String? {
    val html = fetchAndDecode(url) ?: return null
    return extractReadableText(html)
}

private fun fetchAndDecode(url: String): String? {
    return try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = CONNECT_TIMEOUT_MS
        conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        println("[UrlExtract] fetch failed: $e")
        null
    }
}

/** 从 HTML 提取 标题 + 可读文本。 */
fun extractReadableText(html: String): String? {
    var title = ""
    Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        .find(html)?.let { title = decodeEntities(it.groupValues[1]).trim() }
    var body = html
        .replace(
            Regex("<(script|style|head|noscript|svg|iframe)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
            " ",
        )
        .replace(Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL)), " ")
        .replace(
            Regex("<(br|/p|/div|/li|/h[1-6]|/tr)[^>]*>", RegexOption.IGNORE_CASE),
            "\n",
        )
        .replace(Regex("<[^>]+>"), " ")
    body = decodeEntities(body)
    body = body
        .replace(Regex("[ \\t\\r\\f]+"), " ")
        .replace(Regex("\\n\\s*\\n+"), "\n")
        .trim()
    if (body.length > 20000) body = body.substring(0, 20000)
    if (body.isEmpty()) return null
    return if (title.isEmpty()) body else "# $title\n\n$body"
}

fun decodeEntities(s: String): String = s
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
    .replace("&apos;", "'")

// ---------- OG 元数据（rich-text-component.md §6.1 V2） ----------

/** Open Graph 页面元数据（og:title / og:image / og:description / og:site_name）。 */
data class OgMeta(
    val title: String? = null,
    val image: String? = null,
    val description: String? = null,
    val siteName: String? = null,
) {
    val isEmpty: Boolean
        get() = (title == null || title.isEmpty()) &&
            (image == null || image.isEmpty()) &&
            (description == null || description.isEmpty()) &&
            (siteName == null || siteName.isEmpty())
}

/** 从 HTML 提取 OG 元数据；四种字段全缺返回 null。
 *  零依赖正则实现：`<meta>` 逐个扫描，property 与 name 两种写法都认，属性顺序不限；og:url 等无关键字忽略。 */
fun extractOgMetadata(html: String): OgMeta? {
    val values = linkedMapOf<String, String>()
    val tagRe = Regex("<meta\\s+[^>]*>", RegexOption.IGNORE_CASE)
    val propRe = Regex("(?:property|name)\\s*=\\s*[\"']og:([\\w:]+)[\"']", RegexOption.IGNORE_CASE)
    val contentRe = Regex("content\\s*=\\s*[\"'](.*?)[\"']", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    for (m in tagRe.findAll(html)) {
        val tag = m.value
        val prop = propRe.find(tag) ?: continue
        val content = contentRe.find(tag)?.groupValues?.get(1) ?: continue
        if (content.isEmpty()) continue
        val key = prop.groupValues[1].lowercase(java.util.Locale.ROOT)
        values.putIfAbsent(key, decodeEntities(content).trim())
    }
    fun pick(key: String): String? = values[key]?.takeIf { it.isNotEmpty() }

    val meta = OgMeta(
        title = pick("title"),
        image = pick("image"),
        description = pick("description"),
        siteName = pick("site_name"),
    )
    return if (meta.isEmpty) null else meta
}

/** OG 元数据 → machine_json（`og.v1` schema）。只保留非空字段；页面无任何 OG 标签返回 null（不写 machine_json）。 */
fun ogMachineJson(html: String): Map<String, Any?>? {
    val meta = extractOgMetadata(html) ?: return null
    val m = linkedMapOf<String, Any?>("schema" to "og.v1")
    if (meta.title != null) m["title"] = meta.title
    if (meta.image != null) m["image"] = meta.image
    if (meta.description != null) m["description"] = meta.description
    if (meta.siteName != null) m["site"] = meta.siteName
    return m
}

/** machine_json → OG 元数据（渲染侧读取；schema 不符或缺失返回 null）。 */
fun ogFromMachineJson(raw: String?): OgMeta? {
    if (raw == null || raw.isEmpty()) return null
    val decoded = try {
        DartJson.decodeStrict(raw)
    } catch (_: Exception) {
        return null
    }
    if (!decoded.isJsonObject) return null
    val map = InboxItem.jsonValueOf(decoded) as? Map<*, *> ?: return null
    if (map["schema"] != "og.v1") return null
    fun str(v: Any?): String? = (v as? String)?.takeIf { it.isNotEmpty() }
    val meta = OgMeta(
        title = str(map["title"]),
        image = str(map["image"]),
        description = str(map["description"]),
        siteName = str(map["site"]),
    )
    return if (meta.isEmpty) null else meta
}
