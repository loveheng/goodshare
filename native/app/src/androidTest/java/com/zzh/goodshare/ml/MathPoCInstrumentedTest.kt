package com.zzh.goodshare.ml

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import ru.noties.jlatexmath.JLatexMathDrawable

/** JLatexMath PoC 终判用例（T4.8，评估 §5.1③）：覆盖度抽样对拍 flutter_math_fork 形态
 *  + 渲染时延真机实测 → 结论回写评估 §5.1③。
 *
 *  **执行挂账（报位留痕）**：仪器化测试装机走 uninstall+install（lessons【迁移-装机清零】
 *  ——connectedDebugAndroidTest 卸双 APK 且 external files 清空），须与用户协调时点执行
 *  （T4.9 详情页真机走查轮一并跑），不在 T4.8 轮擅自装机。
 *
 *  覆盖度样本 = flutter_math_fork 常用形态面（行内四则/分式/根式/积分/求和/上下标/
 *  希腊字母/矩阵/化学式）；非法源码 = 降级路径实证（MathContent runCatching → 等宽源码）。 */
@RunWith(AndroidJUnit4::class)
class MathPoCInstrumentedTest {

    /** flutter_math_fork 形态覆盖度抽样集（真机跑完把失败样本与首帧时延回写评估 §5.1③）。 */
    private val samples = listOf(
        "frac{a}{b}" to "分式",
        "sqrt{x^2+y^2}" to "根式",
        "int_0^infty e^{-x} dx" to "积分",
        "sum_{i=1}^{n} i" to "求和",
        "alpha beta gamma Omega" to "希腊字母",
        "begin{pmatrix} a & b \\\\ c & d end{pmatrix}" to "矩阵",
        "x_1^2 + y_{n-1}" to "上下标",
        "overbrace{a+b}^{text{note}}" to "括注",
    )

    @Test
    fun `覆盖度抽样与渲染时延真机 PoC`() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val report = StringBuilder("\n===== JLatexMath PoC 报告（回写评估 §5.1③）=====\n")
        var okCount = 0
        for ((latex, label) in samples) {
            val t0 = System.nanoTime()
            val drawable = runCatching {
                JLatexMathDrawable.Builder(latex)
                    .textSize(48f)
                    .color(android.graphics.Color.WHITE)
                    .align(JLatexMathDrawable.ALIGN_CENTER)
                    .fitCanvas(true)
                    .padding(0)
                    .build()
            }.getOrNull()
            val buildMs = (System.nanoTime() - t0) / 1_000_000
            if (drawable == null) {
                report.append("[FAIL] $label（$latex）build 失败——覆盖度缺口\n")
                continue
            }
            // 真渲染：栅格化到 Bitmap（draw 时延 = 首帧体感主项）
            val w = 800
            val h = 400
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            drawable.setBounds(0, 0, w, h)
            val t1 = System.nanoTime()
            drawable.draw(canvas)
            val drawMs = (System.nanoTime() - t1) / 1_000_000
            okCount++
            report.append("[OK] $label  build=${buildMs}ms draw=${drawMs}ms\n")
        }
        report.append("覆盖度：$okCount/${samples.size}\n")
        println(report)
        // 覆盖度护栏：至少 7/8 通过（flutter_math_fork 常用形态面）——PoC 终判阈值
        org.junit.Assert.assertTrue("覆盖度 $okCount/${samples.size} 不达 PoC 阈值", okCount >= samples.size - 1)
    }

    @Test
    fun `非法源码降级路径实证`() {
        // build 抛错（runCatching 接住 = MathContent 降级等宽源码路径生效）
        val bad = runCatching {
            JLatexMathDrawable.Builder("frac{")
                .textSize(48f)
                .build()
        }.getOrNull()
        assertNull("非法源码应触发降级路径", bad)
        // 合法源码非空
        val good = runCatching {
            JLatexMathDrawable.Builder("a+b").textSize(48f).build()
        }
        assertNotNull(good.getOrNull())
    }
}
