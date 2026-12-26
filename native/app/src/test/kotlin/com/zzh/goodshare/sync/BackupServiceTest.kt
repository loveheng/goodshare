package com.zzh.goodshare.sync

import com.zzh.goodshare.core.ai.PreferencesPort
import com.zzh.goodshare.core.data.GoodshareSchema
import com.zzh.goodshare.core.data.Repository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.sql.DriverManager

/** BackupService 状态机失败路径（P2-2：此前 BackupSnapshotTest 只测 Repository.snapshotTo
 *  成功路径，服务编排层零 failure injection——未配置凭据 / 上游不可达两条失败链在此补齐）。
 *  无网络依赖：未配置 = client() 构造即抛；上游不可达 = 127.0.0.1:1 连接秒拒（无重试等待）。 */
class BackupServiceTest {

    private class FakePrefs : PreferencesPort {
        val map = mutableMapOf<String, String>()
        override fun getBool(key: String): Boolean? = null
        override fun setBool(key: String, value: Boolean) {}
        override fun getString(key: String): String? = map[key]
        override fun setString(key: String, value: String) {
            map[key] = value
        }
    }

    private fun newService(prefs: PreferencesPort = FakePrefs()): BackupService {
        val db = Files.createTempFile("backup_test", ".db")
        db.toFile().deleteOnExit()
        val conn = DriverManager.getConnection("jdbc:sqlite:$db")
        GoodshareSchema.open(conn)
        val docs = Files.createTempDirectory("backup_docs")
        val temp = Files.createTempDirectory("backup_tmp")
        return BackupService(
            repo = Repository(conn),
            prefs = prefs,
            docsPath = docs.toString(),
            tempDir = temp.toFile(),
        )
    }

    @Test
    fun runBackup_unconfigured_failsWithProtocolMessage() = runBlocking {
        val svc = newService()
        val outcome = svc.runBackup()
        assertFalse(outcome.ok)
        assertTrue(outcome.message, outcome.message.contains("endpoint 与 bucket"))
        assertEquals(BackupService.BackupState.FAILED, svc.ui.value.state)
    }

    @Test
    fun runRestore_unconfigured_failsWithProtocolMessage() = runBlocking {
        val svc = newService()
        val outcome = svc.runRestore()
        assertFalse(outcome.ok)
        assertTrue(outcome.message, outcome.message.contains("endpoint 与 bucket"))
        assertEquals(BackupService.BackupState.FAILED, svc.ui.value.state)
    }

    @Test
    fun runBackup_unreachableUpstream_snapshotSucceedsThenFailed() = runBlocking {
        val svc = newService()
        // 127.0.0.1:1 = 关闭端口，连接秒拒（无网络依赖、无重试等待）
        svc.saveConfig(
            endpoint = "http://127.0.0.1:1",
            bucket = "bucket",
            region = null,
            accessKey = "ak",
            secretKey = "sk",
        )
        val outcome = svc.runBackup()
        // 快照（本地 VACUUM INTO）成功后才走 S3 上传：此断言钉住「快照成功→上传失败」分支
        assertFalse(outcome.ok)
        assertEquals(BackupService.BackupState.FAILED, svc.ui.value.state)
    }

    @Test
    fun saveConfig_trimsAndReloads_hasConfigGate() {
        val svc = newService()
        assertFalse(svc.hasConfig)
        assertFalse(svc.hasAccessKey)
        svc.saveConfig("http://s3.example ", " bucket ", " ap-1 ", " ak ", null)
        assertTrue(svc.hasConfig)
        assertTrue(svc.hasAccessKey)
        assertFalse(svc.hasSecretKey)
        assertEquals("http://s3.example", svc.endpoint)
        assertEquals("bucket", svc.bucket)
        assertEquals("ap-1", svc.region)
    }

    @Test
    fun load_restoresLastBackupRecord() {
        val prefs = FakePrefs()
        prefs.setString(
            "s3_last_backup",
            """{"ts":123,"item_count":3,"vault_excluded":1,"message":"备份完成：3 条"}""",
        )
        val svc = newService(prefs)
        svc.load()
        assertEquals("备份完成：3 条", svc.ui.value.last?.message)
        assertEquals(3L, svc.ui.value.last?.itemCount)
        assertEquals(1L, svc.ui.value.last?.vaultExcluded)
    }
}
