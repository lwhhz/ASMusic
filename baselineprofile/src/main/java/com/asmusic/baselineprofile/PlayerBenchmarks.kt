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
 * 打开歌曲详情/播放器入口的帧耗时基准（FrameTimingMetric）：从首页点迷你播放条进入详情页，
 * 停留后返回，重复采集打开与返回过程的帧耗时。
 *
 * 前置条件：设备上已有当前播放歌曲（迷你播放条可见）。运行方式：
 * `./gradlew :baselineprofile:connectedNonMinifiedReleaseAndroidTest
 *  -Pandroid.testInstrumentationRunnerArguments.class=com.asmusic.baselineprofile.PlayerBenchmarks
 *  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark`
 */
@RunWith(AndroidJUnit4::class)
class PlayerBenchmarks {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun openPlayerCompilationBaselineProfiles() {
        openPlayer(CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require))
    }

    @Test
    fun openPlayerCompilationNone() {
        openPlayer(CompilationMode.None())
    }

    private fun openPlayer(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                device.findObject(By.text("今天"))?.click()
                Thread.sleep(800)
            },
        ) {
            val cover =
                device.findObject(By.descStartsWith("打开正在播放"))
                    ?: error("未找到迷你播放条：请先在设备上播放一首歌，再运行 PlayerBenchmarks")
            cover.click()
            Thread.sleep(1200)
            device.pressBack()
            Thread.sleep(600)
        }
    }
}
