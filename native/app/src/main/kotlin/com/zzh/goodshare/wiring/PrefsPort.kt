package com.zzh.goodshare.wiring

import android.content.Context
import android.content.SharedPreferences

/**
 * KV 偏好存储生产实现（:core PreferencesPort 的 SharedPreferences 承载）。
 *
 * **C5 存量兼容（E5 同包升级链）**：Flutter shared_preferences 在 Android 的物理文件 =
 * `FlutterSharedPreferences`，键名带 `flutter.` 前缀——本实现读写同一文件同一前缀，
 * 存量设置（OCR 开关/目标语言/选中 ASR 档等）零迁移无缝继承。
 */
class SharedPreferencesPreferencesPort(context: Context) : com.zzh.goodshare.core.ai.PreferencesPort {

    companion object {
        /** Flutter shared_preferences 的 Android 物理文件名（C5 兼容面，禁改名）。 */
        const val FILE = "FlutterSharedPreferences"
        const val PREFIX = "flutter."
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun key(key: String): String = PREFIX + key

    override fun getBool(key: String): Boolean? =
        if (prefs.contains(key(key))) prefs.getBoolean(key(key), false) else null

    override fun setBool(key: String, value: Boolean) {
        prefs.edit().putBoolean(key(key), value).apply()
    }

    override fun getString(key: String): String? = prefs.getString(key(key), null)

    override fun setString(key: String, value: String) {
        prefs.edit().putString(key(key), value).apply()
    }
}

/** 门控/队列自有键的便捷口（同文件同前缀——与 AiCapabilities 单一物理存储）。 */
object PrefsPort {

    @Volatile
    private var impl: SharedPreferencesPreferencesPort? = null

    fun init(context: Context) {
        if (impl == null) {
            synchronized(this) {
                if (impl == null) impl = SharedPreferencesPreferencesPort(context)
            }
        }
    }

    private fun port(): SharedPreferencesPreferencesPort =
        impl ?: throw IllegalStateException("PrefsPort 未初始化（Application.onCreate 调 init）")

    fun getBoolean(key: String): Boolean? = port().getBool(key)
    fun putBoolean(key: String, value: Boolean) = port().setBool(key, value)
    fun getString(key: String): String? = port().getString(key)
    fun putString(key: String, value: String) = port().setString(key, value)
}
