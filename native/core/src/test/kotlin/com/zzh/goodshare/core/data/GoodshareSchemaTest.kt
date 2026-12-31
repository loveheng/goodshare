package com.zzh.goodshare.core.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/**
 * schema 快照对拍（T1.1/T1.2，shiguang schema-full-structure 范式）：
 * 黄金 = 真机现网 fresh v23 库（sqflite 实建 fixture）↔ Kotlin 建 face。
 * 全结构 = 列（name/type/notnull/dflt/pk）+ 索引（name/unique/origin/列序）+ 外键
 * （table/from/to/on_delete）+ user_version；按表聚合、集合级比对（序无关规范化）。
 *
 * T1.2 裁决增量（2026-11-21 同意默认）：idx_inbox_ai_visible / idx_templates_workspace
 * 在 Dart 链仅升级路径建（现网 fresh 库黄金无）——native 收敛三态统一都有，
 * 黄金侧按裁决 + 此二索引后比对（实然分叉留痕见 GoodshareSchema.kt 头注）。
 */
class GoodshareSchemaTest {

    private fun goldenFixture(): Path {
        val stream = javaClass.classLoader.getResourceAsStream("fixture/goodshare_v23_fresh.db")
            ?: error("fixture/goodshare_v23_fresh.db 不在测试资源内")
        val tmp = Files.createTempFile("goodshare_v23_fresh", ".db")
        stream.use { input -> Files.copy(input, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
        return tmp
    }

    private fun open(path: String): Connection =
        DriverManager.getConnection("jdbc:sqlite:$path")

    /** 按表聚合的全结构快照（集合级、序无关；user_version 作特殊键）。 */
    private fun Connection.structureByTable(): Map<String, MutableSet<String>> {
        val result = LinkedHashMap<String, MutableSet<String>>()
        createStatement().use { st ->
            // android_metadata = Android 框架层自动建（sqflite 走系统 SQLiteOpenHelper 附带），非契约面，排除
            st.executeQuery(
                "SELECT name FROM sqlite_schema WHERE type='table' AND name NOT LIKE 'sqlite_%' " +
                    "AND name != 'android_metadata' ORDER BY name"
            ).use { rs ->
                while (rs.next()) result[rs.getString(1)] = mutableSetOf()
            }
        }
        for (t in result.keys.toList()) {
            createStatement().use { st ->
                st.executeQuery("PRAGMA table_info($t)").use { rs ->
                    while (rs.next()) {
                        result[t]!!.add(
                            "COL ${rs.getString("name")}|${rs.getString("type")}|${rs.getInt("notnull")}|" +
                                "${rs.getString("dflt_value")}|${rs.getInt("pk")}"
                        )
                    }
                }
            }
            createStatement().use { st ->
                st.executeQuery("PRAGMA index_list($t)").use { rs ->
                    while (rs.next()) result[t]!!.add("IDXNAME ${rs.getString("name")}|${rs.getInt("unique")}|${rs.getString("origin")}")
                }
            }
            createStatement().use { st ->
                st.executeQuery("PRAGMA index_list($t)").use { rs ->
                    while (rs.next()) {
                        val name = rs.getString("name")
                        val meta = "${rs.getInt("unique")}|${rs.getString("origin")}"
                        val cols = mutableListOf<String>()
                        createStatement().use { st2 ->
                            st2.executeQuery("PRAGMA index_info($name)").use { r2 ->
                                while (r2.next()) cols.add(r2.getString("name"))
                            }
                        }
                        result[t]!!.add("IDX $name|$meta|${cols.joinToString(",")}")
                    }
                }
            }
            createStatement().use { st ->
                st.executeQuery("PRAGMA foreign_key_list($t)").use { rs ->
                    while (rs.next()) {
                        result[t]!!.add(
                            "FK ${rs.getString("table")}|${rs.getString("from")}|${rs.getString("to")}|" +
                                "${rs.getString("on_delete")}"
                        )
                    }
                }
            }
        }
        createStatement().use { st ->
            st.executeQuery("PRAGMA user_version").use { rs ->
                rs.next()
                result["__user_version__"] = mutableSetOf("USER_VERSION ${rs.getInt(1)}")
            }
        }
        // 清理 IDXNAME 中间行（信息已并入 IDX 行）
        for ((t, set) in result) set.removeAll { it.startsWith("IDXNAME ") }
        return result
    }

    /** 黄金快照 + T1.2 裁决增量（native 收敛双索引——实然 fresh 库无、裁决后三态统一都有）。 */
    private fun adjudicatedGolden(): Map<String, Set<String>> {
        val golden = open(goldenFixture().toString()).use { it.structureByTable() }
        golden.getValue("inbox_items").add("IDX idx_inbox_ai_visible|0|c|ai_visible")
        golden.getValue("templates").add("IDX idx_templates_workspace|0|c|workspace_id")
        // perf-tuning T3-3 增量（2026-12-31 JVM 基线裁决）：列表复合排序索引
        golden.getValue("inbox_items").add("IDX idx_inbox_list_created|0|c|is_vault,is_deleted,created_at")
        return golden
    }

    @Test
    fun `fresh 建面全结构等同现网黄金库含裁决增量`() {
        val freshPath = Files.createTempFile("goodshare_fresh", ".db")
        freshPath.toFile().deleteOnExit()
        val fresh = open(freshPath.toString()).use { conn ->
            GoodshareSchema.onCreate(conn)
            conn.structureByTable()
        }
        assertEquals(adjudicatedGolden(), fresh)
    }

    @Test
    fun `v1 升级路径 弃旧重建收敛到 v23 全结构`() {
        val path = Files.createTempFile("goodshare_v1", ".db")
        path.toFile().deleteOnExit()
        open(path.toString()).use { conn ->
            // 模拟 v1：单表 items 未经设计（v1 形态细节不可考——链的 v<2 分支本就 DROP 它）
            conn.createStatement().use { st ->
                st.execute("CREATE TABLE items (id TEXT PRIMARY KEY, title TEXT)")
                st.execute("PRAGMA user_version = 1")
            }
            GoodshareSchema.open(conn)
            assertEquals(adjudicatedGolden(), conn.structureByTable())
        }
    }

    @Test
    fun `v8 半途升级 幂等 ensure 族收敛到 v23 全结构`() {
        val path = Files.createTempFile("goodshare_v8", ".db")
        path.toFile().deleteOnExit()
        open(path.toString()).use { conn ->
            // 模拟 v8 形态：从 fresh v23 逆向剥离 v9+ 的表/列（SQLite 3.35+ DROP COLUMN）——
            // 幂等 ensure 链的真实收敛演练（部分态→终点态，非 v23 重放）
            GoodshareSchema.onCreate(conn)
            conn.createStatement().use { st ->
                // 表（v9+ 派生/容器表；外键子表先删）
                st.execute("DROP TABLE IF EXISTS templates")
                st.execute("DROP TABLE IF EXISTS workspace_items")
                st.execute("DROP TABLE IF EXISTS workspaces")
                st.execute("DROP TABLE IF EXISTS block_artifacts")
                st.execute("DROP TABLE IF EXISTS ai_revisions")
                st.execute("DROP TABLE IF EXISTS item_embeddings")
                // 列（v9+ 逐列；均不在索引/约束内）
                for (col in listOf(
                    "clips_json", "doc_meta_json", "attach_state", "aspect_ratio",
                    "media_duration_ms", "inspiration_md", "pinned_at", "human_md_baseline",
                    "ai_process", "summary_anchor", "template_output", "template_id",
                    "template_output_anchor",
                )) st.execute("ALTER TABLE inbox_items DROP COLUMN $col")
                st.execute("PRAGMA user_version = 8")
            }
            GoodshareSchema.open(conn)
            assertEquals(adjudicatedGolden(), conn.structureByTable())
        }
    }

    @Test
    fun `同版本开口 ensure 兜底 裁决索引族收敛（T5-2 真机升级链盲区钉）`() {
        val path = Files.createTempFile("goodshare_v23_no_verdict_idx", ".db")
        path.toFile().deleteOnExit()
        open(path.toString()).use { conn ->
            // 模拟现网库实然形态：v23 无裁决索引（Dart 时代产物，user_version=23——
            // onCreate/onUpgrade 均不触发，唯一可达路径 = 同版本兜底 ensure）
            GoodshareSchema.onCreate(conn)
            conn.createStatement().use { st ->
                st.execute("DROP INDEX idx_inbox_ai_visible")
                st.execute("DROP INDEX idx_templates_workspace")
                st.execute("DROP INDEX idx_inbox_list_created")
            }
            GoodshareSchema.open(conn)
            assertEquals(adjudicatedGolden(), conn.structureByTable())
        }
    }

    @Test
    fun `列表主查询走 created_at 索引（perf-tuning T3-3 回归钉）`() {
        val path = Files.createTempFile("goodshare_created_at_plan", ".db")
        path.toFile().deleteOnExit()
        open(path.toString()).use { conn ->
            GoodshareSchema.onCreate(conn)
            // Repository.list 默认面（NEWEST 排序）的查询计划必须消除全表排序
            conn.prepareStatement(
                "EXPLAIN QUERY PLAN SELECT * FROM inbox_items " +
                    "WHERE is_vault = ? AND is_deleted = 0 ORDER BY created_at DESC LIMIT ? OFFSET ?"
            ).use { st ->
                st.setInt(1, 0)
                st.setInt(2, 50)
                st.setInt(3, 0)
                st.executeQuery().use { rs ->
                    val plans = buildString {
                        while (rs.next()) append(rs.getString("detail")).append('\n')
                    }
                    assertTrue(
                        plans.contains("idx_inbox_list_created") && !plans.contains("TEMP B-TREE"),
                        "列表查询应走复合索引且消除 ORDER BY 临时排序: $plans",
                    )
                }
            }
        }
    }

    @Test
    fun `64位毫秒时间戳行级保真 不溢出Int`() {
        val path = Files.createTempFile("goodshare_i64", ".db")
        path.toFile().deleteOnExit()
        open(path.toString()).use { conn ->
            GoodshareSchema.onCreate(conn)
            val ts = 1_760_000_000_000L
            conn.createStatement().use { st ->
                st.execute("INSERT INTO inbox_items (id, item_type, created_at) VALUES ('i64-nail', 'note', $ts)")
            }
            conn.createStatement().use { st ->
                st.executeQuery("SELECT created_at FROM inbox_items WHERE id='i64-nail'").use { rs ->
                    rs.next()
                    assertEquals(ts, rs.getLong("created_at"))
                }
            }
        }
    }

    @Test
    fun `外键级联清理 onOpen 语义生效`() {
        val path = Files.createTempFile("goodshare_fk", ".db")
        path.toFile().deleteOnExit()
        open(path.toString()).use { conn ->
            GoodshareSchema.onCreate(conn)
            conn.createStatement().use { st ->
                st.execute("INSERT INTO workspaces (id, name, created_at) VALUES ('ws1', 'w', 1)")
                st.execute("INSERT INTO inbox_items (id, item_type, created_at) VALUES ('it1', 'note', 1)")
                st.execute("INSERT INTO workspace_items (workspace_id, item_id, added_at) VALUES ('ws1', 'it1', 1)")
                st.execute("DELETE FROM workspaces WHERE id='ws1'")
            }
            conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM workspace_items").use { rs ->
                    rs.next()
                    assertEquals(0, rs.getInt(1), "FK ON DELETE CASCADE 未生效——foreign_keys=ON 未挂上")
                }
            }
        }
    }
}
