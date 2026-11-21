package com.zzh.goodshare.core.mcp

import com.zzh.goodshare.core.action.AnalyzeTextCommand
import com.zzh.goodshare.core.action.CommandActor
import com.zzh.goodshare.core.action.ItemCommand
import com.zzh.goodshare.core.action.ClassifyCommand
import com.zzh.goodshare.core.action.ExtractTagsCommand
import com.zzh.goodshare.core.action.OcrCommand
import com.zzh.goodshare.core.action.ScanBarcodeCommand
import com.zzh.goodshare.core.action.SummarizeCommand
import com.zzh.goodshare.core.action.TranslateCommand
import com.zzh.goodshare.core.action.TranscribeCommand

/** 异步入队族工具（lib/mcp/tools.dart translate/classify/scan_barcode/analyze_text/
 *  transcribe/ocr/summarize/extract_tags 逐字移植）：调用只返回入队结果，
 *  产出稍后落库，随后 get_item 读取对应字段；耗时工具回 job_id 供 get_job_status 轮询。 */
class QueueTools {

    private fun exec(ctx: ToolContext, block: () -> ItemCommand): List<Map<String, Any?>> {
        val r = guarded { ctx.handler.execute(block(), actor = CommandActor.ai) }
        return listOf(textJson(r.toJson()))
    }

    @McpTool(name = "translate_item")
    fun translateItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return exec(ctx) {
            TranslateCommand(
                id,
                targetLang = strArg(args["target_lang"]),
                expectedVersion = intArg(args["expected_version"]),
            )
        }
    }

    @McpTool(name = "classify_item")
    fun classifyItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return exec(ctx) { ClassifyCommand(id, expectedVersion = intArg(args["expected_version"])) }
    }

    @McpTool(name = "transcribe_item")
    fun transcribeItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return exec(ctx) {
            TranscribeCommand(
                id,
                subtitleMode = strArg(args["subtitle_mode"]),
                targetLang = strArg(args["target_lang"]),
                expectedVersion = intArg(args["expected_version"]),
            )
        }
    }

    @McpTool(name = "ocr_item")
    fun ocrItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return exec(ctx) { OcrCommand(id, expectedVersion = intArg(args["expected_version"])) }
    }

    @McpTool(name = "scan_barcode_item")
    fun scanBarcodeItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return exec(ctx) { ScanBarcodeCommand(id, expectedVersion = intArg(args["expected_version"])) }
    }

    @McpTool(name = "analyze_text_item")
    fun analyzeTextItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return exec(ctx) { AnalyzeTextCommand(id, expectedVersion = intArg(args["expected_version"])) }
    }

    @McpTool(name = "summarize_item")
    fun summarizeItem(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return exec(ctx) { SummarizeCommand(id, expectedVersion = intArg(args["expected_version"])) }
    }

    @McpTool(name = "extract_tags")
    fun extractTags(args: Map<String, Any?>, ctx: ToolContext): List<Map<String, Any?>> {
        val id = strArg(args["id"])
        if (id == null || id.trim().isEmpty()) throw McpRpcError(ERR_INVALID_PARAMS, "参数 id 不能为空")
        return exec(ctx) { ExtractTagsCommand(id, expectedVersion = intArg(args["expected_version"])) }
    }
}
