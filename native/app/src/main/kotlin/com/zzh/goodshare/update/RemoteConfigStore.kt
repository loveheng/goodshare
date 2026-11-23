package com.zzh.goodshare.update

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.io.File

/**
 * 远程配置本地缓存（lib/update/remote_config_store.dart 逐字移植）：
 * 启动时读缓存，检查更新成功后写缓存；MCP instructions 等配置热更项从这里取值。
 * 进程单例（Dart instance 单例对位；:app 单进程）。
 */
object RemoteConfigStore {

    var current: RemoteConfig = RemoteConfig.EMPTY
        private set

    /** 启动装载；缓存损坏回空配置等下次检查重建（Dart catch-all 同语义，[DEGRADE] 留痕）。 */
    fun load(dir: File) {
        try {
            val f = cacheFile(dir)
            if (!f.exists()) return
            current = RemoteConfig.fromJson(JsonParser.parseString(f.readText()).asJsonObject)
        } catch (e: Exception) {
            current = RemoteConfig.EMPTY
            android.util.Log.e("RemoteConfigStore", "[DEGRADE] remote_config 缓存损坏回空", e)
        }
    }

    fun save(config: RemoteConfig, dir: File) {
        current = config
        try {
            val dto = mapOf(
                "announcement" to config.announcement,
                "announcementId" to config.announcementId,
                "mcpInstructions" to config.mcpInstructions,
                "flags" to config.flags.ifEmpty { null },
                "slogans" to config.slogans?.takeIf { it.isNotEmpty() },
            ).filterValues { it != null }
            cacheFile(dir).writeText(Gson().toJson(dto))
        } catch (e: Exception) {
            android.util.Log.e("RemoteConfigStore", "[DEGRADE] remote_config 缓存写失败", e)
        }
    }

    private fun cacheFile(dir: File): File = File(dir, "remote_config.json")
}
