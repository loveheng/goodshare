package com.zzh.goodshare.core.ai

/** 目标语言码（BCP-47，与 ML Kit `TranslateLanguage.bcpCode` 同口径；lib/ai/language_codes.dart 逐字）。
 *  单一事实源：设置页下拉、命令校验、语言包下载共用本表。 */
val K_TARGET_LANGUAGES = listOf("zh", "en", "ja", "ko", "fr", "de", "es", "ru")

private val LANGUAGE_LABELS = linkedMapOf(
    "zh" to "中文",
    "en" to "英语",
    "ja" to "日语",
    "ko" to "韩语",
    "fr" to "法语",
    "de" to "德语",
    "es" to "西班牙语",
    "ru" to "俄语",
)

/** 语言码 → 中文名（设置页展示用）。未知码原样返回。 */
fun languageLabel(code: String): String = LANGUAGE_LABELS[code] ?: code

/** 是否为受支持的目标语言（动作层校验入口）。 */
fun isSupportedTarget(code: String): Boolean = code in K_TARGET_LANGUAGES
