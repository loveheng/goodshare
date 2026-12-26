package com.zzh.goodshare.ui.blocks

import com.zzh.goodshare.core.ai.AiCapabilities
import com.zzh.goodshare.core.ai.detectSourceLanguage
import com.zzh.goodshare.core.ai.languageLabel
import com.zzh.goodshare.core.ai.usableCues
import com.zzh.goodshare.core.data.BlockArtifactInput
import com.zzh.goodshare.core.data.BlockArtifactKind
import com.zzh.goodshare.core.data.TaskActionCodec
import com.zzh.goodshare.core.model.DartJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 内部 helper（BlockExecutor 扩展）：同文预检源文本/块任务等待对。 */

/** 块任务落定等待上限（5 分钟）与轮询间隔——waitForBlockTask/waitForTask 共用。 */
private const val TASK_SETTLE_TIMEOUT_MS = 5L * 60 * 1000
private const val TASK_SETTLE_POLL_MS = 500L

internal suspend fun BlockExecutor.blockArtifactText(blockKey: String, kind: String): String? = withContext(Dispatchers.IO) {
        val item = currentItem ?: return@withContext null
        val a = artifacts.get(item.id!!, blockKey, kind)
        a?.text?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** 等待块任务最新一次落定（5 分钟超时；匹配规则=动作头+blockKey——块串参数含
     *  mode/lang 不能整串比对）。返回 (是否成功, 任务 note)。 */
    internal suspend fun BlockExecutor.waitForBlockTask(itemId: String, head: String, blockKey: String): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + TASK_SETTLE_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(TASK_SETTLE_POLL_MS)
            for (t in repo.listTasks(limit = 50)) {
                if (t["item_id"] != itemId) continue
                val parsed = TaskActionCodec.parseBlockAction(t["task_action"] as? String) ?: continue
                if (parsed.head != head || parsed.blockKey != blockKey) continue
                val status = t["status"] as? String ?: ""
                if (status == "pending" || status == "processing") break
                return@withContext (status == "completed") to (t["last_note"] as? String)
            }
        }
        false to null
    }

    /** 等待该条目指定动作最新任务落定（条目级链式卡用）。 */
    internal suspend fun BlockExecutor.waitForTask(itemId: String, actionPrefix: String): Boolean = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + TASK_SETTLE_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(TASK_SETTLE_POLL_MS)
            for (t in repo.listTasks(limit = 50)) {
                if (t["item_id"] != itemId) continue
                val a = t["task_action"] as? String
                val matched = if (actionPrefix == "translate") {
                    a != null && (a == "translate" || a.startsWith("translate:"))
                } else {
                    a == actionPrefix
                }
                if (!matched) continue
                val status = t["status"] as? String ?: ""
                if (status == "pending" || status == "processing") break
                return@withContext status == "completed"
            }
        }
        false
    }