package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.ExtractAudioCommand
import com.zzh.goodshare.core.action.OcrCommand
import com.zzh.goodshare.core.action.SummarizeCommand
import com.zzh.goodshare.core.action.TranslateCommand
import com.zzh.goodshare.core.action.TranscribeCommand

/** 块能力族工具（block-artifact-workflow.md §7，与三级页五步骤一一对应；
 *  lib/mcp/tools.dart block_transcribe/ocr/translate/summarize/extract_audio_item 逐字移植）。
 *  block_key = 正文媒体行 local:// 路径逐字相等；一步双产物落块级表、不冲刷 human_md。 */
class BlockTools {

    private fun reqId(args: Map<String, Any?>): String {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return id
    }

    private fun reqKey(args: Map<String, Any?>): String {
        val key = strArg(args["block_key"])
        if (key == null || key.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 block_key 不能为空")
        return key.trim()
    }

    @McpTool(name = "block_transcribe_item")
    fun blockTranscribeItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = reqId(args)
        val key = reqKey(args)
        val r = guarded {
            ctx.handler.execute(
                TranscribeCommand(
                    id,
                    blockKey = key,
                    subtitleMode = strArg(args["subtitle_mode"]),
                    targetLang = strArg(args["target_lang"]),
                    expectedVersion = intArg(args["expected_version"]),
                ),
                actor = CommandActor.ai,
            )
        }
        return blockQueued(r, "该块的转写任务")
    }

    @McpTool(name = "block_ocr_item")
    fun blockOcrItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = reqId(args)
        val key = reqKey(args)
        val r = guarded {
            ctx.handler.execute(
                OcrCommand(id, blockKey = key, expectedVersion = intArg(args["expected_version"])),
                actor = CommandActor.ai,
            )
        }
        return blockQueued(r, "该块的文字识别任务")
    }

    @McpTool(name = "block_translate_item")
    fun blockTranslateItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = reqId(args)
        val key = reqKey(args)
        val src = strArg(args["source_kind"])
        if (src == null || src.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 source_kind 不能为空")
        val r = guarded {
            ctx.handler.execute(
                TranslateCommand(
                    id,
                    blockKey = key,
                    sourceKind = src.trim(),
                    targetLang = strArg(args["target_lang"]),
                    expectedVersion = intArg(args["expected_version"]),
                ),
                actor = CommandActor.ai,
            )
        }
        return blockQueued(r, "该块的翻译任务")
    }

    @McpTool(name = "block_summarize_item")
    fun blockSummarizeItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = reqId(args)
        val key = reqKey(args)
        val r = guarded {
            ctx.handler.execute(
                SummarizeCommand(id, blockKey = key, expectedVersion = intArg(args["expected_version"])),
                actor = CommandActor.ai,
            )
        }
        return blockQueued(r, "该块的摘要任务")
    }

    @McpTool(name = "block_extract_audio_item")
    fun blockExtractAudioItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = reqId(args)
        val key = reqKey(args)
        val r = guarded {
            ctx.handler.execute(
                ExtractAudioCommand(id, blockKey = key, expectedVersion = intArg(args["expected_version"])),
                actor = CommandActor.ai,
            )
        }
        return blockQueued(r, "该块的音轨提取任务")
    }
}
