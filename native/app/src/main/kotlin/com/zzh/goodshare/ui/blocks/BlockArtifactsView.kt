package com.zzh.goodshare.ui.blocks

import com.google.gson.JsonParser
import com.zzh.goodshare.core.ai.AsrCue
import com.zzh.goodshare.core.ai.parseSrtVtt
import com.zzh.goodshare.core.data.BlockArtifact
import com.zzh.goodshare.core.data.BlockArtifactStore
import java.io.File

/** 产物 meta_json 解码（拍板 18⑤/§4 卡头耗时；解在数据层出口——arch-guard R2，
 *  UI 不内联 jsonDecode）：cues 数 + mode + revised + elapsed_ms。 */
data class BlockArtifactMeta(
    val cues: Int? = null,
    val mode: String? = null,
    val revised: Boolean = false,
    val elapsedMs: Int? = null,
) {
    companion object {
        fun decode(metaJson: String?): BlockArtifactMeta {
            if (metaJson.isNullOrBlank()) return BlockArtifactMeta()
            return try {
                val o = JsonParser.parseString(metaJson).asJsonObject
                BlockArtifactMeta(
                    cues = o.get("cues")?.takeIf { it.isJsonPrimitive }?.asInt,
                    mode = o.get("mode")?.takeIf { it.isJsonPrimitive }?.asString,
                    revised = o.get("revised")?.takeIf { it.isJsonPrimitive }?.asBoolean == true,
                    elapsedMs = o.get("elapsed_ms")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt,
                )
            } catch (e: Exception) {
                BlockArtifactMeta()
            }
        }

        fun encode(cues: Int? = null, mode: String? = null, revised: Boolean? = null, elapsedMs: Int? = null): String {
            val m = linkedMapOf<String, Any?>()
            cues?.let { m["cues"] = it }
            mode?.let { m["mode"] = it }
            revised?.let { m["revised"] = it }
            elapsedMs?.let { m["elapsed_ms"] = it }
            return com.zzh.goodshare.core.model.DartJson.encode(m)
        }
    }
}

/** 块产物视图模型（三级页工作流轨数据源；workflow_track.dart BlockArtifactsView 镜像）。 */
data class BlockArtifactsView(
    val kinds: Set<String> = emptySet(),
    val text: Map<String, String> = emptyMap(),
    val meta: Map<String, String> = emptyMap(),
    val filePath: Map<String, String> = emptyMap(),
    val elapsedMs: Map<String, Int> = emptyMap(),
    val cues: Map<String, List<AsrCue>> = emptyMap(),
    val revisedKinds: Set<String> = emptySet(),
) {
    companion object {
        /** 从 store 行装载（item_detail_page._loadBlockArtifacts 逐字镜像）：
         *  摘要行只留 kind 自身语义（耗时归卡头两处都放会重复）；cue 序列事实源在
         *  SRT 文件 parseSrtVtt 反解析（文件缺失/坏段 → 空表目双视图退化纯文本）。 */
        fun load(store: BlockArtifactStore, itemId: String, blockKey: String): BlockArtifactsView {
            val arts: List<BlockArtifact> = store.listForItem(itemId, blockKey = blockKey)
            val kinds = mutableSetOf<String>()
            val text = mutableMapOf<String, String>()
            val meta = mutableMapOf<String, String>()
            val files = mutableMapOf<String, String>()
            val elapsedMs = mutableMapOf<String, Int>()
            val cues = mutableMapOf<String, List<AsrCue>>()
            val revisedKinds = mutableSetOf<String>()
            for (a in arts) {
                kinds.add(a.kind)
                a.text?.trim()?.takeIf { it.isNotEmpty() }?.let { text[a.kind] = it }
                a.filePath?.takeIf { it.isNotEmpty() }?.let { files[a.kind] = it }
                val m = BlockArtifactMeta.decode(a.metaJson)
                if (m.revised) revisedKinds.add(a.kind)
                m.elapsedMs?.let { elapsedMs[a.kind] = it }
                val summary = when (a.kind) {
                    com.zzh.goodshare.core.data.BlockArtifactKind.SUBTITLE -> m.cues?.let { "$it 段" }
                    com.zzh.goodshare.core.data.BlockArtifactKind.AUDIO_FILE -> a.filePath?.substringAfterLast('/')
                    else -> m.cues?.let { "$it 段" }
                }
                if (!summary.isNullOrEmpty()) meta[a.kind] = summary
                if (a.kind == com.zzh.goodshare.core.data.BlockArtifactKind.SUBTITLE && files.containsKey(a.kind)) {
                    try {
                        cues[a.kind] = parseSrtVtt(File(files[a.kind]!!).readText())
                    } catch (e: Exception) {
                        // 读失败不阻断装载（增强非必需，同 parseSrtVtt 容错口径）
                    }
                }
            }
            return BlockArtifactsView(kinds, text, meta, files, elapsedMs, cues, revisedKinds)
        }
    }
}

/** 产物 kind → 中文标签（workflow_track.dart _kindLabel 镜像）。 */
fun artifactKindLabel(kind: String): String = when (kind) {
    com.zzh.goodshare.core.data.BlockArtifactKind.TRANSCRIPT -> "转写文本"
    com.zzh.goodshare.core.data.BlockArtifactKind.SUBTITLE -> "字幕"
    com.zzh.goodshare.core.data.BlockArtifactKind.OCR_TEXT -> "识别文字"
    com.zzh.goodshare.core.data.BlockArtifactKind.TRANSLATION -> "译文"
    com.zzh.goodshare.core.data.BlockArtifactKind.SUMMARY -> "摘要"
    com.zzh.goodshare.core.data.BlockArtifactKind.AUDIO_FILE -> "音轨"
    else -> kind
}

/** 实测耗时 → 卡头文案（formatElapsed 镜像；null=未记录整段缺席不编造 0s）。 */
fun formatElapsed(ms: Int?): String? {
    if (ms == null || ms < 0) return null
    if (ms < 1000) return "${ms}ms"
    if (ms < 10000) return "%.1fs".format(ms / 1000f)
    val sec = ms / 1000
    if (sec < 60) return "${sec}s"
    return "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"
}
