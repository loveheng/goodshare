package com.zzh.goodshare.core.ai

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 单个模型文件的下载阶段（lib/ai/model_manager.dart 同步化移植）。 */
enum class DownloadPhase { idle, downloading, ready, error }

/** 一个模型的整体下载状态（进度为整模型 0..1）。 */
data class DownloadState(
    val phase: DownloadPhase = DownloadPhase.idle,
    val progress: Double = 0.0,
    val error: String? = null,
) {
    val isReady: Boolean get() = phase == DownloadPhase.ready
    val isDownloading: Boolean get() = phase == DownloadPhase.downloading
}

/** ASR 模型按需下载与缓存管理（2026-09-28）：
 *  - 缓存目录 `{docs}/asr_models/{modelId}/`（与附件 shares 同层）；
 *  - 逐文件断点续传：Range header + `.part` 落盘，校验大小后改名（dio FileAccessMode.append 对位）；
 *  - 已下载 = 全部文件存在且大小与目录一致（换源/校验失败可自愈）；
 *  - 选中档位持久化（C5 键位 `asr_selected_model` 逐字）。
 *  连接口径：dio connect 30s / receive 5min 对位。 */
class AsrModelManager(
    private val prefs: PreferencesPort,
    /** documents 沙箱基目录（缓存根 {docs}/asr_models）。 */
    private val docsDir: String,
    /** 模型源基址（同源下载链 = hf-mirror；单测注入本地 server）。 */
    private val baseUrl: String = ASR_MODEL_BASE,
) {

    companion object {
        private const val PREF_SELECTED = "asr_selected_model"
        private const val CONNECT_TIMEOUT_MS = 30_000
        private const val READ_TIMEOUT_MS = 5 * 60_000
    }

    val listeners = mutableListOf<() -> Unit>()

    private fun notifyListeners() {
        for (l in listeners) l()
    }

    private var selectedId: String? = null
    private val state = mutableMapOf<String, DownloadState>()

    val selected: String get() = selectedId ?: ASR_MODELS.first().id

    val selectedModel: AsrModel get() = asrModelById(selected) ?: ASR_MODELS.first()

    fun stateOf(m: AsrModel): DownloadState = state[m.id] ?: DownloadState()

    /** 从持久化恢复选中档位，并探测已下载状态。 */
    fun load() {
        val saved = prefs.getString(PREF_SELECTED)
        selectedId = asrModelById(saved)?.id ?: ASR_MODELS.first().id
        for (m in ASR_MODELS) {
            if (isDownloaded(m)) {
                state[m.id] = DownloadState(phase = DownloadPhase.ready, progress = 1.0)
            }
        }
        notifyListeners()
    }

    /** 模型缓存目录。 */
    fun dirFor(m: AsrModel): File = File(docsDir, "asr_models/${m.id}")

    /** 是否已下载（全部文件存在且大小匹配）。 */
    fun isDownloaded(m: AsrModel): Boolean {
        val dir = dirFor(m)
        if (!dir.exists()) return false
        for (e in m.files) {
            val f = File(dir, e.key)
            if (!f.exists()) return false
            if (f.length() != e.value.size) return false
        }
        return true
    }

    fun selectModel(id: String) {
        val m = asrModelById(id) ?: return
        selectedId = m.id
        prefs.setString(PREF_SELECTED, m.id)
        notifyListeners()
    }

    /** 下载模型（已就绪则直接返回）。**同步阻塞**（调用方放后台线程）；中断由 [cancelDownload] 置标志。
     *  中断后可再次调用续传。 */
    @Volatile
    private var cancelledId: String? = null

    fun download(m: AsrModel) {
        if (isDownloaded(m)) {
            state[m.id] = DownloadState(phase = DownloadPhase.ready, progress = 1.0)
            notifyListeners()
            return
        }
        if (stateOf(m).isDownloading) return // 已在下载

        cancelledId = null
        update(m.id) { s -> s.copy(phase = DownloadPhase.downloading, progress = 0.0, error = null) }

        try {
            val dir = dirFor(m)
            dir.mkdirs()
            val total = m.totalBytes
            var done = 0L

            for (e in m.files) {
                val finalFile = File(dir, e.key)
                val part = File(dir, "${e.key}.part")

                // 已完成且校验通过的文件跳过
                if (finalFile.exists() && finalFile.length() == e.value.size) {
                    done += e.value.size
                    continue
                }

                // 断点：.part 已下载部分（超出的损坏部分丢弃重来）
                var existing = 0L
                if (part.exists()) {
                    existing = part.length()
                    if (existing >= e.value.size) {
                        part.delete()
                        existing = 0
                    }
                }

                downloadToFile("$baseUrl/${m.repo}/resolve/main/${e.key}", part, existing) {
                    update(m.id) { s -> s.copy(progress = (done + existing + it).toDouble() / total) }
                }
                if (cancelledId == m.id) {
                    update(m.id) { s -> s.copy(phase = DownloadPhase.idle, error = null) }
                    return
                }

                // 校验：Range 未生效导致翻倍 / 截断时丢弃重来
                if (part.length() != e.value.size) {
                    part.delete()
                    continue
                }
                if (finalFile.exists()) finalFile.delete()
                part.renameTo(finalFile)
                done += e.value.size
                update(m.id) { s -> s.copy(progress = done / total.toDouble()) }
            }

            state[m.id] = DownloadState(phase = DownloadPhase.ready, progress = 1.0)
        } catch (e: Exception) {
            update(m.id) { s -> s.copy(phase = DownloadPhase.error, error = e.message ?: "download failed") }
        } finally {
            notifyListeners()
        }
    }

    /** 单文件下载：Range 续传 + 进度回调（dio download+append 对位；保留 .part 便于续传）。 */
    private fun downloadToFile(url: String, part: File, existing: Long, onProgress: (Long) -> Unit) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.instanceFollowRedirects = true
        if (existing > 0) conn.setRequestProperty("Range", "bytes=$existing-")
        try {
            val code = conn.responseCode
            if (code != 200 && code != 206) throw IOException("HTTP $code")
            val input = conn.inputStream
            val out = java.io.FileOutputStream(part, existing > 0 && code == 206)
            input.use { ins ->
                out.use { os ->
                    if (existing > 0 && code != 206) {
                        // 服务器不支持 Range：整段重下（.part 从头写）
                        os.channel.truncate(0)
                    }
                    val buf = ByteArray(64 * 1024)
                    var received = 0L
                    while (true) {
                        if (cancelledId != null) throw IOException("download cancelled")
                        val n = ins.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        received += n
                        onProgress(received)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    fun cancelDownload(id: String) {
        cancelledId = id
        update(id) { s -> s.copy(phase = DownloadPhase.idle, error = null) }
    }

    /** 清除某模型缓存（先中断下载）。 */
    fun clearCache(m: AsrModel) {
        cancelDownload(m.id)
        val dir = dirFor(m)
        if (dir.exists()) {
            try {
                dir.deleteRecursively()
            } catch (e: Exception) {
                println("[ModelManager] clearCache failed: $e")
            }
        }
        update(m.id) { DownloadState(phase = DownloadPhase.idle, progress = 0.0) }
    }

    private fun update(id: String, f: (DownloadState) -> DownloadState) {
        val m = asrModelById(id) ?: ASR_MODELS.first()
        state[id] = f(stateOf(m))
        notifyListeners()
    }
}
