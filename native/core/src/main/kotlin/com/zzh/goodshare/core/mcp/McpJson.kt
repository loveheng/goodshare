package com.zzh.goodshare.core.mcp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.google.gson.stream.JsonReader
import java.io.StringReader

/** MCP 帧与工具载荷的 jsonEncode/jsonDecode 对齐 codec。
 *
 *  与 model 层 [com.zzh.goodshare.core.model.DartJson] 的差异：本 codec 开
 *  serializeNulls——MCP 面（C1）里 null 是显式值：item 快照的 `title: null`、
 *  通知 ack 帧 `"id": null` 都是 Dart jsonEncode 的实然输出，键序=插入序、
 *  中文与 HTML 字符不转义。 */
object McpJson {
    private val gson = com.google.gson.GsonBuilder().disableHtmlEscaping().serializeNulls().create()

    fun encode(src: Any?): String = gson.toJson(src)

    /** jsonDecode 对齐：严格模式（Dart FormatException 口径——宽松输入按坏 JSON 走 catch 兜底）。 */
    fun decodeStrict(s: String): JsonElement {
        val reader = JsonReader(StringReader(s))
        reader.isLenient = false
        return JsonParser.parseReader(reader)
    }

    /** JsonElement → Dart jsonDecode 形状的 Map/List/基础值树（整数→Long、小数→Double）。 */
    fun toTree(e: JsonElement?): Any? = when {
        e == null || e is JsonNull -> null
        e is JsonObject -> {
            val m = linkedMapOf<String, Any?>()
            for ((k, v) in e.entrySet()) m[k] = toTree(v)
            m
        }
        e is JsonArray -> {
            val l = arrayListOf<Any?>()
            for (v in e) l.add(toTree(v))
            l
        }
        e is JsonPrimitive -> {
            val p = e
            when {
                p.isBoolean -> p.asBoolean
                p.isNumber -> {
                    val d = p.asDouble
                    if (d == Math.floor(d) && !d.isInfinite() && d <= Long.MAX_VALUE.toDouble() &&
                        d >= -Long.MAX_VALUE.toDouble() && p.asString.indexOf('.') < 0 &&
                        p.asString.indexOf('e') < 0 && p.asString.indexOf('E') < 0
                    ) p.asLong else d
                }
                else -> p.asString
            }
        }
        else -> e.toString()
    }

    /** decode + 树化一步：坏 JSON 返回 null（调用方按 -32700 兜底）。 */
    fun decodeTree(s: String): Any? = try {
        toTree(decodeStrict(s))
    } catch (_: Exception) {
        null
    }
}
