package com.zzh.goodshare.benchmark

import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 目标包名（T5.2 终态同包名，契约冻结面 C5）。 */
const val TARGET_PACKAGE = "com.zzh.goodshare"

/** 冷启动基准（perf-tuning T1.3）：COLD 全杀重启 ×5 轮，StartupTimingMetric 采
 *  timeToInitialDisplayMs（TTID）/ timeToFullDisplayMs（TTI，app 未调
 *  reportFullyDrawn 时只报 TTID）。目标 = :app release 变体（R8，与现网同形态）。 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartup() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.COLD,
        setupBlock = { pressHome() },
    ) {
        startActivityAndWait()
    }
}
