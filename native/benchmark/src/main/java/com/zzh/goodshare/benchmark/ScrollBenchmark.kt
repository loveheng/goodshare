package com.zzh.goodshare.benchmark

import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 首页列表滚动帧稳定性基准（perf-tuning T1.3）：FrameTimingMetric ×5 轮，
 *  每轮 WARM 起活后上下滑各 5 次（steps=10 快滑）。跑在真机真实数据面上
 *  （用户实库条目渲染，代表性最强；只采帧耗时，不截图不动数据）。 */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {
    @get:Rule val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun scrollInbox() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.WARM,
        setupBlock = {
            pressHome()
            startActivityAndWait()
        },
    ) {
        val cx = device.displayWidth / 2
        repeat(5) {
            device.swipe(cx, (device.displayHeight * 0.75f).toInt(), cx, (device.displayHeight * 0.25f).toInt(), 10)
            device.swipe(cx, (device.displayHeight * 0.25f).toInt(), cx, (device.displayHeight * 0.75f).toInt(), 10)
        }
    }
}
