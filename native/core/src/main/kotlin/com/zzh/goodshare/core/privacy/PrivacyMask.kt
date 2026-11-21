package com.zzh.goodshare.core.privacy

/**
 * 隐私打码规则层（V2 R2，2026-10-09 D1 拍板：挂动作层 `_applyAiResult` 通用出口，
 * 覆盖所有 AI 写路径——含占位回退；`raw_content` 保留明文）。
 *
 * 纯函数无 Flutter 依赖：身份证（18 位 regex + GB 11643 校验位）与银行卡
 * （13–19 位 + Luhn）默认 `****` 打码；设置页既有占位开关「身份证 / 银行卡
 * 默认打码」本期接线（v2-requirements §4）。
 *
 * 移植自 lib/ai/privacy_mask.dart（native-rewrite E0 PoC，2026-11-21）。
 * 语义对齐点：\b 词边界双引擎同义；Dart m.start/m.end（end 排他）↔ Kotlin
 * range.first / range.last+1；替换结果不回扫双引擎同；边界守卫字符类
 * 禁用 Unicode 感知的 isLetterOrDigit（CJK 是字母，会破坏订单号守卫语义）。
 */

/** 打码一段 AI 产出文本（human_md / machine_json 序列化串共用）。 */
fun maskSensitiveText(input: String, enabled: Boolean = true): String {
    if (!enabled || input.isEmpty()) return input
    var out = maskIdCards(input)
    out = maskBankCards(out)
    return out
}

/** 18 位身份证号：regex 粗筛 + GB 11643 校验位验证（防把普通 18 位数字误伤）。 */
fun maskIdCards(input: String): String {
    return idCardRe.replace(input) { m ->
        val id = m.value
        if (validIdCard(id)) id.substring(0, 4) + "**********" + id.substring(14) else id
    }
}

private val idCardRe =
    Regex("""\b[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx]\b""")
private val idWeights = intArrayOf(7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2)
private val idCheckCodes = arrayOf("1", "0", "X", "9", "8", "7", "6", "5", "4", "3", "2")

private fun validIdCard(id: String): Boolean {
    var sum = 0
    for (i in 0 until 17) {
        sum += id[i].digitToInt() * idWeights[i]
    }
    return idCheckCodes[sum % 11] == id[17].uppercase()
}

/** 银行卡号：13–19 位数字 + Luhn 校验。前后文是数字/字母时不打（防切进长数字串）。 */
fun maskBankCards(input: String): String {
    return bankCardRe.replace(input) { m ->
        val no = m.value
        // 边界守卫：前后紧邻字母/数字说明是更长 token（订单号/编号），不动。
        val start = m.range.first // Dart m.start
        val end = m.range.last + 1 // Dart m.end（排他）
        if (start > 0 && isAlnum(input[start - 1])) return@replace no
        if (end < input.length && isAlnum(input[end])) return@replace no
        if (luhn(no)) no.substring(0, 4) + "****" + no.substring(no.length - 4) else no
    }
}

private val bankCardRe = Regex("""\d{13,19}""")
private val alnum = Regex("""[0-9A-Za-z]""")

private fun isAlnum(ch: Char): Boolean = alnum.matches(ch.toString())

private fun luhn(s: String): Boolean {
    var sum = 0
    var alt = false
    for (i in s.length - 1 downTo 0) {
        var d = s[i].digitToInt()
        if (alt) {
            d *= 2
            if (d > 9) d -= 9
        }
        sum += d
        alt = !alt
    }
    return sum % 10 == 0
}
