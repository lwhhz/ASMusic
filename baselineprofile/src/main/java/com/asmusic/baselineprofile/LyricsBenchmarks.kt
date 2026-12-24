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
 * 歌词页打开帧耗时基准（FrameTimingMetric）：从首页点迷你播放条进入歌曲详情，
 * 确保「歌词」入口可见后点按进入沉浸式歌词页，停留后返回并回到首页。
 *
 * 前置条件：设备上已有当前播放歌曲且能加载歌词。运行方式：
 * `./gradlew :baselineprofile:connectedNonMinifiedReleaseAndroidTest
 *  -Pandroid.testInstrumentationRunnerArguments.class=com.asmusic.baselineprofile.LyricsBenchmarks
 *  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark`
 */
@RunWith(AndroidJUnit4::class)
class LyricsBenchmarks {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun openLyricsCompilationBaselineProfiles() {
        openLyrics(CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require))
    }

    @Test
    fun openLyricsCompilationNone() {
        openLyrics(CompilationMode.None())
    }

    private fun openLyrics(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = compilationMode,
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                device.findObject(By.text("今天"))?.click()
                Thread.sleep(700)
                device.findObject(By.descStartsWith("打开正在播放"))?.click()
                    ?: error("未找到迷你播放条：请先在设备上播放一首歌，再运行 LyricsBenchmarks")
                Thread.sleep(1300)
            },
        ) {
            val centerX = device.displayWidth / 2
            val upperY = (device.displayHeight * 0.25f).toInt()
            val lowerY = (device.displayHeight * 0.55f).toInt()
            var lyricsButton = device.findObject(By.text("歌词"))
            var tries = 0
            while ((lyricsButton == null || lyricsButton.visibleBounds.isEmpty) && tries < 4) {
                device.swipe(centerX, lowerY, centerX, upperY, 20)
                Thread.sleep(400)
                lyricsButton = device.findObject(By.text("歌词"))
                tries++
            }
            val entry = lyricsButton ?: error("未找到歌词入口")
            entry.click()
            Thread.sleep(1500)
            device.pressBack()
            Thread.sleep(500)
            device.pressBack()
            Thread.sleep(500)
        }
    }
}
