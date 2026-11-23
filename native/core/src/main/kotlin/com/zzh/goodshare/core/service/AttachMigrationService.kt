package com.zzh.goodshare.core.service

import com.zzh.goodshare.core.action.ActionException
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.action.MigrateAttachCommand
import com.zzh.goodshare.core.model.InboxItem

/**
 * 引用附件迁移服务（lib/service/attach_migration_service.dart 逐字移植；
 * content-pipeline §7 引用模式兜底；behavior/e4-capture.md §11）。
 *
 * 编排「锁外大文件复制 + 锁内持有态交换」两段：
 * 1. [migrateOne]：把 ref 原件复制进私有目录（documents/shares/，耗时 IO
 *    不进 Repository 写锁——复制经 [copy] 端口注入），成功后发
 *    [MigrateAttachCommand] 完成防呆校验（ref 态 / 副本存在 / 乐观锁）与 DB 交换；
 * 2. [migrateAll]：逐条迁移并回调进度，单条失败不中断其余（结果逐条上报）。
 *
 * UI 只调本服务，不接触文件 IO 与命令组装细节（分层：UI 禁内联业务）。
 */
class AttachMigrationService(private val handler: ItemActionHandler) {

    /** 单条迁移结果（ok + 提示文案）。 */
    data class Result(val ok: Boolean, val message: String)

    /** 迁移单条：ref → owned。返回是否成功与提示文案。 */
    fun migrateOne(
        item: InboxItem,
        copy: (String) -> String?,
        reachable: (InboxItem) -> Boolean,
    ): Result {
        if (!item.isRef) return Result(false, "条目非引用态，无需迁移")
        val src = item.rawFilePath
        if (src.isNullOrEmpty()) return Result(false, "条目缺少附件引用")
        // 原件已不可达：不复制、不假成功，如实告知（失效态由渲染层 reachable() 实时呈现）
        if (!reachable(item)) return Result(false, "原件已不可访问（可能已删除或授权过期）")
        return try {
            val saved = copy(src)
            if (saved == null) {
                Result(false, "复制失败：源文件不可读")
            } else {
                handler.execute(MigrateAttachCommand(id = item.id!!, ownedPath = saved))
                Result(true, "已迁移为本地持有")
            }
        } catch (e: ActionException) {
            Result(false, e.message)
        } catch (e: Exception) {
            // Dart [DEGRADE] attach_migrate_failed 留痕对位（:core 无日志面，注释承载）
            Result(false, "迁移失败：$e")
        }
    }

    /** 批量迁移（一键全部）：逐条执行，单条失败不中断。
     *  [onProgress] 回调 (done, total, 当前条目, 当前条结果)——结果含失败原因，
     *  调用方据此回填失败归类（批量与单条迁移的状态口径一致）。 */
    fun migrateAll(
        items: List<InboxItem>,
        copy: (String) -> String?,
        reachable: (InboxItem) -> Boolean,
        onProgress: ((done: Int, total: Int, item: InboxItem, result: Result) -> Unit)? = null,
    ): Int {
        var succeeded = 0
        items.forEachIndexed { i, it ->
            val r = migrateOne(it, copy, reachable)
            if (r.ok) succeeded++
            onProgress?.invoke(i + 1, items.size, it, r)
        }
        return succeeded
    }
}
