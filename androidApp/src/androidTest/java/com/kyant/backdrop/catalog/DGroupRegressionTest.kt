package com.kyant.backdrop.catalog

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 阶段 4 D 组（账号与设置）的黑盒回归。
 *
 * 只做只读检查：账号页三平台状态、设置页分组与关键数值。
 * 「退出登录 → 重新登录」（D3）与「缓存清理」（D4 的清理部分）会改变用户会话/缓存，
 * 未纳入自动化，需人工确认后执行。
 */
@RunWith(AndroidJUnit4::class)
class DGroupRegressionTest {

    private val pkg = "com.asmusic.app"
    private val device: UiDevice
        get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val outDir: File by lazy {
        File(context.getExternalFilesDir(null), "stage4").apply { mkdirs() }
    }

    @Before
    fun bringToFront() {
        device.executeShellCommand("am start -n $pkg/com.kyant.backdrop.catalog.MainActivity")
        device.wait(Until.hasObject(By.pkg(pkg).depth(0)), 20_000)
        Thread.sleep(1200)
        normalizeToTabBar()
        tapTab("我的")
    }

    @After
    fun leaveAtTabBar() {
        normalizeToTabBar()
    }

    private fun normalizeToTabBar() {
        repeat(4) {
            if (hasTabBar()) return
            device.pressBack()
            Thread.sleep(600)
        }
    }

    private fun hasTabBar(): Boolean {
        val h = device.displayHeight
        return listOf("今天", "新歌", "我的", "统计", "搜索").any { label ->
            device.findObjects(By.text(label)).any { it.visibleBounds.bottom > h * 0.85 }
        }
    }

    private fun tapTab(label: String) {
        val h = device.displayHeight
        val nodes = device.findObjects(By.text(label))
        val tab = nodes.lastOrNull { it.visibleBounds.bottom > h * 0.85 }
            ?: nodes.lastOrNull()
            ?: throw AssertionError("找不到标签：$label")
        tab.click()
        Thread.sleep(900)
    }

    private fun has(text: String, timeout: Long = 4000, contains: Boolean = true): Boolean =
        device.wait(
            if (contains) Until.hasObject(By.textContains(text)) else Until.hasObject(By.text(text)),
            timeout
        )

    private fun clickText(text: String, timeout: Long = 8000) {
        val node = device.wait(Until.findObject(By.text(text)), timeout)
            ?: throw AssertionError("找不到文本：$text")
        node.click()
        Thread.sleep(600)
    }

    private fun shot(name: String) {
        val bmp: Bitmap = device.takeScreenshot() ?: return
        FileOutputStream(File(outDir, name + ".png")).use {
            bmp.compress(Bitmap.CompressFormat.PNG, 90, it)
        }
    }

    /** D1：账号页入口 + 三个平台登录态。 */
    @Test
    fun d1_threePlatformsLoggedIn() {
        clickText("账号与登录")
        assertTrue("账号页没有「音乐平台」分组", has("音乐平台", 6000))
        assertTrue("账号页没有「已登录」状态", has("已登录", 4000))
        for (platform in listOf("网易云", "QQ 音乐", "酷狗")) {
            assertTrue("账号页缺少平台：$platform", has(platform, 4000))
        }
        shot("d1-accounts")
        device.pressBack()
        Thread.sleep(600)
    }

    /** D2：设置页分组与关键数值。 */
    @Test
    fun d2_settingsGroupsAndValues() {
        clickText("设置")
        assertTrue("设置页缺少分组标题", has("设置", 6000, contains = false) || has("设置", 6000))
        for (item in listOf("默认音质", "后台常驻权限", "播放胶囊", "缓存与预加载", "缓存管理")) {
            assertTrue("设置页缺少条目：$item", has(item, 4000))
        }
        assertTrue("音质数值不对", has("Hi-Res", 4000))
        assertTrue("缓存上限数值不对", has("512", 4000))
        shot("d2-settings-top")

        // 下半部分：外观与歌词分组
        device.swipe(540, 1700, 540, 900, 25)
        Thread.sleep(800)
        assertTrue("设置页缺少「顶栏与详情页」", has("顶栏与详情页", 4000))
        assertTrue("设置页缺少「分享海报」", has("分享海报", 4000))
        shot("d2-settings-bottom")
        device.pressBack()
        Thread.sleep(600)
    }
}
