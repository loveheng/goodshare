package com.zzh.goodshare.ui.blocks

import com.zzh.goodshare.core.ai.ContentCapability
import com.zzh.goodshare.core.ai.detectSourceLanguage
import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.ai.ReinjectTarget
import com.zzh.goodshare.core.action.UpdateItemCommand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 条目级链式卡回调 + 独立能力分发表（BlockExecutor 扩展）。
 *  双轨口径（block-artifact-workflow.md §9 拍板 15 终态非过渡）：链式卡轨服务
 *  「文本块长按/未注入块通道的顶级媒体区」——产出落条目级字段，Reset 语义=
 *  归零卡内状态不碰条目数据。 */

/** 链中某步执行：命令入队 → 等任务落定 → 按条目级字段回传产出文本（null=无产出
 *  停步；真实原因由状态线/队列页同一份 note 承载，R1 同源不在卡内另造文案）。 */
suspend fun BlockExecutor.runCapabilityStep(step: ContentCapability): String? = withContext(Dispatchers.IO) {
    val item = currentItem ?: return@withContext null
    val id = item.id!!
    val action = when (step.id) {
        "ocr" -> "ocr_and_extract"
        "transcribe" -> "transcribe_audio"
        "translate" -> "translate"
        "summarize" -> "llm_summarize"
        else -> return@withContext null
    }
    if (step.id == "translate") {
        // 入队前预检与页面级「翻译」同口径：必然无结果的任务不入队
        if (!caps.translationEnabled) return@withContext null
        caps.router?.reset() // 语言包可能刚下载完，缓存结果作废后重判
        if (!caps.checkTranslationAvailable()) return@withContext null
        // 同文预检（2026-10-06 拍板扩展到音频/视频条目）：源语==目标语提示不入队
        val src = item.bodyText.trim()
        if (src.isNotEmpty() && detectSourceLanguage(src) == caps.targetLang) return@withContext null
    }
    try {
        handler.execute(step.command(id), vaultContext = vaultContext())
    } catch (e: ActionException) {
        return@withContext null
    }
    if (!waitForTask(id, action)) return@withContext null
    val fresh = repo.byId(id, includeDeleted = true) ?: return@withContext null
    when (step.id) {
        "ocr", "transcribe" -> fresh.bodyText.trim().ifEmpty { null }
        "translate" -> if (fresh.hasTranslation) fresh.translatedMd else null
        "summarize" -> fresh.summaryMd?.trim()?.ifEmpty { null }
        else -> null
    }
}

/** 产出回注（detail-two-zone.md §5.3 显式回注，不自动写回）：追加从属块（默认）/
 *  替换原块（仅文本块）/追加进灵感区——均走 UpdateItemCommand 唯一写入口。 */
suspend fun BlockExecutor.applyCapabilityOutput(target: ReinjectTarget, text: String): Boolean = withContext(Dispatchers.IO) {
    val item = currentItem ?: return@withContext false
    val id = item.id!!
    val command = when (target) {
        ReinjectTarget.append -> UpdateItemCommand(
            id = id,
            humanMd = if (item.bodyText.trim().isEmpty()) text else "${item.bodyText}\n\n$text",
        )
        ReinjectTarget.replace -> UpdateItemCommand(id = id, humanMd = text)
        ReinjectTarget.inspiration -> UpdateItemCommand(
            id = id,
            inspirationMd = if (item.inspirationMd?.trim().isNullOrEmpty()) text else "${item.inspirationMd}\n\n$text",
        )
    }
    try {
        handler.execute(command, vaultContext = vaultContext())
    } catch (e: ActionException) {
        return@withContext false
    }
    true
}

/** 独立能力分发表（_runStandaloneCapability 镜像）：annotate/clip 走宿主 UI 回调，
 *  classify/barcode 入队+块任务等待落定回刷（2026-10-05 修失败盲区）；analyze_text
 *  无 UI 入口（MCP 保留），extract_audio/export_subtitle 由字幕产物卡承载。 */
suspend fun BlockExecutor.runStandalone(capabilityId: String, blockKey: String?): Boolean = withContext(Dispatchers.IO) {
    val item = currentItem ?: return@withContext false
    val id = item.id!!
    when (capabilityId) {
        "annotate" -> {
            uiCallbacks?.invokeAnnotate(item, blockKey) ?: return@withContext false
            true
        }
        "clip" -> {
            uiCallbacks?.invokeClipEditor(item, blockKey) ?: return@withContext false
            true
        }
        "classify" -> {
            try {
                handler.execute(com.zzh.goodshare.core.action.ClassifyCommand(id, blockKey = blockKey), vaultContext = vaultContext())
            } catch (e: ActionException) {
                return@withContext false
            }
            if (blockKey != null) {
                // 消费落定结果（2026-10-05 修失败盲区）：块任务 finishTask 不广播，
                // 失败无人提示、产物落库后详情页也不会自动刷新——都在这里显式补
                val (ok, _) = waitForBlockTask(id, "block_classify", blockKey)
                if (!ok) uiCallbacks?.invokeSnack("分类未产出结果，可重试或到任务队列查看原因")
            }
            true
        }
        "scan_barcode" -> {
            try {
                handler.execute(com.zzh.goodshare.core.action.ScanBarcodeCommand(id, blockKey = blockKey), vaultContext = vaultContext())
            } catch (e: ActionException) {
                return@withContext false
            }
            if (blockKey != null) {
                val (ok, _) = waitForBlockTask(id, "block_scan_barcode", blockKey)
                if (!ok) uiCallbacks?.invokeSnack("条码扫描未产出结果，可重试或到任务队列查看原因")
            }
            true
        }
        else -> false // analyze_text/extract_audio/export_subtitle：无 UI 入口（MCP 保留）
    }
}
