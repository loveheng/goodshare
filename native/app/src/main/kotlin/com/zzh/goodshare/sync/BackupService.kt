package com.zzh.goodshare.sync

import com.google.gson.Gson
import com.zzh.goodshare.core.ai.PreferencesPort
import com.zzh.goodshare.core.data.Repository
import com.zzh.goodshare.core.model.InboxItem
import com.zzh.goodshare.core.sync.BackupAttachment
import com.zzh.goodshare.core.sync.BackupManifest

import com.zzh.goodshare.core.sync.CancelFlag
import com.zzh.goodshare.core.sync.LocalBackupFile
import com.zzh.goodshare.core.sync.S3Client
import com.zzh.goodshare.core.sync.S3ErrorKind
import com.zzh.goodshare.core.sync.S3Exception
import com.zzh.goodshare.core.sync.collectBackupFiles
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * S3 备份/恢复编排层（T5.3c，backup_service.dart 直译；设计 docs/design/s3-backup.md）。
 *
 * 独立状态机（StateFlow 对位 ChangeNotifier，UI 直接观察）：idle → working(progress) → done/failed/cancelled。
 * **不进 ai_task_queue**（队列是条目维度，item_id 外键 NOT NULL；备份是全局维护操作）。
 *
 * 备份顺序（设计 §4）：附件增量上传 → DB 快照 → manifest 最后（提交标记）；
 * 恢复顺序（设计 §5）：manifest 校验 → DB 导入（先）→ 附件下载（后，缺失不阻断）。
 * 原子提交语义：S3 单对象 PUT 本身原子（不存在半截正式对象），manifest 最后写
 * 即提交标记；db/附件先传、取消/失败时旧 manifest 仍在 → 远端保持上一次完整备份。
 *
 * 执行载体（挂账兑现注记）：生产运行在 :app（suspend + Dispatchers.IO），纯决策面
 * （收集/跳过判定/manifest）下沉 :core/sync 纯件；配置走 PrefsPort 同文件 `flutter.`
 * 前缀五键（C5 键位——与 Flutter 版互读，存量配置零迁移）。
 */
class BackupService(
    private val repo: Repository,
    private val prefs: PreferencesPort,
    private val docsPath: String,
    private val tempDir: File,
) {

    companion object {
        // C5 键位（经 PrefsPort 加 flutter. 前缀后与 Flutter shared_preferences 物理键一致，禁改名）
        private const val K_ENDPOINT = "s3_endpoint"
        private const val K_BUCKET = "s3_bucket"
        private const val K_REGION = "s3_region"
        private const val K_ACCESS_KEY = "s3_access_key"
        private const val K_SECRET_KEY = "s3_secret_key"
        private const val K_LAST = "s3_last_backup"
    }

    // ── 状态面（ChangeNotifier → StateFlow） ──

    enum class BackupState { IDLE, WORKING, DONE, FAILED, CANCELLED }

    /** 备份/恢复进度（UI 直接消费：phase 文案 + done/total 进度条 + currentLabel 当前文件）。 */
    data class BackupProgress(
        val phase: String = "",
        val total: Int = 0,
        val done: Int = 0,
        val transferredBytes: Long = 0,
        val totalBytes: Long = 0, // 本阶段待传总字节（0=未知），供「12.3 MB / 48.2 MB」进度文案
        val currentLabel: String = "",
    )

    /** 一次备份/恢复的收尾结果（UI 以 Toast/Snackbar 展示 message；failed 非空时列表可展开）。 */
    data class BackupOutcome(
        val ok: Boolean,
        val cancelled: Boolean,
        val message: String,
        val itemCount: Long? = null,
        val vaultExcluded: Long? = null,
        val uploaded: Int = 0,
        val skipped: Int = 0,
        val failed: List<String> = emptyList(),
    ) {
        companion object {
            fun fail(message: String) = BackupOutcome(ok = false, cancelled = false, message = message)
            fun cancelled() = BackupOutcome(ok = false, cancelled = true, message = "已取消（远端旧备份不受影响）")
        }
    }

    /** 最近一次备份记录（设置页状态行展示）。 */
    data class LastBackup(val ts: Long, val itemCount: Long, val vaultExcluded: Long, val message: String) {
        fun toJson(): String = Gson().toJson(
            linkedMapOf(
                "ts" to ts,
                "item_count" to itemCount,
                "vault_excluded" to vaultExcluded,
                "message" to message,
            ),
        )

        companion object {
            private fun asLong(v: Any?): Long? = when (v) {
                is Long -> v
                is Int -> v.toLong()
                is Double -> if (v == Math.floor(v) && !v.isInfinite()) v.toLong() else null
                else -> null
            }

            fun fromJson(raw: String): LastBackup? = try {
                @Suppress("UNCHECKED_CAST")
                val m = Gson().fromJson(raw, Map::class.java) as? Map<String, Any?> ?: return null
                LastBackup(
                    ts = asLong(m["ts"]) ?: 0,
                    itemCount = asLong(m["item_count"]) ?: 0,
                    vaultExcluded = asLong(m["vault_excluded"]) ?: 0,
                    message = (m["message"] as? String) ?: "",
                )
            } catch (e: Exception) {
                null
            }
        }
    }

    /** 备份体积估算（备份前可见性：把「本次要传多少」显性化）。 */
    data class BackupSizeEstimate(
        val fileCount: Int,
        val totalBytes: Long,
        val videoCount: Int, // 视频条目关联文件数（源视频+其切片产物）——体积大头，单独可见
        val videoBytes: Long,
    )

    /** UI 快照（state+progress+last 合一体：单 StateFlow 触发重组）。 */
    data class BackupUi(
        val state: BackupState = BackupState.IDLE,
        val progress: BackupProgress = BackupProgress(),
        val last: LastBackup? = null,
    ) {
        val busy: Boolean get() = state == BackupState.WORKING
    }

    private val _ui = kotlinx.coroutines.flow.MutableStateFlow(BackupUi())
    val ui: kotlinx.coroutines.flow.StateFlow<BackupUi> = _ui

    // ── 配置（五 prefs 键 + 最近备份记录；C5 同文件同前缀） ──

    var endpoint: String? = null; private set
    var bucket: String? = null; private set
    var region: String? = null; private set
    var accessKey: String? = null; private set
    var secretKey: String? = null; private set

    val hasConfig: Boolean get() = !endpoint.isNullOrEmpty() && !bucket.isNullOrEmpty()
    val hasAccessKey: Boolean get() = !accessKey.isNullOrEmpty()
    val hasSecretKey: Boolean get() = !secretKey.isNullOrEmpty()

    fun load() {
        endpoint = prefs.getString(K_ENDPOINT)
        bucket = prefs.getString(K_BUCKET)
        region = prefs.getString(K_REGION)
        accessKey = prefs.getString(K_ACCESS_KEY)
        secretKey = prefs.getString(K_SECRET_KEY)
        _ui.value = _ui.value.copy(last = prefs.getString(K_LAST)?.let { LastBackup.fromJson(it) })
    }

    fun saveConfig(endpoint: String, bucket: String, region: String?, accessKey: String, secretKey: String?) {
        prefs.setString(K_ENDPOINT, endpoint.trim())
        prefs.setString(K_BUCKET, bucket.trim())
        prefs.setString(K_REGION, (region ?: "").trim())
        prefs.setString(K_ACCESS_KEY, accessKey.trim())
        prefs.setString(K_SECRET_KEY, secretKey ?: "")
        load()
    }

    /** 取消（Dio CancelToken 对位）：置位标志，传输循环边界感知。 */
    private var token: CancelFlag? = null

    fun cancel() {
        token?.cancelled = true
    }

    /** 连接测试：HeadBucket（认证 + bucket 存在 + 权限一次验证），成功返回提示文案。 */
    suspend fun testConnection(): String = withContext(Dispatchers.IO) {
        client().testConnection()
        "已连接，S3 bucket 可用"
    }

    // ---- 备份 ----

    /**
     * 备份体积估算（**备份前可见性**：把「本次要传多少」在点「备份」之前就显性化）。
     * 复用 [collectLocalFiles]（与 [runBackup] **同一收集器**）——估算与实际上传必须
     * 是同一套集合，UI 另算一套就会「显示 40MB 实际传 60MB」，比不显示更失信。
     * 只读 stat，不触发任何上传；失败返回 null（UI 兜底不展示，绝不阻断备份）。
     * ⚠️ 这是**本地待传总量**：实际上传按「远端已存在且大小一致」增量跳过，会更少。
     */
    suspend fun estimateBackup(): BackupSizeEstimate? = withContext(Dispatchers.IO) {
        try {
            val files = collectLocalFiles()
            val videoIds = repo.list(includeDeleted = true, limit = 100000)
                .filter { it.itemType == InboxItem.TYPE_VIDEO }
                .mapNotNull { it.id }
                .toSet()
            var videoCount = 0
            var videoBytes = 0L
            var totalBytes = 0L
            for (f in files) {
                totalBytes += f.size
                // 视频条目关联文件（源视频 + 其切片产物）——两者都是视频体积
                if (f.itemId != null && videoIds.contains(f.itemId)) {
                    videoCount++
                    videoBytes += f.size
                }
            }
            BackupSizeEstimate(fileCount = files.size, totalBytes = totalBytes, videoCount = videoCount, videoBytes = videoBytes)
        } catch (e: Exception) {
            null
        }
    }

    suspend fun runBackup(): BackupOutcome = withContext(Dispatchers.IO) {
        if (ui.value.busy) throw S3Exception(S3ErrorKind.PROTOCOL, "已有备份/恢复正在进行")
        var transferred = 0L // 本轮累计传输字节（展示用）
        val flag = CancelFlag()
        token = flag
        setUi { it.copy(state = BackupState.WORKING, progress = BackupProgress()) }
        var snapFile: File? = null
        try {
            val client = client()

            // 1) DB 快照（快照副本上物理删除 Vault 行 + VACUUM，见 Repository.snapshotTo）
            setUi { it.copy(progress = BackupProgress(phase = "snapshot")) }
            val snap = File(tempDir, "goodshare_backup.db")
            snapFile = snap
            if (snap.exists()) snap.delete()
            val snapshot = repo.snapshotTo(snap)
            val schemaV = repo.schemaVersion()

            // 2) 收集本地附件白名单（shares/ 非 Vault 附件 + annotations/ 非 Vault 标注等）
            val files = collectLocalFiles()
            val total = files.size
            // 附件总字节（体积可见性：进度文案显示「已传/总量」，让用户看懂代价与剩余）
            val attachBytes = files.sumOf { it.size }
            var skipped = 0
            var uploaded = 0
            files.forEachIndexed { i, f ->
                setUi {
                    it.copy(
                        progress = BackupProgress(
                            phase = "attachments",
                            total = total,
                            done = i,
                            currentLabel = f.rel,
                            transferredBytes = transferred,
                            totalBytes = attachBytes,
                        ),
                    )
                }
                val key = "${S3Client.BACKUP_ROOT}/attachments/${f.rel}"
                val remoteSize = client.head(key, flag)
                // 增量跳过：远端存在且大小一致
                if (remoteSize != null && remoteSize == f.size) {
                    skipped++
                    return@forEachIndexed
                }
                client.putFile(key, f.file, flag) { sent, _ -> onSend(sent, transferred) }
                transferred += f.size
                uploaded++
            }

            // 3) DB 快照
            setUi {
                it.copy(
                    progress = BackupProgress(
                        phase = "db",
                        total = 1,
                        done = 0,
                        currentLabel = "goodshare.db",
                        transferredBytes = transferred,
                        totalBytes = snap.length(),
                    ),
                )
            }
            client.putFile("${S3Client.BACKUP_ROOT}/db/goodshare.db", snap, flag) { sent, _ -> onSend(sent, transferred) }
            transferred += snap.length()

            // 4) manifest 最后上传 = 提交标记（未更新则远端仍是上一次完整备份；
            //    S3 单对象 PUT 原子，无半截正式对象）
            setUi { it.copy(progress = BackupProgress(phase = "manifest", total = 1, done = 0)) }
            val manifest = BackupManifest(
                ts = System.currentTimeMillis(),
                schemaVersion = schemaV.toInt(),
                device = null,
                itemCount = snapshot.itemCount,
                vaultExcluded = snapshot.vaultExcluded,
                dbSize = snap.length(),
                attachments = files.map { BackupAttachment(rel = it.rel, size = it.size, itemId = it.itemId) },
            )
            client.put("${S3Client.BACKUP_ROOT}/manifest.json", BackupManifest.encode(manifest).toByteArray(Charsets.UTF_8), flag)

            // 单文件上传失败会直接上抛终止本轮（设计 §4）；走到这里即全部成功
            val outcome = BackupOutcome(
                ok = true,
                cancelled = false,
                message = "备份完成：${snapshot.itemCount} 条（Vault 排除 ${snapshot.vaultExcluded}），上传 $uploaded / 跳过 $skipped",
                itemCount = snapshot.itemCount,
                vaultExcluded = snapshot.vaultExcluded,
                uploaded = uploaded,
                skipped = skipped,
            )
            recordLast(LastBackup(ts = System.currentTimeMillis(), itemCount = snapshot.itemCount, vaultExcluded = snapshot.vaultExcluded, message = outcome.message))
            setUi { it.copy(state = BackupState.DONE, progress = BackupProgress()) }
            outcome
        } catch (e: S3Exception) {
            if (e.kind == S3ErrorKind.CANCELLED) {
                setUi { it.copy(state = BackupState.CANCELLED, progress = BackupProgress()) }
                BackupOutcome.cancelled()
            } else {
                setUi { it.copy(state = BackupState.FAILED, progress = BackupProgress()) }
                BackupOutcome.fail(e.message)
            }
        } catch (e: Exception) {
            setUi { it.copy(state = BackupState.FAILED, progress = BackupProgress()) }
            BackupOutcome.fail("备份失败：$e")
        } finally {
            token = null
            try {
                snapFile?.delete()
            } catch (_: Exception) {
                // 清理失败不阻塞（temp 目录）
            }
        }
    }

    // ---- 恢复 ----

    suspend fun runRestore(): BackupOutcome = withContext(Dispatchers.IO) {
        if (ui.value.busy) throw S3Exception(S3ErrorKind.PROTOCOL, "已有备份/恢复正在进行")
        var transferred = 0L
        val flag = CancelFlag()
        token = flag
        setUi { it.copy(state = BackupState.WORKING, progress = BackupProgress()) }
        var dbTemp: File? = null
        try {
            val client = client()

            // 1) manifest 下载 + 强校验（坏 manifest 整体拒绝，不可信远端不逐条冒险）
            setUi { it.copy(progress = BackupProgress(phase = "restore_manifest")) }
            val mfTemp = File(tempDir, "manifest.json")
            if (mfTemp.exists()) mfTemp.delete()
            client.get("${S3Client.BACKUP_ROOT}/manifest.json", mfTemp, token = flag)
            val manifest = BackupManifest.decode(mfTemp.readText(Charsets.UTF_8))
            for (a in manifest.attachments) {
                if (!com.zzh.goodshare.core.sync.isSafeBackupRel(a.rel)) {
                    throw S3Exception(S3ErrorKind.SERVER, "备份清单含不安全路径，已拒绝恢复")
                }
            }

            // 2) DB 快照下载（校验大小防截断）→ 全量替换导入（云端为源）
            setUi { it.copy(progress = BackupProgress(phase = "restore_db")) }
            val dbFile = File(tempDir, "goodshare_restore.db")
            dbTemp = dbFile
            if (dbFile.exists()) dbFile.delete()
            client.get("${S3Client.BACKUP_ROOT}/db/goodshare.db", dbFile, expectedSize = manifest.dbSize, token = flag) { sent, _ ->
                onSend(sent, transferred)
            }
            val restored = repo.restoreFrom(dbFile)
            transferred += manifest.dbSize

            // 3) 附件下载：单文件失败不阻断（条目已恢复，附件缺失走既有「文件缺失」UI 降级态）
            val atts = manifest.attachments
            val total = atts.size
            var restoredAtts = 0
            var skippedAtts = 0
            val failed = mutableListOf<String>()
            atts.forEachIndexed { i, a ->
                setUi {
                    it.copy(
                        progress = BackupProgress(
                            phase = "restore_attachments",
                            total = total,
                            done = i,
                            currentLabel = a.rel,
                            transferredBytes = transferred,
                        ),
                    )
                }
                val target = File(docsPath, a.rel)
                try {
                    if (target.exists()) {
                        val sz = target.length()
                        if (sz == a.size) {
                            skippedAtts++
                            return@forEachIndexed
                        }
                        target.delete() // 大小不符 = 本地文件已变，整体重下
                    }
                    target.parentFile?.mkdirs()
                    client.get("${S3Client.BACKUP_ROOT}/attachments/${a.rel}", target, expectedSize = a.size, token = flag) { sent, _ ->
                        onSend(sent, transferred)
                    }
                    transferred += a.size
                    restoredAtts++
                } catch (e: Exception) {
                    if (e is S3Exception && e.kind == S3ErrorKind.CANCELLED) throw e
                    failed.add(a.rel)
                }
            }

            val outcome = BackupOutcome(
                ok = true,
                cancelled = false,
                message = "恢复完成：${restored.itemCount} 条；附件 恢复 $restoredAtts / 跳过 $skippedAtts / 失败 ${failed.size}" +
                    if (manifest.vaultExcluded > 0) "；Vault ${manifest.vaultExcluded} 条未备份（未加密）" else "",
                itemCount = restored.itemCount,
                vaultExcluded = manifest.vaultExcluded,
                uploaded = restoredAtts,
                skipped = skippedAtts,
                failed = failed,
            )
            setUi { it.copy(state = BackupState.DONE, progress = BackupProgress()) }
            outcome
        } catch (e: S3Exception) {
            if (e.kind == S3ErrorKind.CANCELLED) {
                setUi { it.copy(state = BackupState.CANCELLED, progress = BackupProgress()) }
                BackupOutcome.cancelled()
            } else {
                setUi { it.copy(state = BackupState.FAILED, progress = BackupProgress()) }
                BackupOutcome.fail(e.message)
            }
        } catch (e: Exception) {
            setUi { it.copy(state = BackupState.FAILED, progress = BackupProgress()) }
            BackupOutcome.fail("恢复失败：$e")
        } finally {
            token = null
            try {
                dbTemp?.delete()
            } catch (_: Exception) {
                // 清理失败不阻塞
            }
        }
    }

    // ---- 内部 ----

    private fun client(): S3Client {
        if (endpoint.isNullOrBlank() || bucket.isNullOrBlank()) {
            throw S3Exception(S3ErrorKind.PROTOCOL, "请先在设置中填写 S3 endpoint 与 bucket")
        }
        return S3Client(
            endpoint = endpoint!!,
            bucket = bucket!!,
            region = if (region.isNullOrBlank()) "us-east-1" else region!!,
            accessKey = accessKey ?: "",
            secretKey = secretKey ?: "",
        )
    }

    /** 收集本地备份白名单（**白名单制**，绝不整扫 documents——LLM/ASR 模型目录不得进备份）。 */
    private fun collectLocalFiles(): List<LocalBackupFile> {
        val publicItems = repo.list(includeDeleted = true, limit = 100000)
        val vaultItems = repo.list(vault = true, includeDeleted = true, limit = 100000)
        val vaultIds = vaultItems.mapNotNull { it.id }.toSet()
        return collectBackupFiles(items = publicItems, vaultIds = vaultIds, docsPath = docsPath)
    }

    private var lastNotify = 0L

    /** 进度广播节流 300ms（_onSend 口径照录）。 */
    private fun onSend(sent: Long, base: Long) {
        val now = System.currentTimeMillis()
        if (now - lastNotify < 300) return
        lastNotify = now
        setUi { it.copy(progress = it.progress.copy(transferredBytes = base + sent)) }
    }

    private fun setUi(f: (BackupUi) -> BackupUi) {
        _ui.value = f(_ui.value)
    }

    private fun recordLast(lb: LastBackup) {
        prefs.setString(K_LAST, lb.toJson())
        setUi { it.copy(last = lb) }
    }
}
