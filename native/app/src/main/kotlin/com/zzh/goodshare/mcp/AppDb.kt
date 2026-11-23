package com.zzh.goodshare.mcp

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.mcp.McpEngine
import java.io.File

/** 生产 DB 开口（T3.5 裁决 A）：framework SQLiteOpenHelper 承载 GoodshareSchema
 *  （schema/迁移逻辑 100% 复用 :core，经 FrameworkJdbcConnection 适配，C3 单源不漂移）。
 *
 *  口径（对齐 shiguang AndroidSqlStore 真机实证 2026-11-15）：
 *  - **单连接制**：不开 WAL flag（框架 WAL 池化读连接不过 OpenHelper 回调、busy_timeout
 *    回落默认 2500）——PRAGMA 在 onConfigure 显式落（rawQuery + moveToFirst 触发懒执行）。
 *  - onCreate/onUpgrade 直调 [GoodshareSchema.open]：open 按 user_version 自路由
 *    （0=create / <23=分段迁移 / >23=降级禁入 fail-closed）；回调内框架事务已在途，
 *    适配层 autoCommit 自动降为 no-op，零漂移直跑。
 *  - onOpen 落 foreign_keys（FK 护栏依赖此开关）。
 *  - DB 文件名 = Flutter sqflite 同名 `goodshare.db`（databases/ 下相对路径一致——
 *    E5 同包名升级链物理兼容前提，契约冻结面 C5）。
 *  - 进程单例：单连接制拍板（E1）——UI 与 Binder 服务共用同一 [Repository]
 *    （写路径 ItemActionHandler FIFO 公平锁串行化）。
 */
class AppDbOpenHelper(context: Context, name: String = "goodshare.db") :
    SQLiteOpenHelper(context.applicationContext, name, null, GoodshareSchema.SCHEMA_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        // 两条均带返回值；execSQL 拒结果集语句，走 rawQuery。⚠ Cursor 懒执行必须 moveToFirst。
        db.rawQuery("PRAGMA journal_mode = WAL", null).use { c -> c.moveToFirst() }
        db.rawQuery("PRAGMA busy_timeout = 5000", null).use { c -> c.moveToFirst() }
        super.onConfigure(db)
    }

    override fun onCreate(db: SQLiteDatabase) {
        // SQLiteOpenHelper onCreate 已在框架事务内——GoodshareSchema.open 直跑（v0→createAll+user_version）
        GoodshareSchema.open(FrameworkJdbcConnection(db))
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // open 按 user_version 现值自路由分段迁移（<23→upgrade；=23 同版本 ensure 兜底——
        // T5.2 真机升级链实证：裁决双索引经此路径落到既有库，新装≡升级同构恢复）
        GoodshareSchema.open(FrameworkJdbcConnection(db))
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 降级禁入 fail-closed（GoodshareSchema.open 同语义，OpenHelper 层先行拦截）
        throw IllegalStateException("库版本 $oldVersion 高于应用支持 $newVersion（降级禁入，fail-closed）")
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.execSQL("PRAGMA foreign_keys = ON")
        // T5.2 真机升级链实证：框架对既有同版本库不回调 onCreate/onUpgrade（open() 不可达），
        // T1.2 裁决双索引 ensure 经此处委派落既有库（版本守卫+幂等在 :core，C3 单源不漂移）
        GoodshareSchema.onSameVersionOpen(FrameworkJdbcConnection(db))
    }
}

/** Binder 引擎入口：进程级单例组合根已升格 [AppGraph]（T4.2 全量装配——UI/Binder
 *  共用同一 Repository 单例，单连接制拍板）；本面保留 Binder 旧入口委派（Expand-Contract）。 */
object McpEngineHost {

    fun engine(context: Context): McpEngine {
        AppGraph.init(context)
        return AppGraph.mcpEngine
    }
}
