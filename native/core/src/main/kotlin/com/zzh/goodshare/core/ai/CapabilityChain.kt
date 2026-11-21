package com.zzh.goodshare.core.ai

/** 链步骤产出（detail-two-zone.md §5.3 预警补丁：raw/edited 双字段）。
 *  「修订不覆盖原 OCR 段」的结构化落地：AI 原始输出永久保留（零算力回退 + 可对比），
 *  人工修订写 edited；消费方取 [effective]（edited 优先）。
 *  lib/ai/capability_chain.dart 逐字移植。 */
class StepOutput(val raw: String) {
    /** 人工修订（null = 未改过）。 */
    var edited: String? = null

    /** 消费方视角的有效文本：修订优先。 */
    val effective: String
        get() = if (!edited.isNullOrEmpty() && edited!!.trim().isNotEmpty()) edited!! else raw

    val isEdited: Boolean get() = edited != null && edited != raw
}

/** 链步骤的运行时状态。 */
enum class StepState { pending, running, done, failed }

/** 任务链状态机（detail-two-zone.md §5.3）：纯模型零 UI（可测试、可被 AI 复用）——能力卡/三级页只是它的视图。
 *
 *  边界语义（11 条预警打磨定稿）：
 *  - **完成即落库**：步骤成功 → [outputs] 记产出，调用方负责持久化到块附件；
 *  - **中断续跑**：指针不持久化——重建链时 [restore] 按「哪些步已有产出」反推续点（比存步号更抗中断）；
 *  - **失败停步**：步骤报错 → 该步 failed，指针**停在失败步不推进**，已落库的前步产出完好（[retry] 只重跑失败步）；
 *  - **Reset**：清全部产出归零（配合危险确认由 UI 层负责），重新触发。 */
class CapabilityChain(val steps: List<ContentCapability>) {

    /** 当前指针：指向待执行/失败步。 */
    var current: Int = 0
        private set

    /** 各步状态（与 [steps] 对齐）。 */
    val states = mutableListOf<StepState>()

    /** 各步产出（与 [steps] 对齐，pending 步为 null）。 */
    val outputs = mutableListOf<StepOutput?>()

    val isFinished: Boolean get() = current >= steps.size

    /** 当前步能力；链已走完返回 null。 */
    val currentStep: ContentCapability? get() = if (isFinished) null else steps[current]

    /** 初始化状态数组（构造后调用一次；重建续跑场景由 [restore] 代替）。 */
    fun init() {
        states.clear()
        states.addAll(List(steps.size) { StepState.pending })
        outputs.clear()
        outputs.addAll(List(steps.size) { null })
        current = 0
    }

    /** 从已落库产出重建（中断续跑）：persisted 为各步已落库文本（无则 null）——
     *  首个缺产出的步即续点，无需持久化指针。 */
    fun restore(persisted: List<String?>) {
        init()
        for (i in steps.indices) {
            if (i >= persisted.size) break
            val text = persisted[i]
            if (text == null || text.trim().isEmpty()) break
            outputs[i] = StepOutput(raw = text)
            states[i] = StepState.done
            current = i + 1
        }
    }

    /** 标记当前步开始执行（UI 层在调 capture 前置 running 态）。 */
    fun beginStep() {
        if (isFinished) return
        ensureLen(current + 1)
        states[current] = StepState.running
    }

    /** 当前步成功：记产出（raw），指针推进。 */
    fun completeStep(rawOutput: String) {
        if (isFinished) return
        outputs[current] = StepOutput(raw = rawOutput)
        states[current] = StepState.done
        current += 1
    }

    /** 人工修订当前步（已完成步的）产出：写 edited 不动 raw，指针不变。 */
    fun editOutput(stepIndex: Int, edited: String) {
        if (stepIndex < 0 || stepIndex >= outputs.size) return
        outputs[stepIndex]?.edited = edited
    }

    /** 当前步失败：停步不推进（产出区不写）。 */
    fun failStep() {
        if (isFinished) return
        states[current] = StepState.failed
    }

    /** 重试失败步：状态回 pending，指针不动（仍指失败步）。 */
    fun retry() {
        if (isFinished) return
        if (states[current] == StepState.failed) {
            states[current] = StepState.pending
        }
    }

    /** Reset：清全部产出与状态归零（UI 层负责二次确认 + 持久层同步清除）。 */
    fun reset() = init()

    /** 供视图渲染的只读快照。 */
    val statesView: List<StepState> get() = states.toList()
    val outputsView: List<StepOutput?> get() = outputs.toList()

    private fun ensureLen(len: Int) {
        while (states.size < len) states.add(StepState.pending)
        while (outputs.size < len) outputs.add(null)
    }
}
