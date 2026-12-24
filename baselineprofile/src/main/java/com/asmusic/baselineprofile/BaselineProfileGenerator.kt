package com.asmusic.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 生成 ASMusic 启动阶段的 Baseline Profile（冷启动 -> 首页首帧及首屏加载）。
 *
 * 运行方式：连接 API 33+ 真机后执行 `./gradlew :androidApp:generateReleaseBaselineProfile`。
 * 生成结果由 baselineprofile 插件写回 androidApp/src/release/generated/baselineProfiles/。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startup() {
        rule.collect(
            packageName = PACKAGE_NAME,
            includeInStartupProfile = true,
        ) {
            startActivityAndWait()
        }
    }
}
