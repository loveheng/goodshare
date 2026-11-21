package com.zzh.goodshare.core.ai

import com.zzh.goodshare.core.action.ReconstructResult
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.model.DartJson
import com.zzh.goodshare.core.model.InboxItem
import java.io.File

/** 主色调引擎端口（androidx Palette 实现落 :app；64px 降采样量化在实现侧）。
 *  返回 ARGB int 或 null（解码失败 / 无主导色）。 */
fun interface PaletteEngine {
    fun dominantColor(path: String): Int?
}

/** 主色调提取（palette_generator 摄入 Job；lib/ai/palette_reconstructor.dart 同步化移植）。 */
class PaletteReconstructor(private val engine: PaletteEngine) : AiReconstructor {
    override val isAvailable: Boolean get() = true

    override fun handles(input: ReconstructInput): Boolean =
        input.itemType == InboxItem.TYPE_IMAGE && input.taskAction == TaskActionCodec.TASK_EXTRACT_PALETTE

    override fun reconstruct(input: ReconstructInput): ReconstructResult {
        val path = input.rawFilePath
        if (path.isNullOrEmpty() || !File(path).exists()) {
            return ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = "主色提取未执行：图片文件不可访问",
            )
        }
        return try {
            // size=64：按 64px 降采样解码后量化（实现侧），控制耗时与内存
            val color = engine.dominantColor(path)
            if (color == null) {
                ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    note = "主色提取无产出（图片退化或纯透明）",
                )
            } else {
                ReconstructResult(
                    humanMd = input.rawContent ?: "",
                    machineJson = mapOf("schema" to "color.v1", "hex" to colorToHex(color)),
                )
            }
        } catch (e: Exception) {
            // 超时/解码失败：不置死信，占位完成并带原因（降级不卡死口径）
            ReconstructResult(
                humanMd = input.rawContent ?: "",
                note = "主色提取失败：$e",
            )
        }
    }

    companion object {
        /** Color → `#rrggbb`（丢弃 alpha——占位底色恒不透明）。 */
        fun colorToHex(argb: Int): String = "#%06x".format(argb and 0xFFFFFF)

        /** machine_json（color.v1）→ ARGB int；非本 schema / 坏 JSON / 非法 hex 返回 null。
         *  容忍 6 位（#rrggbb，补全 alpha）与 8 位（#aarrggbb）两种长度。
         *  返回值含 alpha 位（6 位补 FF）；Color 对象化是 UI 面（E4），:core 只过数值。 */
        fun colorFromMachineJson(raw: String?): Int? {
            if (raw == null || raw.isEmpty()) return null
            val decoded = try {
                DartJson.decodeStrict(raw)
            } catch (_: Exception) {
                return null
            }
            if (!decoded.isJsonObject) return null
            val map = InboxItem.jsonValueOf(decoded) as? Map<*, *> ?: return null
            if (map["schema"] != "color.v1") return null
            val hex = map["hex"] as? String ?: return null
            val body = hex.removePrefix("#")
            val value = body.toLongOrNull(16) ?: return null
            return when (body.length) {
                6 -> (0xFF000000L or value).toInt()
                8 -> value.toInt()
                else -> null
            }
        }
    }
}
