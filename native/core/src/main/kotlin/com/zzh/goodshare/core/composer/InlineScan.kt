package com.zzh.goodshare.core.composer

/** 行内合并正则（markdown_subset.dart _inlinePattern 逐字镜像，分组号对位）：
 *  转义(1) → 自动链接(2) → 粗斜体(3,4) → 粗体(5,6) → 斜体(7,8) → 下划线(9) →
 *  删除线(10) → 高亮(11) → 链接(12,13)。行内码不在此正则内——走 [extractCode]
 *  预处理双扫描（防回溯）。 */
internal val inlinePattern = Regex(
    """\\([\\`*_\[\${'$'}])""" +
        """|(https?://[^\s<>()]+|www\.[^\s<>()]+|mailto:[^\s<>()]+)""" +
        """|(\*\*\*)(.+?)\*\*\*""" +
        """|(\*\*|__)(.+?)\5""" +
        """|(\*|_)(.+?)\7""" +
        """|<u>(.+?)</u>""" +
        """|\~\~(.+?)\~\~""" +
        """|==([^\s=]+(?:\s+[^\s=]+)*)==""" +
        """|!?\[([^\]]*)\]\(([^)]*)\)""",
    RegexOption.DOT_MATCHES_ALL,
)

/** 行内码双扫描：先定位连续反引号定界符（`+），再找同长度闭合——线性时间无回溯
 *  （markdown_subset.dart _extractCode 镜像）。返回 (start, end, content)，end 为闭合 run 之后。 */
internal fun extractCode(text: String): List<Triple<Int, Int, String>> {
    val out = mutableListOf<Triple<Int, Int, String>>()
    var i = 0
    while (i < text.length) {
        if (text[i] != '`') {
            i++
            continue
        }
        var k = 0
        while (i + k < text.length && text[i + k] == '`') k++
        val openStart = i
        i += k
        var j = i
        var found = false
        while (j < text.length) {
            if (text[j] == '`') {
                var m = 0
                while (j + m < text.length && text[j + m] == '`') m++
                if (m == k) {
                    out.add(Triple(openStart, j + k, text.substring(openStart + k, j)))
                    i = j + k
                    found = true
                    break
                }
                j += m
                continue
            }
            j++
        }
        if (!found) i = openStart + k
    }
    return out
}

/** 行内数学双扫描：定位行内 `$...$`（单行、内容不含 `$`、非 `$$` 块级），线性时间
 *  无回溯（markdown_subset.dart _extractMath 镜像）。边缘规则排除货币歧义：
 *  开口 `$` 前为数字或后为空白/数字 → 非数学；闭合 `$` 前为空白或后为数字 → 非数学；
 *  `\$` 转义与 `$$` 块级均跳过；行内数学不跨行。 */
internal fun extractMath(text: String): List<Triple<Int, Int, String>> {
    val out = mutableListOf<Triple<Int, Int, String>>()
    var i = 0
    while (i < text.length) {
        if (text[i] != '$') {
            i++
            continue
        }
        if (i > 0 && text[i - 1] == '\\') {
            i++
            continue
        }
        if (i + 1 < text.length && text[i + 1] == '$') {
            i += 2
            continue
        }
        if (i + 1 >= text.length) {
            i++
            continue
        }
        val after = text[i + 1]
        if (after == ' ' || after == '\t' || after == '\n' || after.isDigit()) {
            i++
            continue
        }
        if (i > 0 && text[i - 1].isDigit()) {
            i++
            continue
        }
        val openStart = i
        val innerStart = i + 1
        var j = innerStart
        var found = false
        while (j < text.length) {
            val c = text[j]
            if (c == '\n') break // 行内数学不跨行
            if (c == '\\') {
                j += 2 // 跳过转义序列（如公式内 \$）
                continue
            }
            if (c == '$') {
                val beforeOk = j > innerStart && text[j - 1] != ' ' && text[j - 1] != '\t'
                val afterOk = j + 1 >= text.length || !text[j + 1].isDigit()
                if (beforeOk && afterOk) {
                    out.add(Triple(openStart, j + 1, text.substring(innerStart, j)))
                    i = j + 1
                    found = true
                    break
                }
                break // 闭合不满足边缘规则：放弃本处，避免吞掉后续合法公式
            }
            j++
        }
        if (!found) i = openStart + 1
    }
    return out
}

/** `\X` → `X`（X ∈ \\ ` * _ [ ]；markdown_subset.dart _unescape 逐字——不含 $）。 */
internal fun unescapeInline(s: String): String =
    Regex("""\\([\\`*_\[\]])""").replace(s) { it.groupValues[1] }
