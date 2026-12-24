package com.asmusic.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 底部标签切换的帧耗时基准（FrameTimingMetric）：今天 → 新歌 → 我的 → 统计 → 搜索 → 今天。
 *
 * 通过 UiAutomator 点按标签文字，覆盖标签页切换时的重组、模糊与列表首帧绘制。
 * 需以 Macrobenchmark 规则运行，例如：
 * `./gradlew :baselineprofile:connectedNonMinifiedReleaseAndroidTest
 *  -Pandroid.testInstrumentationRunnerArguments.class=com.asmusic.baselineprofile.InteractionBenchmarks
 *  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark`
 */
@RunWith(AndroidJUnit4::class)
class InteractionBenchmarks {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun switchTabsCompilationBaselineProfiles() {
        switchTabs(CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require))
    }

    @Test
    fun switchTabsCompilationNone() {
        switchTabs(CompilationMode.None())
    }

    private fun switchTabs(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
            },
        ) {
            listOf("新歌", "我的", "统计", "搜索", "今天").forEach { label ->
                device.findObject(By.text(label))?.click()
                Thread.sleep(500)
            }
        }
    }
}
