package com.asmusic.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 首页长列表滑动的帧耗时基准（FrameTimingMetric）：上滑 4 次浏览卡片、再下滑 2 次回到顶部。
 *
 * 需以 Macrobenchmark 规则运行，例如：
 * `./gradlew :baselineprofile:connectedNonMinifiedReleaseAndroidTest
 *  -Pandroid.testInstrumentationRunnerArguments.class=com.asmusic.baselineprofile.ScrollBenchmarks
 *  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark`
 */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmarks {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun homeScrollCompilationBaselineProfiles() {
        scrollHome(CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require))
    }

    @Test
    fun homeScrollCompilationNone() {
        scrollHome(CompilationMode.None())
    }

    private fun scrollHome(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                Thread.sleep(1000)
            },
        ) {
            val centerX = device.displayWidth / 2
            val upperY = (device.displayHeight * 0.28f).toInt()
            val lowerY = (device.displayHeight * 0.68f).toInt()
            repeat(4) {
                device.swipe(centerX, lowerY, centerX, upperY, 20)
                Thread.sleep(250)
            }
            repeat(2) {
                device.swipe(centerX, upperY, centerX, lowerY, 20)
                Thread.sleep(250)
            }
        }
    }
}
