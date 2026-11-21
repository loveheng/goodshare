package com.zzh.goodshare.core.action

/** AI 回写标签的领域校验（lib/action/ai_tags_guard.dart 逐字移植，数据 owner 侧护栏）。
 *
 *  goodhub 只提供通用推理与任务管线能力，不为任何单个服务写适配代码；模型返回整段
 *  markdown 或长句时，宿主的通用分隔符切分会把它变成碎片「标签」。本仓在 AI 结果回写
 *  动作层拦下不合规产出：整批拒绝、不污染条目，原因经任务 `last_note` 对人与 AI 同时可见。
 *  口径与真机验收 e2e 的 isBadTag 对齐，两边各自单一出处。 */
const val K_MAX_AI_TAGS_PER_RESULT = 12
const val K_MAX_AI_TAG_LENGTH = 24

private val STRUCTURAL_MARKS = Regex("[\r\n*#|`>\\[\\]{}()（）:：。！!?？]")
private val WHITESPACE = Regex("\\s")

/** 返回不合规原因清单（空 = 全部合规）。
 *
 *  只校验相对 [existing] 的**新增**标签：原有标签由用户手动维护，是权威数据，不受 AI
 *  产出格式约束；校验也不改变「只增不删」的并集语义（D2）。 */
fun invalidAiTags(existing: List<String>, incoming: List<String>): List<String> {
    val added = mutableListOf<String>()
    for (tag in incoming) {
        if (tag !in existing && tag !in added) added.add(tag)
    }

    val problems = mutableListOf<String>()
    if (added.size > K_MAX_AI_TAGS_PER_RESULT) {
        problems.add("一次新增 ${added.size} 个标签（上限 $K_MAX_AI_TAGS_PER_RESULT），疑似整段文本被切碎")
    }
    for (tag in added) {
        val s = tag.trim()
        val sample = if (s.length > 30) s.substring(0, 30) + "…" else s
        when {
            s.isEmpty() -> problems.add("空标签")
            s.length > K_MAX_AI_TAG_LENGTH -> problems.add("「$sample」超过 $K_MAX_AI_TAG_LENGTH 字")
            STRUCTURAL_MARKS.containsMatchIn(s) -> problems.add("「$sample」含 markdown/句子标记")
            WHITESPACE.findAll(s).count() > 2 -> problems.add("「$sample」是句子碎片（空白过多）")
        }
    }
    return problems
}
