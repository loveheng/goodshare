package com.zzh.goodshare.core.data

import com.zzh.goodshare.core.model.InboxItem
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import java.util.Locale

/**
 * JVM DB 查询基准（perf-tuning T1.1，SSOT = docs/design/perf-tuning.md）。
 *
 * 门控 `PERF_RUN=1`（默认 skip，不进 pre-commit/CI 门禁）；运行口径：预热 5 次 + 测 50 次
 * 取 p50/p95；**同机同种子相对对照——绝对值不跨机比较**（sqlite-jdbc 与真机 framework
 * SQLite 方向可比、绝对值不可比）。度量面：list 分页 / LIKE 搜索（filters() 四列 %q%）/
 * FTS5 外容表对照（content='inbox_items'，评估 LIKE→FTS 落地收益）/ byId 单读。
 */
class DbQueryPerfTest {

    private fun assumePerf() =
        Assumptions.assumeTrue(System.getenv("PERF_RUN") == "1", "仅 PERF_RUN=1 时运行（基准不进门禁）")

    private fun newDb(): Connection {
        val f = Files.createTempFile("perf_db_", ".db").toFile()
        f.deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:${f.absolutePath}")
        GoodshareSchema.open(conn)
        return conn
    }

    private fun seed(conn: Connection, n: Int): String {
        val repo = Repository(conn)
        val words = listOf("拾贝", "分享", "链接", "截图", "笔记", "会议", "歌词", "计划", "菜谱", "文章")
        var firstId = ""
        repo.transaction { r ->
            for (i in 0 until n) {
                val body = buildString {
                    append("第").append(i).append("条：")
                    repeat(8) { k -> append(words[(i + k) % words.size]).append("，") }
                    append("收尾词")
                }
                val added = r.add(
                    InboxItem(
                        itemType = if (i % 5 == 0) "url" else "note",
                        createdAt = 1_700_000_000_000L + i,
                        rawContent = body,
                        humanTitle = words[i % words.size] + "标题$i",
                        humanMd = body,
                        aiVisible = true,
                    ),
                    inTxn = true,
                )
                if (i == 0) firstId = added.id!!
            }
        }
        return firstId
    }

    private fun bench(label: String, warmup: Int = 5, iters: Int = 50, block: () -> Unit) {
        repeat(warmup) { block() }
        val samples = LongArray(iters)
        for (i in 0 until iters) {
            val t0 = System.nanoTime()
            block()
            samples[i] = System.nanoTime() - t0
        }
        samples.sort()
        val p50 = samples[iters / 2] / 1_000_000.0
        val p95 = samples[minOf(iters - 1, (iters * 95) / 100)] / 1_000_000.0
        println(String.format(Locale.ROOT, "[perf] %-36s p50=%9.3fms  p95=%9.3fms", label, p50, p95))
    }

    /** FTS5 外容表（生产落地形态）：title+raw 两列索引、rebuild 回填、MATCH 后 join 回表取整行。 */
    private fun ftsPrepare(conn: Connection) {
        conn.createStatement().use { st ->
            st.execute(
                "CREATE VIRTUAL TABLE IF NOT EXISTS fts_inbox USING fts5(" +
                    "human_title, raw_content, content='inbox_items', content_rowid='rowid')"
            )
            st.execute("INSERT INTO fts_inbox(fts_inbox) VALUES('rebuild')")
        }
    }

    @Test
    fun dbQueryBenchmarks() {
        assumePerf()

        // n=1000（个人收集器常态量级）
        val c1k = newDb()
        val repo1k = Repository(c1k)
        val id1k = seed(c1k, 1_000)
        bench("[n=1000] list 分页 limit=50") { repo1k.list(limit = 50) }
        bench("[n=1000] list 深分页 offset=950") { repo1k.list(limit = 50, offset = 950) }
        bench("[n=1000] LIKE 搜索「会议」") { repo1k.list(query = "会议") }
        bench("[n=1000] LIKE 搜索无结果词") { repo1k.list(query = "不存在的词xyzabc") }
        bench("[n=1000] byId 单读") { repo1k.byId(id1k) }

        // n=10000（长期积累压力面）
        val c10k = newDb()
        val repo10k = Repository(c10k)
        val id10k = seed(c10k, 10_000)
        bench("[n=10000] list 分页 limit=50") { repo10k.list(limit = 50) }
        bench("[n=10000] list 深分页 offset=9900") { repo10k.list(limit = 50, offset = 9900) }
        bench("[n=10000] LIKE 搜索「会议」") { repo10k.list(query = "会议") }
        bench("[n=10000] LIKE 搜索无结果词") { repo10k.list(query = "不存在的词xyzabc") }
        bench("[n=10000] byId 单读") { repo10k.byId(id10k) }

        // FTS5 对照（仅 10k——万条级才是 FTS 的目标场景）；语句随迭代内建（xerial
        // 结果集耗尽即关语句，跨迭代复用非法；与生产 per-call prepare 同口径）
        ftsPrepare(c10k)
        bench("[n=10000] FTS5 MATCH「会议」+join") {
            c10k.prepareStatement(
                "SELECT i.* FROM fts_inbox f JOIN inbox_items i ON i.rowid = f.rowid " +
                    "WHERE fts_inbox MATCH ? LIMIT 50"
            ).use { st ->
                st.setString(1, "会议")
                st.executeQuery().use { rs -> while (rs.next()) {} }
            }
        }
        bench("[n=10000] FTS5 MATCH 无结果词") {
            c10k.prepareStatement("SELECT rowid FROM fts_inbox WHERE fts_inbox MATCH ? LIMIT 50").use { st ->
                st.setString(1, "不存在的词xyzabc")
                st.executeQuery().use { rs -> while (rs.next()) {} }
            }
        }
    }
}
