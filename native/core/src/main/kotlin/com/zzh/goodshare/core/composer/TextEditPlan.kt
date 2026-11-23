package com.zzh.goodshare.core.composer

/** 一次文本变更的处置类别（编辑器 applyTextEdit 的路径分流判据）。 */
enum class TextEditKind {
    /** 行内变更（打字 / 删除）→ 行内 runs 字符级随动 + 行级身份重派生。 */
    INLINE,

    /** 列表行回车：只插入单个 `\n` 且落在列表首行 → enterWithMarker 就地起新项（不拆段——
     *  拆段会把列表切成互不相干的独立段，多行项与续行都无从谈起）。 */
    LIST_ENTER,

    /** 换行物化：插入的文本含 `\n`（软键盘回车 / 多行粘贴）→ 逐 `\n` 拆段。 */
    SPLIT_LINES,
}

/** [planTextEdit] 的结果：处置类别 + 变更窗起点 + 本次插入的文本。 */
data class TextEditPlan(val kind: TextEditKind, val start: Int, val inserted: String)

/** 文本变更 → 处置判据（纯函数，可表驱动单测；quick_note_text_actions.dart 镜像）。
 *  编辑器 applyTextEdit 的路径分流集中于此：软键盘无 shift 语义、粘贴无按键事件，
 *  行级动作只能从文本变更侧判据，物理无修饰回车同路收敛——判据一旦分散，四条入口
 *  （物理 / 软键盘 / IME / 粘贴）就会各行其是。
 *  - [composing] = IME 组合期（拼音未上屏）：改文本会打断组合，一律放行原生行为
 *    （落到 SPLIT_LINES 由拆段兜底）；
 *  - [isListLineAt] = 变更窗起点所在行是否为列表首行（宿主以闭包传入，保持零 UI 依赖）。 */
fun planTextEdit(
    oldPlain: String,
    newText: String,
    composing: Boolean,
    isListLineAt: (Int) -> Boolean,
): TextEditPlan {
    val (start, oldEnd) = spanChangeRange(oldPlain, newText)
    val insertLen = newText.length - oldPlain.length + (oldEnd - start)
    val inserted = if (insertLen > 0) newText.substring(start, start + insertLen) else ""
    if (!inserted.contains('\n')) {
        return TextEditPlan(TextEditKind.INLINE, start, inserted)
    }
    if (inserted == "\n" && !composing && isListLineAt(start)) {
        return TextEditPlan(TextEditKind.LIST_ENTER, start, inserted)
    }
    return TextEditPlan(TextEditKind.SPLIT_LINES, start, inserted)
}

/** B+ 门禁2（纯函数版）：删除型结构判定——当且仅当一次文本删除「可能制造有序序号空洞」
 *  时返回 true：删区跨越了换行符（整行被删）或包含了行首有序 marker（`\d+.` / `\d).`）。
 *  纯中段文字删除（不跨行、不删 marker）物理上不可能造空洞，直接放行（O(1) 长度比较 +
 *  删区特征，绝不每键扫全篇）。替换型序号改写（长度相等）不视为删除，用户主动改序号
 *  不会被重排误伤。调用方须先过 IME 绝热守卫（compose 态不传本函数）。 */
fun detectStructuralDeletion(oldPlain: String, newPlain: String): Boolean {
    if (newPlain.length >= oldPlain.length) return false // 非删除（插入/替换/等长）
    val (s0, e0) = spanChangeRange(oldPlain, newPlain)
    if (e0 <= s0) return false
    val deleted = oldPlain.substring(s0, e0)
    val lostNewline = deleted.contains('\n')
    val hasMarker = Regex("(?:^|\n)[ \t]*\\d+[.)][ \t]").containsMatchIn(deleted)
    return lostNewline || hasMarker
}

/** 文本真相序列化出口的恒等形态：「保存 md = 文本本身」——恒等 + 有序组落盘规整。 */
fun serializeTextTruth(text: String): String = normalizeOrderedNumbers(text)
