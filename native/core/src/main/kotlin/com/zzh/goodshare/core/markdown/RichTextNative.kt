package com.zzh.goodshare.core.markdown

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.io.File
import java.util.Locale

/** 块媒体行解析结果（lib/media/block_media.dart 逐字移植）：类型 + 后缀归类。 */
data class BlockMedia(
    val url: String,
    val isImage: Boolean,

    /** 音视后缀归类（图片块恒 [MediaSuffix.unknown]）。 */
    val suffix: MediaSuffix,
)

/** rich_text Rust 原生核心 JNA 直连（方案 B 单一事实源，用户拍板 2026-11-21）。
 *
 *  走 `librich_text_uniffi` 的自定义扁平 C-ABI（`rt_parse_to_json` / `rt_free_string`），
 *  与 Dart 侧 `lib/src/ffi.dart` 同一原生库同一函数——解析语义与 Flutter 侧逐位一致，零漂移。
 *  库查找序（Dart ffi.dart 对位）：① 环境变量 `RICH_TEXT_LIB`（绝对路径覆盖，测试/桌面宿主）；
 *  ② 库名直查（Android jniLibs / 桌面 ld 搜索路径；JNA 走 jna.library.path）；③ 开发机兄弟仓
 *  cargo 产物兜底（`../rich_text` path 依赖同源约定，仅测试环境）。全部落空 fail-closed 报错。 */
object RichTextNative {

    private val lib: NativeLibrary by lazy { loadLibrary() }

    private fun loadLibrary(): NativeLibrary {
        val envPath = System.getenv("RICH_TEXT_LIB")
        if (!envPath.isNullOrEmpty()) return NativeLibrary.getInstance(envPath)
        try {
            return NativeLibrary.getInstance("rich_text_uniffi")
        } catch (_: UnsatisfiedLinkError) {
            // 落到兄弟仓兜底
        }
        for (candidate in siblingCandidates()) {
            if (candidate.isFile) return NativeLibrary.getInstance(candidate.absolutePath)
        }
        throw IllegalStateException(
            "librich_text_uniffi.so 不可得（rich_text 原生核心）：设 RICH_TEXT_LIB 指向 .so 绝对路径，" +
                "或将 .so 放入 jna.library.path；开发机可先 cargo build 出 debug 产物"
        )
    }

    private fun siblingCandidates(): List<File> {
        val dir = System.getProperty("user.dir") ?: return emptyList()
        val repoRoot = File(dir).resolve("../../").canonicalFile // native/core → 仓根
        val sibling = repoRoot.resolve("../rich_text/native/rich_text_uniffi/target")
        return listOf("release", "debug").map { sibling.resolve("$it/librich_text_uniffi.so") }
    }

    /** Markdown 子集 → 块树 JSON（Rust 核心）。返回的 malloc 字符串由 rt_free_string 释放。 */
    private fun parseToJson(markdown: String): String {
        val bytes = markdown.toByteArray(Charsets.UTF_8)
        val input = Memory(bytes.size.toLong() + 1)
        input.write(0, bytes, 0, bytes.size)
        input.setByte(bytes.size.toLong(), 0)
        val out = lib.getFunction("rt_parse_to_json").invoke(Pointer::class.java, arrayOf<Any>(input)) as Pointer
        val text = out.getString(0, "UTF-8")
        lib.getFunction("rt_free_string").invoke(Void.TYPE, arrayOf<Any>(out))
        return text
    }

    /** 顶层媒体行 url 集合（lostMediaUrls 口径：**不递归引用块**——Dart mediaUrlsOf 的 switch
     *  无 Quote 分支，实然语义照录：引用块内媒体不进护城河资产集合）。 */
    fun topLevelMediaUrls(markdown: String): Set<String> {
        val out = LinkedHashSet<String>()
        for (e in parseBlocks(markdown)) {
            mediaUrlOf(e)?.let { out.add(it) }
        }
        return out
    }

    /** 递归找 blockKey 对应媒体行（_blockMediaOf 口径：QuoteBlock 递归，引用块内媒体行同样有效）。 */
    fun findMediaRow(markdown: String, blockKey: String): BlockMedia? {
        for (e in parseBlocks(markdown)) {
            findIn(e, blockKey)?.let { return it }
        }
        return null
    }

    private fun findIn(e: JsonElement, blockKey: String): BlockMedia? {
        mediaUrlOf(e)?.let { url ->
            if (url == blockKey) {
                val name = entryName(e)!!
                return if (name == "Image") {
                    BlockMedia(url = url, isImage = true, suffix = MediaSuffix.unknown)
                } else {
                    BlockMedia(url = url, isImage = false, suffix = classifyMediaUrl(url))
                }
            }
            return null
        }
        if (entryName(e) == "Quote") {
            for (child in entryPayload(e).asJsonArray) {
                findIn(child, blockKey)?.let { return it }
            }
        }
        return null
    }

    /** [lostMediaUrls]（防冲刷护城河，markdown_subset.dart 逐字）：原文有而产出丢失的**顶层**
     *  行内媒体块 url 集合。非空 = AI 删了用户媒体资产 → 动作层拒绝整替。 */
    fun lostMediaUrls(originalMd: String, incomingMd: String): Set<String> {
        val original = topLevelMediaUrls(originalMd)
        if (original.isEmpty()) return emptySet()
        return original - topLevelMediaUrls(incomingMd)
    }

    // ---- parse 管线（Dart MarkdownSubsetParser.parse 的 Dart 侧前置对位）----

    /** \r\n 归一 + R3 引用定义剥离/解析 + Rust 块解析 → 块树 JSON 数组。 */
    private fun parseBlocks(markdown: String): JsonArray {
        val lines = markdown.replace(Regex("\r\n?"), "\n").split("\n")
        // R3 第一遍：收集引用定义 `[id]: url`（id 大小写不敏感），定义行作 meta 剥离
        val refDefs = LinkedHashMap<String, String>()
        val body = mutableListOf<String>()
        val defRe = Regex("^\\s*\\[([^\\]]+)\\]:\\s*(\\S+)")
        for (line in lines) {
            val m = defRe.find(line)
            if (m != null) refDefs[m.groupValues[1].lowercase(Locale.ROOT)] = m.groupValues[2]
            else body.add(line)
        }
        // R3 第二遍：`[text][id]` 重写为 `[text](url)`；孤立引用留字面（R1 护城河在动作层）
        val resolved = if (refDefs.isEmpty()) body.joinToString("\n")
        else resolveRefLinks(body.joinToString("\n"), refDefs)
        val root = JsonParser.parseString(parseToJson(resolved))
        return if (root.isJsonArray) root.asJsonArray else JsonArray()
    }

    private fun resolveRefLinks(text: String, refDefs: Map<String, String>): String {
        val refRe = Regex("\\[([^\\]]*)\\]\\[([^\\]]*)\\]")
        return refRe.replace(text) { m ->
            refDefs[m.groupValues[2].lowercase(Locale.ROOT)]?.let { url -> "[${m.groupValues[1]}]($url)" } ?: m.value
        }
    }

    // ---- serde 外部标签 JSON 走查（ast_json.dart 解码器的媒体行窄口径）----

    /** serde 外部标签：`{"Image":{"url":…}}`；单元变体（Divider）为裸字符串。 */
    private fun entryName(e: JsonElement): String? {
        if (e.isJsonPrimitive) return null
        if (!e.isJsonObject) return null
        val obj = e.asJsonObject
        if (obj.size() != 1) return null
        return obj.entrySet().first().key
    }

    private fun entryPayload(e: JsonElement): JsonElement {
        val obj = e.asJsonObject
        return obj.entrySet().first().value
    }

    /** Image/Audio/Video 块的 url（其余块 null）。 */
    private fun mediaUrlOf(e: JsonElement): String? {
        val name = entryName(e) ?: return null
        if (name != "Image" && name != "Audio" && name != "Video") return null
        val url = entryPayload(e).asJsonObject.get("url")
        return url?.takeIf { it.isJsonPrimitive }?.asString
    }
}
