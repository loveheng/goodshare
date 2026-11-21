package com.zzh.goodshare.core.data

import com.zzh.goodshare.core.model.K_CLIP_STEP_ORDER
import com.zzh.goodshare.core.model.K_CLIP_STEP_SUMMARY
import com.zzh.goodshare.core.model.K_CLIP_STATUS_MARKED
import com.zzh.goodshare.core.model.normalizeClipSteps

/** 任务动作串 codec（lib/data/repository.dart 静态族逐字移植，C4 契约面：
 *  队列表无参数列，动作串即任务参数编码——构造/解析必须逐位对齐）。 */
object TaskActionCodec {
    // ai_task_queue 的 task_action 枚举（PRD §5.3）
    const val TASK_PARSE_CHATLOG = "parse_chatlog"
    const val TASK_OCR_AND_EXTRACT = "ocr_and_extract"
    const val TASK_SUMMARIZE_URL = "summarize_url"
    const val TASK_TRANSCRIBE_AUDIO = "transcribe_audio"
    const val TASK_TRANSLATE = "translate"
    const val TASK_CLASSIFY_IMAGE = "classify_image"
    const val TASK_SCAN_BARCODE = "scan_barcode"
    const val TASK_ANALYZE_TEXT = "analyze_text"
    const val TASK_EXTRACT_PALETTE = "extract_palette"
    const val TASK_SCAN_DOCUMENT = "scan_document"
    const val TASK_NORMALIZE_DOCUMENT = "normalize_document"
    const val TASK_LLM_SUMMARIZE = "llm_summarize"
    const val TASK_LLM_TAGS = "llm_tags"
    const val TASK_TEMPLATE_APPLY = "template_apply"
    const val TASK_BLOCK_SUMMARIZE_HEAD = "block_summarize"
    const val TASK_CLIP_PREFIX = "clip:"

    // block 动作头枚举（§2.4 二轮评审拍板：前缀后首个 ':' 切名与 payload，payload 按 '|' 分段）
    val BLOCK_ACTION_HEADS = listOf(
        "block_transcribe", "block_ocr", "block_translate", "block_summarize",
        "block_extract_audio", "block_classify", "block_scan_barcode", "block_clip",
    )

    const val TRANSCRIBE_SUBTITLE_MODES = "sourceOnly,bilingual,separate"

    /** 视频切片任务动作：`clip:<startMs>-<endMs>:<steps>`（步骤字母 e/t/s）。 */
    fun clipTaskAction(startMs: Long, endMs: Long, steps: List<String>): String =
        "$TASK_CLIP_PREFIX$startMs-$endMs:${clipStepLetters(steps)}"

    /** block_clip 任务动作：`block_clip:<blockKey>|<startMs>-<endMs>|<steps>`。 */
    fun blockClipTaskAction(blockKey: String, startMs: Long, endMs: Long, steps: List<String>): String =
        blockAction("block_clip", blockKey, listOf("$startMs-$endMs", clipStepLetters(steps)))

    fun clipStepLetters(steps: List<String>): String = normalizeClipSteps(steps).map { s ->
        when (s) {
            "extract" -> "e"
            "transcribe" -> "t"
            "summary" -> "s"
            else -> ""
        }
    }.joinToString("")

    /** 解析 clip 任务动作；非 clip 前缀 / 格式坏 / 步骤为空 → null。 */
    fun parseClipTaskAction(action: String?): Triple<Long, Long, List<String>>? {
        if (action == null || !action.startsWith(TASK_CLIP_PREFIX)) return null
        val m = Regex("^clip:(\\d+)-(\\d+):([ets]{1,3})$").find(action) ?: return null
        val steps = m.groupValues[3].map { ch ->
            when (ch) {
                'e' -> "extract"
                't' -> "transcribe"
                else -> "summary"
            }
        }
        if (steps.isEmpty()) return null
        return Triple(m.groupValues[1].toLong(), m.groupValues[2].toLong(), steps)
    }

    /** 解析 block_clip 动作串；非 block_clip / 格式坏 / 步骤为空 → null。 */
    fun parseBlockClipAction(action: String?): BlockClipAction? {
        val b = parseBlockAction(action) ?: return null
        if (b.head != "block_clip" || b.params.size < 2) return null
        val range = Regex("^(\\d+)-(\\d+)$").find(b.params[0]) ?: return null
        val letters = Regex("^[ets]{1,3}$").find(b.params[1]) ?: return null
        val steps = letters.value.map { ch ->
            when (ch) {
                'e' -> "extract"
                't' -> "transcribe"
                else -> "summary"
            }
        }
        if (steps.isEmpty()) return null
        return BlockClipAction(b.blockKey, range.groupValues[1].toLong(), range.groupValues[2].toLong(), steps)
    }

    /** translate 任务动作串：可带目标语言后缀（`translate` / `translate:ja`）。 */
    fun translateTaskAction(lang: String? = null): String =
        if (lang.isNullOrEmpty()) TASK_TRANSLATE else "$TASK_TRANSLATE:$lang"

    fun isTranslateAction(action: String?): Boolean =
        action == TASK_TRANSLATE || (action?.startsWith("$TASK_TRANSLATE:") ?: false)

    fun translateTargetOf(action: String?): String? {
        if (action == null || !action.startsWith("$TASK_TRANSLATE:")) return null
        val lang = action.substring(TASK_TRANSLATE.length + 1).trim()
        return if (lang.isEmpty()) null else lang
    }

    /** transcribe 任务动作串：`transcribe_audio[:mode[:lang]]`（单次覆盖编码进动作串）。 */
    fun transcribeTaskAction(subtitleMode: String? = null, targetLang: String? = null): String {
        val mode = (subtitleMode ?: "").trim()
        val lang = (targetLang ?: "").trim()
        if (mode.isEmpty() && lang.isEmpty()) return TASK_TRANSCRIBE_AUDIO
        val suffix = listOfNotNull(if (mode.isNotEmpty()) mode else null, if (lang.isNotEmpty()) lang else null)
            .joinToString(":")
        return "$TASK_TRANSCRIBE_AUDIO:$suffix"
    }

    fun isTranscribeAction(action: String?): Boolean =
        action == TASK_TRANSCRIBE_AUDIO || (action?.startsWith("$TASK_TRANSCRIBE_AUDIO:") ?: false)

    fun transcribeSubtitleModeOf(action: String?): String? {
        if (action == null || !action.startsWith("$TASK_TRANSCRIBE_AUDIO:")) return null
        val first = action.substring(TASK_TRANSCRIBE_AUDIO.length + 1).split(":").first().trim()
        val modes = TRANSCRIBE_SUBTITLE_MODES.split(",")
        return if (first in modes) first else null
    }

    fun transcribeTargetLangOf(action: String?): String? {
        if (action == null || !action.startsWith("$TASK_TRANSCRIBE_AUDIO:")) return null
        val parts = action.substring(TASK_TRANSCRIBE_AUDIO.length + 1).split(":")
        if (parts.size < 2) return null
        val lang = parts[1].trim()
        return if (lang.isEmpty()) null else lang
    }

    // ---- block_* 动作串（schema v21，block-artifact-workflow.md §2.4）----

    /** block 动作串解析：`(head, blockKey, params)`；非法 → null（§6.1 防呆：伪造 key 拦腰）。 */
    fun parseBlockAction(action: String?): BlockAction? {
        if (action == null) return null
        val ci = action.indexOf(':')
        if (ci <= 0) return null
        val head = action.substring(0, ci)
        if (head !in BLOCK_ACTION_HEADS) return null
        val parts = action.substring(ci + 1).split("|")
        val key = parts.first().trim()
        // 顶级条目哨兵 'item' 与行内 local:// 媒体行同走块通道；其余须 local:// 且不含 '|'
        if (key != "item" &&
            (!key.startsWith("local://") || key.length <= "local://".length || key.contains("|"))
        ) {
            return null
        }
        return BlockAction(head, key, parts.drop(1).map { it.trim() })
    }

    fun isBlockAction(action: String?): Boolean = parseBlockAction(action) != null

    fun blockAction(head: String, blockKey: String, params: List<String>): String {
        assert(!blockKey.contains("|")) { "blockKey 含分段符，构造前须防呆" }
        val p = params.filter { it.isNotEmpty() }
        return "$head:$blockKey" + (if (p.isEmpty()) "" else "|${p.joinToString("|")}")
    }

    fun blockTranscribeTaskAction(blockKey: String, subtitleMode: String? = null, targetLang: String? = null): String =
        blockAction("block_transcribe", blockKey, listOfNotNull(subtitleMode, targetLang))

    fun blockOcrTaskAction(blockKey: String): String = blockAction("block_ocr", blockKey, emptyList())

    fun blockTranslateTaskAction(blockKey: String, targetLang: String? = null, sourceKind: String): String =
        blockAction("block_translate", blockKey, listOfNotNull(targetLang, sourceKind))

    fun blockSummarizeTaskAction(blockKey: String): String = blockAction("block_summarize", blockKey, emptyList())

    fun blockExtractAudioTaskAction(blockKey: String): String = blockAction("block_extract_audio", blockKey, emptyList())

    fun blockClassifyTaskAction(blockKey: String): String = blockAction("block_classify", blockKey, emptyList())

    fun blockScanBarcodeTaskAction(blockKey: String): String = blockAction("block_scan_barcode", blockKey, emptyList())

    fun blockTranslateSourceKindOf(action: String?): String? {
        val b = parseBlockAction(action) ?: return null
        if (b.head != "block_translate" || b.params.isEmpty()) return null
        return b.params.last()
    }

    fun blockTranslateLangOf(action: String?): String? {
        val b = parseBlockAction(action) ?: return null
        if (b.head != "block_translate" || b.params.size < 2) return null
        val lang = b.params.first()
        return if (lang.isEmpty()) null else lang
    }

    fun blockTranscribeModeOf(action: String?): String? {
        val b = parseBlockAction(action) ?: return null
        if (b.head != "block_transcribe" || b.params.isEmpty()) return null
        val mode = b.params.first()
        val modes = TRANSCRIBE_SUBTITLE_MODES.split(",")
        return if (mode in modes) mode else null
    }

    fun blockTranscribeLangOf(action: String?): String? {
        val b = parseBlockAction(action) ?: return null
        if (b.head != "block_transcribe" || b.params.size < 2) return null
        val lang = b.params[1]
        return if (lang.isEmpty()) null else lang
    }

    /** 是否远程任务（ai-app-split §2/§4 单点定义）：{llm_summarize, llm_tags,
     *  template_apply:*, block_summarize:*}——pendingTasks SQL 守卫与 claimRemoteTask 共用防双消费。 */
    fun isRemoteTaskAction(action: String?): Boolean {
        val a = action ?: return false
        if (a == TASK_LLM_SUMMARIZE || a == TASK_LLM_TAGS) return true
        if (a.startsWith("$TASK_TEMPLATE_APPLY:")) return true
        val b = parseBlockAction(a)
        return b != null && b.head == TASK_BLOCK_SUMMARIZE_HEAD
    }

    /** item_type → 默认队列动作（2026-10-09 串联式收敛后的实然面）。 */
    fun taskActionFor(itemType: String?): String? = when (itemType) {
        "image" -> TASK_EXTRACT_PALETTE
        "document" -> TASK_NORMALIZE_DOCUMENT
        else -> null
    }
}

/** 解析结果载体（Dart record 对位）。 */
data class BlockAction(val head: String, val blockKey: String, val params: List<String>)
data class BlockClipAction(val blockKey: String, val startMs: Long, val endMs: Long, val steps: List<String>)
