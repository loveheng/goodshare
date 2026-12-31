package com.zzh.goodshare.core.data

import java.sql.Connection

/**
 * goodshare SQLite schema v23（native-rewrite E1/T1.1）。
 *
 * 移植自 lib/data/db.dart（契约冻结面 C3：DDL 逐字转录，语义 SSOT = PRD §5.3 +
 * db.dart 注释）。黄金结构 = 真机现网 fresh v23 库（fixture/goodshare_v23_fresh.db，
 * sqflite 实建、2026-11-21 拉取、零业务数据）；「新装 ≡ 升级」全结构对拍在 T1.2。
 *
 * T1.2 裁决（2026-11-21 同意默认，shiguang D6 先例）：idx_templates_workspace /
 * idx_inbox_ai_visible 在 Dart 链里仅升级路径 _ensure* 建、_createAll fresh 无——现网
 * fresh/升级两形态并存。native 收敛：createAll 末尾补建两索引 + 升级路径幂等确保（本就
 * 有）→ fresh/升级/存量三态统一「都有」；golden 对拍含此裁决增量并留痕。Dart 侧冻结不动。
 */
object GoodshareSchema {

    /** 库版本（sqflite openDatabase(version: 23) ↔ PRAGMA user_version）。 */
    const val SCHEMA_VERSION = 23

    /** onCreate 全量建面（db.dart `_createAll` 逐字转录，语句顺序保持）。 */
    val createAllSql: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS inbox_items (
          rowid INTEGER PRIMARY KEY AUTOINCREMENT,   -- FTS5 外容表映射用（V2 启用）
          id TEXT NOT NULL UNIQUE,                    -- uuid，对外稳定标识
          item_type TEXT NOT NULL,                    -- 'note','url','image','video','audio','chatlog','document'（AI 可重分类）
          source_type TEXT,                           -- 入库原始类型（如截图），入库后不变
          source_app TEXT,                            -- 来源 e.g. 'wechat','clipboard'
          raw_content TEXT,                           -- 原始脏数据层
          raw_file_path TEXT,                         -- 原始图片/文件本地路径（单文件）
          human_title TEXT,                           -- AI 重构标题
          human_tldr TEXT,                            -- AI 3 句摘要
          human_md TEXT,                              -- AI 重构 Markdown（含 [ ] 待办）
          human_md_baseline TEXT,                     -- AI 写回可逆锚点：AI 动笔前的人类文本（2026-10-04 v19，ai-writeback-revert §3）
          machine_json TEXT,                          -- 强类型结构化数据
          translated_md TEXT,                         -- 译文（翻译层产出，与 human_md 并列不覆盖）
          translate_lang TEXT,                        -- 译文语言码（BCP-47），与 translated_md 成对
          summary_md TEXT,                            -- 端侧 LLM 摘要（与 human_md 并列不覆盖，2026-09-28 v8）
          summary_anchor TEXT,                        -- 摘要正文版本锚：写摘要时 human_md 的 md5（2026-10-10 v22，失配=摘要过期）
          template_output TEXT,                       -- 模板产出：AI 按内容生产模板处理的结构化内容（与 human_md/summary_md 并列不覆盖；2026-10-14 v23，语义与摘要分离）
          template_id TEXT,                           -- 模板产出对应模板 uuid（nullable；松散关联无 FK：模板删除不影响 template_output，产出作归档保留）
          template_output_anchor TEXT,                -- 模板产出正文版本锚：写产出时 human_md 的 md5（失配=产出过期）
          clips_json TEXT,                            -- 视频切片（关键区间）附属记录（2026-09-29 v10，lib/ai/video_clips.dart）
          doc_meta_json TEXT,                         -- 归一化覆盖率与确认状态（2026-09-30 v12，content-pipeline §7）
          attach_state TEXT NOT NULL DEFAULT 'owned', -- 文件引用状态 ref/owned/lost（2026-09-30 v13）
          aspect_ratio REAL,                          -- 图片宽高比（宽/高，摄入时解码图片头探测；null=未探测）（2026-09-30 v15）
          media_duration_ms INTEGER,                  -- 音视频时长（毫秒，摄入时探测；null=未探测）（2026-10-02 v17，rich-text-media §3 预存时长）
          inspiration_md TEXT,                        -- 灵感区：用户私密碎片想法（2026-10-01 v16，detail-two-zone §3）
          pinned_at INTEGER,                          -- 置顶时间戳（毫秒；NULL=未置顶，置顶区按此倒序）（2026-10-02 v18，card-batch-selection）
          tags TEXT,                                  -- JSON Array: ["前端","团建"]
          facets_json TEXT,                           -- JSON: 视角→标签数组，AI 分类页消费（V2）
          is_vault INTEGER NOT NULL DEFAULT 0,        -- 0 公开 / 1 私密保险箱（隐含对 AI 不可见：保险箱包住 AI）
          author TEXT NOT NULL DEFAULT 'human',       -- 作者身份 human / ai / pipeline（2026-10-04 v20，ai-visibility）
          ai_visible INTEGER NOT NULL DEFAULT 0,      -- 对 AI 读门禁：0 不可见 / 1 可见（非保险箱条目受此约束）
          ai_editable INTEGER NOT NULL DEFAULT 0,     -- 对 AI 写门禁/人类同意：0 AI 不可编辑 / 1 可编辑（仅 UI 可改）
          ai_process INTEGER NOT NULL DEFAULT 0,      -- 管线回写授权：0 管线不处理/不回写 / 1 已授权（仅 UI 可改，默认关）
          is_processed INTEGER NOT NULL DEFAULT 0,    -- 0 待处理 / 1 完成 / -1 失败
          collect_mode TEXT NOT NULL DEFAULT 'scatter', -- 'scatter' 分散 / 'merge' 合并
          appendix_json TEXT,                         -- 合并模式各段附加记录 [{ts,text,source}]
          edit_locked INTEGER NOT NULL DEFAULT 0,     -- 合并模式默认 1（锁定不可编辑）
          is_deleted INTEGER NOT NULL DEFAULT 0,      -- 0 正常 / 1 已删（软删除）
          deleted_at INTEGER,                         -- 软删除时间戳（毫秒），30 天保留期以此计算
          todo_state_json TEXT,                       -- 待办勾选状态 [{hash,done,ts}]（V2）
          created_at INTEGER NOT NULL,                -- 毫秒时间戳
          version INTEGER NOT NULL DEFAULT 0          -- 乐观锁版本号：任何写 +1，CAS 校验用（2026-09-28 v5）
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS ai_revisions (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          doc_id TEXT NOT NULL,
          ts INTEGER NOT NULL,                        -- 写回时间（毫秒）
          snapshot TEXT NOT NULL,                     -- 该次 AI 产出的人类态文本
          source TEXT NOT NULL,                       -- 如 'ai_writeback'
          meta_json TEXT,                             -- 覆盖率/降级项/确认态等
          FOREIGN KEY (doc_id) REFERENCES inbox_items(id) ON DELETE CASCADE
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS workspaces (
          id TEXT NOT NULL UNIQUE,          -- uuid
          name TEXT NOT NULL,
          created_at INTEGER NOT NULL       -- 毫秒时间戳
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS workspace_items (
          workspace_id TEXT NOT NULL,
          item_id TEXT NOT NULL,
          added_at INTEGER NOT NULL,
          PRIMARY KEY (workspace_id, item_id),
          FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE,
          FOREIGN KEY (item_id) REFERENCES inbox_items(id) ON DELETE CASCADE
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS templates (
          id TEXT NOT NULL UNIQUE,          -- uuid
          workspace_id TEXT NOT NULL,        -- 所属工作区（FK）
          name TEXT NOT NULL,
          description TEXT,
          body_md TEXT NOT NULL,             -- 单一事实源：markdown 结构骨架（{{占位符}}）
          origin TEXT NOT NULL DEFAULT 'ai', -- 'ai' 生成 / 'official' 官方预置 / 'user' 人类手动（预留，暂不开放）
          version INTEGER NOT NULL DEFAULT 0,-- 乐观锁版本号
          created_at INTEGER NOT NULL,       -- 毫秒时间戳
          updated_at INTEGER NOT NULL,       -- 毫秒时间戳
          FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_inbox_created ON inbox_items(created_at DESC)",
        "CREATE INDEX IF NOT EXISTS idx_inbox_vault ON inbox_items(is_vault)",
        """
        CREATE TABLE IF NOT EXISTS daily_metrics (
          date TEXT PRIMARY KEY,                      -- YYYY-MM-DD
          steps INTEGER NOT NULL DEFAULT 0,
          sleep_minutes INTEGER NOT NULL DEFAULT 0,
          calendar_events_json TEXT
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS ai_task_queue (
          task_id TEXT PRIMARY KEY,
          item_id TEXT NOT NULL REFERENCES inbox_items(id) ON DELETE CASCADE,
          task_action TEXT,                           -- 'parse_chatlog','ocr_and_extract','summarize_url','transcribe_audio'
          status TEXT NOT NULL DEFAULT 'pending',     -- pending/processing/completed/failed/cancelled
          updated_at INTEGER,                         -- 心跳时间戳（毫秒）；回收僵尸任务用，见 reclaimStaleTasks
          last_note TEXT                              -- 最近一次执行的原因说明：失败时为错误原因，
                                                      -- 「完成但无产出」时为提示（2026-09-28 v7：
                                                      -- 错误必须被用户感知，且同一份信息对 AI 同样可读）
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_queue_status ON ai_task_queue(status)",
        """
        CREATE TABLE IF NOT EXISTS drafts (
          id TEXT PRIMARY KEY,                   -- 草稿主键（如 'quick_note' / 'edit:<itemId>:<field>'）
          target_id TEXT,                        -- 关联对象（item id / 'quick_note'）
          content TEXT,                          -- 草稿正文
          updated_at INTEGER NOT NULL            -- 毫秒时间戳
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS item_embeddings (
          item_id TEXT NOT NULL REFERENCES inbox_items(id) ON DELETE CASCADE,
          model TEXT NOT NULL,                   -- 嵌入模型标识（换模型 = 全量重算，旧档先清）
          chunk_index INTEGER NOT NULL,          -- 分块序号 0 起（短条目整条一向量恒 0）
          dim INTEGER NOT NULL,                  -- 向量维度（读取侧校验用）
          dtype TEXT NOT NULL DEFAULT 'f32',     -- 字节编码 f32/int8（int8 量化约定见 docs/design/vector-embeddings.md §2）
          vec BLOB NOT NULL,                     -- 向量字节（f32=小端 float32 / int8=量化字节）
          created_at INTEGER NOT NULL,           -- 毫秒时间戳
          PRIMARY KEY (item_id, model, chunk_index)
        )
        """.trimIndent(),
        """
        CREATE TABLE IF NOT EXISTS block_artifacts (
          rowid INTEGER PRIMARY KEY AUTOINCREMENT,
          item_id TEXT NOT NULL REFERENCES inbox_items(id) ON DELETE CASCADE,
          block_key TEXT NOT NULL,               -- 'local://…' 媒体行路径；顶级条目恒 'item'
          kind TEXT NOT NULL,                    -- transcript/subtitle/ocr_text/translation/summary/audio_file
          text TEXT,                             -- 文本类产物内容
          file_path TEXT,                        -- 文件类产物路径（SRT/VTT、提取音轨）
          meta_json TEXT,                        -- 类型化元数据（cue 数/时长/语言/源 key 等）
          created_at INTEGER NOT NULL,
          updated_at INTEGER NOT NULL,
          UNIQUE(item_id, block_key, kind)
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_block_artifacts ON block_artifacts(item_id, block_key)",
        // ── T1.2 裁决收敛增量（Dart _createAll 无此二索引、仅升级路径有——native 三态统一都有）──
        "CREATE INDEX IF NOT EXISTS idx_inbox_ai_visible ON inbox_items(ai_visible)",
        "CREATE INDEX IF NOT EXISTS idx_templates_workspace ON templates(workspace_id)",
        // ── perf-tuning T3-3 收敛增量（2026-12-31 JVM 基线裁决）：list 分页 ORDER BY
        // created_at 全表排序 30ms@10k 实测（docs/design/perf-tuning.md 基线表）——单列
        // created_at 索引被等值索引 idx_inbox_vault 抢选（EXPLAIN 实测），复合索引
        // （等值+等值+排序三合一）严格占优；同 T1.2 裁决口径（native 收敛增量，
        // Dart 侧冻结），ensure 见 onSameVersion
        "CREATE INDEX IF NOT EXISTS idx_inbox_list_created ON inbox_items(is_vault, is_deleted, created_at)",
    )

    /** onOpen（db.dart onOpen 逐字）：外键级联 + 忙等待 5s（双连接争写缓解 R1）。 */
    fun onOpen(conn: Connection) {
        conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
        // 注：带赋值的 PRAGMA 在 Android sqflite 不能走 execute，须 rawQuery——JDBC 无此限制，两等价。
        conn.createStatement().use { it.execute("PRAGMA busy_timeout = 5000") }
    }

    /** 全量建面（不落版本、不挂 onOpen——升级链 v<2/v<4 分支复用 db.dart `_createAll` 同名语义）。 */
    private fun createAll(conn: Connection) {
        createAllSql.forEach { sql ->
            conn.createStatement().use { it.execute(sql) }
        }
    }

    /** 全新装（onCreate）：建面 + 落 user_version（sqflite 由 openDatabase(version:) 维护）+ onOpen。 */
    fun onCreate(conn: Connection) {
        createAll(conn)
        conn.createStatement().use { it.execute("PRAGMA user_version = $SCHEMA_VERSION") }
        onOpen(conn)
    }

    /** 列存在性探测（db.dart PRAGMA table_info + names.contains 口径逐字）。 */
    private fun columnNames(conn: Connection, table: String): Set<String> =
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info($table)").use { rs ->
                val names = mutableSetOf<String>()
                while (rs.next()) names.add(rs.getString("name"))
                names
            }
        }

    private fun execute(conn: Connection, sql: String) {
        conn.createStatement().use { it.execute(sql) }
    }

    // ── 迁移链（db.dart onUpgrade 调用顺序 + _ensure* 族逐字；幂等：已存在则跳过，重复执行无副作用） ──

    /** 升级链（db.dart onUpgrade 逐字顺序）。 */
    fun onUpgrade(conn: Connection, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v1 单表 items 升级：弃旧数据整体重建（不迁移），PRD §5.3 决策
            execute(conn, "DROP TABLE IF EXISTS items")
            createAll(conn)
        }
        if (oldVersion < 4) {
            // v2/v3 升级：补齐 drafts 表（_createAll 内 IF NOT EXISTS，已含则跳过）
            createAll(conn)
        }
        // 幂等补齐 ai_task_queue.updated_at（v2→v3 迁移；v1 经 _createAll 已含则跳过）
        if ("updated_at" !in columnNames(conn, "ai_task_queue")) {
            execute(conn, "ALTER TABLE ai_task_queue ADD COLUMN updated_at INTEGER")
        }
        // 幂等补齐 inbox_items.version（v4→v5 乐观锁；存量行取 DEFAULT 0）
        if ("version" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN version INTEGER NOT NULL DEFAULT 0")
        }
        // 幂等补齐译文两列（v5→v6 翻译层）
        var names = columnNames(conn, "inbox_items")
        if ("translated_md" !in names) execute(conn, "ALTER TABLE inbox_items ADD COLUMN translated_md TEXT")
        if ("translate_lang" !in names) execute(conn, "ALTER TABLE inbox_items ADD COLUMN translate_lang TEXT")
        // 幂等补齐 ai_task_queue.last_note（v6→v7 失败原因可感知）
        if ("last_note" !in columnNames(conn, "ai_task_queue")) {
            execute(conn, "ALTER TABLE ai_task_queue ADD COLUMN last_note TEXT")
        }
        // 幂等补齐 inbox_items.summary_md（v7→v8 端侧 LLM 摘要）
        if ("summary_md" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN summary_md TEXT")
        }
        // 幂等建 item_embeddings 派生表（v8→v9 向量派生数据分表）
        execute(
            conn,
            """
            CREATE TABLE IF NOT EXISTS item_embeddings (
              item_id TEXT NOT NULL REFERENCES inbox_items(id) ON DELETE CASCADE,
              model TEXT NOT NULL,
              chunk_index INTEGER NOT NULL,
              dim INTEGER NOT NULL,
              dtype TEXT NOT NULL DEFAULT 'f32',
              vec BLOB NOT NULL,
              created_at INTEGER NOT NULL,
              PRIMARY KEY (item_id, model, chunk_index)
            )
            """.trimIndent(),
        )
        // 幂等补齐 inbox_items.clips_json（v9→v10 视频切片附属记录）
        if ("clips_json" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN clips_json TEXT")
        }
        // 幂等补齐 inbox_items.doc_meta_json（v11→v12 归一化覆盖率与确认状态）
        if ("doc_meta_json" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN doc_meta_json TEXT")
        }
        // 幂等补齐 inbox_items.attach_state（v12→v13 文件引用状态机；存量默认 owned 语义不能倒填）
        if ("attach_state" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN attach_state TEXT NOT NULL DEFAULT 'owned'")
        }
        // 幂等补齐工作区两表（v13→v14 条目集合容器，多对多）
        execute(
            conn,
            """
            CREATE TABLE IF NOT EXISTS workspaces (
              id TEXT NOT NULL UNIQUE,          -- uuid
              name TEXT NOT NULL,
              created_at INTEGER NOT NULL       -- 毫秒时间戳
            )
            """.trimIndent(),
        )
        execute(
            conn,
            """
            CREATE TABLE IF NOT EXISTS workspace_items (
              workspace_id TEXT NOT NULL,
              item_id TEXT NOT NULL,
              added_at INTEGER NOT NULL,
              PRIMARY KEY (workspace_id, item_id),
              FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE,
              FOREIGN KEY (item_id) REFERENCES inbox_items(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        // 幂等补齐 inbox_items.aspect_ratio（v14→v15 图片尺寸前置，渲染免抖动）
        if ("aspect_ratio" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN aspect_ratio REAL")
        }
        // 幂等补齐 inbox_items.media_duration_ms（v16→v17 音视频时长预存）
        if ("media_duration_ms" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN media_duration_ms INTEGER")
        }
        // 幂等补齐 inbox_items.inspiration_md（v15→v16 灵感区：用户私密碎片想法）
        if ("inspiration_md" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN inspiration_md TEXT")
        }
        // 幂等补齐 inbox_items.pinned_at（v17→v18 置顶：全部页独立置顶区）
        if ("pinned_at" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN pinned_at INTEGER")
        }
        // 幂等补齐 inbox_items.human_md_baseline + ai_revisions 表（v18→v19 AI 写回可逆）
        if ("human_md_baseline" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN human_md_baseline TEXT")
        }
        execute(
            conn,
            """
            CREATE TABLE IF NOT EXISTS ai_revisions (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              doc_id TEXT NOT NULL,
              ts INTEGER NOT NULL,
              snapshot TEXT NOT NULL,
              source TEXT NOT NULL,
              meta_json TEXT,
              FOREIGN KEY (doc_id) REFERENCES inbox_items(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        // 幂等补齐 author / ai_visible / ai_editable（v19→v20 AI 可见性分层；存量行均为人类收集）
        names = columnNames(conn, "inbox_items")
        if ("author" !in names) execute(conn, "ALTER TABLE inbox_items ADD COLUMN author TEXT NOT NULL DEFAULT 'human'")
        if ("ai_visible" !in names) execute(conn, "ALTER TABLE inbox_items ADD COLUMN ai_visible INTEGER NOT NULL DEFAULT 0")
        if ("ai_editable" !in names) execute(conn, "ALTER TABLE inbox_items ADD COLUMN ai_editable INTEGER NOT NULL DEFAULT 0")
        execute(conn, "CREATE INDEX IF NOT EXISTS idx_inbox_ai_visible ON inbox_items(ai_visible)")
        // 幂等补齐 inbox_items.ai_process（AI 可见性分层补丁：管线回写授权开关，默认关）
        if ("ai_process" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN ai_process INTEGER NOT NULL DEFAULT 0")
        }
        // 幂等建 block_artifacts 块产物派生表（v20→v21 行内媒体块 AI 能力）
        execute(
            conn,
            """
            CREATE TABLE IF NOT EXISTS block_artifacts (
              rowid INTEGER PRIMARY KEY AUTOINCREMENT,
              item_id TEXT NOT NULL REFERENCES inbox_items(id) ON DELETE CASCADE,
              block_key TEXT NOT NULL,
              kind TEXT NOT NULL,
              text TEXT,
              file_path TEXT,
              meta_json TEXT,
              created_at INTEGER NOT NULL,
              updated_at INTEGER NOT NULL,
              UNIQUE(item_id, block_key, kind)
            )
            """.trimIndent(),
        )
        execute(conn, "CREATE INDEX IF NOT EXISTS idx_block_artifacts ON block_artifacts(item_id, block_key)")
        // 幂等补齐 inbox_items.summary_anchor（v21→v22 摘要正文版本锚）
        if ("summary_anchor" !in columnNames(conn, "inbox_items")) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN summary_anchor TEXT")
        }
        // 幂等建 templates 表 + 补齐 inbox_items 模板产出三列（v22→v23 内容生产模板）
        execute(
            conn,
            """
            CREATE TABLE IF NOT EXISTS templates (
              id TEXT NOT NULL UNIQUE,
              workspace_id TEXT NOT NULL,
              name TEXT NOT NULL,
              description TEXT,
              body_md TEXT NOT NULL,
              origin TEXT NOT NULL DEFAULT 'ai',
              version INTEGER NOT NULL DEFAULT 0,
              created_at INTEGER NOT NULL,
              updated_at INTEGER NOT NULL,
              FOREIGN KEY (workspace_id) REFERENCES workspaces(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        execute(conn, "CREATE INDEX IF NOT EXISTS idx_templates_workspace ON templates(workspace_id)")
        names = columnNames(conn, "inbox_items")
        if ("template_output" !in names) execute(conn, "ALTER TABLE inbox_items ADD COLUMN template_output TEXT")
        if ("template_id" !in names) execute(conn, "ALTER TABLE inbox_items ADD COLUMN template_id TEXT")
        if ("template_output_anchor" !in names) {
            execute(conn, "ALTER TABLE inbox_items ADD COLUMN template_output_anchor TEXT")
        }
        if (newVersion != SCHEMA_VERSION) {
            // 调用方约定：链只在 open() 时跑且终点恒 = SCHEMA_VERSION；显式拒绝异常终点（fail-closed）
            error("onUpgrade 终点必须是 $SCHEMA_VERSION，收到 $newVersion")
        }
        execute(conn, "PRAGMA user_version = $newVersion")
    }

    /**
     * 打开入口（对应 sqflite openDatabase 语义）：读 user_version 分派 create/upgrade/同版本
     * ensure 兜底，终点恒落 SCHEMA_VERSION，最后挂 onOpen（foreign_keys/busy_timeout）。
     * 降级 fail-closed。
     */
    fun open(conn: Connection) {
        val current = conn.createStatement().use { st ->
            st.executeQuery("PRAGMA user_version").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
        when {
            current == 0 -> onCreate(conn)
            current < SCHEMA_VERSION -> onUpgrade(conn, current, SCHEMA_VERSION)
            current > SCHEMA_VERSION -> error("库版本 $current 高于应用支持 $SCHEMA_VERSION（降级禁入，fail-closed）")
            else -> onSameVersion(conn)
        }
        onOpen(conn)
    }

    /**
     * 同版本开口（current == SCHEMA_VERSION）兜底：T1.2 裁决双索引 ensure（幂等）。
     *
     * T5.2 真机升级链实证盲区补齐：现网库 user_version=23 时框架 SQLiteOpenHelper
     * onCreate/onUpgrade 均不触发（连 open() 本身都不被调用），裁决索引
     * （idx_inbox_ai_visible / idx_templates_workspace——Dart 链仅升级路径 _ensure*
     * 建、_createAll fresh 原无，T1.2 裁决 native 收敛「三态统一都有」）落到既有库只能走
     * [onSameVersionOpen] 委派路径，否则 新装≡升级 同构不变量在真机被打破
     * （10 表 114 行 diff 2 索引实测）。ensure 幂等已存在则跳过；仅兜底两枚裁决索引
     * （fresh/既有库分叉面仅此，E1 黄金口径）。
     */
    private fun onSameVersion(conn: Connection) {
        execute(conn, "CREATE INDEX IF NOT EXISTS idx_inbox_ai_visible ON inbox_items(ai_visible)")
        execute(conn, "CREATE INDEX IF NOT EXISTS idx_templates_workspace ON templates(workspace_id)")
        // perf-tuning T3-3：列表复合排序索引（幂等 ensure，裁决索引族同口径）
        execute(conn, "CREATE INDEX IF NOT EXISTS idx_inbox_list_created ON inbox_items(is_vault, is_deleted, created_at)")
    }

    /**
     * 同版本 ensure 委派入口（:app SQLiteOpenHelper onOpen 调用点）：框架对既有同版本库
     * 只回调 onOpen——经本入口带版本守卫落裁决双索引（幂等，create/upgrade 路径已含时
     * 重复执行无副作用）。DDL 单源仍在本文件（C3），调用方零 schema 知识。
     */
    fun onSameVersionOpen(conn: Connection) {
        val current = conn.createStatement().use { st ->
            st.executeQuery("PRAGMA user_version").use { rs ->
                rs.next()
                rs.getInt(1)
            }
        }
        if (current == SCHEMA_VERSION) onSameVersion(conn)
    }
}

