package com.zzh.goodshare.update

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName

/**
 * 更新清单 + 远程配置（lib/update/update_manifest.dart 逐字移植；behavior/e4-settings.md §3）。
 * 自更新 + 配置热更共用一份 goodshare-update.json（托管格式 docs/guide/self-update.md）。
 */

/** 更新域异常（Dart UpdateException 对位：toString = message）。 */
class UpdateException(override val message: String) : Exception(message) {
    override fun toString(): String = message
}

/** 远程下发的功能配置（随 update.json 的 config 段）。 */
data class RemoteConfig(
    val announcement: String? = null,
    val announcementId: String? = null,
    /** 非空时覆盖 MCP initialize 返回的 instructions（配置热更入口）。 */
    val mcpInstructions: String? = null,
    val flags: Map<String, Any?> = emptyMap(),
    /** 文青风口号（按落点 key 覆盖本地默认值，缺省回退本地默认；Slogans 消费）。 */
    val slogans: Map<String, String>? = null,
) {
    companion object {
        val EMPTY = RemoteConfig()

        /** Gson DTO 中转映射（Kotlin data class 默认值不被 Gson 反射路径采纳——flags null 显式归一）。 */
        fun fromJson(obj: com.google.gson.JsonObject): RemoteConfig {
            val dto = Gson().fromJson(obj, UpdateJson.RemoteConfigDto::class.java)
            return RemoteConfig(
                announcement = dto.announcement,
                announcementId = dto.announcementId,
                mcpInstructions = dto.mcpInstructions,
                flags = dto.flags ?: emptyMap(),
                slogans = dto.slogans,
            )
        }
    }
}

/** 更新清单：自更新 + 配置热更共用一份 update.json。 */
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String? = null,
    val changelog: String? = null,
    /** 清单声明归属的应用（Android applicationId）；旧格式清单无此字段（null）。 */
    val applicationId: String? = null,
    /** 强制最低版本（可选）：当前 build 低于该值时更新页全屏提示必须升级。 */
    val minVersionCode: Int? = null,
    val config: RemoteConfig = RemoteConfig.EMPTY,
) {

    fun isNewerThan(currentVersionCode: Int): Boolean = versionCode > currentVersionCode

    /** 当前 build 低于清单声明的强制最低版本 → 必须升级（拦截正常页面，仅保留下载/安装）。 */
    fun isMandatoryFor(currentVersionCode: Int): Boolean =
        minVersionCode?.let { currentVersionCode < it } ?: false

    /** 身份一致性（防串包/串配置）：任一侧缺失（旧清单 / 调用方未知身份）放行——向后兼容；
     *  双方都非空且不一致 → false，调用方必须拒用该清单（含其 config 段）。 */
    fun matchesApplication(currentApplicationId: String?): Boolean {
        val declared = applicationId
        if (declared.isNullOrEmpty()) return true
        if (currentApplicationId.isNullOrEmpty()) return true
        return declared == currentApplicationId
    }

    companion object {

        /** 必填三件（versionCode int / versionName·apkUrl string）缺失或类型错一律拒（Dart FormatException 语义）。 */
        fun parse(raw: String): UpdateManifest {
            val obj = try {
                JsonParser.parseString(raw).asJsonObject
            } catch (e: Exception) {
                throw UpdateException("清单格式错误：${e.message}")
            }
            // Dart 侧 versionCode is! int → FormatException('versionCode 必须是整数')：
            // Gson asInt 对非数字字符串抛 NumberFormatException（非 UpdateException），
            // 且 JSON 浮点 3.5 也会被 asInt 静默截断——两者均须收敛为同一文案。
            val versionCode = obj.get("versionCode")?.takeIf { it.isJsonPrimitive }?.let {
                try {
                    if (!it.asString.matches(Regex("-?\\d+"))) null
                    else it.asInt
                } catch (e: Exception) {
                    null
                }
            } ?: throw UpdateException("清单格式错误：versionCode 必须是整数")
            val versionName = obj.get("versionName")?.takeIf { it.isJsonPrimitive }?.asString
                ?: throw UpdateException("清单格式错误：versionName / apkUrl 缺失或类型错误")
            val apkUrl = obj.get("apkUrl")?.takeIf { it.isJsonPrimitive }?.asString
                ?: throw UpdateException("清单格式错误：versionName / apkUrl 缺失或类型错误")
            val config = obj.get("config")?.takeIf { it.isJsonObject }?.asJsonObject
                ?.let { RemoteConfig.fromJson(it) } ?: RemoteConfig.EMPTY
            // minVersionCode 可选；出现则须为整数（缺省/显式 null=不强制）
            val minVersionRaw = obj.get("minVersionCode")
            val minVersionCode: Int? = if (minVersionRaw == null || minVersionRaw.isJsonNull) {
                null
            } else {
                val v = minVersionRaw.takeIf { it.isJsonPrimitive }?.let {
                    try {
                        if (!it.asString.matches(Regex("-?\\d+"))) null else it.asInt
                    } catch (e: Exception) {
                        null
                    }
                } ?: throw UpdateException("清单格式错误：minVersionCode 必须是整数")
                v
            }
            return UpdateManifest(
                versionCode = versionCode,
                versionName = versionName,
                apkUrl = apkUrl,
                sha256 = obj.get("sha256")?.takeIf { it.isJsonPrimitive }?.asString,
                changelog = obj.get("changelog")?.takeIf { it.isJsonPrimitive }?.asString,
                applicationId = obj.get("applicationId")?.takeIf { it.isJsonPrimitive }?.asString,
                minVersionCode = minVersionCode,
                config = config,
            )
        }
    }
}

/** Gson 容器内 @SerializedName 归一（flags/slogans 键位照录）。 */
internal object UpdateJson {
    data class RemoteConfigDto(
        val announcement: String? = null,
        @SerializedName("announcementId") val announcementId: String? = null,
        val mcpInstructions: String? = null,
        val flags: Map<String, Any?>? = null,
        val slogans: Map<String, String>? = null,
    )
}
