package com.zzh.goodshare.core.mcp

import org.junit.jupiter.api.Test
import java.io.File

/** T3.7 对照法 #10（native-rewrite）：Kotlin 侧 toolSchemas() dump（与 Dart dump 逐字段 diff）。 */
class McpSchemaDumpTest {
    @Test
    fun schemaDump() {
        val dump = com.zzh.goodshare.core.model.DartJson.encode(toolSchemas())
        val f = File("build/mcp_schema_dump_kt.json")
        f.parentFile.mkdirs()
        f.writeText(dump)
        assert(f.exists())
    }
}
